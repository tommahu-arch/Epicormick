/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.Item

private const val TOP = "\u0000top"

private data class Choice(val id: String, val label: String, val depth: Int)

/**
 * Asks where something goes: a list of every folder, indented by level. With [name] set it also asks for
 * a name (saving a bookmark). [excluded] and everything inside it are not offered (a folder being moved
 * cannot go into itself); [allowTop] adds "Top level" (the ribbon), which only folders may use.
 * With [onCreateFolder] the dialog can make a new folder (inside the selected one, or at the top level)
 * and selects it; the function returns the new folder's id.
 * [onConfirm] gets the chosen folder (null = top level) and the name.
 */
@Composable
fun FolderPickerDialog(
    tree: BookmarkTree,
    title: String,
    confirmLabel: String,
    initialFolder: String?,
    name: String? = null,
    excluded: String? = null,
    allowTop: Boolean = false,
    onCreateFolder: ((parentId: String?, name: String) -> String)? = null,
    onConfirm: (folderId: String?, name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val choices = remember(tree, excluded, allowTop) {
        val skip = excluded?.let { tree.descendants(it).toSet() + it }.orEmpty()
        buildList {
            if (allowTop) add(Choice(TOP, "Top level (ribbon)", 0))
            fun walk(parent: String?, depth: Int) {
                for (f in tree.children(parent)) {
                    if (f !is Item.Folder || f.id in skip) continue
                    add(Choice(f.id, f.title, depth))
                    walk(f.id, depth + 1)
                }
            }
            walk(null, 0)
        }
    }
    var selected by remember {
        mutableStateOf((initialFolder ?: TOP).takeIf { id -> choices.any { it.id == id } } ?: choices.firstOrNull()?.id)
    }
    var text by remember { mutableStateOf(name.orEmpty()) }
    // null = not asking; otherwise the parent for the new folder (TOP = on the ribbon)
    var creatingIn by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (name != null) {
                    TextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Name") })
                    Text("Folder", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(choices, key = { it.id }) { c ->
                        Text(
                            text = c.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (c.id == selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (c.id == selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { selected = c.id }
                                .padding(start = 12.dp + 16.dp * c.depth, end = 12.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
                if (onCreateFolder != null) {
                    val selectedLabel = choices.firstOrNull { it.id == selected }?.label
                    Row(modifier = Modifier.padding(top = 8.dp)) {
                        TextButton(
                            onClick = { creatingIn = selected ?: TOP },
                            enabled = selected != null,
                        ) { Text(if (selectedLabel != null && selected != TOP) "New folder in \u201C$selectedLabel\u201D" else "New top-level folder") }
                        if (selected != TOP && selected != null) {
                            TextButton(onClick = { creatingIn = TOP }) { Text("New top-level folder") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { selected?.let { onConfirm(it.takeIf { id -> id != TOP }, text) } },
                enabled = selected != null && (name == null || text.isNotBlank()),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    creatingIn?.let { parent ->
        NameDialog(
            title = "New folder",
            initial = "",
            onDismiss = { creatingIn = null },
            onConfirm = { folderName ->
                selected = onCreateFolder?.invoke(parent.takeIf { it != TOP }, folderName) ?: selected
                creatingIn = null
            },
        )
    }
}
