package com.sergiuvoloc.carlauncher.photos

import android.content.Context
import java.io.File
import java.io.IOException
import kotlin.random.Random

data class SyncResult(val remote: Int, val stored: Int, val failed: Int)

/**
 * A random selection of the OneDrive folder's photos, kept locally so they show without internet.
 * When the folder holds more than fit, older picks are gradually swapped for others.
 */
class PhotoCache(
    private val dir: File,
    private val maxPhotos: Int = 300,
    private val maxBytes: Long = 500L * 1024 * 1024,
    private val random: Random = Random.Default,
) {
    constructor(context: Context) : this(File(context.filesDir, "photos"))

    fun photos(): List<File> =
        dir.listFiles { f -> f.isFile && PARTIAL !in f.name }?.toList().orEmpty()

    /**
     * Nothing is deleted unless the whole folder was listed successfully, and a changed photo
     * keeps its old copy until the new one has arrived.
     */
    fun sync(client: OneDriveClient, folder: RemoteFolder, isCancelled: () -> Boolean = { false }): SyncResult {
        val remote = client.listPhotos(folder)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Can't create photo storage")
        dir.listFiles { f -> PARTIAL in f.name }?.forEach { it.delete() }

        val remoteKeys = remote.map(::keyOf).toSet()
        photos().filter { keyOf(it) !in remoteKeys }.forEach { it.delete() }

        val cached = photos()
        val cachedNames = cached.map { it.name }.toSet()
        val cachedKeys = cached.map(::keyOf).toSet()
        val changed = remote.filter { keyOf(it) in cachedKeys && nameOf(it) !in cachedNames }
        val others = remote.filter { keyOf(it) !in cachedKeys }.shuffled(random)
        val free = (maxPhotos - cached.size).coerceAtLeast(0)
        val old = System.currentTimeMillis() - KEEP_MS
        val swaps = cached.count { it.lastModified() < old }.coerceAtMost(MAX_SWAPS)

        var failed = 0
        fun store(photo: RemotePhoto) {
            val target = File(dir, nameOf(photo))
            val partial = File(dir, target.name + PARTIAL)
            try {
                client.download(photo, partial)
                if (!partial.renameTo(target)) throw IOException("Can't save photo")
                photos().filter { keyOf(it) == keyOf(photo) && it != target }.forEach { it.delete() }
                trim(target)
            } catch (_: IOException) {
                partial.delete()
                failed++
            }
        }

        for (photo in changed + others.take(free)) {
            if (isCancelled() || bytes() >= maxBytes) break
            store(photo)
        }
        // Each of these pushes out the oldest photo, but only when storage is actually full.
        val full = photos().size >= maxPhotos || bytes() >= maxBytes
        if (full) {
            for (photo in others.drop(free).take(swaps)) {
                if (isCancelled()) break
                store(photo)
            }
        }
        return SyncResult(remote.size, photos().size, failed)
    }

    private fun bytes() = photos().sumOf { it.length() }

    private fun trim(newest: File) {
        val oldestFirst = photos().filter { it != newest }.sortedBy { it.lastModified() }.toMutableList()
        while (oldestFirst.isNotEmpty() && (oldestFirst.size + 1 > maxPhotos || bytes() > maxBytes)) {
            oldestFirst.removeAt(0).delete()
        }
    }

    private fun keyOf(photo: RemotePhoto) = photo.id.replace(UNSAFE, "_")
    private fun keyOf(file: File) = file.name.substringBeforeLast(SEPARATOR)
    private fun nameOf(photo: RemotePhoto) =
        keyOf(photo) + SEPARATOR + Integer.toHexString(photo.version.hashCode())

    private companion object {
        const val PARTIAL = ".part"
        const val SEPARATOR = "."
        const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_SWAPS = 30
        val UNSAFE = Regex("[^A-Za-z0-9!_-]")
    }
}
