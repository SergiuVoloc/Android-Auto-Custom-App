package com.sergiuvoloc.carlauncher.photos

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DriveFolder(val id: String, val resourceKey: String?) {
    companion object {
        private val ID = Regex("[A-Za-z0-9_-]{10,}")
        private val IN_PATH = Regex("/folders/([A-Za-z0-9_-]{10,})")
        private val IN_QUERY = Regex("[?&]id=([A-Za-z0-9_-]{10,})")
        private val RESOURCE_KEY = Regex("[?&]resourcekey=([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)

        /** Accepts a shared folder link or a bare folder ID. */
        fun parse(link: String): DriveFolder? {
            val text = link.trim()
            val id = IN_PATH.find(text)?.groupValues?.get(1)
                ?: IN_QUERY.find(text)?.groupValues?.get(1)
                ?: text.takeIf { ID.matches(it) }
                ?: return null
            return DriveFolder(id, RESOURCE_KEY.find(text)?.groupValues?.get(1))
        }
    }
}

data class DrivePhoto(
    val id: String,
    val version: String,
    val thumbnailLink: String?,
    val resourceKey: String?,
)

/** A problem the user has to fix; retrying won't help. */
class DriveSetupException(message: String) : Exception(message)

class DriveClient(
    private val apiKey: String,
    private val baseUrl: String = "https://www.googleapis.com",
) {
    /** Newest photos first. Throws rather than returning a partial list. */
    fun listPhotos(folder: DriveFolder, limit: Int): List<DrivePhoto> {
        // An unshared folder can look like an empty one when listed, so check it explicitly.
        val info = getJson("/drive/v3/files/${folder.id}?fields=mimeType&supportsAllDrives=true", folder)
        if (info.optString("mimeType") != FOLDER_MIME) {
            throw DriveSetupException("That link is not a Drive folder")
        }
        val query = "'${folder.id}' in parents and trashed = false and mimeType contains 'image/'"
        val photos = mutableListOf<DrivePhoto>()
        var pageToken: String? = null
        do {
            val page = getJson(
                "/drive/v3/files?q=${encode(query)}" +
                    "&fields=${encode("nextPageToken,files(id,modifiedTime,md5Checksum,thumbnailLink,resourceKey)")}" +
                    "&orderBy=${encode("modifiedTime desc")}&pageSize=100" +
                    "&supportsAllDrives=true&includeItemsFromAllDrives=true" +
                    pageToken?.let { "&pageToken=${encode(it)}" }.orEmpty(),
                folder,
            )
            val files = page.optJSONArray("files")
            for (i in 0 until (files?.length() ?: 0)) {
                val f = files!!.getJSONObject(i)
                photos += DrivePhoto(
                    id = f.getString("id"),
                    version = f.optString("md5Checksum").ifEmpty { f.optString("modifiedTime") },
                    thumbnailLink = f.optString("thumbnailLink").ifEmpty { null },
                    resourceKey = f.optString("resourceKey").ifEmpty { null },
                )
            }
            pageToken = page.optString("nextPageToken").ifEmpty { null }
        } while (pageToken != null && photos.size < limit)
        return photos.take(limit)
    }

    /** Prefers Drive's resized JPEG: smaller, and it covers formats Android can't decode. */
    fun download(photo: DrivePhoto, target: File) {
        val resized = photo.thumbnailLink?.let(::resize)
        if (resized != null) {
            try {
                fetch(open(URL(resized)), target)
                if (PhotoDecoder.isImage(target)) return
            } catch (_: IOException) {
                // Fall through to the original file.
            }
        }
        val original = open(URL("$baseUrl/drive/v3/files/${photo.id}?alt=media&supportsAllDrives=true"))
        authorise(original, photo.id, photo.resourceKey)
        fetch(original, target)
        if (!PhotoDecoder.isImage(target)) throw IOException("Not a readable image")
    }

    private fun getJson(path: String, folder: DriveFolder): JSONObject {
        val connection = open(URL(baseUrl + path))
        authorise(connection, folder.id, folder.resourceKey)
        try {
            val code = connection.responseCode
            if (code != 200) throw errorFor(code, connection)
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (e: JSONException) {
            // Typically a Wi-Fi login page answering instead of Google.
            throw IOException("Unexpected reply from Google Drive", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun errorFor(code: Int, connection: HttpURLConnection): Exception {
        val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return when {
            code == 429 || code >= 500 || body.contains("rateLimitExceeded", ignoreCase = true) ->
                IOException("Google Drive is busy ($code)")
            code == 404 ->
                DriveSetupException("Folder not found. Share it as \"Anyone with the link\"")
            code == 400 || code == 401 || code == 403 ->
                DriveSetupException("Google refused the API key. Check the key and that the Drive API is enabled")
            else -> IOException("Google Drive error $code")
        }
    }

    private fun authorise(connection: HttpURLConnection, id: String, resourceKey: String?) {
        connection.setRequestProperty("X-Goog-Api-Key", apiKey)
        resourceKey?.let { connection.setRequestProperty("X-Goog-Drive-Resource-Keys", "$id/$it") }
    }

    private fun open(url: URL) = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
    }

    private fun fetch(connection: HttpURLConnection, target: File) {
        try {
            if (connection.responseCode != 200) throw IOException("Download failed (${connection.responseCode})")
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"

        /** Long edge that still lets a 3:4 portrait photo fill a 2000px wide screen. */
        private const val LONG_EDGE = 2668
        private val SIZE_SUFFIX = Regex("=s\\d+[^/]*$")

        fun resize(thumbnailLink: String): String? =
            if (SIZE_SUFFIX.containsMatchIn(thumbnailLink)) {
                thumbnailLink.replace(SIZE_SUFFIX, "=s$LONG_EDGE")
            } else null

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
    }
}
