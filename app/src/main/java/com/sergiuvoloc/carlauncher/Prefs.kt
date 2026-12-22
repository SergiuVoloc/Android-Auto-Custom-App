package com.sergiuvoloc.carlauncher

import android.content.Context
import androidx.core.content.edit

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var folderLink: String
        get() = sp.getString("folder_link", "")!!
        set(v) = sp.edit { putString("folder_link", v.trim()) }

    var apiKey: String
        get() = sp.getString("api_key", "")!!
        set(v) = sp.edit { putString("api_key", v.trim()) }

    var intervalSeconds: Int
        get() = sp.getInt("interval", 30)
        set(v) = sp.edit { putInt("interval", v.coerceIn(5, 600)) }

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
