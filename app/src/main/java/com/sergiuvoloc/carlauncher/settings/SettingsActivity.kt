package com.sergiuvoloc.carlauncher.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sergiuvoloc.carlauncher.Prefs
import com.sergiuvoloc.carlauncher.R
import com.sergiuvoloc.carlauncher.ScaledActivity
import com.sergiuvoloc.carlauncher.databinding.ActivitySettingsBinding
import com.sergiuvoloc.carlauncher.photos.DriveFolder
import com.sergiuvoloc.carlauncher.photos.PhotoSyncWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class SettingsActivity : ScaledActivity() {

    private lateinit var ui: ActivitySettingsBinding
    private lateinit var prefs: Prefs

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(ui.root)
        prefs = Prefs(this)

        ui.folderLink.setText(prefs.folderLink)
        ui.apiKey.setText(prefs.apiKey)
        ui.back.setOnClickListener { finish() }
        ui.sync.setOnClickListener { saveAndSync() }
        ui.importFile.setOnClickListener {
            try {
                pickFile.launch(arrayOf("text/*", "application/octet-stream"))
            } catch (_: ActivityNotFoundException) {
                toast(R.string.no_file_picker)
            }
        }
        ui.setDefault.setOnClickListener { openHomeSettings() }
        ui.musicAccess.setOnClickListener { openNotificationAccess() }

        ui.interval.max = INTERVALS.lastIndex
        ui.interval.progress = INTERVALS.indexOfLast { it <= prefs.intervalSeconds }.coerceAtLeast(0)
        ui.interval.onChange { prefs.intervalSeconds = INTERVALS[it]; showValues() }
        ui.dim.max = 80
        ui.dim.progress = prefs.dimPercent
        ui.dim.onChange { prefs.dimPercent = it; showValues() }
        showValues()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    ui.syncStatus.text = prefs.syncStatus
                    delay(1000)
                }
            }
        }
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun save() {
        prefs.folderLink = ui.folderLink.text.toString()
        prefs.apiKey = ui.apiKey.text.toString()
    }

    private fun saveAndSync() {
        save()
        when {
            DriveFolder.parse(prefs.folderLink) == null -> toast(R.string.bad_link)
            prefs.apiKey.isEmpty() -> toast(R.string.no_key)
            else -> PhotoSyncWorker.syncNow(this)
        }
        ui.syncStatus.text = prefs.syncStatus
    }

    private fun importFrom(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(MAX_IMPORT_BYTES)
                val length = input.read(buffer)
                String(buffer, 0, length.coerceAtLeast(0))
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        val config = ConfigImport.parse(text.orEmpty())
        config.folderLink?.let { ui.folderLink.setText(it) }
        config.apiKey?.let { ui.apiKey.setText(it) }
        if (config.folderLink == null && config.apiKey == null) toast(R.string.nothing_imported)
        else saveAndSync()
    }

    private fun showValues() {
        ui.intervalLabel.text = getString(R.string.interval_label, prefs.intervalSeconds)
        ui.dimLabel.text = getString(R.string.dim_label, prefs.dimPercent)
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun SeekBar.onChange(action: (Int) -> Unit) =
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) action(value)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })

    private companion object {
        val INTERVALS = listOf(10, 15, 30, 60, 120, 300, 600)
        const val MAX_IMPORT_BYTES = 4096
    }
}
