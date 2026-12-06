/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.epicormick.browser.tree.ClosedEntry

/**
 * Recently closed tabs, newest first. Tap a row to bring it back (a closed branch comes back whole);
 * "Restore all" brings everything back; "Clear list" forgets them after a Yes/No question.
 */
@Composable
fun ClosedTabsDialog(
    entries: List<ClosedEntry>,
    favicons: FaviconStore,
    onRestore: (String) -> Unit,
    onRestoreAll: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    val now = remember { System.currentTimeMillis() }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, modifier = Modifier.width(520.dp)) {
            Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recently closed tabs", style = MaterialTheme.typography.headlineSmall)
                if (entries.isEmpty()) {
                    Text("Nothing to restore.", modifier = Modifier.padding(vertical = 16.dp))
                }
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(entries, key = { it.id }) { entry ->
                        val first = entry.nodes.first()
                        LaunchedEffect(first.url) { favicons.request(first.url) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onRestore(entry.id); onDismiss() }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                        ) {
                            val icon = favicons.iconFor(first.url)
                            if (first.url == SETTINGS_URL) {
                                SettingsTabIcon()
                            } else if (icon != null) {
                                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)))
                            } else {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                ) {
                                    Text(
                                        text = tabLabel(TabInfo(first.url, first.title)).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                val extra = entry.nodes.size - 1
                                Text(
                                    text = first.title.ifBlank { if (first.url == SETTINGS_URL) "Settings" else first.url } + if (extra > 0) "  +$extra ${if (extra == 1) "tab" else "tabs"}" else "",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = first.url,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = agoLabel(now, entry.closedAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { confirmClear = true }, enabled = entries.isNotEmpty()) { Text("Clear list") }
                    TextButton(onClick = { onRestoreAll(); onDismiss() }, enabled = entries.isNotEmpty()) { Text("Restore all") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
    if (confirmClear) {
        val tabCount = entries.sumOf { it.nodes.size }
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the list?") },
            text = { Text("$tabCount closed ${if (tabCount == 1) "tab" else "tabs"} will no longer be recoverable.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; onClear(); onDismiss() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("No") } },
        )
    }
}
