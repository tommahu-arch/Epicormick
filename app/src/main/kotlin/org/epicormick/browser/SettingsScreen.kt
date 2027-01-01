/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The settings page. */
@Composable
fun SettingsScreen(store: SettingsStore, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val settings by store.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val syncFolder = (context.applicationContext as EpicormickApp).sync.status.collectAsStateWithLifecycle().value.folder

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            // Keep the right to write there across restarts, and give up the one for the folder we leave.
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            settings.downloadFolder?.let { old ->
                if (old != uri.toString() && old != syncFolder) {
                    try { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) } catch (_: SecurityException) {}
                }
            }
            store.setDownloadFolder(uri.toString())
        }
    }

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }

        Section("Search engine, standard tabs")
        for (engine in SearchEngine.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { store.setSearchEngine(engine) },
            ) {
                RadioButton(selected = settings.searchEngine == engine, onClick = { store.setSearchEngine(engine) })
                Text(engine.label)
            }
        }
        Section("Search engine, private tabs")
        for (engine in SearchEngine.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { store.setPrivateSearchEngine(engine) },
            ) {
                RadioButton(selected = settings.privateSearchEngine == engine, onClick = { store.setPrivateSearchEngine(engine) })
                Text(engine.label)
            }
        }
        Text(
            "The icon at the left of the address bar switches the engine for that tab.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Section("Start page")
        Text(
            "Shown at first start and when you close your last tab. The + button always opens the bookmarks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (page in StartPage.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { store.setStartPage(page) },
            ) {
                RadioButton(selected = settings.startPage == page, onClick = { store.setStartPage(page) })
                Text(page.label)
            }
        }
        if (settings.startPage == StartPage.Custom) {
            var address by remember(settings.customStartPage) { mutableStateOf(settings.customStartPage) }
            val invalid = address.isNotBlank() && pageAddress(address) == null
            androidx.compose.material3.OutlinedTextField(
                value = address,
                onValueChange = { address = it; store.setCustomStartPage(it) },
                label = { Text("Address of the page") },
                placeholder = { Text("https://example.org") },
                singleLine = true,
                isError = invalid,
                supportingText = {
                    if (invalid) Text("Not a web address. The bookmarks are shown until it is.")
                    else if (address.isBlank()) Text("Type an address. The bookmarks are shown until you do.")
                },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp),
            )
        }

        Section("Colours")
        ColorSettings(settings, store)

        Section("Default browser")
        var resumed by remember { mutableStateOf(0) }
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resumed++ }
        val current = remember(resumed) { defaultBrowserLabel(context) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().clickable { openDefaultAppsSettings(context) }.padding(vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Browser app: $current", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Opens Android's default apps settings, where you pick the app that opens web links from other apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.OutlinedButton(onClick = { openDefaultAppsSettings(context) }) { Text("Change") }
        }

        Section("Tracking protection")
        Text(
            "Firefox's Enhanced Tracking Protection. Strict blocks more (fingerprinters, email trackers, more cookies) but can break some sites. Open pages need a reload.",
            style = MaterialTheme.typography.bodySmall,
        )
        for (level in org.epicormick.browser.engine.TrackingProtection.entries) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { store.setTrackingProtection(level) },
            ) {
                RadioButton(selected = settings.trackingProtection == level, onClick = { store.setTrackingProtection(level) })
                Text(level.name)
            }
        }

        Section("Cookies and site data")
        CookieSettings(settings.cookiePolicy, store::setCookiePolicy)

        Section("Certificates")
        CertificateSettings(settings.trustDeviceCertificates, store::setTrustDeviceCertificates)

        Section("Tab search")
        SwitchRow(
            title = "Search inside pages",
            description = "The magnifier in the tab tree also finds tabs by the text of their page, loaded or not. The text of each open tab's page is kept on this device until the tab closes; never for private tabs. Turning this off deletes it.",
            checked = settings.keepPageText,
            onChange = store::setKeepPageText,
        )

        Section("Websites")
        TextSizeSetting(settings.textSize, store::setTextSize)
        SwitchRow(
            title = "Request desktop sites",
            description = "New tabs ask for the desktop version of a site (on by default on tablets, off on phones). Some sites show an app promotion instead of the login page on the mobile version. Each tab can pick another user agent in the \u22ee menu.",
            checked = settings.desktopSite,
            onChange = store::setDesktopSite,
        )

        Section("Downloads")
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text("Save files to", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = folderLabel(settings.downloadFolder?.let { folderIdOf(it) }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = { pickFolder.launch(null) }) { Text("Choose folder…") }
                if (settings.downloadFolder != null) {
                    TextButton(onClick = {
                        settings.downloadFolder?.takeIf { it != syncFolder }?.let { old ->
                            try {
                                context.contentResolver.releasePersistableUriPermission(
                                    Uri.parse(old),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            } catch (_: SecurityException) {}
                        }
                        store.setDownloadFolder(null)
                    }) { Text("Use Downloads") }
                }
            }
        }
        SwitchRow(
            title = "Ask before downloading",
            description = "Ask first when a page starts a download on its own. A link you choose to save never asks.",
            checked = settings.askBeforeDownload,
            onChange = store::setAskBeforeDownload,
        )

        val mayInstall = remember(resumed) { context.packageManager.canRequestPackageInstalls() }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().clickable { openInstallSettings(context) }.padding(vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Install apps (APK files): ${if (mayInstall) "allowed" else "not allowed"}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Lets a downloaded APK be installed when you open it from Downloads. Android asks you to confirm each installation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.OutlinedButton(onClick = { openInstallSettings(context) }) { Text("Change") }
        }

        Section("Sync")
        SyncSettings(settings.downloadFolder)

        Section("Private tabs")
        SwitchRow(
            title = "Require fingerprint or screen lock",
            description = "Ask before the private tabs are shown. They are hidden whenever the app goes to the background.",
            checked = settings.requirePrivateLock,
            onChange = store::setRequirePrivateLock,
        )
    }
}

private fun folderIdOf(treeUri: String): String? =
    try { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)) } catch (_: IllegalArgumentException) { null }

@Composable
private fun Section(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}


/** The app that opens an https link without asking, or a note when none is chosen. */
private fun defaultBrowserLabel(context: android.content.Context): String {
    val pm = context.packageManager
    val info = pm.resolveActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
        android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
    )?.activityInfo ?: return "none chosen"
    // "android" is the system's own chooser: no default has been picked.
    if (info.packageName == "android") return "none chosen"
    return info.applicationInfo.loadLabel(pm).toString()
}

private fun openDefaultAppsSettings(context: android.content.Context) {
    val intents = listOf(
        Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }
}

/** Android's "Install unknown apps" page for Epicormick: only the user can allow it there. */
private fun openInstallSettings(context: android.content.Context) {
    val intent = Intent(
        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    )
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
    }
}

/** Text size on web pages: follow Android's font size, or a size of its own, with a sample line. */
@Composable
private fun TextSizeSetting(size: Int?, onChange: (Int?) -> Unit) {
    val system = (androidx.compose.ui.platform.LocalConfiguration.current.fontScale * 100).toInt()
    SwitchRow(
        title = "Text size follows Android",
        description = "Web pages use Android's font size ($system%). Turn off to choose another size for pages only. Pinch zoom works on every page.",
        checked = size == null,
        onChange = { follow -> onChange(if (follow) null else TEXT_SIZES.minBy { kotlin.math.abs(it - system) }) },
    )
    if (size != null) {
        val index = TEXT_SIZES.indexOf(size)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text("Text size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            androidx.compose.material3.OutlinedButton(onClick = { onChange(TEXT_SIZES[index - 1]) }, enabled = index > 0) { Text("A\u2212") }
            Text("$size%", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp))
            androidx.compose.material3.OutlinedButton(onClick = { onChange(TEXT_SIZES[index + 1]) }, enabled = index < TEXT_SIZES.lastIndex) { Text("A+") }
        }
        Text(
            "The quick brown fox jumps over the lazy dog.",
            fontSize = MaterialTheme.typography.bodyLarge.fontSize * (size / 100f),
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}
