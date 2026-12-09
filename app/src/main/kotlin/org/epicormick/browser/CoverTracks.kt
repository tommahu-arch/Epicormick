/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.epicormick.browser.engine.CookiePolicy
import org.epicormick.browser.privacy.ClearChoice
import org.epicormick.browser.privacy.ClearRange
import org.epicormick.browser.privacy.SiteData
import org.epicormick.browser.privacy.SiteDataTargets

/**
 * "Cover your tracks", from the ⋮ menu: the current site's cookies and data (when a web page is shown), then
 * "Clear browsing data". Starts from what was cleared last time.
 */
@Composable
fun CoverTracksDialog(url: String, settings: SettingsStore, onReload: () -> Unit, onDismiss: () -> Unit) {
    val cleaner = LocalTrackCleaner.current
    val context = LocalContext.current
    var choice by remember { mutableStateOf(settings.clearChoice()) }
    val pageTargets = remember(url) { SiteDataTargets.forUrl(url) }
    // A site picked with the magnifier, shown instead of the page's own.
    var picked by remember { mutableStateOf<SiteDataTargets?>(null) }
    var searching by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cover your tracks") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val shown = picked ?: pageTargets
                if (searching) {
                    SiteSearch(
                        onPick = { site -> picked = SiteDataTargets.forSite(site).takeIf { site != pageTargets?.site }; searching = false },
                        onClose = { searching = false },
                    )
                } else {
                    SiteDataControls(
                        targets = shown,
                        onCleared = { if (shown == pageTargets) onReload() },
                        onSearch = { searching = true },
                    )
                    if (picked != null && pageTargets != null) {
                        TextButton(onClick = { picked = null }) { Text("Back to ${pageTargets.site}") }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Clear browsing data", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    for (range in ClearRange.entries) {
                        FilterChip(
                            selected = choice.range == range,
                            onClick = { choice = choice.copy(range = range) },
                            label = { Text(range.label) },
                        )
                    }
                }
                val (pages, closed) = remember(choice.range) {
                    val since = choice.range.since(System.currentTimeMillis())
                    cleaner.historyCount(since) to cleaner.closedTabsCount(since)
                }
                CheckRow("Browsing history", plural(pages, "page") + ", and the page text kept for the tab search", choice.history) { choice = choice.copy(history = it) }
                CheckRow("Recently closed tabs", plural(closed, "tab"), choice.closedTabs) { choice = choice.copy(closedTabs = it) }
                CheckRow("Download list", "The downloaded files stay", choice.downloads) { choice = choice.copy(downloads = it) }
                CheckRow("Cookies and site data", "Signs you out of most sites", choice.cookies) { choice = choice.copy(cookies = it) }
                CheckRow("Cached images and files", "Pages load a little slower at first", choice.cache) { choice = choice.copy(cache = it) }
                CheckRow("Site permissions", "Your answers for each site; the defaults stay", choice.permissions) {
                    choice = choice.copy(permissions = it)
                }
                if (choice.engineIgnoresRange) {
                    Text(
                        "Cookies, cache and permissions are cleared for all time: the engine cannot clear them by date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    "Open tabs stay open.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = choice.anything,
                onClick = {
                    settings.setClearChoice(choice)
                    cleaner.clear(choice) { ok ->
                        Toast.makeText(context, if (ok) "Browsing data cleared" else "Some data could not be cleared", Toast.LENGTH_SHORT).show()
                    }
                    onDismiss()
                },
            ) { Text("Clear") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The page's site controls, for the page information under the lock (no search there). */
@Composable
fun SiteDataControls(url: String, onReload: () -> Unit) {
    val targets = SiteDataTargets.forUrl(url) ?: return
    SiteDataControls(targets, onCleared = onReload, onSearch = null)
}

/**
 * One site's cookies and data: clear them now (after a confirmation), and whether to clear them whenever the
 * app closes. With [onSearch], a magnifier picks another site; with no [targets], it is the only way to pick one.
 */
@Composable
private fun SiteDataControls(targets: SiteDataTargets?, onCleared: () -> Unit, onSearch: (() -> Unit)?) {
    val cleaner = LocalTrackCleaner.current
    val context = LocalContext.current
    val exitSites by cleaner.exitSites.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Cookies and site data",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (onSearch != null) IconButton(onClick = onSearch) { Icon(Icons.Default.Search, contentDescription = "Find a site") }
        }
        if (targets == null) {
            Text(
                "Use the magnifier to find a site.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            "${targets.site}, with its subdomains",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { confirm = true }, modifier = Modifier.padding(top = 4.dp)) { Text("Clear this site's data") }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().clickable { toggleExit(cleaner, targets.site) }.padding(vertical = 4.dp),
        ) {
            Text("Clear when Epicormick closes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = targets.site in exitSites, onCheckedChange = { toggleExit(cleaner, targets.site) })
        }
    }
    if (confirm && targets != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear ${targets.site}?") },
            text = { Text("Its cookies, stored data and cache are deleted. You will be signed out of it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    cleaner.clearSite(targets) { ok ->
                        if (ok) onCleared()
                        Toast.makeText(context, if (ok) "${targets.site} cleared" else "Could not clear ${targets.site}", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

/**
 * Finds a site among those in the history and the clear-on-exit list, or takes the one typed. The engine
 * cannot say which sites hold data, so a site listed may hold none, and one that only stored data in the
 * background (a tracker) is not listed, though it can still be typed.
 */
@Composable
private fun SiteSearch(onPick: (String) -> Unit, onClose: () -> Unit) {
    val cleaner = LocalTrackCleaner.current
    val exitSites by cleaner.exitSites.collectAsStateWithLifecycle()
    // Off the main thread: a long history takes a moment to go through.
    val known by produceState<List<String>?>(null) { value = withContext(Dispatchers.Default) { cleaner.knownSites() } }
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val results = remember(known, query) { known?.let { SiteData.searchSites(it, query, limit = 30) } }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Find a site") },
                placeholder = { Text("example.com") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { results?.firstOrNull()?.let(onPick) }),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close the search") }
        }
        Text(
            "Sites from your history. A site that only stored data in the background is not listed: type its name.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        when {
            results == null -> Text("Reading the history\u2026", style = MaterialTheme.typography.bodyMedium)
            results.isEmpty() -> Text(
                if (query.isBlank()) "No sites in the history." else "No site matches.",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> for (site in results) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(site) }.padding(vertical = 10.dp),
                ) {
                    Text(site, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (site in exitSites) {
                        Text("cleared on exit", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun toggleExit(cleaner: TrackCleaner, site: String) {
    if (site in cleaner.exitSites.value) cleaner.removeExitSite(site) else cleaner.addExitSite(site)
}

/** Settings: which cookies sites may keep, and the sites cleared when the app closes. */
@Composable
fun CookieSettings(policy: CookiePolicy, onPolicy: (CookiePolicy) -> Unit) {
    Text(
        "Which cookies sites may keep. Open pages need a reload.",
        style = MaterialTheme.typography.bodySmall,
    )
    for (option in CookiePolicy.entries) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { onPolicy(option) }.padding(vertical = 2.dp),
        ) {
            RadioButton(selected = policy == option, onClick = { onPolicy(option) })
            Column {
                Text(cookiePolicyTitle(option), style = MaterialTheme.typography.bodyLarge)
                Text(cookiePolicyText(option), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    val cleaner = LocalTrackCleaner.current
    val sites by cleaner.exitSites.collectAsStateWithLifecycle()
    Text("Clear when Epicormick closes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
    Text(
        "These sites' cookies and data are deleted when you exit (⋮ > Exit, or back from the last tab), " +
            "or at the next start if the app was closed another way.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (sites.size == 0) {
        Text("No sites yet.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
    }
    for (site in sites.sorted()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(site, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { cleaner.removeExitSite(site) }) { Icon(Icons.Default.Close, contentDescription = "Remove $site") }
        }
    }
    var typed by remember { mutableStateOf("") }
    val site = SiteData.parseSite(typed)
    val add = { if (site != null) { cleaner.addExitSite(site); typed = "" } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Add a site") },
            placeholder = { Text("example.com") },
            singleLine = true,
            isError = typed.isNotBlank() && site == null,
            supportingText = { if (typed.isNotBlank()) Text(site?.let { "Adds $it" } ?: "Not a site") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = add, enabled = site != null) { Text("Add") }
    }
}

private fun cookiePolicyTitle(policy: CookiePolicy) = when (policy) {
    CookiePolicy.CrossSiteIsolated -> "Keep cross-site cookies apart"
    CookiePolicy.NoCrossSite -> "Block cross-site cookies"
    CookiePolicy.None -> "Block all cookies"
}

private fun cookiePolicyText(policy: CookiePolicy) = when (policy) {
    CookiePolicy.CrossSiteIsolated -> "Default. Cookies are allowed, but each site gets its own jar, so trackers cannot follow you between sites."
    CookiePolicy.NoCrossSite -> "Only the site in the address bar may keep cookies. Some sign-ins and embedded videos can break."
    CookiePolicy.None -> "No site may keep cookies. You cannot stay signed in anywhere."
}

@Composable
private fun CheckRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
