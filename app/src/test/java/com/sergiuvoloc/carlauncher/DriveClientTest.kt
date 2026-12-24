package com.sergiuvoloc.carlauncher

import android.graphics.Bitmap
import com.sergiuvoloc.carlauncher.photos.DriveClient
import com.sergiuvoloc.carlauncher.photos.DriveFolder
import com.sergiuvoloc.carlauncher.photos.PhotoCache
import com.sergiuvoloc.carlauncher.photos.PhotoDecoder
import com.sergiuvoloc.carlauncher.photos.SetupException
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
class DriveClientTest {
    @get:Rule val temp = TemporaryFolder()

    private val server = MockWebServer()
    private val root = DriveFolder("root-folder", "0-rk")
    private val folderMime = "application/vnd.google-apps.folder"
    private lateinit var client: DriveClient
    private val cache by lazy { PhotoCache(temp.root.resolve("photos")) }

    private var rootMime = folderMime
    private var failing = emptyMap<String, Int>()
    private var thumbnailStatus = 200
    private val requests = mutableListOf<RecordedRequest>()

    /** Folder ID to its contents. "jan" also has a resource key; "trip" is nested in "feb". */
    private val contents = mapOf(
        "root-folder" to listOf(folder("jan", "0-jan"), folder("feb"), photo("a")),
        "jan" to listOf(photo("b"), photo("c"), photo("d")),
        "feb" to listOf(folder("trip")),
        "trip" to listOf(photo("e")),
    )

    private fun folder(id: String, key: String? = null) =
        """{"id":"$id","mimeType":"$folderMime"${key?.let { ""","resourceKey":"$it"""" }.orEmpty()}}"""

    private fun photo(id: String) =
        """{"id":"$id","mimeType":"image/heif","md5Checksum":"1","thumbnailLink":"SERVER/thumb-$id=s220"}"""

    private val jpeg = ByteArrayOutputStream().also {
        Bitmap.createBitmap(2668, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 50, it)
    }.toByteArray()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            @Synchronized
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val url = request.requestUrl!!
                val name = url.pathSegments.last()
                return when {
                    name == "files" -> {
                        val parent = url.queryParameter("q")!!.substringAfter("'").substringBefore("'")
                        failing[parent]?.let { return MockResponse().setResponseCode(it) }
                        page(contents.getValue(parent), url.queryParameter("pageToken")?.toInt() ?: 0)
                    }
                    name == root.id -> MockResponse().setResponseCode(failing["check"] ?: 200).setBody("""{"mimeType":"$rootMime"}""")
                    name.startsWith("thumb-") && thumbnailStatus != 200 -> MockResponse().setResponseCode(thumbnailStatus)
                    else -> MockResponse().setBody(Buffer().write(jpeg))
                }
            }
        }
        server.start()
        client = DriveClient("secret-key", server.url("/").toString().removeSuffix("/"))
    }

    @After fun tearDown() = server.shutdown()

    /** Two items per page. */
    private fun page(items: List<String>, start: Int): MockResponse {
        val next = if (start + 2 < items.size) ""","nextPageToken":"${start + 2}"""" else ""
        val files = items.drop(start).take(2).joinToString(",").replace("SERVER/", server.url("/").toString())
        return MockResponse().setBody("""{"files":[$files]$next}""")
    }

    private fun ids() = cache.photos().map { it.name.substringBefore(".") }.sorted()

    @Test
    fun `finds photos in every subfolder`() {
        cache.sync(client.listPhotos(root))
        assertEquals(listOf("a", "b", "c", "d", "e"), ids())
        assertTrue(cache.photos().all { PhotoDecoder.longEdge(it) == 2668 })
    }

    @Test
    fun `key only goes to the Drive API and never in an address`() {
        cache.sync(client.listPhotos(root))
        val (api, thumbnails) = requests.partition { it.path!!.startsWith("/drive/") }
        assertEquals(5, thumbnails.size)
        api.forEach { assertEquals("secret-key", it.getHeader("X-Goog-Api-Key")) }
        thumbnails.forEach { assertNull(it.getHeader("X-Goog-Api-Key")) }
        assertTrue(requests.none { "secret-key" in it.path!! })
        val keys = api.mapNotNull { it.getHeader("X-Goog-Drive-Resource-Keys") }.toSet()
        assertEquals(setOf("root-folder/0-rk", "jan/0-jan"), keys)
    }

    @Test
    fun `falls back to the original file`() {
        thumbnailStatus = 403
        cache.sync(client.listPhotos(root))
        assertEquals(5, ids().size)
    }

    @Test
    fun `a failing subfolder is an error, not a shorter list`() {
        failing = mapOf("trip" to 503)
        assertThrows(IOException::class.java) { client.listPhotos(root) }
    }

    @Test
    fun `explains setup problems`() {
        failing = mapOf("check" to 404)
        assertTrue("Anyone with the link" in assertThrows(SetupException::class.java) { client.listPhotos(root) }.message!!)
        failing = mapOf("check" to 400)
        assertTrue("API key" in assertThrows(SetupException::class.java) { client.listPhotos(root) }.message!!)
        failing = emptyMap()
        rootMime = "image/jpeg"
        assertThrows(SetupException::class.java) { client.listPhotos(root) }
    }
}
