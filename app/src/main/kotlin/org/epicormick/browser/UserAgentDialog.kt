/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.epicormick.browser.useragent.UaChoice

private enum class Kind(val label: String, val hint: String) {
    Desktop("Desktop", "The desktop version of sites (default)"),
    Mobile("Mobile", "The phone version of sites"),
    Chrome("Chrome", "Pretend to be Chrome on Windows"),
    Edge("Edge", "Pretend to be Edge on Windows"),
    Safari("Safari", "Pretend to be Safari on a Mac or iPad"),
    Custom("Custom…", "Your own user agent string"),
}

private fun kindOf(choice: UaChoice): Kind = when (choice) {
    UaChoice.Desktop -> Kind.Desktop
    UaChoice.Mobile -> Kind.Mobile
    UaChoice.Chrome -> Kind.Chrome
    UaChoice.Edge -> Kind.Edge
    UaChoice.Safari -> Kind.Safari
    is UaChoice.Custom -> Kind.Custom
}

/**
 * Picks the user agent of the current tab. "Remember for this site" keeps the choice for the whole site (every
 * tab, every visit) until it is unchecked here later; it is not offered in private tabs, since that would
 * leave the site on disk.
 */
@Composable
fun UserAgentDialog(
    current: UaChoice,
    /** The string the tab sends now, as the engine reports it (null while unknown). */
    currentUserAgent: String?,
    site: String?,
    remembered: UaChoice?,
    canRemember: Boolean,
    onApply: (choice: UaChoice, remember: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(kindOf(current)) }
    var custom by remember { mutableStateOf((current as? UaChoice.Custom)?.userAgent.orEmpty()) }
    var remember by remember { mutableStateOf(remembered != null) }

    val choice: UaChoice? = when (kind) {
        Kind.Desktop -> UaChoice.Desktop
        Kind.Mobile -> UaChoice.Mobile
        Kind.Chrome -> UaChoice.Chrome
        Kind.Edge -> UaChoice.Edge
        Kind.Safari -> UaChoice.Safari
        Kind.Custom -> custom.trim().takeIf { UaChoice.isValidUserAgent(it) }?.let(UaChoice::Custom)
    }
    val showRemember = canRemember && site != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("User agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (k in Kind.entries) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { kind = k },
                    ) {
                        RadioButton(selected = kind == k, onClick = { kind = k })
                        Column {
                            Text(k.label, style = MaterialTheme.typography.bodyLarge)
                            Text(k.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                // The string that is sent: editable for Custom, otherwise shown for reference.
                val currentKind = kindOf(current)
                val shown: String? = when (kind) {
                    Kind.Custom -> custom
                    Kind.Desktop, Kind.Mobile -> if (kind == currentKind) currentUserAgent else null
                    else -> UserAgents.stringFor(choice!!)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    TextField(
                        value = shown ?: "Built by the engine: it is shown here once this choice is applied.",
                        onValueChange = { if (kind == Kind.Custom) custom = it },
                        readOnly = kind != Kind.Custom,
                        isError = kind == Kind.Custom && custom.isNotEmpty() && choice == null,
                        label = { Text("User agent string") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("user agent", shown))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        },
                        enabled = !shown.isNullOrBlank(),
                    ) { CopyIcon() }
                }
                if (showRemember) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { remember = !remember }.padding(top = 8.dp),
                    ) {
                        Checkbox(checked = remember, onCheckedChange = { remember = it })
                        Text("Remember for $site")
                    }
                }
                Text(
                    text = "The page reloads. Pretending to be another browser can fix sites that refuse yours, and can make sites that check more closely suspicious of it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { choice?.let { onApply(it, showRemember && remember) } }, enabled = choice != null) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
