package com.sergiuvoloc.carlauncher.photos

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class RemoteFolder(val driveId: String, val id: String, val name: String)

data class RemotePhoto(val driveId: String, val id: String, val version: String)

class OneDriveClient(
    private val auth: OneDriveAuth,
    private val baseUrl: String = "https://graph.microsoft.com",
) {
    /** Folders directly inside [parent], or at the top of the user's OneDrive. */
    fun listFolders(parent: RemoteFolder?): List<RemoteFolder> =
        children(parent).mapNotNull(::asFolder).sortedBy { it.name.lowercase() }

    /** Every photo in [folder] and all its subfolders. Throws rather than returning a partial list. */
    fun listPhotos(folder: RemoteFolder): List<RemotePhoto> {
        val photos = mutableListOf<RemotePhoto>()
        val pending = ArrayDeque(listOf(folder))
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val items = try {
                children(current)
            } catch (e: NotFoundException) {
                if (current == folder) throw SetupException("The photo folder no longer exists. Choose it again")
                continue // A subfolder was deleted while listing.
            }
            for (item in items) {
                asFolder(item)?.let { pending += it }
                asPhoto(item)?.let { photos += it }
            }
        }
        return photos
    }

    /** Prefers a resized JPEG: smaller, and it covers formats Android can't decode. */
    fun download(photo: RemotePhoto, target: File) {
        val item = "$baseUrl/v1.0/drives/${photo.driveId}/items/${photo.id}"
        val hasThumbnail = try {
            val sets = getJson("$item/thumbnails?\$select=$THUMBNAIL").optJSONArray("value")
            val url = sets?.optJSONObject(0)?.optJSONObject(THUMBNAIL)?.optString("url").orEmpty()
            url.isNotEmpty() && run {
                fetch(open(url), target)
                PhotoDecoder.longEdge(target) > 0
            }
        } catch (_: IOException) {
            false
        }
        if (hasThumbnail && PhotoDecoder.longEdge(target) >= SHARP_ENOUGH) return

        // Not sharp enough for the screen, so try the original but keep the thumbnail as a fallback.
        val original = File(target.path + ".original")
        try {
            fetch(open(contentUrl("$item/content")), original)
            if (PhotoDecoder.longEdge(original) <= 0) throw IOException("Not a readable image")
            if (!original.renameTo(target)) throw IOException("Can't save photo")
        } catch (e: IOException) {
            if (!hasThumbnail) throw e
        } finally {
            original.delete()
        }
    }

    private fun asFolder(item: JSONObject): RemoteFolder? {
        if (!item.has("folder")) return null
        val drive = item.optJSONObject("parentReference")?.optString("driveId").orEmpty()
        return RemoteFolder(drive, item.getString("id"), item.optString("name"))
    }

    private fun asPhoto(item: JSONObject): RemotePhoto? {
        val type = item.optJSONObject("file")?.optString("mimeType").orEmpty()
        if (!type.startsWith("image/")) return null
        val drive = item.optJSONObject("parentReference")?.optString("driveId").orEmpty()
        return RemotePhoto(drive, item.getString("id"), item.optString("cTag"))
    }

    private fun children(folder: RemoteFolder?): List<JSONObject> {
        val path = if (folder == null) "me/drive/root" else "drives/${folder.driveId}/items/${folder.id}"
        var url: String? = "$baseUrl/v1.0/$path/children" +
            "?\$top=200&\$select=id,name,cTag,folder,file,parentReference"
        val items = mutableListOf<JSONObject>()
        while (url != null) {
            // The next page's address comes from the reply; never send the sign-in elsewhere.
            if (!url.startsWith("$baseUrl/")) throw IOException("Unexpected reply from OneDrive")
            val page = getJson(url)
            val values = page.optJSONArray("value") ?: throw IOException("Unexpected reply from OneDrive")
            for (i in 0 until values.length()) items += values.getJSONObject(i)
            url = page.optString("@odata.nextLink").ifEmpty { null }
        }
        return items
    }

    private fun getJson(url: String): JSONObject {
        val connection = openSignedIn(url)
        try {
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (e: JSONException) {
            throw IOException("Unexpected reply from OneDrive", e)
        } finally {
            connection.disconnect()
        }
    }

    /** OneDrive redirects downloads to a temporary address that must not receive the sign-in. */
    private fun contentUrl(url: String): String {
        val connection = openSignedIn(url)
        try {
            return connection.getHeaderField("Location") ?: throw IOException("Download failed")
        } finally {
            connection.disconnect()
        }
    }

    private fun openSignedIn(url: String): HttpURLConnection {
        for (attempt in 1..2) {
            val connection = open(url)
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer ${auth.accessToken()}")
            val status = connection.responseCode
            if (status in 200..399) return connection
            connection.disconnect()
            when (status) {
                401 -> auth.invalidate() // Expired early, for example after the unit slept.
                403 -> throw SetupException("OneDrive refused access. Sign in again in Settings")
                404 -> throw NotFoundException()
                else -> throw IOException("OneDrive error $status")
            }
        }
        throw SetupException("OneDrive refused the sign-in. Sign in again in Settings")
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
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

    private class NotFoundException : IOException("Not found")

    private companion object {
        /** Long edge that still lets a 3:4 portrait photo fill a 2000px wide screen. */
        const val THUMBNAIL = "c2668x2668"
        const val SHARP_ENOUGH = 1900
    }
}
