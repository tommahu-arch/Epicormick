/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    var notice by remember { mutableStateOf<String?>(null) }
    val enabled = status.folder != null

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, FOLDER_FLAGS)
            scope.launch {
                val content = sync.inspect(uri.toString())
                if (content == FolderContent.Unreachable) {
                    notice = "That folder cannot be used."
                    release(context, uri.toString(), downloadFolder)
                } else {
                    chosen = Chosen(uri.toString(), content)
                }
            }
        }
    }
    fun toggle(on: Boolean) {
        notice = null
        if (on) {
            pick.launch(null)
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
            Text("Sync bookmarks", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Through a folder on this device, encrypted with your password. A test version: cloud accounts come later. Turning it off leaves the files where they are.",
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
        TextButton(onClick = sync::requestSync, enabled = !status.working) { Text("Sync now") }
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

    @Composable
    fun Field(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(
        value = value,
        onValueChange = { onChange(it); problem = null },
        label = { Text(label) },
        singleLine = true,
        enabled = !busy,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )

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
                Field(password, "Password") { password = it }
                if (create) Field(again, "Password again") { again = it }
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

private const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

private fun folderName(treeUri: String): String =
    folderLabel(runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)) }.getOrNull())

/** Gives up the right to [folder], unless downloads are saved there. */
private fun release(context: Context, folder: String, downloadFolder: String?) {
    if (folder == downloadFolder) return
    try {
        context.contentResolver.releasePersistableUriPermission(Uri.parse(folder), FOLDER_FLAGS)
    } catch (_: SecurityException) {
    }
}
