package com.sergiuvoloc.carlauncher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.sergiuvoloc.carlauncher.apps.AppEntry
import com.sergiuvoloc.carlauncher.apps.AppGridAdapter
import com.sergiuvoloc.carlauncher.apps.AppRepository
import com.sergiuvoloc.carlauncher.databinding.ActivityHomeBinding
import com.sergiuvoloc.carlauncher.databinding.ItemDockBinding
import com.sergiuvoloc.carlauncher.media.MusicState
import com.sergiuvoloc.carlauncher.media.VolumeControl
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController
import com.sergiuvoloc.carlauncher.photos.PhotoCache
import com.sergiuvoloc.carlauncher.photos.PhotoDecoder
import com.sergiuvoloc.carlauncher.photos.PhotoSyncWorker
import com.sergiuvoloc.carlauncher.settings.SettingsActivity
import com.sergiuvoloc.carlauncher.settings.openNotificationAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class HomeActivity : ScaledActivity() {

    private lateinit var ui: ActivityHomeBinding
    private lateinit var prefs: Prefs
    private lateinit var repository: AppRepository
    private lateinit var music: YouTubeMusicController
    private lateinit var volume: VolumeControl
    private lateinit var cache: PhotoCache
    private lateinit var dock: List<ItemDockBinding>
    private val grid = AppGridAdapter(::onAppClick, ::onAppLongClick)
    private val handler = Handler(Looper.getMainLooper())
    private var apps: List<AppEntry> = emptyList()

    // Kept outside the slideshow so that coming back from an app doesn't change the photo early.
    private var photoQueue = emptyList<File>()
    private var shownPhoto: File? = null
    private var shownAt = 0L

    /** The dock slot being filled, or null when the app grid is just for launching. */
    private var choosingSlot: Int? = null

    private val packagesChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = loadApps()
    }

    private val volumeChanged = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = showVolume()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(ui.root)
        prefs = Prefs(this)
        repository = AppRepository(this, prefs)
        music = YouTubeMusicController(this, ::showMusic)
        volume = VolumeControl(this)
        cache = PhotoCache(this)

        setUpDock()
        setUpAppGrid()
        setUpMusic()
        // Home has nowhere to go back to, so Back only ever closes the app grid.
        onBackPressedDispatcher.addCallback(this) { closeApps() }

        ContextCompat.registerReceiver(
            this,
            packagesChanged,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        PhotoSyncWorker.schedule(this)
        loadApps()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { runSlideshow() }
        }
    }

    override fun onStart() {
        super.onStart()
        ui.photo.dimPercent = prefs.dimPercent
        music.start()
        showVolume()
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeChanged)
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(volumeChanged)
        music.stop()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(packagesChanged)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeApps() // The Home button was pressed.
    }

    // Photos

    private suspend fun runSlideshow() {
        while (true) {
            val remaining = shownAt + prefs.intervalSeconds * 1000L - SystemClock.elapsedRealtime()
            if (ui.photo.hasPhoto && remaining > 0 && shownPhoto?.exists() == true) delay(remaining)
            if (photoQueue.isEmpty()) {
                photoQueue = withContext(Dispatchers.IO) { cache.photos() }.shuffled()
                if (photoQueue.isEmpty()) {
                    ui.photo.clear()
                    delay(EMPTY_POLL_MS)
                    continue
                }
                if (photoQueue.size > 1 && photoQueue.first() == shownPhoto) {
                    photoQueue = photoQueue.drop(1) + photoQueue.first()
                }
            }
            val file = photoQueue.first()
            photoQueue = photoQueue.drop(1)
            val metrics = resources.displayMetrics
            val width = ui.photo.width.takeIf { it > 0 } ?: metrics.widthPixels
            val height = ui.photo.height.takeIf { it > 0 } ?: metrics.heightPixels
            val bitmap = withContext(Dispatchers.IO) { PhotoDecoder.decode(file, width, height) }
            if (bitmap == null) {
                delay(UNREADABLE_DELAY_MS)
                continue
            }
            shownPhoto = file
            shownAt = SystemClock.elapsedRealtime()
            ui.photo.show(bitmap, animate = ui.photo.hasPhoto)
        }
    }

    // Apps

    private fun loadApps() {
        lifecycleScope.launch {
            apps = withContext(Dispatchers.IO) { repository.load() }
            grid.submit(apps)
            showDock()
        }
    }

    private fun setUpDock() {
        dock = List(Prefs.DOCK_SLOTS) { slot ->
            ItemDockBinding.inflate(layoutInflater, ui.dock, false).also { item ->
                ui.dock.addView(item.root, slot)
                item.root.setOnLongClickListener { openApps(slot); true }
            }
        }
        ui.allApps.setOnClickListener { openApps(null) }
    }

    private fun showDock() {
        repository.favourites(apps).forEachIndexed { slot, app ->
            val item = dock[slot]
            if (app != null) {
                item.icon.setImageDrawable(app.icon)
                item.label.text = app.label
            } else {
                item.icon.setImageResource(R.drawable.ic_add)
                item.label.setText(R.string.add_app)
            }
            item.root.setOnClickListener { if (app != null) launch(app) else openApps(slot) }
        }
    }

    private fun setUpAppGrid() {
        ui.appGrid.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        ui.appGrid.adapter = grid
        ui.closeApps.setOnClickListener { closeApps() }
        ui.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        ui.clearSlot.setOnClickListener { choosingSlot?.let { setFavourite(it, null) } }
    }

    private fun openApps(slot: Int?) {
        choosingSlot = slot
        ui.appsTitle.setText(if (slot == null) R.string.all_apps else R.string.choose_app)
        ui.clearSlot.isVisible = slot != null
        ui.settings.isVisible = slot == null
        ui.appGrid.scrollToPosition(0)
        ui.appsPanel.isVisible = true
        ui.homePanel.visibility = View.INVISIBLE
    }

    private fun closeApps() {
        choosingSlot = null
        ui.appsPanel.isVisible = false
        ui.homePanel.isVisible = true
    }

    private fun onAppClick(app: AppEntry) {
        val slot = choosingSlot
        if (slot != null) {
            setFavourite(slot, app)
        } else {
            launch(app)
            closeApps()
        }
    }

    private fun onAppLongClick(app: AppEntry) {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", app.component.packageName, null),
            )
        )
    }

    private fun setFavourite(slot: Int, app: AppEntry?) {
        repository.setFavourite(slot, app)
        showDock()
        closeApps()
    }

    private fun launch(app: AppEntry) {
        if (!repository.launch(app)) {
            Toast.makeText(this, R.string.cannot_open_app, Toast.LENGTH_SHORT).show()
        }
    }

    // Music

    private fun setUpMusic() {
        ui.playPause.setOnClickListener { music.playPause() }
        ui.next.setOnClickListener { music.next() }
        ui.previous.setOnClickListener { music.previous() }
        ui.volumeUp.repeatWhileHeld { volume.up(); showVolume() }
        ui.volumeDown.repeatWhileHeld { volume.down(); showVolume() }
        ui.trackInfo.setOnClickListener {
            if (!music.open()) {
                Toast.makeText(this, R.string.music_not_installed, Toast.LENGTH_SHORT).show()
            }
        }
        ui.enableMusic.setOnClickListener { openNotificationAccess() }
    }

    private fun showMusic(state: MusicState) {
        ui.trackTitle.text = state.title ?: getString(R.string.youtube_music)
        ui.trackArtist.text = when {
            !state.installed -> getString(R.string.music_not_installed)
            state.starting -> getString(R.string.music_starting)
            state.artist != null -> state.artist
            else -> getString(R.string.music_tap_play)
        }
        ui.enableMusic.isVisible = state.installed && !state.hasAccess
        ui.playPause.setImageResource(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play)
        ui.playPause.contentDescription = getString(if (state.playing) R.string.pause else R.string.play)
    }

    private fun showVolume() {
        ui.volumeBar.max = volume.max
        ui.volumeBar.progress = volume.level
    }

    @SuppressLint("ClickableViewAccessibility") // Taps still go through performClick.
    private fun View.repeatWhileHeld(action: () -> Unit) {
        val repeat = object : Runnable {
            override fun run() {
                action()
                handler.postDelayed(this, HOLD_REPEAT_MS)
            }
        }
        setOnClickListener { action() }
        setOnLongClickListener { repeat.run(); true }
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                handler.removeCallbacks(repeat)
            }
            false
        }
    }

    private companion object {
        const val GRID_COLUMNS = 6
        const val EMPTY_POLL_MS = 3_000L
        const val UNREADABLE_DELAY_MS = 250L
        const val HOLD_REPEAT_MS = 150L
    }
}
