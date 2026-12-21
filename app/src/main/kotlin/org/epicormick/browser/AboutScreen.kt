/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

private const val REPOSITORY = "https://github.com/tommahu-arch/Epicormick"
private const val PRIVACY_POLICY = "https://github.com/tommahu-arch/Epicormick/blob/main/PRIVACY.md"

/**
 * The About page: the app and its version, the repository, the licences, the privacy policy, and the credits.
 * Links open in a tab of their own. [warn] marks the Software dependencies row when the engine or a library needs
 * attention.
 */
@Composable
fun AboutScreen(
    warn: Boolean,
    onOpenLink: (String) -> Unit,
    onDependencies: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val packageInfo = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0) } catch (_: Exception) { null }
    }
    var licences by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("About", style = MaterialTheme.typography.titleLarge)
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp, bottom = 32.dp)) {
            InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher),
                        contentDescription = null,
                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("Epicormick", style = MaterialTheme.typography.headlineMedium)
                }
                AboutRow(
                    Icons.Default.Info,
                    "Version",
                    packageInfo?.let { "${it.versionName} (build ${it.longVersionCode})" } ?: "unknown",
                )
                AboutRow(Icons.AutoMirrored.Filled.ArrowForward, "View Epicormick on GitHub", "tommahu-arch/Epicormick") { onOpenLink(REPOSITORY) }
                AboutRow(Icons.AutoMirrored.Filled.List, "Licences", "Mozilla Public License 2.0, and the licences of what it is built on") { licences = true }
                AboutRow(Icons.Default.Lock, "Privacy policy", "What the app keeps and who it contacts") { onOpenLink(PRIVACY_POLICY) }
                AboutRow(
                    if (warn) Icons.Default.Warning else Icons.AutoMirrored.Filled.List,
                    "Software dependencies",
                    if (warn) "The engine or a library needs attention" else "The engine and the libraries, and whether they are current",
                    tint = if (warn) WarningYellow else null,
                    onClick = onDependencies,
                )
            }
            InfoCard {
                Text(
                    "Credits",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
                Credit("Made by", "Thomas, with Claude (Anthropic).")
                Credit("Browser engine", "GeckoView, by Mozilla (MPL 2.0).")
                Credit("Reader view", "Readability, by Mozilla (Apache 2.0).")
                Credit(
                    "Icons",
                    "Some icons come from Arcticons, by the Arcticons team and contributors (github.com/Arcticons-team/Arcticons), " +
                        "under the Creative Commons Attribution-ShareAlike 4.0 licence (creativecommons.org/licenses/by-sa/4.0). " +
                        "Icons changed for Epicormick are shared under the same licence.",
                )
                Credit(
                    "Ad blocking",
                    "uBlock Origin (GPL 3.0) is not part of Epicormick: it is installed separately, from addons.mozilla.org, when you ask for it.",
                )
            }
        }
    }
    if (licences) {
        AlertDialog(
            onDismissRequest = { licences = false },
            title = { Text("Licences") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    LICENCES.forEach { (what, licence) ->
                        Column {
                            Text(what, style = MaterialTheme.typography.bodyMedium)
                            Text(licence, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        "The full list of libraries, with versions, is under Software dependencies.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { licences = false }) { Text("Close") } },
        )
    }
}

private val LICENCES = listOf(
    "Epicormick" to "Mozilla Public License 2.0",
    "GeckoView" to "Mozilla Public License 2.0",
    "Readability (reader view)" to "Apache License 2.0",
    "AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines" to "Apache License 2.0",
    "ZXing (QR code), AndroidSVG" to "Apache License 2.0",
    "Bouncy Castle (sync encryption)" to "MIT-style licence",
    "Google Play Services (Google Drive sign-in only)" to "Google's terms for the Play Services SDK",
    "Arcticons icons" to "CC BY-SA 4.0",
    "uBlock Origin (installed separately)" to "GNU General Public License 3.0",
)

@Composable
private fun AboutRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: androidx.compose.ui.graphics.Color? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(24.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Credit(title: String, text: String) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
