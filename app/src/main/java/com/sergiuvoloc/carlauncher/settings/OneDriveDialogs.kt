package com.sergiuvoloc.carlauncher.settings

import android.app.AlertDialog
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.sergiuvoloc.carlauncher.R
import com.sergiuvoloc.carlauncher.ScaledActivity
import com.sergiuvoloc.carlauncher.databinding.DialogSignInBinding
import com.sergiuvoloc.carlauncher.photos.DeviceCode
import com.sergiuvoloc.carlauncher.photos.OneDriveAuth
import com.sergiuvoloc.carlauncher.photos.OneDriveClient
import com.sergiuvoloc.carlauncher.photos.RemoteFolder
import com.sergiuvoloc.carlauncher.photos.SetupException
import com.sergiuvoloc.carlauncher.photos.SignInResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Runs [work] off the main thread, showing any failure. Null if it failed. */
private suspend fun <T : Any> ScaledActivity.attempt(work: () -> T): T? = try {
    withContext(Dispatchers.IO) { work() }
} catch (e: SetupException) {
    Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
    null
} catch (_: IOException) {
    Toast.makeText(this, R.string.cannot_reach_onedrive, Toast.LENGTH_LONG).show()
    null
}

fun ScaledActivity.signIn(auth: OneDriveAuth, onSignedIn: () -> Unit) {
    lifecycleScope.launch {
        val code = attempt { auth.requestCode() } ?: return@launch
        val view = DialogSignInBinding.inflate(layoutInflater)
        view.url.text = code.verificationUrl.removePrefix("https://").removePrefix("www.")
        view.code.text = code.userCode
        val dialog = AlertDialog.Builder(this@signIn)
            .setView(view.root)
            .setCancelable(false)
            .create()
        val polling = launch {
            val signedIn = waitForSignIn(auth, code)
            dialog.dismiss()
            if (signedIn) onSignedIn()
        }
        dialog.setButton(AlertDialog.BUTTON_NEGATIVE, getString(android.R.string.cancel)) { _, _ -> polling.cancel() }
        dialog.show()
        // Leaving Settings ends the wait, and the window must not outlive the screen.
        polling.invokeOnCompletion { dialog.dismiss() }
    }
}

private suspend fun ScaledActivity.waitForSignIn(auth: OneDriveAuth, code: DeviceCode): Boolean {
    var interval = code.intervalSeconds
    while (true) {
        delay(interval * 1000L)
        val result = try {
            withContext(Dispatchers.IO) { auth.poll(code) }
        } catch (e: SetupException) {
            Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
            return false
        } catch (_: IOException) {
            SignInResult.PENDING // The connection dropped; the code is still valid.
        }
        when (result) {
            SignInResult.SIGNED_IN -> return true
            SignInResult.SLOW_DOWN -> interval += 5
            SignInResult.PENDING -> Unit
        }
    }
}

fun ScaledActivity.chooseFolder(client: OneDriveClient, onChosen: (RemoteFolder) -> Unit) =
    browse(client, emptyList(), onChosen)

private fun ScaledActivity.browse(
    client: OneDriveClient,
    path: List<RemoteFolder>,
    onChosen: (RemoteFolder) -> Unit,
) {
    lifecycleScope.launch {
        val folders = attempt { client.listFolders(path.lastOrNull()) } ?: return@launch
        val title = path.lastOrNull()?.name ?: getString(R.string.choose_folder)
        val builder = AlertDialog.Builder(this@browse)
            .setTitle(title)
            .setItems(folders.map { it.name }.toTypedArray()) { _, i ->
                browse(client, path + folders[i], onChosen)
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (path.isNotEmpty()) {
            builder.setPositiveButton(R.string.use_folder) { _, _ -> onChosen(path.last()) }
            builder.setNeutralButton(R.string.up) { _, _ -> browse(client, path.dropLast(1), onChosen) }
        }
        builder.show()
    }
}
