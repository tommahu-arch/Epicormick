/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A CA file is a few kilobytes; anything much larger is the wrong file. */
private const val MAX_FILE_BYTES = 256 * 1024

private const val TRUST_TITLE = "Trust CAs installed on this device"

private const val TRUST_TEXT = "Besides Mozilla's list, Epicormick accepts the certificate authorities you installed in " +
    "Android. Such a CA can vouch for any site, so only install your own."

/** Settings > Certificates. */
@Composable
fun CertificateSettings(trusting: Boolean, onTrust: (Boolean) -> Unit) {
    val context = LocalContext.current
    val installed = rememberInstalledAuthorities()

    TrustSwitch(trusting, onTrust)
    Text(
        if (installed.isEmpty()) "No CA is installed on this device." else "Installed on this device:",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
    for (authority in installed) {
        CertificateCard(authority, if (isSelfSigned(authority)) "Root CA" else "Intermediate CA")
        if (!isSelfSigned(authority)) {
            Text(
                "Installed on its own, an intermediate is trusted like a root, even if its root is removed. " +
                    "Better remove it and have the server send it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    OutlinedButton(onClick = { openSecuritySettings(context) }, modifier = Modifier.padding(top = 8.dp)) {
        Text("Android security settings")
    }
}

/**
 * The review of a certificate the warning page refused: what the site sent, and a root CA file of the user's
 * checked against it. Nothing here lets the page through; only installing the root in Android does.
 */
@Composable
fun CertificateReviewDialog(
    url: String,
    trusting: Boolean,
    onTrust: (Boolean) -> Unit,
    onSaveFile: (String, ByteArray) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val address = remember(url) { Uri.parse(url) }
    val host = address.host.orEmpty()
    var chain by remember(url) { mutableStateOf<CertificateChain?>(null) }
    var fetched by remember(url) { mutableStateOf(false) }
    var review by remember(url) { mutableStateOf<RootReview?>(null) }
    var compared by remember(url) { mutableStateOf(false) }
    var saved by remember(url) { mutableStateOf(false) }
    val installed = rememberInstalledAuthorities()

    androidx.compose.runtime.LaunchedEffect(url) {
        chain = fetchCertificateChain(host, if (address.port > 0) address.port else 443)
        fetched = true
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val served = chain?.certificates
        if (uri != null && served != null) {
            scope.launch {
                review = withContext(Dispatchers.IO) {
                    val bytes = readSmallFile(context, uri)
                    if (bytes == null) RootReview.Refused("That file could not be read, or is too large for a certificate.")
                    else reviewRoot(served, parseCertificates(bytes), host)
                }
                compared = false
                saved = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Certificate of $host") },
        text = {
            Column(modifier = Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                val got = chain
                when {
                    !fetched -> Text("Getting the chain from $host\u2026")
                    got == null || got.certificates.isEmpty() -> Text("Could not reach $host to get its certificate.")
                    got.verified -> Text(
                        "Android's own list already trusts this chain, so the problem is something else (the name or " +
                            "the date, for example). There is no CA to add.",
                    )
                    else -> {
                        Text("The site sent:", style = MaterialTheme.typography.titleSmall)
                        got.certificates.forEachIndexed { index, certificate ->
                            CertificateCard(certificate, if (index == 0) "Site" else if (isSelfSigned(certificate)) "Root CA" else "Intermediate CA")
                        }
                        val last = got.certificates.last()
                        if (!isSelfSigned(last)) {
                            Text(
                                "Not sent, as usual for a root: ${last.issuerName}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Choose your root CA file")
                        }
                        when (val result = review) {
                            null -> {}
                            is RootReview.Refused -> Text(result.reason, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                            is RootReview.Accepted -> {
                                Text("This root signed the site's chain:", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                                CertificateCard(result.root, "Root CA")
                                val present = installed.any { sha256Of(it) == sha256Of(result.root) }
                                if (present) {
                                    Text("It is already installed on this device.", modifier = Modifier.padding(top = 8.dp))
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().clickable { compared = !compared },
                                    ) {
                                        Checkbox(checked = compared, onCheckedChange = { compared = it })
                                        Text("I compared this fingerprint with my CA's own, and they match")
                                    }
                                    Button(enabled = compared, onClick = {
                                        onSaveFile(caFileName(result.root), result.root.encoded)
                                        saved = true
                                    }) { Text("Save to Downloads") }
                                }
                                if (saved) {
                                    Text(
                                        "Android does not let an app install a CA. In Android's security settings, look for " +
                                            "\"Install from device storage\" (or \"Install a certificate\"), choose \"CA " +
                                            "certificate\", and pick ${caFileName(result.root)} in Downloads.",
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                    OutlinedButton(onClick = { openSecuritySettings(context) }) { Text("Android security settings") }
                                }
                            }
                        }
                        TrustSwitch(trusting, onTrust)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onRetry()
            }) { Text("Try again") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun TrustSwitch(trusting: Boolean, onTrust: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().clickable { onTrust(!trusting) }.padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(TRUST_TITLE, style = MaterialTheme.typography.bodyLarge)
            Text(TRUST_TEXT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = trusting, onCheckedChange = onTrust)
    }
}

@Composable
private fun CertificateCard(certificate: X509Certificate, kind: String) {
    SelectionContainer {
        Column(modifier = Modifier.padding(top = 8.dp)) {
            Text("$kind: ${certificate.subjectName}", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Issued by ${certificate.issuerName}, valid until ${day(certificate)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("SHA-256 ${sha256Of(certificate)}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

/** Read again every time the screen comes back, as from Android's settings. */
@Composable
private fun rememberInstalledAuthorities(): List<X509Certificate> {
    var installed by remember { mutableStateOf(emptyList<X509Certificate>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val job: Job = scope.launch { installed = withContext(Dispatchers.IO) { installedAuthorities() } }
        onPauseOrDispose { job.cancel() }
    }
    return installed
}

private fun day(certificate: X509Certificate) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(certificate.notAfter)

private fun caFileName(root: X509Certificate) = (sanitizeFileName(root.subjectName).ifEmpty { "root-ca" }) + ".crt"

private fun readSmallFile(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() <= MAX_FILE_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        out.toByteArray().takeIf { it.size <= MAX_FILE_BYTES }
    }
} catch (_: java.io.IOException) {
    null
} catch (_: SecurityException) {
    null
}

private fun openSecuritySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
