package com.sergiuvoloc.carlauncher.media

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat

data class MusicState(
    val installed: Boolean,
    val hasAccess: Boolean,
    val title: String? = null,
    val artist: String? = null,
    val playing: Boolean = false,
    val starting: Boolean = false,
)

/**
 * Controls YouTube Music and nothing else.
 *
 * Starting it cold has no public API, so [playPause] escalates: use its live session, else connect
 * to its media service, else send it a play key, and if it still isn't playing after
 * [START_TIMEOUT_MS], open the app and press play as soon as its session appears.
 */
class YouTubeMusicController(
    private val context: Context,
    private val onChange: (MusicState) -> Unit,
) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val listener = ComponentName(context, MediaListener::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var controller: MediaController? = null
    private var browser: MediaBrowser? = null
    private var visible = false
    private var listening = false
    private var wantsPlay = false

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(list?.firstOrNull { it.packageName == PACKAGE })
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (wantsPlay && hasStarted()) finishStart()
            publish()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

        override fun onSessionDestroyed() = attach(null)
    }

    private val giveUp = Runnable { finishStart() }

    private val startTimedOut = Runnable {
        if (!wantsPlay) return@Runnable
        if (hasStarted()) {
            finishStart()
        } else if (visible) {
            open()
            handler.postDelayed(giveUp, OPEN_TIMEOUT_MS)
        } else {
            finishStart()
        }
    }

    fun start() {
        visible = true
        listen()
        publish()
    }

    fun stop() {
        visible = false
        // Keep listening while YouTube Music is being opened, to press play once it is ready.
        if (!wantsPlay) release()
    }

    fun playPause() {
        val current = controller
        when {
            current != null && isPlaying() -> {
                finishStart()
                current.transportControls.pause()
            }
            !isInstalled() -> Unit
            else -> startPlayback()
        }
    }

    fun next() {
        controller?.transportControls?.skipToNext() ?: startPlayback()
    }

    fun previous() {
        controller?.transportControls?.skipToPrevious() ?: startPlayback()
    }

    fun open(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun state(): MusicState {
        val metadata = controller?.metadata
        return MusicState(
            installed = isInstalled(),
            hasAccess = hasAccess(),
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            playing = isPlaying(),
            starting = wantsPlay,
        )
    }

    private fun startPlayback() {
        if (!isInstalled()) return
        handler.removeCallbacks(startTimedOut)
        handler.removeCallbacks(giveUp)
        wantsPlay = true
        handler.postDelayed(startTimedOut, START_TIMEOUT_MS)
        val current = controller
        if (current != null) current.transportControls.play() else connectBrowser()
        publish()
    }

    private fun connectBrowser() {
        disconnectBrowser()
        val service = context.packageManager
            .queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(PACKAGE), 0)
            .firstOrNull()?.serviceInfo
        if (service == null) {
            sendPlayKey()
            return
        }
        browser = MediaBrowser(
            context,
            ComponentName(service.packageName, service.name),
            object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    val token = browser?.sessionToken ?: return
                    if (controller == null) attach(MediaController(context, token))
                }

                // Expected if YouTube Music only accepts callers it knows.
                override fun onConnectionFailed() {
                    disconnectBrowser()
                    if (wantsPlay && controller == null) sendPlayKey()
                }
            },
            null,
        ).also { it.connect() }
    }

    private fun sendPlayKey() {
        val receiver = context.packageManager
            .queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(PACKAGE), 0)
            .firstOrNull()?.activityInfo ?: return
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            context.sendBroadcast(
                Intent(Intent.ACTION_MEDIA_BUTTON)
                    .setComponent(ComponentName(receiver.packageName, receiver.name))
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY))
            )
        }
    }

    private fun attach(next: MediaController?) {
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            next?.registerCallback(callback, handler)
            if (next != null && wantsPlay) {
                if (hasStarted()) finishStart() else next.transportControls.play()
            }
        }
        publish()
    }

    private fun finishStart() {
        wantsPlay = false
        handler.removeCallbacks(startTimedOut)
        handler.removeCallbacks(giveUp)
        if (visible) publish() else release()
    }

    private fun listen() {
        if (!hasAccess()) return
        try {
            if (!listening) {
                sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler)
                listening = true
            }
            sessionsChanged.onActiveSessionsChanged(sessions.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Access was revoked between the check and the call.
        }
    }

    private fun release() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        listening = false
        controller?.unregisterCallback(callback)
        controller = null
        disconnectBrowser()
    }

    private fun disconnectBrowser() {
        browser?.disconnect()
        browser = null
    }

    private fun isPlaying() =
        hasStarted() || controller?.playbackState?.state == PlaybackState.STATE_BUFFERING

    /** Stricter than [isPlaying]: a queue that isn't downloaded can buffer forever offline. */
    private fun hasStarted(): Boolean {
        val current = controller
        // Without a session to ask, any music playing is the best available signal.
            ?: return !hasAccess() && audio.isMusicActive
        return current.playbackState?.state == PlaybackState.STATE_PLAYING
    }

    private fun isInstalled() = context.packageManager.getLaunchIntentForPackage(PACKAGE) != null

    private fun hasAccess() =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    private fun publish() {
        if (visible) onChange(state())
    }

    companion object {
        const val PACKAGE = "com.google.android.apps.youtube.music"
        const val START_TIMEOUT_MS = 5_000L
        const val OPEN_TIMEOUT_MS = 15_000L
    }
}
