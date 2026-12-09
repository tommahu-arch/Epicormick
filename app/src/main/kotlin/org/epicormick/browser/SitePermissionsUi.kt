/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.epicormick.browser.engine.PermissionKind
import org.epicormick.browser.engine.PermissionRequest
import org.epicormick.browser.permissions.Setting
import org.epicormick.browser.permissions.SitePermission
import org.epicormick.browser.permissions.SitePermissions

/** The address bar's eye: red while location, camera or microphone is in use, white if anything is allowed, else crossed out. */
enum class EyeState { InUse, Granted, None }

val IN_USE_RED = Color(0xFFE53935)

fun eyeState(site: String, inUse: Set<PermissionKind>, store: SitePermissionStore, private: Boolean): EyeState = when {
    inUse.any { SitePermissionStore.permissionOf(it)?.critical == true } -> EyeState.InUse
    store.anyAllowed(site, private) -> EyeState.Granted
    else -> EyeState.None
}

/** An eye drawn here (no icon library needed), struck through for [EyeState.None]. */
@Composable
fun EyeGlyph(state: EyeState, color: Color, modifier: Modifier = Modifier) {
    val tint = when (state) {
        EyeState.InUse -> IN_USE_RED
        EyeState.Granted -> color
        EyeState.None -> color.copy(alpha = 0.4f)
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.08f
        val outline = Path().apply {
            moveTo(w * 0.06f, h * 0.5f)
            quadraticTo(w * 0.5f, h * 0.06f, w * 0.94f, h * 0.5f)
            quadraticTo(w * 0.5f, h * 0.94f, w * 0.06f, h * 0.5f)
            close()
        }
        drawPath(outline, tint, style = Stroke(width = stroke))
        drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.5f, h * 0.5f))
        if (state == EyeState.None) {
            drawLine(tint, Offset(w * 0.14f, h * 0.14f), Offset(w * 0.86f, h * 0.86f), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

private fun kindsText(kinds: Set<PermissionKind>): String = when {
    PermissionKind.Camera in kinds && PermissionKind.Microphone in kinds -> "use your camera and microphone"
    PermissionKind.Camera in kinds -> "use your camera"
    PermissionKind.Microphone in kinds -> "use your microphone"
    PermissionKind.Location in kinds -> "know your location"
    PermissionKind.Autoplay in kinds -> "play audio and video by itself"
    PermissionKind.ProtectedContent in kinds -> "play protected content (DRM), through Android's DRM system"
    PermissionKind.LocalNetwork in kinds -> "connect to devices on your local network"
    else -> "use something on your device"
}

/** What a page asks, at the bottom of its pane, until the user answers. */
@Composable
fun PermissionCard(request: PermissionRequest, private: Boolean, modifier: Modifier = Modifier) {
    var camera by remember(request) { mutableIntStateOf(0) }
    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 8.dp,
        shadowElevation = 6.dp,
        modifier = modifier.widthIn(max = 520.dp).fillMaxWidth().padding(12.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val site = SitePermissions.display(request.site)
            val third = request.thirdParty
            Text(
                if (PermissionKind.CrossSiteCookies in request.kinds && third != null) {
                    "${SitePermissions.display(third)} wants to use its cookies on $site."
                } else {
                    "$site wants to ${kindsText(request.kinds)}."
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                when {
                    PermissionKind.CrossSiteCookies in request.kinds -> "Allow it if you sign in or use something from that site here."
                    private -> "Remembered until the private tabs are closed. Change it with the eye in the address bar."
                    else -> "Remembered for this site. Change it with the eye in the address bar."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (request.cameras.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    request.cameras.forEachIndexed { i, name ->
                        FilterChip(selected = camera == i, onClick = { camera = i }, label = { Text(name) })
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = request::block) { Text("Block") }
                TextButton(onClick = { request.allow(camera) }) { Text("Allow") }
            }
        }
    }
}

/** One row per permission for [site]: its own answer (or the default), and whether the page uses it now. */
@Composable
private fun PermissionRows(site: String, private: Boolean, inUse: Set<PermissionKind>, onChanged: () -> Unit) {
    val store = LocalSitePermissions.current
    // Read the flows so the rows follow changes.
    val rules by store.rules.collectAsStateWithLifecycle()
    val privateRules by store.privateRules.collectAsStateWithLifecycle()
    val used = inUse.mapNotNull(SitePermissionStore::permissionOf).toSet()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (p in SitePermission.entries) {
            val own = (if (private) privateRules else rules).answer(site, p)
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (p in used) Text("In use", color = IN_USE_RED, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                val options = listOf<Setting?>(null, Setting.Allow, Setting.Block)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, option ->
                        SegmentedButton(
                            selected = own == option,
                            onClick = { store.set(site, p, option, private); onChanged() },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            icon = {},
                        ) {
                            if (option != null) {
                                Text(option.label, maxLines = 1)
                            } else {
                                // Two short lines rather than one that a narrow screen cuts ("Default: Block").
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Default", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                                    Text(rules.default(p).label, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The eye's popup: what the page's site may use, changed one by one. */
@Composable
fun SitePermissionsDialog(
    site: String,
    private: Boolean,
    inUse: Set<PermissionKind>,
    onReload: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    var changed by remember(site) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(SitePermissions.display(site)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (private) {
                    Text(
                        "Private tab: answers are kept until the private tabs are closed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PermissionRows(site, private, inUse) { changed = true }
                if (changed) {
                    Text(
                        "Reload the page to stop what it already uses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (changed) TextButton(onClick = { onReload(); onDismiss() }) { Text("Reload") }
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = { TextButton(onClick = onManage) { Text("All sites…") } },
    )
}

private fun summary(answers: Map<SitePermission, Setting>): String =
    answers.entries.sortedBy { it.key.ordinal }.joinToString(" · ") { (p, s) ->
        p.label + if (s == Setting.Allow) " allowed" else " blocked"
    }

/** Every site with answers, searchable, and the defaults. In the ⋮ menu, below the user agent. */
@Composable
fun SitePermissionsManager(private: Boolean, onDismiss: () -> Unit) {
    val store = LocalSitePermissions.current
    val rules by store.rules.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    val edited = editing
    if (edited != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(SitePermissions.display(edited)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PermissionRows(edited, private = false, inUse = emptySet()) {}
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { store.forget(edited, private = false); editing = null }) { Text("Forget site") } },
        )
        return
    }
    val sites = rules.sites(query)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Site permissions") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search sites") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isBlank()) {
                    item { SectionTitle("Defaults") }
                    items(SitePermission.entries, key = { "default-" + it.key }) { p ->
                        Column {
                            Text(p.label, style = MaterialTheme.typography.bodyLarge)
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                p.defaultChoices.forEachIndexed { i, s ->
                                    SegmentedButton(
                                        selected = rules.default(p) == s,
                                        onClick = { store.setDefault(p, s) },
                                        shape = SegmentedButtonDefaults.itemShape(i, p.defaultChoices.size),
                                        icon = {},
                                    ) { Text(s.label) }
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            "Notifications are always blocked." +
                                if (private) " Private tabs' answers are not listed: they go when the private tabs close." else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    item { HorizontalDivider() }
                }
                item { SectionTitle("Sites") }
                if (sites.isEmpty()) {
                    item { Text(if (query.isBlank()) "No site has been given an answer yet." else "No site matches.") }
                }
                items(sites, key = { it }) { site ->
                    key(site) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { editing = site }.padding(vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(SitePermissions.display(site), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    summary(rules.answers(site)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun SectionTitle(text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}
