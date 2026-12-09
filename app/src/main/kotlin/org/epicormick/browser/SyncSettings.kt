/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.epicormick.browser.sync.Snapshot

private const val MIN_PASSWORD = 10

/** A folder picked and looked at, waiting for the password. */
private class Chosen(val folder: String, val content: FolderContent)

/** The Sync part of the settings page: the switch, the state of the last sync and the setup dialog. */
@Composable
fun SyncSettings(downloadFolder: String?) {
    val context = LocalContext.current
    val sync = (context.applicationContext as EpicormickApp).sync
    val status by sync.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf<Chosen?>(null) }
    var choosingPlace by remember { mutableStateOf(false) }
    var signingInToPCloud by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val enabled = status.folder != null
    var restoring by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    var restored by remember { mutableStateOf<String?>(null) } // what the last restore said

    fun lookAt(folder: String) {
        scope.launch {
            val content = sync.inspect(folder)
            if (content == FolderContent.Unreachable) {
                notice = when (folder) {
                    GoogleDrive.FOLDER -> "Google Drive cannot be reached. ${sync.unreachableBecause.orEmpty()}"
                    PCloud.FOLDER -> "pCloud cannot be reached. ${sync.unreachableBecause.orEmpty()}"
                    else -> "That folder cannot be used."
                }
                release(context, folder, downloadFolder)
            } else {
                chosen = Chosen(folder, content)
            }
        }
    }
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val problem = GoogleDrive.granted(context, result.data)
        if (problem == null) lookAt(GoogleDrive.FOLDER) else notice = problem
    }
    fun connectDrive() {
        GoogleDrive.connect(
            context,
            onGranted = { lookAt(GoogleDrive.FOLDER) },
            onAsk = { signIn.launch(IntentSenderRequest.Builder(it.intentSender).build()) },
            onProblem = { notice = it },
        )
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, FOLDER_FLAGS)
            lookAt(uri.toString())
        }
    }
    fun toggle(on: Boolean) {
        notice = null
        if (on) {
            choosingPlace = true
        } else {
            val folder = status.folder
            sync.disable()
            folder?.let { release(context, it, downloadFolder) }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Sync and backup", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Shares bookmarks between devices and backs up this device's settings and user agents, through Google Drive, pCloud or a folder on this device, encrypted with your password. Turning it off leaves the files where they are.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = ::toggle)
    }
    notice?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    status.folder?.let { folder ->
        Text("Folder: ${folderName(folder)}", style = MaterialTheme.typography.bodyMedium)
        Text(
            when {
                status.working -> "Syncing…"
                status.lastSync == 0L -> "Not synced yet"
                else -> "Last synced ${agoLabel(System.currentTimeMillis(), status.lastSync)}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        status.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        TextButton(onClick = sync::syncByHand, enabled = !status.working) { Text("Sync now") }
        TextButton(onClick = { restoring = true; notice = null }) { Text("Restore settings\u2026") }
        TextButton(onClick = { changing = true; notice = null; restored = null }) { Text("Change password\u2026") }
    }

    restored?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (restoring) {
        RestoreDialog(
            load = sync::devices,
            onRestore = { device, snapshot ->
                restoring = false
                scope.launch {
                    restored = sync.restore(device, snapshot)
                        ?: "Settings restored. The previous ones are saved as a snapshot of this device."
                }
            },
            onDismiss = { restoring = false },
        )
    }

    if (changing) {
        ChangePasswordDialog(
            change = sync::changePassword,
            onDone = { changing = false; restored = "Password changed. Devices already set up carry on as before." },
            onCancel = { changing = false },
        )
    }

    if (choosingPlace) {
        AlertDialog(
            onDismissRequest = { choosingPlace = false },
            title = { Text("Keep the sync files in") },
            text = {
                Column {
                    TextButton(onClick = { choosingPlace = false; connectDrive() }) { Text("Google Drive") }
                    TextButton(onClick = { choosingPlace = false; signingInToPCloud = true }) { Text("pCloud") }
                    TextButton(onClick = { choosingPlace = false; pick.launch(null) }) { Text("A folder on this device") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingPlace = false }) { Text("Cancel") } },
        )
    }

    if (signingInToPCloud) {
        PCloudSignIn { access, problem ->
            signingInToPCloud = false
            if (access != null) {
                (context.applicationContext as EpicormickApp).syncVault.pcloud = access.serialize()
                lookAt(PCloud.FOLDER)
            } else {
                notice = problem
            }
        }
    }

    chosen?.let { target ->
        PasswordDialog(
            folder = folderName(target.folder),
            create = target.content == FolderContent.New,
            unlock = { password -> sync.enable(target.folder, password) },
            onDone = { chosen = null },
            onCancel = {
                chosen = null
                release(context, target.folder, downloadFolder)
            },
        )
    }
}

/** Pick a device, then one of its snapshots; nothing changes before the last confirmation. */
@Composable
private fun RestoreDialog(
    load: suspend () -> List<BackedUpDevice>?,
    onRestore: (BackedUpDevice, Snapshot) -> Unit,
    onDismiss: () -> Unit,
) {
    var loaded by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<BackedUpDevice>?>(null) }
    var device by remember { mutableStateOf<BackedUpDevice?>(null) }
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    LaunchedEffect(Unit) { devices = load(); loaded = true }

    val from = device
    val picked = snapshot
    if (from != null && picked != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Restore this snapshot?") },
            text = {
                Text(
                    "${from.backup.name}, ${timeLabel(picked.savedAt)}.\n\nIts settings and remembered user agents " +
                        "replace the ones here. The present ones are saved first, as a snapshot of this device. " +
                        "The download folder is not touched." +
                        if (from.own) "" else " Desktop sites is copied only from the same kind of device, and the " +
                            "private tabs' lock is never switched off.",
                )
            },
            confirmButton = { TextButton(onClick = { onRestore(from, picked) }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { snapshot = null }) { Text("Back") } },
        )
        return
    }

    @Composable
    fun Entry(title: String, detail: String, onClick: () -> Unit) {
        Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail.isNotEmpty()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(from?.backup?.name ?: "Restore settings") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                val list = devices
                when {
                    !loaded -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    list == null -> Text("The folder cannot be read.")
                    list.isEmpty() -> Text("No device has a backup in this folder yet.")
                    from == null -> for (d in list) {
                        val kind = if (d.backup.tablet) "Tablet" else "Phone"
                        val count = d.backup.saved.size
                        Entry(
                            d.backup.name + if (d.own) " (this device)" else "",
                            "$kind \u00b7 $count ${if (count == 1) "snapshot" else "snapshots"}",
                        ) { device = d }
                    }
                    else -> {
                        // This device's latest is what it has now: nothing to go back to.
                        if (!from.own) {
                            Entry("Latest", timeLabel(from.backup.latest.savedAt)) { snapshot = from.backup.latest }
                        }
                        for (s in from.backup.saved) Entry(timeLabel(s.savedAt), s.note) { snapshot = s }
                        if (from.own && from.backup.saved.isEmpty()) Text("No snapshot yet. \u201cSync now\u201d makes one.")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (from == null) onDismiss() else device = null }) { Text(if (from == null) "Cancel" else "Back") }
        },
    )
}

private fun timeLabel(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))

/** Creates a password (typed twice) or asks for the folder's one. [unlock] returns why it did not work, or null. */
@Composable
private fun PasswordDialog(
    folder: String,
    create: Boolean,
    unlock: suspend (CharArray) -> String?,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ready = !busy && if (create) password.length >= MIN_PASSWORD && password == again else password.isNotEmpty()

    AlertDialog(
        // Not while the key is being made: the work goes on and would be left half done.
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(if (create) "Create a sync password" else "Enter the sync password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                // The folder picker opens where it was last: show what was actually picked.
                Text("Folder: $folder", style = MaterialTheme.typography.bodyMedium)
                if (create) {
                    Text(
                        "At least $MIN_PASSWORD characters. If you forget it, nobody can recover the synced copy: save it in your password manager.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text("This folder already holds synced bookmarks.", style = MaterialTheme.typography.bodySmall)
                }
                PasswordField(password, "Password", !busy) { password = it; problem = null }
                if (create) PasswordField(again, "Password again", !busy) { again = it; problem = null }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    busy = true
                    scope.launch {
                        problem = unlock(password.toCharArray())
                        busy = false
                        if (problem == null) onDone()
                    }
                },
            ) { Text("Turn on") }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun PasswordField(value: String, label: String, enabled: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    singleLine = true,
    enabled = enabled,
    visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
    modifier = Modifier.fillMaxWidth(),
)

/** The current password, then the new one twice. [change] returns why it did not work, or null. */
@Composable
private fun ChangePasswordDialog(
    change: suspend (CharArray, CharArray) -> String?,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ready = !busy && current.isNotEmpty() && new.length >= MIN_PASSWORD && new == again

    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text("Change the sync password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "The new one needs at least $MIN_PASSWORD characters. The files are not encrypted anew: someone who " +
                        "already had both the old password and a copy of the folder could still read them.",
                    style = MaterialTheme.typography.bodySmall,
                )
                PasswordField(current, "Current password", !busy) { current = it; problem = null }
                PasswordField(new, "New password", !busy) { new = it; problem = null }
                PasswordField(again, "New password again", !busy) { again = it; problem = null }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    busy = true
                    scope.launch {
                        problem = change(current.toCharArray(), new.toCharArray())
                        busy = false
                        if (problem == null) onDone()
                    }
                },
            ) { Text("Change") }
        },
        dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") } },
    )
}

private const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

private fun folderName(folder: String): String = when (folder) {
    GoogleDrive.FOLDER -> "Google Drive / Epicormick"
    PCloud.FOLDER -> "pCloud / Epicormick"
    else -> folderLabel(runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(folder)) }.getOrNull())
}

/** Gives up the right to [folder], unless downloads are saved there. For pCloud, forgets the access. */
private fun release(context: Context, folder: String, downloadFolder: String?) {
    if (folder == PCloud.FOLDER) (context.applicationContext as EpicormickApp).syncVault.pcloud = null
    if (folder == downloadFolder || folder == GoogleDrive.FOLDER || folder == PCloud.FOLDER) return
    try {
        context.contentResolver.releasePersistableUriPermission(Uri.parse(folder), FOLDER_FLAGS)
    } catch (_: SecurityException) {
    }
}
