package com.sergiuvoloc.carlauncher.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import com.sergiuvoloc.carlauncher.R

fun Activity.openNotificationAccess() =
    openFirst(R.string.no_access_screen, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

fun Activity.openHomeSettings() = openFirst(
    R.string.no_home_screen,
    Settings.ACTION_HOME_SETTINGS,
    Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
)

/** Head unit firmware often leaves out standard settings screens. */
private fun Activity.openFirst(failureMessage: Int, vararg actions: String) {
    for (action in actions) {
        try {
            startActivity(Intent(action))
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next one.
        }
    }
    Toast.makeText(this, failureMessage, Toast.LENGTH_LONG).show()
}
