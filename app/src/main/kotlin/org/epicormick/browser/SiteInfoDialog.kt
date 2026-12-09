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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.epicormick.browser.engine.TabState
import org.epicormick.browser.engine.TrackingProtection

/** What the user can learn about the page: how the connection is secured, what was blocked, the certificate. */
@Composable
fun SiteInfoDialog(state: TabState, level: TrackingProtection, siteData: (@Composable () -> Unit)? = null, onDismiss: () -> Unit) {
    val host = runCatching { java.net.URI(state.url).host }.getOrNull().orEmpty()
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
