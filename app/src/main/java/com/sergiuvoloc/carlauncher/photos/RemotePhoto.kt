package com.sergiuvoloc.carlauncher.photos

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

enum class PhotoSource { GOOGLE_DRIVE, ONEDRIVE }

/** A photo in cloud storage. [version] changes whenever its contents do. */
class RemotePhoto(val id: String, val version: String, val download: (File) -> Unit)

/** A problem the user has to fix; retrying won't help. */
class SetupException(message: String) : Exception(message)

class NotFoundException : IOException("Not found")

internal object Http {
    /** Long edge that still lets a 3:4 portrait photo fill a 2000px wide screen. */
    const val LONG_EDGE = 2668
    private const val SHARP_ENOUGH = 1900

    fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
    }

    /**
     * Prefers the resized JPEG: smaller, and it covers formats Android can't decode. If it isn't
     * sharp enough for the screen, tries the original but keeps the resized one as a fallback.
     */
    fun downloadPhoto(
        target: File,
        resized: () -> HttpURLConnection?,
        original: () -> HttpURLConnection,
    ) {
        val hasResized = try {
            resized()?.let { fetch(it, target); PhotoDecoder.longEdge(target) > 0 } ?: false
        } catch (_: IOException) {
            false
        }
        if (hasResized && PhotoDecoder.longEdge(target) >= SHARP_ENOUGH) return

        val temporary = File(target.path + ".original")
        try {
            fetch(original(), temporary)
            if (PhotoDecoder.longEdge(temporary) <= 0) throw IOException("Not a readable image")
            if (!temporary.renameTo(target)) throw IOException("Can't save photo")
        } catch (e: IOException) {
            if (!hasResized) throw e
        } finally {
            temporary.delete()
        }
    }

    private fun fetch(connection: HttpURLConnection, target: File) {
        try {
            if (connection.responseCode != 200) throw IOException("Download failed (${connection.responseCode})")
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        } finally {
            connection.disconnect()
        }
    }
}
