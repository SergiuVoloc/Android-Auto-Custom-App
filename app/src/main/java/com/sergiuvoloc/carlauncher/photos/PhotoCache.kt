package com.sergiuvoloc.carlauncher.photos

import android.content.Context
import java.io.File
import java.io.IOException

data class SyncResult(val total: Int, val added: Int, val failed: Int)

/** Local mirror of the Drive folder, so photos show without internet. */
class PhotoCache(private val dir: File, private val maxBytes: Long = 500L * 1024 * 1024) {

    constructor(context: Context) : this(File(context.filesDir, "photos"))

    fun photos(): List<File> =
        dir.listFiles { f -> f.isFile && !f.name.endsWith(PARTIAL) }?.toList().orEmpty()

    /**
     * Nothing is deleted unless the folder was listed successfully, and a changed photo keeps
     * its old copy until the new one has arrived.
     */
    fun sync(client: DriveClient, folder: DriveFolder, isCancelled: () -> Boolean = { false }): SyncResult {
        val remote = client.listPhotos(folder, MAX_PHOTOS)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create photo storage")
        dir.listFiles { f -> f.name.endsWith(PARTIAL) }?.forEach { it.delete() }

        val remoteIds = remote.map { it.id }.toSet()
        photos().filter { idOf(it) !in remoteIds }.forEach { it.delete() }

        var added = 0
        var failed = 0
        for (photo in remote) {
            if (isCancelled()) break
            val target = File(dir, photo.id + SEPARATOR + Integer.toHexString(photo.version.hashCode()))
            if (target.exists()) continue
            if (photos().sumOf { it.length() } >= maxBytes) break
            val partial = File(dir, target.name + PARTIAL)
            try {
                client.download(photo, partial)
                if (!partial.renameTo(target)) throw IOException("Can't save photo")
                photos().filter { idOf(it) == photo.id && it != target }.forEach { it.delete() }
                added++
            } catch (_: IOException) {
                partial.delete()
                failed++
            }
        }
        return SyncResult(photos().size, added, failed)
    }

    private fun idOf(file: File) = file.name.substringBeforeLast(SEPARATOR)

    private companion object {
        const val MAX_PHOTOS = 300
        const val PARTIAL = ".part"
        const val SEPARATOR = "."
    }
}
