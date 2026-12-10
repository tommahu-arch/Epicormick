/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.epicormick.browser.bookmarks.FolderIcon

/**
 * Chooses the icon of a ribbon folder: the plain folder, a PNG or SVG picture from a file, or an icon of an
 * installed icon pack. [onPick] gets the icon key (null = plain folder).
 */
@Composable
fun FolderIconDialog(folderTitle: String, current: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val icons = LocalFolderIcons.current ?: return
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var pack by remember { mutableStateOf<IconPack?>(null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { icons.import(uri).fold(onSuccess = onPick, onFailure = { error = it.message }) }
    }
    val packs by produceState<List<IconPack>?>(null) { value = withContext(Dispatchers.IO) { icons.packs() } }

    pack?.let { chosen ->
        PackIconsDialog(
            icons = icons,
            pack = chosen,
            onPick = { name -> onPick(FolderIcon.Pack(chosen.packageName, name).key) },
            onDismiss = { pack = null },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Icon of “$folderTitle”") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    FolderIconView(current, MaterialTheme.colorScheme.primary, Modifier.size(40.dp))
                    Text(
                        when (FolderIcon.parse(current)) {
                            null -> "Plain folder icon"
                            is FolderIcon.Pack -> "From an icon pack"
                            is FolderIcon.Picture -> "Imported picture"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { error = null; pickFile.launch(arrayOf("image/png", "image/svg+xml")) }) {
                        Text("Import PNG or SVG…")
                    }
                    if (current != null) TextButton(onClick = { onPick(null) }) { Text("Plain folder") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text(
                    "Imported pictures show on this device only. Icon pack icons show on every synced device that has the same pack.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Icon packs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                when {
                    packs == null -> Text("Looking…", style = MaterialTheme.typography.bodyMedium)
                    packs!!.isEmpty() -> Text(
                        "No icon pack installed. Icon packs made for launchers (Nova, Lawnchair and others) show up here.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    else -> for (p in packs!!) {
                        Text(
                            p.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { pack = p }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** The icons of one pack, with a search by name. Previews are drawn as they scroll into view and not kept. */
@Composable
private fun PackIconsDialog(icons: FolderIcons, pack: IconPack, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val names by produceState<List<String>?>(null, pack) { value = withContext(Dispatchers.IO) { icons.iconsOf(pack.packageName) } }
    var query by remember { mutableStateOf("") }
    val shown = remember(names, query) {
        val words = query.trim().lowercase().replace(' ', '_')
        names?.filter { words.isEmpty() || words in it }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pack.label) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search icons") },
                    placeholder = { Text("folder, work, music…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    shown == null -> Text("Reading the pack…", modifier = Modifier.padding(top = 8.dp))
                    shown.isEmpty() -> Text(
                        if (names.isNullOrEmpty()) "This pack lists no icons." else "No icon matches.",
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    else -> {
                        Text(
                            "${shown.size} icons",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(56.dp),
                            modifier = Modifier.heightIn(max = 420.dp).padding(top = 4.dp),
                        ) {
                            items(shown, key = { it }) { name ->
                                PackIconCell(icons, pack.packageName, name) { onPick(name) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Back") } },
    )
}

@Composable
private fun PackIconCell(icons: FolderIcons, packageName: String, name: String, onClick: () -> Unit) {
    val preview by produceState<ImageBitmap?>(null, packageName, name) {
        value = withContext(Dispatchers.IO) { icons.preview(packageName, name)?.asImageBitmap() }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(4.dp)
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = name.replace('_', ' ') },
    ) {
        preview?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.size(40.dp)) }
    }
}
