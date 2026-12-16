/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.epicormick.browser.engine.EngineInfo

/** The authors, as shown on the About page. */
private const val AUTHORS = "Thomas, with Claude (Anthropic)"

/** The About page: the app, its version, the engine (with a warning when it is too old), authors and licence. */
@Composable
fun AboutScreen(engine: EngineInfo, update: EngineUpdateState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val packageInfo = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0) } catch (_: Exception) { null }
    }
    val status = remember(engine) { engineStatus(engine.buildId, LocalDate.now()) }
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }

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
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 16.dp, bottom = 32.dp)) {
            AboutLine("Name", "Epicormick")
            AboutLine("Version", packageInfo?.let { "${it.versionName} (build ${it.longVersionCode})" } ?: "unknown")
            AboutLine(
                "Engine",
                buildString {
                    append(engine.name)
                    if (engine.version.isNotEmpty()) append(" ").append(engine.version)
                    status?.let { append(" · built ").append(dateFormat.format(it.built)).append(" (${it.ageDays} days ago)") }
                },
            )
            val newer = update.newer
            if (newer != null) {
                val released = buildDate(newer.buildId)?.let { dateFormat.format(it) } ?: newer.buildId
                Warning(
                    "This engine is deprecated. Mozilla has published a newer GeckoView (Firefox ${newer.major}, built $released). " +
                        "New releases carry security fixes: update Epicormick as soon as a version with it is out.",
                )
            } else if (status?.outdated == true) {
                Warning(
                    "This engine is ${status.ageDays} days old. Firefox releases a new version about every four weeks, " +
                        "and only the newest one gets security fixes, so this one is very probably deprecated.",
                )
            }
            Text(
                text = checkText(update),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AboutLine("Authors", AUTHORS)
            AboutLine("Licence", "Mozilla Public License 2.0")
            Text(
                text = "Built on GeckoView (MPL 2.0), AndroidX, Jetpack Compose and ZXing (Apache 2.0). uBlock Origin (GPL 3.0) is not part of " +
                    "Epicormick: it is installed separately, from addons.mozilla.org, when you ask for it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Some icons come from Arcticons, by the Arcticons team and contributors " +
                    "(github.com/Arcticons-team/Arcticons), under the Creative Commons Attribution-ShareAlike 4.0 licence " +
                    "(creativecommons.org/licenses/by-sa/4.0). Icons changed for Epicormick are shared under the same licence.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun checkText(update: EngineUpdateState): String {
    val last = if (update.checkedAt == 0L) {
        "never"
    } else {
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(update.checkedAt))
    }
    return when {
        update.checking -> "Checking for a newer engine\u2026"
        update.failed -> "Could not reach maven.mozilla.org. Last successful check: $last."
        update.newer == null && update.checkedAt != 0L -> "No newer engine. Checked: $last."
        else -> "Checked: $last."
    }
}

/** A yellow box, readable in both themes. */
@Composable
private fun Warning(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.background(WarningYellow, RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
        Icon(Icons.Default.Warning, contentDescription = "Warning", tint = Color.Black)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.Black)
    }
}

/** The colour of the out-of-date engine warning. */
internal val WarningYellow = Color(0xFFFFC107)

@Composable
private fun AboutLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
