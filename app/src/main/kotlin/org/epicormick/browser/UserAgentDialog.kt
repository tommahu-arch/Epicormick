/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ClipData
import org.epicormick.browser.useragent.UaSystem
import org.epicormick.browser.useragent.UaBrowser
import org.epicormick.browser.useragent.SiteUserAgents
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.epicormick.browser.useragent.UaChoice

/** What the picker's controls hold while the user is choosing. */
private class UaEditor(initial: UaChoice) {
    var desktop by mutableStateOf(initial.desktop)
    var browser by mutableStateOf((initial as? UaChoice.Preset)?.browser ?: UaBrowser.Firefox)
    var system by mutableStateOf((initial as? UaChoice.Preset)?.system ?: UaSystem.Automatic)
    var byHand by mutableStateOf(initial is UaChoice.Custom)
    var typed by mutableStateOf((initial as? UaChoice.Custom)?.userAgent.orEmpty())

    val preset: UaChoice.Preset get() = UaChoice.Preset(desktop, browser, system)

    /** Null while what was typed is not a usable string. */
    val choice: UaChoice?
        get() = if (!byHand) preset else typed.trim().takeIf { UaChoice.isValidUserAgent(it) }?.let { UaChoice.Custom(it, desktop) }

    fun pick(b: UaBrowser) {
        // Safari is Apple's: move to an Apple system if the one chosen has none.
        if (!system.supports(b)) system = if (desktop) UaSystem.MacOs else UaSystem.Ipados
        browser = b
    }
}

/** Layout, browser, system and the resulting string. [engineString] is the engine's own, when [current] is it. */
@Composable
private fun UaPicker(editor: UaEditor, current: UaChoice, engineString: String?) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Layout", modifier = Modifier.width(80.dp))
        for ((desktop, label) in listOf(true to "Desktop", false to "Mobile")) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { editor.desktop = desktop }.padding(end = 12.dp),
            ) {
                RadioButton(selected = editor.desktop == desktop, onClick = { editor.desktop = desktop })
                Text(label)
            }
        }
    }
    Choice("Browser", editor.browser.label, UaBrowser.entries, !editor.byHand, { it.label }, { true }) { editor.pick(it) }
    Choice("System", editor.system.label, UaSystem.entries, !editor.byHand, { it.label }, { it.supports(editor.browser) }) { editor.system = it }

    val preset = editor.preset
    val built = UserAgents.stringFor(preset) ?: engineString.takeIf { preset == current }
    val shown = if (editor.byHand) editor.typed else built
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        TextField(
            value = shown ?: "Built by the engine: it is shown here once this choice is applied.",
            onValueChange = { editor.typed = it },
            readOnly = !editor.byHand,
            isError = editor.byHand && editor.choice == null,
            label = { Text("User agent string") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("user agent", shown))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            },
            enabled = !shown.isNullOrBlank(),
        ) { CopyIcon() }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { toggleByHand(editor, built) },
    ) {
        Checkbox(checked = editor.byHand, onCheckedChange = { toggleByHand(editor, built) })
        Text("Edit by hand")
    }
}

private fun toggleByHand(editor: UaEditor, built: String?) {
    // Typing starts from the string that was on show.
    if (!editor.byHand && built != null) editor.typed = built
    editor.byHand = !editor.byHand
}

/** A labelled drop-down. Entries that [allowed] refuses are greyed out. */
@Composable
private fun <T> Choice(
    title: String,
    selected: String,
    entries: List<T>,
    enabled: Boolean,
    label: (T) -> String,
    allowed: (T) -> Boolean,
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.width(80.dp))
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.width(180.dp)) { Text("$selected  \u25be") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (entry in entries) {
                    DropdownMenuItem(text = { Text(label(entry)) }, enabled = allowed(entry), onClick = { open = false; onPick(entry) })
                }
            }
        }
    }
}

@Composable
private fun SiteField(value: String, onValue: (String) -> Unit, error: String?, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text("Site (its subdomains too)") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = modifier,
    )
}

/**
 * Picks the user agent of the current tab. "Remember" keeps the choice for a site and its subdomains (every
 * tab, every visit); the site is the page's host and can be edited, for example to the whole domain. It is
 * not offered in private tabs, since that would leave the site on disk.
 */
@Composable
fun UserAgentDialog(
    current: UaChoice,
    /** The string the tab sends now, as the engine reports it (null while unknown). */
    currentUserAgent: String?,
    /** The page's host, null if the page is not a web page. */
    host: String?,
    /** The remembered site that applies to the page, if any. */
    remembered: String?,
    canRemember: Boolean,
    /** [site] is the one to remember the choice for, null for none. */
    onApply: (choice: UaChoice, site: String?) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val editor = remember { UaEditor(current) }
    var keep by remember { mutableStateOf(remembered != null) }
    var site by remember { mutableStateOf(remembered ?: host.orEmpty()) }
    val showRemember = canRemember && host != null
    val normalized = SiteUserAgents.normalizeSite(site)
    val siteError = when {
        !showRemember || !keep -> null
        normalized == null -> "Not a site name"
        !SiteUserAgents.covers(normalized, host!!) -> "This does not cover $host"
        else -> null
    }
    val choice = editor.choice

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("User agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                UaPicker(editor, current, currentUserAgent)
                if (showRemember) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = keep, onCheckedChange = { keep = it })
                        Text("Remember for", modifier = Modifier.clickable { keep = !keep }.padding(end = 8.dp))
                        SiteField(site, { site = it; keep = true }, siteError, Modifier.weight(1f))
                    }
                }
                Text(
                    text = "The page reloads. The engine stays the same whatever the string says: pretending can fix sites that refuse " +
                        "this browser, and can make sites that check more closely suspicious of it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onManage) { Text("Remembered sites\u2026") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { choice?.let { onApply(it, normalized.takeIf { showRemember && keep }) } },
                enabled = choice != null && siteError == null,
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Every remembered site, to change or delete. Open pages follow at their next load. */
@Composable
fun RememberedSitesDialog(
    rules: SiteUserAgents,
    onSave: (old: String, new: String, choice: UaChoice) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<String?>(null) }
    val edited = editing?.let { name -> rules[name]?.let { name to it } }
    if (edited == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Remembered sites") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (rules.size == 0) Text("No site is remembered.")
                    for ((name, choice) in rules.entries()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge)
                                Text(UserAgents.summary(choice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { editing = name }) { Text("Edit") }
                            TextButton(onClick = { onDelete(name) }) { Text("Delete") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
    } else {
        val (name, original) = edited
        val editor = remember(name) { UaEditor(original) }
        var site by remember(name) { mutableStateOf(name) }
        // An unchanged name is always accepted, whatever it was saved as.
        val normalized = if (site == name) name else SiteUserAgents.normalizeSite(site)
        val taken = normalized != null && normalized != name && rules[normalized] != null
        val choice = editor.choice
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit remembered site") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SiteField(
                        site, { site = it },
                        if (normalized == null) "Not a site name" else if (taken) "Already in the list" else null,
                        Modifier.fillMaxWidth(),
                    )
                    UaPicker(editor, original, engineString = null)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { if (normalized != null && choice != null) { onSave(name, normalized, choice); editing = null } },
                    enabled = normalized != null && !taken && choice != null,
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
