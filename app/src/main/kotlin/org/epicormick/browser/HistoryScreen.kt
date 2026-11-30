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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.epicormick.browser.history.HistoryEntry

private const val HOUR_MS = 60L * 60 * 1000

/** What "Clear…" can remove: everything visited since [since] (0 = all time). */
private class ClearRange(val label: String, val since: Long)

/**
 * The history page: visits grouped by day, newest first, with search. Tap an entry to open it; the cross
 * removes one entry; "Clear…" removes a time range after a Yes/No question.
 */
@Composable
fun HistoryScreen(
    manager: HistoryManager,
    favicons: FaviconStore,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val history by manager.history.collectAsStateWithLifecycle()
    val query = rememberTextFieldState()
    val zone = remember { ZoneId.systemDefault() }
    val now = System.currentTimeMillis()
    val days = remember(history, query.text.toString()) {
        groupByDay(history.search(query.text.toString()), System.currentTimeMillis(), zone)
    }
    var clearMenu by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<ClearRange?>(null) }
    val timeFormat = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }

    Column(modifier = modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("History", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Box {
                TextButton(onClick = { clearMenu = true }, enabled = history.size > 0) { Text("Clear…") }
                DropdownMenu(expanded = clearMenu, onDismissRequest = { clearMenu = false }) {
                    for (range in listOf(
                        ClearRange("Last hour", now - HOUR_MS),
                        ClearRange("Today", startOfToday(now, zone)),
                        ClearRange("All time", 0L),
                    )) {
                        DropdownMenuItem(
                            text = { Text(range.label) },
                            enabled = history.countSince(range.since) > 0,
                            onClick = { clearMenu = false; confirming = range },
                        )
                    }
                }
            }
        }
        OutlinedTextField(
            state = query,
            lineLimits = TextFieldLineLimits.SingleLine,
            placeholder = { Text("Search history") },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        if (days.isEmpty()) {
            Text(
                text = if (history.size == 0) "No history yet." else "Nothing matches.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            for (day in days) {
                item(key = "day-${day.date}") {
                    Text(
                        text = day.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
                items(day.entries, key = { it.url }) { entry ->
                    HistoryRow(
                        entry = entry,
                        time = timeFormat.format(Instant.ofEpochMilli(entry.lastVisit).atZone(zone)),
                        favicons = favicons,
                        onOpen = { onOpen(entry.url) },
                        onRemove = { manager.remove(entry.url) },
                    )
                }
            }
        }
    }

    confirming?.let { range ->
        val count = history.countSince(range.since)
        if (count == 0) {
            confirming = null
        } else {
            AlertDialog(
                onDismissRequest = { confirming = null },
                title = { Text("Clear history: ${range.label.lowercase()}?") },
                text = { Text("$count ${if (count == 1) "entry" else "entries"} will be removed. This cannot be undone.") },
                confirmButton = {
                    TextButton(onClick = {
                        if (range.since == 0L) manager.clearAll() else manager.clearSince(range.since)
                        confirming = null
                    }) { Text("Yes") }
                },
                dismissButton = { TextButton(onClick = { confirming = null }) { Text("No") } },
            )
        }
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntry, time: String, favicons: FaviconStore, onOpen: () -> Unit, onRemove: () -> Unit) {
    LaunchedEffect(entry.url) { favicons.request(entry.url) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen),
    ) {
        val icon = favicons.iconFor(entry.url)
        if (icon != null) {
            Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)))
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Text(
                    text = tabLabel(TabInfo(entry.url, entry.title)).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.title.ifBlank { entry.url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                entry.url,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "Remove from history") }
    }
}
