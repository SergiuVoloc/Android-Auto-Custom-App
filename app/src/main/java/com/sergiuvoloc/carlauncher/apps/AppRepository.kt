package com.sergiuvoloc.carlauncher.apps

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import com.sergiuvoloc.carlauncher.Prefs
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController
import com.sergiuvoloc.carlauncher.split.SplitActivity
import com.sergiuvoloc.carlauncher.split.SplitScreenService

data class AppEntry(val component: ComponentName, val label: String, val icon: Drawable) {
    val key: String get() = component.flattenToString()
}

class AppRepository(private val context: Context, private val prefs: Prefs) {

    /** Loads labels and icons, so call it off the main thread. */
    fun load(): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter {
                it.activityInfo.packageName != context.packageName ||
                    it.activityInfo.name == SplitActivity::class.java.name
            }
            .map {
                AppEntry(
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    it.loadLabel(pm).toString(),
                    it.loadIcon(pm),
                )
            }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
    }

    fun favourites(apps: List<AppEntry>): List<AppEntry?> {
        // An empty app list means the query failed, not that nothing is installed.
        if (prefs.favourites == null && apps.isNotEmpty()) prefs.favourites = defaults(apps)
        val byKey = apps.associateBy { it.key }
        return (prefs.favourites ?: List(Prefs.DOCK_SLOTS) { "" }).map(byKey::get)
    }

    fun setFavourite(slot: Int, app: AppEntry?) {
        val current = prefs.favourites ?: List(Prefs.DOCK_SLOTS) { "" }
        prefs.favourites = current.mapIndexed { i, old -> if (i == slot) app?.key.orEmpty() else old }
    }

    fun launch(app: AppEntry): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun defaults(apps: List<AppEntry>): List<String> {
        val picks = DEFAULT_PACKAGES.mapNotNull { pkg -> apps.find { it.component.packageName == pkg } }
        return List(Prefs.DOCK_SLOTS) { picks.getOrNull(it)?.key.orEmpty() }
    }

    private companion object {
        val DEFAULT_PACKAGES = listOf(
            SplitScreenService.MAPS,
            YouTubeMusicController.PACKAGE,
            "com.waze",
            "com.zjinnova.zlink",
            "com.android.chrome",
        )
    }
}
