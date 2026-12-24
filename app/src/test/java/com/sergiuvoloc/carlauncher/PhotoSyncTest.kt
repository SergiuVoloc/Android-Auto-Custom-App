package com.sergiuvoloc.carlauncher

import android.graphics.Bitmap
import android.graphics.Color
import com.sergiuvoloc.carlauncher.photos.OneDriveAuth
import com.sergiuvoloc.carlauncher.photos.OneDriveClient
import com.sergiuvoloc.carlauncher.photos.PhotoCache
import com.sergiuvoloc.carlauncher.photos.PhotoDecoder
import com.sergiuvoloc.carlauncher.photos.RemoteFolder
import com.sergiuvoloc.carlauncher.photos.SetupException
import com.sergiuvoloc.carlauncher.photos.SignInResult
import com.sergiuvoloc.carlauncher.photos.TokenStore
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoSyncTest {
    @get:Rule val temp = TemporaryFolder()

    private val server = MockWebServer()
    private val year = RemoteFolder("D", "year", "2026")
    private val store = object : TokenStore { override var refreshToken = "refresh-1" }
    private lateinit var auth: OneDriveAuth
    private lateinit var client: OneDriveClient
    private lateinit var cache: PhotoCache

    /** Folder ID to its subfolders, and to its photos (ID to version). */
    private var subfolders = mapOf("year" to listOf("jan", "feb"), "feb" to listOf("trip"))
    private var photos = mapOf(
        "year" to listOf("a" to "1"),
        "jan" to listOf("b" to "1", "c" to "1", "d" to "1"),
        "trip" to listOf("e" to "1"),
    )
    private var failing = emptyMap<String, Int>()
    private var thumbnailWidth = 2668
    private var rejectedTokens = emptySet<String>()
    private var tokenError: String? = null
    private var tokensIssued = 0
    private val requests = mutableListOf<RecordedRequest>()

    private fun jpeg(width: Int) = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            .compress(Bitmap.CompressFormat.JPEG, 50, it)
    }.toByteArray()

    private val images = mutableMapOf<Int, ByteArray>()
    private fun image(width: Int) = MockResponse().setBody(Buffer().write(images.getOrPut(width) { jpeg(width) }))
    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            @Synchronized
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val url = request.requestUrl!!
                val path = url.pathSegments
                if (path.last() == "devicecode") {
                    return json("""{"device_code":"dc","user_code":"ABC123","verification_uri":"https://microsoft.com/devicelogin","interval":5,"expires_in":900}""")
                }
                if (path.last() == "token") {
                    tokenError?.let { return json("""{"error":"$it","error_description":"AADSTS700016: x"}""", 400) }
                    tokensIssued++
                    return json("""{"access_token":"access-$tokensIssued","expires_in":3600,"refresh_token":"refresh-${tokensIssued + 1}"}""")
                }
                if (path[0] == "public") return image(path[1].toInt())
                if (request.getHeader("Authorization")?.removePrefix("Bearer ") in rejectedTokens) return json("{}", 401)
                val id = if (path.contains("root")) "year" else path[path.indexOf("items") + 1]
                failing[id]?.let { return json("{}", it) }
                return when (path.last()) {
                    "children" -> children(id, url.queryParameter("skip")?.toInt() ?: 0)
                    "thumbnails" ->
                        if (thumbnailWidth == 0) json("""{"value":[]}""")
                        else json("""{"value":[{"id":"0","c2668x2668":{"url":"${server.url("/public/$thumbnailWidth")}"}}]}""")
                    else -> MockResponse().setResponseCode(302).setHeader("Location", server.url("/public/3000").toString())
                }
            }
        }
        server.start()
        val base = server.url("/").toString().removeSuffix("/")
        auth = OneDriveAuth("client", store, base)
        client = OneDriveClient(auth, base)
        cache = newCache()
    }

    private fun newCache(max: Int = 300) = PhotoCache(temp.root.resolve("photos"), max, random = Random(1))

    @After fun tearDown() = server.shutdown()

    /** Two items per page, plus a video that must be ignored. */
    private fun children(id: String, skip: Int): MockResponse {
        val parent = """"parentReference":{"driveId":"D"}"""
        val items = subfolders[id].orEmpty().map { """{"id":"$it","name":"$it","folder":{},$parent}""" } +
            photos[id].orEmpty().map { (p, v) -> """{"id":"$p","name":"$p.jpg","cTag":"$v","file":{"mimeType":"image/jpeg"},$parent}""" } +
            """{"id":"video","name":"v.mp4","file":{"mimeType":"video/mp4"},$parent}"""
        val next = if (skip + 2 < items.size) {
            ""","@odata.nextLink":"${server.url("/v1.0/drives/D/items/$id/children?skip=${skip + 2}")}""""
        } else ""
        return json("""{"value":[${items.drop(skip).take(2).joinToString(",")}]$next}""")
    }

    private fun ids() = cache.photos().map { it.name.substringBefore(".") }.sorted()

    @Test
    fun `finds photos in every subfolder and downloads them once`() {
        val first = cache.sync(client.listPhotos(year))
        assertEquals(5, first.remote)
        assertEquals(listOf("a", "b", "c", "d", "e"), ids())
        val downloads = requests.count { it.path!!.startsWith("/public") }
        cache.sync(client.listPhotos(year))
        assertEquals(downloads, requests.count { it.path!!.startsWith("/public") })
    }

    @Test
    fun `lists folders to choose from`() {
        assertEquals(listOf("feb", "jan"), client.listFolders(null).map { it.name })
        assertEquals(listOf("trip"), client.listFolders(RemoteFolder("D", "feb", "feb")).map { it.name })
    }

    @Test
    fun `download addresses never receive the sign-in`() {
        thumbnailWidth = 0
        cache.sync(client.listPhotos(year))
        val downloads = requests.filter { it.path!!.startsWith("/public") }
        assertEquals(5, downloads.size)
        downloads.forEach { assertNull(it.getHeader("Authorization")) }
    }

    @Test
    fun `uses the original when the thumbnail is too small`() {
        thumbnailWidth = 800
        cache.sync(client.listPhotos(year))
        assertTrue(cache.photos().all { PhotoDecoder.longEdge(it) == 3000 })
        assertEquals(5, temp.root.resolve("photos").list()!!.size)
    }

    @Test
    fun `failures never delete photos`() {
        cache.sync(client.listPhotos(year))
        failing = mapOf("jan" to 503)
        assertThrows(IOException::class.java) { cache.sync(client.listPhotos(year)) }
        failing = mapOf("year" to 404)
        assertThrows(SetupException::class.java) { cache.sync(client.listPhotos(year)) }
        assertEquals(listOf("a", "b", "c", "d", "e"), ids())
    }

    @Test
    fun `follows deleted and changed photos`() {
        cache.sync(client.listPhotos(year))
        val before = cache.photos().map { it.name }.toSet()
        photos = mapOf("jan" to listOf("b" to "1", "c" to "2"))
        cache.sync(client.listPhotos(year))
        assertEquals(listOf("b", "c"), ids())
        assertEquals(1, cache.photos().count { it.name in before })
    }

    @Test
    fun `large folders are sampled and old picks are swapped`() {
        photos = mapOf("jan" to (1..20).map { "p$it" to "1" })
        cache = newCache(max = 5)
        cache.sync(client.listPhotos(year))
        val first = ids()
        assertEquals(5, first.size)

        cache.sync(client.listPhotos(year))
        assertEquals("Recent picks stay", first, ids())

        cache.photos().take(2).forEach { it.setLastModified(1_000_000) }
        cache.sync(client.listPhotos(year))
        assertEquals(5, ids().size)
        assertEquals("Only the two old ones were swapped", 3, ids().count { it in first })
    }

    @Test
    fun `renews an expired sign-in and keeps the replacement token`() {
        rejectedTokens = setOf("access-1")
        assertEquals(5, client.listPhotos(year).size)
        assertEquals("refresh-3", store.refreshToken)
    }

    @Test
    fun `asks to sign in again when the sign-in was revoked`() {
        tokenError = "invalid_grant"
        assertThrows(SetupException::class.java) { client.listPhotos(year) }
        assertEquals("", store.refreshToken)
    }

    @Test
    fun `device code sign-in`() {
        store.refreshToken = ""
        val code = auth.requestCode()
        assertEquals("ABC123", code.userCode)
        tokenError = "authorization_pending"
        assertEquals(SignInResult.PENDING, auth.poll(code))
        tokenError = "slow_down"
        assertEquals(SignInResult.SLOW_DOWN, auth.poll(code))
        tokenError = "expired_token"
        assertThrows(SetupException::class.java) { auth.poll(code) }
        tokenError = null
        assertEquals(SignInResult.SIGNED_IN, auth.poll(code))
        assertEquals("refresh-2", store.refreshToken)
    }
}
