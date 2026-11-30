/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.epicormick.browser.engine.AdBlockState
import org.epicormick.browser.engine.AdBlockStatus
import org.epicormick.browser.engine.AdBlocker
import org.epicormick.browser.engine.UpdateStatus

/** The extension manager. uBlock Origin is the only extension the app supports for now. */
@Composable
fun ExtensionsDialog(
    adBlock: AdBlocker,
    state: AdBlockState,
    update: UpdateStatus,
    onOpenPanel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmRemove by remember { mutableStateOf(false) }
    val installed = state.status == AdBlockStatus.Enabled || state.status == AdBlockStatus.Disabled

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, modifier = Modifier.width(480.dp)) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Extensions", style = MaterialTheme.typography.headlineSmall)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("uBlock Origin", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when (state.status) {
                                AdBlockStatus.Unknown -> "Looking…"
                                AdBlockStatus.NotInstalled -> "Not installed. Installed from addons.mozilla.org."
                                AdBlockStatus.Installing -> "Installing…"
                                AdBlockStatus.Failed -> "Install failed: ${state.error}"
                                else -> "Version ${state.version ?: "?"}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        when {
                            installed -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Enabled", modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = state.status == AdBlockStatus.Enabled,
                                        onCheckedChange = adBlock::setEnabled,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = adBlock::checkForUpdate,
                                        enabled = update != UpdateStatus.Checking,
                                    ) { Text("Check for update") }
                                    Text(
                                        text = when (update) {
                                            UpdateStatus.Idle -> ""
                                            UpdateStatus.Checking -> "Checking…"
                                            UpdateStatus.UpToDate -> "Up to date"
                                            is UpdateStatus.Updated -> "Updated to ${update.version}"
                                            is UpdateStatus.Failed -> "Check failed: ${update.message}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Row {
                                    TextButton(
                                        onClick = { onDismiss(); onOpenPanel() },
                                        enabled = state.status == AdBlockStatus.Enabled,
                                    ) { Text("Open panel") }
                                    TextButton(onClick = { confirmRemove = true }) { Text("Remove") }
                                }
                            }
                            state.status == AdBlockStatus.NotInstalled || state.status == AdBlockStatus.Failed ->
                                TextButton(onClick = adBlock::install) { Text("Install") }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove uBlock Origin?") },
            text = { Text("The extension and its settings will be deleted. You can install it again later.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; adBlock.uninstall() }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("No") } },
        )
    }
}
