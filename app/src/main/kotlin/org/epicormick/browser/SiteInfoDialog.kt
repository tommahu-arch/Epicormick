/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.epicormick.browser.engine.TabState
import org.epicormick.browser.engine.TrackingProtection

/** What the user can learn about the page: how the connection is secured, what was blocked, the certificate. */
@Composable
fun SiteInfoDialog(
    state: TabState,
    level: TrackingProtection,
    siteData: (@Composable () -> Unit)? = null,
    /** Saves a file (name, contents) to the download folder. */
    onSaveFile: (String, ByteArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val host = runCatching { java.net.URI(state.url).host }.getOrNull().orEmpty()
    val port = runCatching { java.net.URI(state.url).port }.getOrNull()?.takeIf { it > 0 } ?: 443
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(host.ifEmpty { "This page" }) },
        text = {
            // The controls stay out of the selectable text: a long press there must not start a selection.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Column {
                        Heading("Connection")
                        Text(
                            when {
                                !state.secure -> "Not secure: the connection is not encrypted."
                                state.mixedContent -> "Encrypted, but part of the page was loaded without encryption."
                                state.verified -> "Secure: encrypted, and the certificate is trusted."
                                else -> "Encrypted, but the certificate could not be verified."
                            },
                        )

                        Heading("Tracking protection: ${level.name}")
                        val total = state.blocked.values.sum()
                        if (level == TrackingProtection.Off) {
                            Text("Off. Change it in Settings.")
                        } else if (total == 0) {
                            Text("Nothing blocked on this page.")
                        } else {
                            Text("$total blocked on this page")
                            for ((category, count) in state.blocked.entries.sortedByDescending { it.value }) {
                                Text("${category.label}: $count", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                if (siteData != null) Column(Modifier.padding(top = 16.dp)) { siteData() }

                state.certificate?.let { c ->
                    SelectionContainer {
                        Column {
                            Heading("Certificate")
                            Field("Issued to", c.subject)
                            Field("Issued by", c.issuer)
                            Field("Valid from", formatDate(c.notBefore))
                            Field("Valid until", formatDate(c.notAfter))
                            if (c.altNames.isNotEmpty()) Field("Names", c.altNames.joinToString("\n"))
                            Field("Public key", c.publicKey)
                            Field("Signature", c.signatureAlgorithm)
                            Field("Serial number", c.serialNumber, mono = true)
                            Field("SHA-256", c.sha256, mono = true)
                            Field("SHA-1", c.sha1, mono = true)
                        }
                    }
                    if (c.pem.isNotEmpty() && host.isNotEmpty()) CertificateDownloads(host, port, c.pem, onSaveFile)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun Field(label: String, value: String, mono: Boolean = false) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Text(
        value,
        style = MaterialTheme.typography.bodyMedium,
        fontFamily = if (mono) FontFamily.Monospace else null,
    )
}

private fun formatDate(millis: Long): String =
    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(millis))

/**
 * Save the certificate (the one the page was loaded with) or its chain (fetched on demand, see
 * [fetchCertificateChain]), as PEM files in the download folder.
 */
@Composable
private fun CertificateDownloads(host: String, port: Int, pem: String, onSaveFile: (String, ByteArray) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var note by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 12.dp),
    ) {
        androidx.compose.material3.OutlinedButton(onClick = {
            onSaveFile(certificateFileName(host, chain = false), pem.toByteArray())
            note = "Certificate saved to the download folder."
        }) { Text("Save certificate") }
        androidx.compose.material3.OutlinedButton(enabled = !busy, onClick = {
            busy = true
            note = "Getting the chain from $host\u2026"
            scope.launch {
                val chain = fetchCertificateChain(host, port)
                busy = false
                note = if (chain == null || chain.certificates.isEmpty()) {
                    "Could not reach $host to get the chain."
                } else {
                    onSaveFile(certificateFileName(host, chain = true), chain.pem.toByteArray())
                    val same = org.epicormick.browser.engine.certificatePem(chain.certificates.first().encoded) == pem
                    buildString {
                        append("Chain of ${chain.certificates.size} saved to the download folder")
                        append(if (chain.verified) ", completed up to a root Android trusts." else ", as the site sent it (Android does not trust it).")
                        if (!same) append(" The site now presents a different certificate than the one this page was loaded with.")
                    }
                }
            }
        }) { Text("Save chain") }
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
}
