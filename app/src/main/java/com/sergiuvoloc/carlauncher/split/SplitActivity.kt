package com.sergiuvoloc.carlauncher.split

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import com.sergiuvoloc.carlauncher.R
import com.sergiuvoloc.carlauncher.ScaledActivity
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController

/** The "Maps + Music" icon. Has no screen of its own beyond the one-time explanation. */
class SplitActivity : ScaledActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = SplitScreenService.instance
        val missing = listOf(SplitScreenService.MAPS, YouTubeMusicController.PACKAGE)
            .any { packageManager.getLaunchIntentForPackage(it) == null }
        when {
            missing -> {
                Toast.makeText(this, R.string.split_missing_app, Toast.LENGTH_LONG).show()
                finish()
            }
            service == null -> explain()
            else -> {
                service.openMapsAndMusic()
                finish()
            }
        }
    }

    private fun explain() {
        AlertDialog.Builder(this)
            .setTitle(R.string.maps_and_music)
            .setMessage(R.string.split_explanation)
            .setPositiveButton(R.string.open_accessibility) { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.no_accessibility_screen, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }
}
