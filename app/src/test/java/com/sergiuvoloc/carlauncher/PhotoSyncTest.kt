package com.sergiuvoloc.carlauncher

import android.graphics.Bitmap
import android.graphics.Color
import com.sergiuvoloc.carlauncher.photos.DriveClient
import com.sergiuvoloc.carlauncher.photos.DriveFolder
import com.sergiuvoloc.carlauncher.photos.DriveSetupException
import com.sergiuvoloc.carlauncher.photos.PhotoCache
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoSyncTest {
    @get:Rule val temp = TemporaryFolder()

    private val server = MockWebServer()
    private val folder = DriveFolder("folder-id-123", "0-rk")
    private lateinit var cache: PhotoCache
    private lateinit var client: DriveClient

    /** id to version */
    private var remote = listOf("a" to "1", "b" to "1", "c" to "1")
    private var folderStatus = 200
    private var listStatus = 200
    private var thumbnails = true
    private var broken = emptySet<String>()
    private val requests = mutableListOf<RecordedRequest>()

    private val jpeg = ByteArrayOutputStream().also {
        Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            .compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                val url = request.requestUrl!!
                val name = url.pathSegments.last()
                return when {
                    name == folder.id -> json(folderStatus, """{"mimeType":"application/vnd.google-apps.folder"}""")
                    name == "files" -> page(url.queryParameter("pageToken")?.toInt() ?: 0)
                    name.startsWith("thumb-") && !thumbnails -> MockResponse().setResponseCode(403)
                    name.substringBefore("=").removePrefix("thumb-") in broken -> MockResponse().setResponseCode(500)
                    else -> MockResponse().setBody(Buffer().write(jpeg))
                }
            }
        }
        server.start()
        cache = PhotoCache(temp.root.resolve("photos"))
        client = DriveClient("secret-key", server.url("/").toString().removeSuffix("/"))
    }

    @After fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setBody(body)

    /** Two photos per page. */
    private fun page(start: Int): MockResponse {
        if (listStatus != 200) return MockResponse().setResponseCode(listStatus)
        val files = remote.drop(start).take(2).joinToString(",") { (id, version) ->
            """{"id":"$id","md5Checksum":"$version","thumbnailLink":"${server.url("/thumb-$id=s220")}"}"""
        }
        val next = if (start + 2 < remote.size) ""","nextPageToken":"${start + 2}"""" else ""
        return json(200, """{"files":[$files]$next}""")
    }

    private fun ids() = cache.photos().map { it.name.substringBefore(".") }.sorted()

    @Test
    fun `downloads all pages once`() {
        assertEquals(3, cache.sync(client, folder).added)
        assertEquals(listOf("a", "b", "c"), ids())
        assertEquals(0, cache.sync(client, folder).added)
    }

    @Test
    fun `key only goes to the Drive API and never in a URL`() {
        cache.sync(client, folder)
        val (api, thumbs) = requests.partition { it.path!!.startsWith("/drive/") }
        assertTrue(thumbs.isNotEmpty())
        api.forEach { assertEquals("secret-key", it.getHeader("X-Goog-Api-Key")) }
        assertEquals("folder-id-123/0-rk", api.first().getHeader("X-Goog-Drive-Resource-Keys"))
        thumbs.forEach { assertNull(it.getHeader("X-Goog-Api-Key")) }
        assertTrue(requests.none { "secret-key" in it.path!! })
    }

    @Test
    fun `falls back to the original file`() {
        thumbnails = false
        assertEquals(3, cache.sync(client, folder).added)
    }

    @Test
    fun `removes deleted photos and replaces changed ones`() {
        cache.sync(client, folder)
        val before = cache.photos().map { it.name }.toSet()
        remote = listOf("a" to "1", "b" to "2")
        cache.sync(client, folder)
        assertEquals(listOf("a", "b"), ids())
        assertEquals(1, cache.photos().count { it.name in before })
    }

    @Test
    fun `failures never delete photos`() {
        cache.sync(client, folder)
        listStatus = 503
        assertThrows(IOException::class.java) { cache.sync(client, folder) }
        folderStatus = 404
        assertThrows(DriveSetupException::class.java) { cache.sync(client, folder) }
        assertEquals(listOf("a", "b", "c"), ids())
    }

    @Test
    fun `keeps the old copy when a changed photo fails to download`() {
        cache.sync(client, folder)
        remote = listOf("a" to "2", "b" to "1", "c" to "1")
        broken = setOf("a")
        assertEquals(1, cache.sync(client, folder).failed)
        assertEquals(listOf("a", "b", "c"), ids())
    }
}
