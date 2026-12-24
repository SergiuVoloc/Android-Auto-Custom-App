package com.sergiuvoloc.carlauncher.settings

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sergiuvoloc.carlauncher.Prefs
import com.sergiuvoloc.carlauncher.R
import com.sergiuvoloc.carlauncher.ScaledActivity
import com.sergiuvoloc.carlauncher.databinding.ActivitySettingsBinding
import com.sergiuvoloc.carlauncher.photos.DriveFolder
import com.sergiuvoloc.carlauncher.photos.OneDriveAuth
import com.sergiuvoloc.carlauncher.photos.OneDriveClient
import com.sergiuvoloc.carlauncher.photos.PhotoSource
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
        ui.clientId.setText(prefs.clientId)
        prefs.source = prefs.source // Pin the default, which depends on whether a folder is chosen.
        ui.source.check(if (prefs.source == PhotoSource.ONEDRIVE) R.id.oneDrive else R.id.googleDrive)
        ui.source.setOnCheckedChangeListener { _, id ->
            prefs.source = if (id == R.id.oneDrive) PhotoSource.ONEDRIVE else PhotoSource.GOOGLE_DRIVE
            prefs.syncStatus = ""
            showStatus()
        }
        ui.back.setOnClickListener { finish() }
        ui.account.setOnClickListener { if (prefs.refreshToken.isEmpty()) signIn() else signOut() }
        ui.folder.setOnClickListener { pickFolder() }
        ui.sync.setOnClickListener { syncNow() }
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
                    showStatus()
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
        prefs.clientId = ui.clientId.text.toString()
    }

    private fun syncNow() {
        save()
        val problem = when {
            prefs.source == PhotoSource.ONEDRIVE -> null // The button is off until a folder is chosen.
            DriveFolder.parse(prefs.folderLink) == null -> R.string.bad_link
            prefs.apiKey.isEmpty() -> R.string.no_key
            else -> null
        }
        if (problem != null) toast(problem) else PhotoSyncWorker.syncNow(this)
        showStatus()
    }

    private fun signIn() {
        save()
        if (ConfigImport.clientId(prefs.clientId) == null) {
            toast(R.string.bad_client_id)
            return
        }
        signIn(OneDriveAuth(prefs.clientId, prefs)) {
            showStatus()
            pickFolder()
        }
    }

    private fun signOut() {
        prefs.refreshToken = ""
        prefs.folder = null
        prefs.syncStatus = ""
        showStatus()
    }

    private fun pickFolder() {
        chooseFolder(OneDriveClient(OneDriveAuth(prefs.clientId, prefs))) {
            prefs.folder = it
            PhotoSyncWorker.syncNow(this)
            showStatus()
        }
    }

    private fun showStatus() {
        val oneDrive = prefs.source == PhotoSource.ONEDRIVE
        ui.driveSettings.isVisible = !oneDrive
        ui.oneDriveSettings.isVisible = oneDrive
        val signedIn = prefs.refreshToken.isNotEmpty()
        val folder = prefs.folder
        ui.account.setText(if (signedIn) R.string.sign_out else R.string.sign_in)
        ui.folder.isEnabled = signedIn
        ui.folder.text = folder?.name ?: getString(R.string.choose_folder)
        ui.sync.isEnabled = !oneDrive || (signedIn && folder != null)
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
        if (config == ConfigImport()) toast(R.string.nothing_imported)
        config.folderLink?.let { ui.folderLink.setText(it) }
        config.apiKey?.let { ui.apiKey.setText(it) }
        config.clientId?.let { ui.clientId.setText(it) }
        save()
    }

    private fun showValues() {
        ui.intervalLabel.text = prefs.intervalSeconds.let {
            if (it < 60) getString(R.string.interval_seconds, it) else getString(R.string.interval_minutes, it / 60)
        }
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
        val INTERVALS = listOf(30, 60, 300, 600, 900, 1800, 3600)
        const val MAX_IMPORT_BYTES = 4096
    }
}
