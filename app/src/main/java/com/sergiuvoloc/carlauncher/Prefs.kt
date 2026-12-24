package com.sergiuvoloc.carlauncher

import android.content.Context
import androidx.core.content.edit
import com.sergiuvoloc.carlauncher.photos.PhotoSource
import com.sergiuvoloc.carlauncher.photos.RemoteFolder
import com.sergiuvoloc.carlauncher.photos.TokenStore

class Prefs(context: Context) : TokenStore {
    private val sp = context.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** Anyone who already chose a OneDrive folder in version 1.1 stays on OneDrive. */
    var source: PhotoSource
        get() = PhotoSource.entries.find { it.name == sp.getString("source", null) }
            ?: if (folder != null) PhotoSource.ONEDRIVE else PhotoSource.GOOGLE_DRIVE
        set(v) = sp.edit { putString("source", v.name) }

    var folderLink: String
        get() = sp.getString("folder_link", "")!!
        set(v) = sp.edit { putString("folder_link", v.trim()) }

    var apiKey: String
        get() = sp.getString("api_key", "")!!
        set(v) = sp.edit { putString("api_key", v.trim()) }

    var clientId: String
        get() = sp.getString("client_id", "")!!
        set(v) = sp.edit { putString("client_id", v.trim()) }

    override var refreshToken: String
        get() = sp.getString("refresh_token", "")!!
        set(v) = sp.edit { putString("refresh_token", v) }

    var folder: RemoteFolder?
        get() = sp.getString("folder_id", null)?.let {
            RemoteFolder(sp.getString("folder_drive", "")!!, it, sp.getString("folder_name", "")!!)
        }
        set(v) = sp.edit {
            putString("folder_drive", v?.driveId)
            putString("folder_id", v?.id)
            putString("folder_name", v?.name)
        }

    var intervalSeconds: Int
        get() = sp.getInt("interval", 600)
        set(v) = sp.edit { putInt("interval", v.coerceIn(10, 3600)) }

    var dimPercent: Int
        get() = sp.getInt("dim", 40)
        set(v) = sp.edit { putInt("dim", v.coerceIn(0, 80)) }

    var syncStatus: String
        get() = sp.getString("sync_status", "")!!
        set(v) = sp.edit { putString("sync_status", v) }

    /** Flattened component names, one per dock slot; "" is an empty slot. Null until first set. */
    var favourites: List<String>?
        get() = sp.getString("favourites", null)?.split('\n')
            ?.let { saved -> List(DOCK_SLOTS) { saved.getOrElse(it) { "" } } }
        set(v) = sp.edit { putString("favourites", v?.joinToString("\n")) }

    companion object {
        const val DOCK_SLOTS = 5
    }
}
