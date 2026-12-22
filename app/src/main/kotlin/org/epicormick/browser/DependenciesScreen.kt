/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.epicormick.browser.deps.Dependency
import org.epicormick.browser.deps.DependencyResult
import org.epicormick.browser.deps.DependencyStatus
import org.epicormick.browser.engine.EngineInfo

/** The colour of the warnings about the engine and the libraries. */
internal val WarningYellow = Color(0xFFDFC187)

/**
 * Software dependencies: the browser engine (GeckoView, with its age and the newest release Mozilla has published)
 * and the libraries compiled into the app, each with what the last check found.
 */
@Composable
fun DependenciesScreen(
    engine: EngineInfo,
    engineUpdate: EngineUpdateState,
    checks: DependencyCheckState,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = System.currentTimeMillis()
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val results = remember(checks.results) { checks.results.associateBy { it.dependency.key } }
    val rows = remember(checks.libraries, checks.results) {
        checks.libraries
            .map { it to results[it.key] }
            .sortedWith(compareBy({ it.second?.status(now)?.ordinal ?: DependencyStatus.entries.size }, { it.first.name }))
    }
    val busy = checks.checking || engineUpdate.checking
    // Statuses picked in the filter chips; none picked shows everything. The key is null for "not checked".
    var picked by remember { mutableStateOf(emptySet<DependencyStatus?>()) }
    val counts = remember(rows) { rows.groupingBy { it.second?.status(now) }.eachCount() }
    // A pick that no longer matches any library (after a new check) must not leave an empty list behind.
    val active = picked.filter { it in counts }.toSet()
    val shown = if (active.isEmpty()) rows else rows.filter { it.second?.status(now) in active }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Software dependencies", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onRefresh, enabled = !busy) { Icon(Icons.Default.Refresh, contentDescription = "Check again") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp, bottom = 32.dp)) {
            Text(
                text = checkLine(checks),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (checks.vulnerabilitiesUnknown && checks.checkedAt != 0L) {
                Warning("The vulnerability database (osv.dev) could not be reached, so it is not known whether a library has a known vulnerability.")
            }
            EngineCard(engine, engineUpdate, dateFormat)
            InfoCard {
                Text(
                    "Libraries",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
                if (counts.size > 1) {
                    StatusFilter(counts, active, onPick = { st -> picked = if (st in active) active - st else active + st }, onIssues = {
                        picked = issueStatuses.filter { it in counts }.toSet()
                    }, onAll = { picked = emptySet() })
                }
                if (rows.isEmpty()) {
                    Text(
                        if (checks.loaded) "No list of libraries in this build." else "Reading the list\u2026",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                shown.forEach { (dependency, result) -> LibraryRow(dependency, result, now, dateFormat) }
            }
            Text(
                text = "Only library names and versions leave the device: to Google's, Maven Central's and JitPack's repositories " +
                    "for the newest release, and to osv.dev for known vulnerabilities. Libraries pulled in by others are " +
                    "listed with them. uBlock Origin has its own check, under Extensions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What needs a look: everything except "up to date" and "complete". */
private val issueStatuses = listOf(
    DependencyStatus.Vulnerable, DependencyStatus.Obsolete, DependencyStatus.Update,
    DependencyStatus.HeldBack, DependencyStatus.Unknown, null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusFilter(
    counts: Map<DependencyStatus?, Int>,
    active: Set<DependencyStatus?>,
    onPick: (DependencyStatus?) -> Unit,
    onIssues: () -> Unit,
    onAll: () -> Unit,
) {
    val order = DependencyStatus.entries + listOf(null)
    val issues = issueStatuses.filter { it in counts }.toSet()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        FilterChip(selected = active.isEmpty(), onClick = onAll, label = { Text("All (${counts.values.sum()})") })
        if (issues.isNotEmpty() && issues.size < counts.size) {
            FilterChip(
                selected = active == issues,
                onClick = onIssues,
                label = { Text("Issues (${issues.sumOf { counts.getValue(it) }})") },
            )
        }
        order.filter { it in counts }.forEach { st ->
            FilterChip(
                selected = st in active,
                onClick = { onPick(st) },
                label = { Text("${statusLabel(st)} (${counts.getValue(st)})") },
                leadingIcon = { Box(Modifier.size(8.dp).background(statusColor(st), CircleShape)) },
            )
        }
    }
}

private fun checkLine(checks: DependencyCheckState): String {
    val last = if (checks.checkedAt == 0L) "never" else dateTime(checks.checkedAt)
    return when {
        checks.checking -> "Checking libraries\u2026 ${checks.done} of ${checks.total}"
        checks.failed -> "Could not reach the repositories. Last successful check: $last."
        else -> "${checks.libraries.size} libraries. Checked: $last."
    }
}

private fun dateTime(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))

@Composable
private fun EngineCard(engine: EngineInfo, update: EngineUpdateState, dateFormat: DateTimeFormatter) {
    val status = remember(engine) { engineStatus(engine.buildId, LocalDate.now()) }
    InfoCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Text("Browser engine", style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append(engine.name)
                    if (engine.version.isNotEmpty()) append(" ").append(engine.version)
                    status?.let { append(" \u00b7 built ").append(dateFormat.format(it.built)).append(" (${it.ageDays} days ago)") }
                },
                style = MaterialTheme.typography.bodyLarge,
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
                text = engineCheckText(update),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun engineCheckText(update: EngineUpdateState): String {
    val last = if (update.checkedAt == 0L) "never" else dateTime(update.checkedAt)
    return when {
        update.checking -> "Checking for a newer engine\u2026"
        update.failed -> "Could not reach maven.mozilla.org. Last successful check: $last."
        update.newer == null && update.checkedAt != 0L -> "No newer engine. Checked: $last."
        else -> "Checked: $last."
    }
}

@Composable
private fun LibraryRow(dependency: Dependency, result: DependencyResult?, now: Long, dateFormat: DateTimeFormatter) {
    var open by remember { mutableStateOf(false) }
    val status = result?.status(now)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(dependency.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (dependency.direct) FontWeight.Medium else null)
                Text(dependency.group, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    dependency.version +
                        if (result?.hasNewer == true) " \u2192 ${result.latest}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(statusColor(status), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(statusLabel(status), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (open) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                Detail("Library", dependency.key + if (dependency.direct) " (declared by Epicormick)" else " (pulled in by another library)")
                Detail("In this build", dependency.version)
                result?.latest?.let { Detail("Newest release", it) }
                result?.lastPublished?.let { Detail("Last published", dateFormat.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))) }
                result?.movedTo?.let { Detail("Moved to", it) }
                result?.error?.let { Detail("Lookup", it) }
                result?.vulnerabilities?.forEach { v ->
                    Detail(
                        v.id,
                        listOfNotNull(v.severity, v.summary.takeIf { it.isNotEmpty() }, v.fixedIn?.let { "fixed in $it" }).joinToString(" \u00b7 ").ifEmpty { "known vulnerability" },
                    )
                }
                dependency.pin?.let { Detail("Held back", it) }
                dependency.finalReason?.let { Detail("Complete", it) }
                dependency.note?.let { Detail("Note", it) }
            }
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun statusLabel(status: DependencyStatus?): String = when (status) {
    null -> "Not checked"
    DependencyStatus.Vulnerable -> "Vulnerable"
    DependencyStatus.Obsolete -> "Obsolete"
    DependencyStatus.Update -> "Update available"
    DependencyStatus.HeldBack -> "Held back"
    DependencyStatus.Unknown -> "Unknown"
    DependencyStatus.Final -> "Complete"
    DependencyStatus.UpToDate -> "Up to date"
}

@Composable
private fun statusColor(status: DependencyStatus?): Color = when (status) {
    DependencyStatus.Vulnerable, DependencyStatus.Obsolete -> MaterialTheme.colorScheme.error
    DependencyStatus.Update -> WarningYellow
    DependencyStatus.UpToDate, DependencyStatus.Final -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outline
}

/** A rounded panel, the look of the About page. */
@Composable
internal fun InfoCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) { content() }
    }
}

/** A yellow box, readable in both themes. */
@Composable
internal fun Warning(text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.background(WarningYellow, RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
        Icon(Icons.Default.Warning, contentDescription = "Warning", tint = Color.Black)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.Black)
    }
}
