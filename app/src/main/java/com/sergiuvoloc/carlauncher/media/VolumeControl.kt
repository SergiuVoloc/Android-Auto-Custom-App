package com.sergiuvoloc.carlauncher.media

import android.content.Context
import android.media.AudioManager

/** Android's media volume. Head units with a separate hardware volume may ignore it. */
class VolumeControl(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    val max get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val level get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

    fun up() = adjust(AudioManager.ADJUST_RAISE)
    fun down() = adjust(AudioManager.ADJUST_LOWER)

    private fun adjust(direction: Int) {
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        } catch (_: SecurityException) {
            // Blocked by Do Not Disturb.
        }
    }
}
