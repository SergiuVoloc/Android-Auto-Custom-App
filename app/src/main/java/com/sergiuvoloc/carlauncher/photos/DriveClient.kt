package com.sergiuvoloc.carlauncher.photos

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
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

/** Reads a folder shared as "Anyone with the link", which needs an API key but no sign-in. */
class DriveClient(
    private val apiKey: String,
    private val baseUrl: String = "https://www.googleapis.com",
) {
    /** Every photo in [folder] and all its subfolders. Throws rather than returning a partial list. */
    fun listPhotos(folder: DriveFolder): List<RemotePhoto> {
        // An unshared folder can look like an empty one when listed, so check it explicitly.
        val info = try {
            getJson("/drive/v3/files/${folder.id}?fields=mimeType&supportsAllDrives=true", folder)
        } catch (_: NotFoundException) {
            throw SetupException("Folder not found. Share it as \"Anyone with the link\"")
        }
        if (info.optString("mimeType") != FOLDER_MIME) throw SetupException("That link is not a Drive folder")

        val photos = mutableListOf<RemotePhoto>()
        val seen = mutableSetOf(folder.id)
        val pending = ArrayDeque(listOf(folder))
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val items = try {
                children(current)
            } catch (e: NotFoundException) {
                if (current == folder) throw IOException("The folder disappeared while listing", e)
                continue // A subfolder was deleted while listing.
            }
            for (item in items) {
                val id = item.getString("id")
                val resourceKey = item.optString("resourceKey").ifEmpty { null }
                if (item.optString("mimeType") == FOLDER_MIME) {
                    if (seen.add(id)) pending += DriveFolder(id, resourceKey)
                } else {
                    photos += asPhoto(item, id, resourceKey)
                }
            }
        }
        return photos
    }

    private fun asPhoto(item: JSONObject, id: String, resourceKey: String?): RemotePhoto {
        val resized = resize(item.optString("thumbnailLink"))
        return RemotePhoto(
            id = id,
            version = item.optString("md5Checksum").ifEmpty { item.optString("modifiedTime") },
        ) { target ->
            Http.downloadPhoto(
                target,
                resized = { resized?.let(Http::open) },
                original = {
                    openWithKey("/drive/v3/files/$id?alt=media&supportsAllDrives=true", id, resourceKey)
                },
            )
        }
    }

    private fun children(folder: DriveFolder): List<JSONObject> {
        val query = "'${folder.id}' in parents and trashed = false and " +
            "(mimeType contains 'image/' or mimeType = '$FOLDER_MIME')"
        val fields = "nextPageToken,files(id,mimeType,modifiedTime,md5Checksum,thumbnailLink,resourceKey)"
        val items = mutableListOf<JSONObject>()
        var pageToken: String? = null
        do {
            val page = getJson(
                "/drive/v3/files?q=${encode(query)}&fields=${encode(fields)}&pageSize=1000" +
                    "&supportsAllDrives=true&includeItemsFromAllDrives=true" +
                    pageToken?.let { "&pageToken=${encode(it)}" }.orEmpty(),
                folder,
            )
            val files = page.optJSONArray("files") ?: throw IOException("Unexpected reply from Google Drive")
            for (i in 0 until files.length()) items += files.getJSONObject(i)
            pageToken = page.optString("nextPageToken").ifEmpty { null }
        } while (pageToken != null)
        return items
    }

    private fun getJson(path: String, folder: DriveFolder): JSONObject {
        val connection = openWithKey(path, folder.id, folder.resourceKey)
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
            code == 404 -> NotFoundException()
            code == 400 || code == 401 || code == 403 ->
                SetupException("Google refused the API key. Check the key and that the Drive API is enabled")
            else -> IOException("Google Drive error $code")
        }
    }

    private fun openWithKey(path: String, id: String, resourceKey: String?) = Http.open(baseUrl + path).apply {
        setRequestProperty("X-Goog-Api-Key", apiKey)
        resourceKey?.let { setRequestProperty("X-Goog-Drive-Resource-Keys", "$id/$it") }
    }

    companion object {
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private val SIZE_SUFFIX = Regex("=s\\d+[^/]*$")

        fun resize(thumbnailLink: String): String? =
            if (SIZE_SUFFIX.containsMatchIn(thumbnailLink)) {
                thumbnailLink.replace(SIZE_SUFFIX, "=s${Http.LONG_EDGE}")
            } else null

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
    }
}
