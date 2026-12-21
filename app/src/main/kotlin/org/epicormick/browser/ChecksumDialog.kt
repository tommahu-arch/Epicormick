/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.epicormick.browser.downloads.Checksums
import org.epicormick.browser.downloads.DownloadRecord
import org.epicormick.browser.downloads.ExpectedChecksum
import org.epicormick.browser.downloads.HashKind

private sealed interface Check {
    object Idle : Check
    class Running(val done: Long) : Check
    class Matched(val kind: HashKind, val hex: String) : Check
    class Differs(val kind: HashKind, val expected: String, val actual: String) : Check
    class Failed(val message: String) : Check
}

/**
 * Compares a downloaded file with the hash the site published. The user pastes the hash (or the line, or the whole
 * SHA256SUMS text); the kind is told from its length. Nothing leaves the device: the file is read here.
 */
@Composable
fun ChecksumDialog(record: DownloadRecord, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var check by remember { mutableStateOf<Check>(Check.Idle) }
    var job by remember { mutableStateOf<Job?>(null) }
    val expected: ExpectedChecksum? = remember(text) { Checksums.parseExpected(text, record.fileName) }

    fun start(want: ExpectedChecksum) {
        val uri = record.uri?.let(Uri::parse) ?: return
        check = Check.Running(0)
        job = scope.launch {
            try {
                val actual = withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file is no longer available")
                    input.use { Checksums.compute(want.kind, it) { n -> ensureActive(); check = Check.Running(n) } }
                }
                check = if (actual == want.hex) Check.Matched(want.kind, actual) else Check.Differs(want.kind, want.hex, actual)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                check = Check.Failed(e.message?.takeIf { it.isNotBlank() } ?: "The file could not be read")
            }
        }
    }

    AlertDialog(
        onDismissRequest = { job?.cancel(); onClose() },
        title = { Text("Verify checksum") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(record.fileName, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; if (check !is Check.Running) check = Check.Idle },
                    label = { Text("Hash from the download page") },
                    supportingText = {
                        Text(
                            when {
                                text.isBlank() -> "Paste the hash, its line, or the whole SHA256SUMS text."
                                expected != null -> "${expected.kind.label} found."
                                else -> "No single hash found. MD5, SHA-1, SHA-256 and SHA-512 are understood."
                            },
                        )
                    },
                    isError = text.isNotBlank() && expected == null,
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                when (val c = check) {
                    Check.Idle -> {}
                    is Check.Running -> {
                        if (record.total > 0) {
                            LinearProgressIndicator(progress = { (c.done.toFloat() / record.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text("Reading the file…", style = MaterialTheme.typography.bodySmall)
                    }
                    is Check.Matched -> {
                        Text("The ${c.kind.label} matches.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        if (c.kind.weak) {
                            Text("${c.kind.label} shows the file is not damaged, but not that nobody swapped it. Prefer SHA-256 when the site offers it.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is Check.Differs -> {
                        Text("The ${c.kind.label} does NOT match. Do not use this file.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
                        Text("Expected: ${c.expected}\nFile:      ${c.actual}", style = MaterialTheme.typography.bodySmall)
                    }
                    is Check.Failed -> Text(c.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { expected?.let(::start) },
                enabled = expected != null && check !is Check.Running,
            ) { Text(if (check is Check.Matched || check is Check.Differs) "Check again" else "Verify") }
        },
        dismissButton = { TextButton(onClick = { job?.cancel(); onClose() }) { Text("Close") } },
    )
}

/**
 * The hash to check once a download that is still coming is whole. Takes the same pastes as [ChecksumDialog]
 * (the bare hash, its line, or a whole SHA256SUMS text); the result shows in the download's row when it ends.
 */
@Composable
fun ExpectedChecksumDialog(record: DownloadRecord, onSave: (ExpectedChecksum?) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(record.expected?.hex.orEmpty()) }
    val expected: ExpectedChecksum? = remember(text) { Checksums.parseExpected(text, record.fileName) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Checksum to verify") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(record.fileName, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Hash from the download page") },
                    supportingText = {
                        Text(
                            when {
                                text.isBlank() -> "Paste the hash, its line, or the whole SHA256SUMS text. It is checked when the download ends."
                                expected != null -> "${expected.kind.label} found."
                                else -> "No single hash found. MD5, SHA-1, SHA-256 and SHA-512 are understood."
                            },
                        )
                    },
                    isError = text.isNotBlank() && expected == null,
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(expected); onClose() }, enabled = expected != null) { Text("Save") } },
        dismissButton = {
            if (record.expected != null) {
                TextButton(onClick = { onSave(null); onClose() }) { Text("Remove") }
            } else {
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}
