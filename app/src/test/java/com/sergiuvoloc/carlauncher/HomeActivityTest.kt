package com.sergiuvoloc.carlauncher

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.sergiuvoloc.carlauncher.media.MediaListener
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController
import com.sergiuvoloc.carlauncher.photos.PhotoBackgroundView
import com.sergiuvoloc.carlauncher.photos.PhotoSource
import com.sergiuvoloc.carlauncher.photos.RemoteFolder
import com.sergiuvoloc.carlauncher.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Runs at the T20's 2000x1200. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w2000dp-h1200dp-land-mdpi")
class HomeActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs get() = Prefs(app)

    @Before
    fun setUp() {
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        install("com.google.android.apps.maps", "Maps")
        install("com.zjinnova.zlink", "Zlink")
        install("com.example.radio", "Radio")
    }

    private fun install(pkg: String, label: String) {
        val component = ComponentName(pkg, "$pkg.Main")
        val pm = shadowOf(app.packageManager)
        val info = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = label
            flags = ApplicationInfo.FLAG_INSTALLED
        }
        val main = ActivityInfo().apply {
            packageName = pkg
            name = component.className
            nonLocalizedLabel = label
            exported = true
            applicationInfo = info
        }
        pm.addOrUpdateActivity(main)
        pm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
    }

    private fun launchHome(): HomeActivity {
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        waitUntil { activity.dockLabels().contains("Maps") }
        return activity
    }

    /** Background loading uses real threads. */
    private fun waitUntil(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out")
    }

    private fun HomeActivity.dock() = findViewById<ViewGroup>(R.id.dock)
    private fun HomeActivity.dockLabels() = (0 until Prefs.DOCK_SLOTS).map {
        dock().getChildAt(it).findViewById<TextView>(R.id.label).text.toString()
    }
    private fun HomeActivity.view(id: Int) = findViewById<View>(id)
    private fun HomeActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun nextStarted(): Intent? = shadowOf(app).nextStartedActivity

    private fun session(pkg: String, state: Int, title: String): MediaController {
        val session = MediaSession(app, pkg)
        val controller = MediaController(app, session.sessionToken)
        shadowOf(controller).apply {
            setPackageName(pkg)
            setPlaybackState(PlaybackState.Builder().setState(state, 0, 1f).build())
            setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build())
        }
        return controller
    }

    private fun grantMusicAccess() {
        Settings.Secure.putString(
            app.contentResolver, "enabled_notification_listeners",
            ComponentName(app, MediaListener::class.java).flattenToString(),
        )
    }

    private val sessions get() =
        shadowOf(app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)

    @Test
    fun `dock opens apps and remembers changes`() {
        val home = launchHome()
        assertEquals(listOf("Maps", "Zlink", "Add", "Add", "Add"), home.dockLabels())
        home.dock().getChildAt(0).performClick()
        assertEquals("com.google.android.apps.maps", nextStarted()!!.component!!.packageName)

        home.dock().getChildAt(2).performClick()
        assertTrue(home.view(R.id.appsPanel).isVisible)
        val grid = home.findViewById<ViewGroup>(R.id.appGrid)
        waitUntil { grid.childCount == 4 } // Including Maps + Music.
        (0 until 4).map(grid::getChildAt)
            .first { it.findViewById<TextView>(R.id.label).text == "Radio" }.performClick()
        assertFalse(home.view(R.id.appsPanel).isVisible)
        assertEquals("Radio", launchHome().dockLabels()[2])

        home.dock().getChildAt(0).performLongClick()
        home.view(R.id.clearSlot).performClick()
        assertEquals("Add", home.dockLabels()[0])
    }

    @Test
    fun `back closes the app grid but never leaves home`() {
        val home = launchHome()
        home.view(R.id.allApps).performClick()
        home.onBackPressedDispatcher.onBackPressed()
        assertFalse(home.view(R.id.appsPanel).isVisible)
        home.onBackPressedDispatcher.onBackPressed()
        assertFalse(home.isFinishing)
    }

    @Test
    fun `stays in recent apps`() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, HomeActivity::class.java), 0)
        assertEquals(0, info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS)
    }

    @Test
    fun `volume buttons change media volume`() {
        val home = launchHome()
        val audio = home.getSystemService(AudioManager::class.java)
        // The fake AudioManager ignores raising from 0, unlike Android.
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        home.view(R.id.volumeUp).performClick()
        assertEquals(before + 1, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        home.view(R.id.volumeDown).performClick()
        assertEquals(before, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun `shows YouTube Music and ignores other players`() {
        install(YouTubeMusicController.PACKAGE, "YT Music")
        grantMusicAccess()
        sessions.addController(session("com.example.radio", PlaybackState.STATE_PLAYING, "Radio show"))
        val home = launchHome()
        assertEquals("YouTube Music", home.text(R.id.trackTitle))
        sessions.addController(session(YouTubeMusicController.PACKAGE, PlaybackState.STATE_PLAYING, "My song"))
        waitUntil { home.text(R.id.trackTitle) == "My song" }
        assertEquals("Pause", home.view(R.id.playPause).contentDescription)
    }

    @Test
    fun `cold start sends a play key to YouTube Music then opens it`() {
        install(YouTubeMusicController.PACKAGE, "YT Music")
        val receiver = ComponentName(YouTubeMusicController.PACKAGE, "MediaButtonReceiver")
        shadowOf(app.packageManager).apply {
            addReceiverIfNotPresent(receiver)
            addIntentFilterForReceiver(receiver, IntentFilter(Intent.ACTION_MEDIA_BUTTON))
        }
        grantMusicAccess()
        val home = launchHome()
        home.view(R.id.playPause).performClick()
        val key = shadowOf(app).broadcastIntents.first { it.action == Intent.ACTION_MEDIA_BUTTON }
        assertEquals(receiver, key.component)
        @Suppress("DEPRECATION")
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY, key.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)!!.keyCode)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(4_000))
        assertNull(nextStarted())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_500))
        assertEquals(YouTubeMusicController.PACKAGE, nextStarted()!!.component!!.packageName)
    }

    @Test
    fun `does not open YouTube Music once it is playing`() {
        install(YouTubeMusicController.PACKAGE, "YT Music")
        grantMusicAccess()
        val home = launchHome()
        home.view(R.id.playPause).performClick()
        sessions.addController(session(YouTubeMusicController.PACKAGE, PlaybackState.STATE_PLAYING, "My song"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNull(nextStarted())
        assertEquals("My song", home.text(R.id.trackTitle))
    }

    @Test
    fun `renders the same layout at any density`() {
        install(YouTubeMusicController.PACKAGE, "YT Music")
        grantMusicAccess()
        sessions.addController(session(YouTubeMusicController.PACKAGE, PlaybackState.STATE_PLAYING, "A song with quite a long title"))
        writePhoto(3000, 4000)
        val sizes = mapOf("mdpi" to "w2000dp-h1200dp-land-mdpi", "hdpi" to "w1333dp-h800dp-land-hdpi", "xhdpi" to "w1000dp-h600dp-land-xhdpi")
            .map { (name, qualifiers) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                val home = launchHome()
                waitUntil { home.findViewById<PhotoBackgroundView>(R.id.photo).hasPhoto }
                snapshot(home, "home-$name")
                if (name == "mdpi") {
                    home.view(R.id.allApps).performClick()
                    snapshot(home, "apps")
                }
                home.view(R.id.playPause).width
            }
        assertEquals(3, sizes.size)
        assertTrue("$sizes", sizes.all { it in 190..194 })
    }

    @Test
    fun `photo stays for ten minutes even when coming back from an app`() {
        writePhoto(400, 300, "one.1")
        writePhoto(400, 300, "two.1")
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        val photo = controller.get().findViewById<PhotoBackgroundView>(R.id.photo)
        waitUntil { photo.hasPhoto }
        val first = photo.current

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(4))
        controller.pause().stop()
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertSame(first, photo.current)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        waitUntil { photo.current !== first }
    }

    @Test
    fun `settings screen`() {
        assertEquals(PhotoSource.GOOGLE_DRIVE, prefs.source)
        prefs.refreshToken = "token"
        prefs.folder = RemoteFolder("D", "F", "Photos 2026")
        prefs.syncStatus = "Stored 300 of 1240 photos"
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val settings = controller.get()
        settings.findViewById<TextView>(R.id.clientId).text = " 12345678-90ab-cdef-1234-567890abcdef "
        snapshot(settings, "settings-onedrive")
        assertEquals("Photos 2026", settings.findViewById<TextView>(R.id.folder).text)
        assertEquals("Change photo every 10 min", settings.findViewById<TextView>(R.id.intervalLabel).text)
        settings.findViewById<View>(R.id.account).performClick()
        assertEquals("", prefs.refreshToken)
        assertFalse(settings.findViewById<View>(R.id.sync).isEnabled)
        settings.findViewById<View>(R.id.googleDrive).performClick()
        assertTrue(settings.findViewById<View>(R.id.driveSettings).isVisible)
        assertFalse(settings.findViewById<View>(R.id.oneDriveSettings).isVisible)
        assertTrue(settings.findViewById<View>(R.id.sync).isEnabled)
        settings.findViewById<TextView>(R.id.folderLink).text = "https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOp"
        settings.findViewById<TextView>(R.id.apiKey).text = " key "
        snapshot(settings, "settings-drive")
        controller.pause()
        assertEquals(PhotoSource.GOOGLE_DRIVE, prefs.source)
        assertEquals("key", prefs.apiKey)
        assertEquals("12345678-90ab-cdef-1234-567890abcdef", prefs.clientId)
    }

    /** Circles make any stretching obvious. */
    private fun writePhoto(w: Int, h: Int, name: String = "test.1") {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(90, 170, 230), Color.rgb(240, 150, 70), Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).apply {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.shader = null
            paint.color = Color.WHITE
            for (y in 300 until h step 700) for (x in 400 until w step 700) drawCircle(x.toFloat(), y.toFloat(), 150f, paint)
        }
        val file = File(app.filesDir, "photos/$name").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun snapshot(activity: android.app.Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
