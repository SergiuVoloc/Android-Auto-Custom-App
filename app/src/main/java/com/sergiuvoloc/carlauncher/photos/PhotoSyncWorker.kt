package com.sergiuvoloc.carlauncher.photos

import android.content.Context
import android.text.format.DateFormat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sergiuvoloc.carlauncher.Prefs
import com.sergiuvoloc.carlauncher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Date
import java.util.concurrent.TimeUnit

class PhotoSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        lock.withLock { sync() }
    }

    private fun sync(): Result {
        val prefs = Prefs(applicationContext)
        return try {
            val photos = listPhotos(prefs)
            if (photos == null) {
                prefs.syncStatus = applicationContext.getString(R.string.sync_not_configured)
                return Result.failure()
            }
            val result = PhotoCache(applicationContext).sync(photos, isCancelled = { isStopped })
            if (!isStopped) prefs.syncStatus = describe(result)
            Result.success()
        } catch (e: SetupException) {
            prefs.syncStatus = e.message.orEmpty()
            Result.failure()
        } catch (_: IOException) {
            prefs.syncStatus = applicationContext.getString(R.string.sync_offline)
            Result.retry()
        }
    }

    /** Null if the chosen source hasn't been set up. */
    private fun listPhotos(prefs: Prefs): List<RemotePhoto>? = when (prefs.source) {
        PhotoSource.GOOGLE_DRIVE -> DriveFolder.parse(prefs.folderLink)
            ?.takeIf { prefs.apiKey.isNotEmpty() }
            ?.let { DriveClient(prefs.apiKey).listPhotos(it) }
        PhotoSource.ONEDRIVE -> prefs.folder
            ?.takeIf { prefs.refreshToken.isNotEmpty() }
            ?.let { OneDriveClient(OneDriveAuth(prefs.clientId, prefs)).listPhotos(it) }
    }

    private fun describe(result: SyncResult): String {
        val context = applicationContext
        val now = Date()
        val time = DateFormat.getMediumDateFormat(context).format(now) + " " +
            DateFormat.getTimeFormat(context).format(now)
        return when {
            result.failed > 0 ->
                context.getString(R.string.sync_partial, result.stored, result.remote, result.failed, time)
            result.remote == 0 -> context.getString(R.string.sync_empty)
            else -> context.getString(R.string.sync_done, result.stored, result.remote, time)
        }
    }

    companion object {
        private val lock = Mutex()
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PhotoSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(online)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("photo-sync", ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun syncNow(context: Context) {
            Prefs(context).syncStatus = context.getString(R.string.sync_running)
            val request = OneTimeWorkRequestBuilder<PhotoSyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("photo-sync-now", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
