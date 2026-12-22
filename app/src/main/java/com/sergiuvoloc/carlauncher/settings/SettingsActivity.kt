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
import com.sergiuvoloc.carlauncher.photos.OneDriveAuth
import com.sergiuvoloc.carlauncher.photos.OneDriveClient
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

        ui.clientId.setText(prefs.clientId)
        ui.back.setOnClickListener { finish() }
        ui.account.setOnClickListener { if (prefs.refreshToken.isEmpty()) signIn() else signOut() }
        ui.folder.setOnClickListener { pickFolder() }
        ui.sync.setOnClickListener { PhotoSyncWorker.syncNow(this) }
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
        prefs.clientId = ui.clientId.text.toString()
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
        val signedIn = prefs.refreshToken.isNotEmpty()
        val folder = prefs.folder
        ui.account.setText(if (signedIn) R.string.sign_out else R.string.sign_in)
        ui.folder.isEnabled = signedIn
        ui.folder.text = folder?.name ?: getString(R.string.choose_folder)
        ui.sync.isEnabled = signedIn && folder != null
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
        val clientId = ConfigImport.clientId(text.orEmpty())
        if (clientId == null) toast(R.string.nothing_imported) else ui.clientId.setText(clientId)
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
