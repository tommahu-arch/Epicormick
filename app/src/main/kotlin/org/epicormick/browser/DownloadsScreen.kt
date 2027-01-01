/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.epicormick.browser.downloads.ChecksumVerdict
import org.epicormick.browser.downloads.DownloadRecord
import org.epicormick.browser.downloads.DownloadStatus

/**
 * The downloads page: running downloads with progress, finished ones (tap to open), failed or cancelled ones
 * (retry). The list shows the downloads of the tabs you are in (classic or private).
 */
@Composable
fun DownloadsScreen(downloader: Downloader, isPrivate: Boolean, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val log by downloader.log.collectAsStateWithLifecycle()
    val records = log.visible(isPrivate)
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val finished = records.count { it.status != DownloadStatus.Running }

    Column(modifier = modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Downloads", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { confirmClear = true }, enabled = finished > 0) { Text("Clear list") }
        }
        if (records.isEmpty()) {
            Text("No downloads yet.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(records, key = { it.id }) { record ->
                DownloadRow(record, now, downloader, context)
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the list?") },
            text = { Text("$finished ${if (finished == 1) "entry" else "entries"} will be removed from this list. The files stay in their folder.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    log.visible(isPrivate).filter { it.status != DownloadStatus.Running }.forEach { downloader.remove(it.id) }
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("No") } },
        )
    }
}

@Composable
private fun DownloadRow(record: DownloadRecord, now: Long, downloader: Downloader, context: Context) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf(false) }
    var expect by remember { mutableStateOf(false) }
    val done = record.status == DownloadStatus.Done
    val meter = remember(record.id) { SpeedMeter() }
    val speed = if (record.status == DownloadStatus.Running) meter.update(System.currentTimeMillis(), record.done) else null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = done) { open(context, record) }
            .padding(vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Text(
                text = record.fileName.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "·" },
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(record.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = statusLine(record, now, speed),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = if (record.status == DownloadStatus.Failed || record.verdict == ChecksumVerdict.Differs) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (record.status == DownloadStatus.Running) {
                if (record.total > 0) {
                    LinearProgressIndicator(progress = { (record.done.toFloat() / record.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
        when (record.status) {
            DownloadStatus.Running -> {
                if (!record.isPrivate) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(record.expected?.let { "Checksum to verify (${it.kind.label})…" } ?: "Checksum to verify…") },
                                onClick = { menu = false; expect = true },
                            )
                        }
                    }
                }
                IconButton(onClick = { downloader.cancel(record.id) }) {
                    Icon(Icons.Default.Close, contentDescription = "Cancel download")
                }
            }
            DownloadStatus.Failed, DownloadStatus.Cancelled -> {
                val resumable = downloader.canResume(record.id)
                TextButton(onClick = { if (resumable) downloader.resume(record.id) else downloader.retry(record.id) }) {
                    Text(if (resumable) "Resume" else "Retry")
                }
            }
            DownloadStatus.Done -> {}
        }
        if (record.status != DownloadStatus.Running) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (done) {
                        DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; open(context, record) })
                    }
                    if (downloader.canResume(record.id)) {
                        DropdownMenuItem(text = { Text("Start again") }, onClick = { menu = false; downloader.retry(record.id) })
                    }
                    DropdownMenuItem(text = { Text("Remove from list") }, onClick = { menu = false; downloader.remove(record.id) })
                    if (done) {
                        DropdownMenuItem(text = { Text("Verify checksum…") }, onClick = { menu = false; verify = true })
                        DropdownMenuItem(text = { Text("Delete file…") }, onClick = { menu = false; confirmDelete = true })
                    }
                }
            }
        }
    }
    if (verify) ChecksumDialog(record, onClose = { verify = false })
    if (expect) ExpectedChecksumDialog(record, onSave = { downloader.expectChecksum(record.id, it) }, onClose = { expect = false })
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${record.fileName}”?") },
            text = { Text("The file will be deleted from your device. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; downloader.deleteFile(record.id) }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("No") } },
        )
    }
}

private fun statusLine(r: DownloadRecord, now: Long, speed: Long? = null): String = when (r.status) {
    DownloadStatus.Running -> {
        val head = if (r.total > 0) "${formatSize(r.done)} of ${formatSize(r.total)} · ${(r.done * 100 / r.total).coerceIn(0, 100)}%"
        else "${formatSize(r.done)} downloaded"
        listOfNotNull(
            head,
            speed?.takeIf { it > 0 }?.let(::formatSpeed),
            if (r.total > 0) formatTimeLeft(r.total - r.done, speed) else null,
            r.expected?.let { "${it.kind.label} to check" },
        ).joinToString(" · ")
    }
    DownloadStatus.Done -> listOfNotNull(
        "${formatSize(r.total.coerceAtLeast(0))} · ${agoLabel(now, r.finishedAt)}",
        when (r.verdict) {
            ChecksumVerdict.Matches -> "${r.expected?.kind?.label ?: "Checksum"} matches"
            ChecksumVerdict.Differs -> "${r.expected?.kind?.label ?: "Checksum"} does NOT match: do not use this file"
            null -> null
        },
    ).joinToString(" · ")
    DownloadStatus.Failed -> "Failed: ${r.error ?: "unknown error"}"
    DownloadStatus.Cancelled -> "Cancelled"
}

/**
 * The type a downloaded file is opened as. Servers often send an APK as a plain binary file, which Android's
 * installer does not take, so the name decides for those.
 */
internal fun openType(fileName: String, mimeType: String): String =
    if (fileName.endsWith(".apk", ignoreCase = true)) "application/vnd.android.package-archive"
    else mimeType.ifEmpty { "*/*" }

private fun open(context: Context, record: DownloadRecord) {
    val uri = record.uri?.let(Uri::parse) ?: return
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, openType(record.fileName, record.mimeType))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "The file is no longer available", Toast.LENGTH_SHORT).show()
    }
}
