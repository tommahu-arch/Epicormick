/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.epicormick.browser.bookmarks.Item

/**
 * The speed dial: a ribbon of top-level folders and, below it, a grid of the open folder's folders and
 * bookmarks. Inside a subfolder the first cell is ".." (up one level). Long-press an entry for its menu.
 */
@Composable
fun SpeedDial(
    manager: BookmarkManager,
    favicons: FaviconStore,
    onOpen: (String) -> Unit,
    /** What is searched for in all folders; null when the search is closed. Held by the caller, for Back. */
    query: String?,
    onQuery: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tree by manager.tree.collectAsStateWithLifecycle()
    var folderId by rememberSaveable { mutableStateOf(ROOT_ID) }
    // A folder that was removed (or is not there any more) falls back to the Bookmarks folder.
    val folder = tree[folderId] as? Item.Folder ?: tree[ROOT_ID] as Item.Folder
    val ribbonId = tree.ribbonFolderOf(folder.id) ?: ROOT_ID

    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var iconFor by remember { mutableStateOf<String?>(null) } // a ribbon folder whose icon is being chosen
    var newFolderIn by remember { mutableStateOf<String?>(null) } // "" = on the ribbon
    val newFolderTop = "\u0000ribbon"

    // Drag to reorder: long-press and move. Long-press without moving opens the menu instead.
    val treeNow by rememberUpdatedState(tree)
    val folderNow by rememberUpdatedState(folder)
    val ribbonState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragCenter by remember { mutableStateOf(Offset.Zero) } // in the list's own coordinates
    var dragOnRibbon by remember { mutableStateOf(false) }

    fun ribbonCenterX(id: String): Float? =
        ribbonState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }?.let { it.offset + it.size / 2f }

    fun gridCenter(id: String): Offset? =
        gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
            ?.let { Offset(it.offset.x + it.size.width / 2f, it.offset.y + it.size.height / 2f) }

    /** Moves the dragged chip past a neighbour once its centre has crossed that neighbour's centre. */
    fun reorderRibbon(id: String) {
        val ids = treeNow.ribbon().map { it.id }
        val i = ids.indexOf(id)
        val next = ids.getOrNull(i + 1)?.let(::ribbonCenterX)
        val prev = ids.getOrNull(i - 1)?.takeIf { it != ROOT_ID }?.let(::ribbonCenterX)
        if (next != null && dragCenter.x > next) manager.move(id, null, i + 1)
        else if (prev != null && dragCenter.x < prev) manager.move(id, null, i - 1)
    }

    /** Moves the dragged entry to the slot of the grid cell under its centre. */
    fun reorderGrid(id: String) {
        val siblings = treeNow.children(folderNow.id).map { it.id }
        val over = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
            info.key != id && info.key in siblings &&
                Rect(info.offset.toOffset(), info.size.toSize()).contains(dragCenter)
        }?.key as? String ?: return
        manager.move(id, folderNow.id, siblings.indexOf(over))
    }

    /** Gestures for one entry: tap, long-press-and-drag, long-press-and-release for the menu. */
    fun gestures(id: String, onTap: () -> Unit, onRibbon: Boolean, canDrag: Boolean = true): Modifier =
        Modifier.dialGestures(
            key = id,
            onTap = onTap,
            canDrag = canDrag,
            onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                dragOnRibbon = onRibbon
                val c = if (onRibbon) ribbonCenterX(id)?.let { Offset(it, 0f) } else gridCenter(id)
                if (c != null) { dragCenter = c; dragId = id }
            },
            onDragBy = { delta ->
                dragCenter += if (onRibbon) Offset(delta.x, 0f) else delta
                if (onRibbon) reorderRibbon(id) else reorderGrid(id)
            },
            onRelease = { moved ->
                dragId = null
                if (!moved) menuFor = id
            },
            onCancel = { dragId = null },
            onMenu = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menuFor = id
            },
        )

    /** Lifts the dragged entry and keeps it under the finger while the list re-lays out around it. */
    fun lift(id: String, onRibbon: Boolean): Modifier {
        if (dragId != id) return Modifier
        return Modifier.zIndex(1f).graphicsLayer {
            if (onRibbon) {
                translationX = dragCenter.x - (ribbonCenterX(id) ?: dragCenter.x)
            } else {
                val c = gridCenter(id) ?: dragCenter
                translationX = dragCenter.x - c.x
                translationY = dragCenter.y - c.y
            }
            alpha = 0.85f
            scaleX = 1.05f
            scaleY = 1.05f
        }
    }

    // Long-press on the backdrop (not on an entry): where its menu opens, in the grid's coordinates.
    var backdropMenuAt by remember { mutableStateOf<Offset?>(null) }
    Box(modifier) {
    DialBackdropView(MaterialTheme.colorScheme.background, Modifier.matchParentSize())
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SearchRow(query, onQuery)
        if (query != null && query.isNotBlank()) {
            SearchResults(
                tree = tree,
                results = tree.search(query),
                favicons = favicons,
                onOpen = { item ->
                    when (item) {
                        is Item.Bookmark -> onOpen(item.url)
                        is Item.Folder -> folderId = item.id
                    }
                    onQuery(null)
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            return@Column
        }
        LazyRow(
            state = ribbonState,
            userScrollEnabled = dragId == null,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        ) {
            items(tree.ribbon(), key = { it.id }) { f ->
                Box(modifier = lift(f.id, onRibbon = true)) {
                    RibbonTab(
                        label = f.title,
                        icon = f.icon,
                        selected = f.id == ribbonId,
                        // The Bookmarks folder stays first: its long press only opens the menu.
                        gestures = gestures(f.id, onTap = { folderId = f.id }, onRibbon = true, canDrag = f.id != ROOT_ID),
                    )
                    ItemMenu(
                        open = menuFor == f.id,
                        onDismiss = { menuFor = null },
                        onRename = { renaming = f.id },
                        onMove = { moving = f.id },
                        onRemove = { removing = f.id },
                        onIcon = { iconFor = f.id },
                        fixed = f.id == ROOT_ID,
                    )
                }
            }
            item(key = "+") { AddChip(onClick = { newFolderIn = newFolderTop }) }
        }

        val children = tree.children(folder.id)
        Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyVerticalGrid(
            state = gridState,
            userScrollEnabled = dragId == null,
            columns = GridCells.Adaptive(88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                // Only watches: consuming anything here would take the taps away from the entries.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    val at = press.position
                    // Entries have their own menu: only empty space opens the backdrop's.
                    val onEntry = gridState.layoutInfo.visibleItemsInfo.any { item ->
                        at.x >= item.offset.x && at.x < item.offset.x + item.size.width &&
                            at.y >= item.offset.y && at.y < item.offset.y + item.size.height
                    }
                    if (!onEntry) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        backdropMenuAt = at
                    }
                }
            },
        ) {
            folder.parentId?.let { up ->
                item(key = "..") {
                    Tile(label = "..", gestures = Modifier.clickable { folderId = up }) { FolderGlyph(Modifier.size(32.dp)) }
                }
            }
            items(children, key = { it.id }) { child ->
                Box(modifier = lift(child.id, onRibbon = false)) {
                    when (child) {
                        is Item.Folder -> Tile(
                            label = child.title,
                            gestures = gestures(child.id, onTap = { folderId = child.id }, onRibbon = false),
                        ) { FolderIconView(child.icon, MaterialTheme.colorScheme.primary, Modifier.size(32.dp)) }
                        is Item.Bookmark -> {
                            LaunchedEffect(child.url) { favicons.request(child.url) }
                            Tile(
                                label = child.title,
                                gestures = gestures(child.id, onTap = { onOpen(child.url) }, onRibbon = false),
                            ) { Favicon(favicons, child) }
                        }
                    }
                    ItemMenu(
                        open = menuFor == child.id,
                        onDismiss = { menuFor = null },
                        renameLabel = if (child is Item.Bookmark) "Edit" else "Rename",
                        onRename = { renaming = child.id },
                        onMove = { moving = child.id },
                        onRemove = { removing = child.id },
                    )
                }
            }
            item(key = "+") {
                Tile(label = "New folder", gestures = Modifier.clickable { newFolderIn = folder.id }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(28.dp))
                }
            }
        }
        backdropMenuAt?.let { at -> BackdropMenu(at) { backdropMenuAt = null } }
        }
    }
    }

    newFolderIn?.let { parent ->
        NameDialog(
            title = "New folder",
            initial = "",
            onDismiss = { newFolderIn = null },
            onConfirm = { name ->
                val id = manager.addFolder(parent.takeIf { it != newFolderTop }, name)
                if (parent == newFolderTop) folderId = id
                newFolderIn = null
            },
        )
    }
    renaming?.let { id ->
        val item = tree[id]
        if (item is Item.Bookmark) {
            BookmarkDialog(
                bookmark = item,
                onDismiss = { renaming = null },
                onConfirm = { title, address -> manager.edit(id, title, address); renaming = null },
            )
        } else {
            NameDialog(
                title = "Rename",
                initial = item?.title.orEmpty(),
                onDismiss = { renaming = null },
                onConfirm = { manager.rename(id, it); renaming = null },
            )
        }
    }
    moving?.let { id ->
        val item = tree[id]
        if (item == null) {
            moving = null
        } else {
            FolderPickerDialog(
                tree = tree,
                title = "Move \u201C${item.title}\u201D to",
                confirmLabel = "Move",
                initialFolder = item.parentId,
                excluded = id.takeIf { item is Item.Folder },
                allowTop = item is Item.Folder,
                onCreateFolder = { parent, folderName -> manager.addFolder(parent, folderName) },
                onConfirm = { folderId, _ ->
                    manager.move(id, folderId, Int.MAX_VALUE)
                    moving = null
                },
                onDismiss = { moving = null },
            )
        }
    }
    iconFor?.let { id ->
        val item = tree[id] as? Item.Folder
        if (item == null) {
            iconFor = null
        } else {
            FolderIconDialog(
                folderTitle = item.title,
                current = item.icon,
                onPick = { key -> manager.setIcon(id, key); iconFor = null },
                onDismiss = { iconFor = null },
            )
        }
    }
    removing?.let { id ->
        val item = tree[id]
        val count = tree.removalCount(id)
        if (item == null || count == 0) {
            removing = null
        } else {
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text("Remove “${item.title}”?") },
                text = {
                    Text(
                        if (item is Item.Folder && count > 1) {
                            "This folder and the ${count - 1} item${if (count - 1 == 1) "" else "s"} inside it will be removed. This cannot be undone."
                        } else {
                            "This ${if (item is Item.Folder) "empty folder" else "bookmark"} will be removed. This cannot be undone."
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = { manager.remove(id); removing = null }) { Text("Yes") }
                },
                dismissButton = { TextButton(onClick = { removing = null }) { Text("No") } },
            )
        }
    }
}

/** The magnifier above the ribbon; tapping it opens the field that searches every folder. */
@Composable
private fun SearchRow(query: String?, onQuery: (String?) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        if (query == null) {
            IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Search, contentDescription = "Search bookmarks") }
        } else {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            TextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text("Search all folders") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { onQuery(null) }) { Icon(Icons.Default.Close, contentDescription = "Close search") }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
    }
}

/** What the search found, each with the folder it is in. */
@Composable
private fun SearchResults(
    tree: BookmarkTree,
    results: List<Item>,
    favicons: FaviconStore,
    onOpen: (Item) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (results.isEmpty()) {
        Box(modifier) { Text("Nothing found", modifier = Modifier.padding(16.dp)) }
        return
    }
    LazyColumn(modifier) {
        items(results, key = { it.id }) { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpen(item) }.heightIn(min = 56.dp).padding(8.dp),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                    when (item) {
                        is Item.Folder -> FolderGlyph(Modifier.size(28.dp))
                        is Item.Bookmark -> Favicon(favicons, item)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val path = tree.ancestors(item.id).reversed().mapNotNull { tree[it]?.title }.joinToString(" / ")
                    val detail = listOfNotNull(path.ifEmpty { null }, (item as? Item.Bookmark)?.url).joinToString(" \u00b7 ")
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onRemove: () -> Unit,
    renameLabel: String = "Rename",
    /** Ribbon folders: choose their icon. */
    onIcon: (() -> Unit)? = null,
    /** The Bookmarks folder: it cannot be renamed, moved or removed. */
    fixed: Boolean = false,
) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        if (onIcon != null) DropdownMenuItem(text = { Text("Change icon…") }, onClick = { onDismiss(); onIcon() })
        if (!fixed) {
            DropdownMenuItem(text = { Text(renameLabel) }, onClick = { onDismiss(); onRename() })
            DropdownMenuItem(text = { Text("Move…") }, onClick = { onDismiss(); onMove() })
            DropdownMenuItem(text = { Text("Remove") }, onClick = { onDismiss(); onRemove() })
        }
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TextField(value = text, onValueChange = { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BookmarkDialog(bookmark: Item.Bookmark, onDismiss: () -> Unit, onConfirm: (title: String, address: String) -> Unit) {
    var title by remember { mutableStateOf(bookmark.title) }
    var address by remember { mutableStateOf(bookmark.url) }
    val usable = bookmarkAddress(address, bookmark.url) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit bookmark") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(value = title, onValueChange = { title = it }, label = { Text("Name") }, singleLine = true)
                TextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address") },
                    isError = !usable,
                    supportingText = if (usable) null else ({ Text("Not a web address") }),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title, address) }, enabled = usable && title.isNotBlank()) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * A top-level folder on the ribbon: its icon and title, no background. The open one takes the accent colour,
 * with a line of that colour under it.
 */
@Composable
private fun RibbonTab(label: String, icon: String?, selected: Boolean, gestures: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .then(gestures)
            .padding(start = 10.dp, end = 10.dp, top = 6.dp)
            .width(IntrinsicSize.Max),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FolderIconView(icon, color, Modifier.size(22.dp))
            Text(
                label,
                color = color,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(3.dp)
                .background(if (selected) accent else Color.Transparent, RoundedCornerShape(1.5.dp)),
        )
    }
}

@Composable
private fun AddChip(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.Add, contentDescription = "New ribbon folder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A folder's own icon ([key]: an icon pack's or an imported picture, shown in its own colours), or the plain
 * folder drawn in [tint] when it has none or the picture is not on this device.
 */
@Composable
internal fun FolderIconView(key: String?, tint: Color, modifier: Modifier = Modifier) {
    val picture = LocalFolderIcons.current?.iconFor(key)
    if (picture != null) {
        Image(bitmap = picture, contentDescription = null, modifier = modifier)
    } else {
        FolderGlyph(modifier, tint)
    }
}

/** A rounded square with [content] on top and the label inside it at the bottom, as in a launcher. */
@Composable
private fun Tile(label: String, gestures: Modifier, content: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(gestures)
            .padding(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp)) { content() }
        Text(
            text = label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/**
 * Tap, or long-press: [onLongPress] fires when the press is recognised; then moving the finger reports
 * [onDragBy] and lifting it [onRelease] (moved = whether it moved at all). With [canDrag] false a long
 * press opens the menu ([onMenu]) at once.
 */
private fun Modifier.dialGestures(
    key: Any,
    onTap: () -> Unit,
    canDrag: Boolean,
    onLongPress: () -> Unit,
    onDragBy: (Offset) -> Unit,
    onRelease: (moved: Boolean) -> Unit,
    onCancel: () -> Unit,
    onMenu: () -> Unit,
): Modifier = pointerInput(key, canDrag) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val press = awaitLongPressOrCancellation(down.id)
        if (press == null) {
            // Released without a long press: a tap. A scroll or a cancel leaves the pointer down or consumed.
            val c = currentEvent.changes.firstOrNull { it.id == down.id }
            if (c != null && !c.pressed && !c.isConsumed) onTap()
            return@awaitEachGesture
        }
        if (!canDrag) { onMenu(); return@awaitEachGesture }
        onLongPress()
        // Read the events ourselves: drag() gives up when the finger lifts before moving, and that case
        // (long press, then release) is the menu.
        var total = 0f
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == press.id }
            if (change == null) { onCancel(); return@awaitEachGesture }
            if (change.changedToUpIgnoreConsumed()) {
                change.consume()
                onRelease(total > viewConfiguration.touchSlop)
                return@awaitEachGesture
            }
            val delta = change.positionChange()
            if (delta != Offset.Zero) {
                change.consume()
                total += delta.getDistance()
                onDragBy(delta)
            }
        }
    }
}

@Composable
private fun Favicon(favicons: FaviconStore, bookmark: Item.Bookmark) {
    val icon = favicons.iconFor(bookmark.url)
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)))
    } else {
        Text(
            text = tabLabel(TabInfo(bookmark.url, bookmark.title)).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·",
            style = MaterialTheme.typography.headlineMedium,
        )
    }
}

/** The generic folder icon, drawn here so no icon library is needed. */
@Composable
private fun FolderGlyph(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(w * 0.1f)
        drawRoundRect(color, Offset(0f, h * 0.15f), Size(w * 0.45f, h * 0.3f), r)
        drawRoundRect(color, Offset(0f, h * 0.28f), Size(w, h * 0.6f), r)
        drawRoundRect(Color.White.copy(alpha = 0.15f), Offset(0f, h * 0.38f), Size(w, h * 0.5f), r)
    }
}

/** The backdrop's menu, opened by a long press on empty space: the tree, a picture from a file, or nothing. */
@Composable
private fun BackdropMenu(at: Offset, onDismiss: () -> Unit) {
    val store = LocalDialBackdrop.current ?: return
    val current by store.backdrop.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                store.import(uri).onFailure {
                    android.widget.Toast.makeText(context, it.message ?: "The picture could not be used.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
        onDismiss()
    }
    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            DropdownMenuItem(
                text = { Text("Tree backdrop") },
                trailingIcon = { if (current == Backdrop.Tree) Icon(Icons.Default.Check, contentDescription = "In use") },
                onClick = { store.set(Backdrop.Tree); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text(if (current is Backdrop.Picture) "Another picture (PNG or SVG)\u2026" else "Picture (PNG or SVG)\u2026") },
                trailingIcon = { if (current is Backdrop.Picture) Icon(Icons.Default.Check, contentDescription = "In use") },
                onClick = { pick.launch(arrayOf("image/png", "image/svg+xml")) },
            )
            DropdownMenuItem(
                text = { Text("No backdrop") },
                trailingIcon = { if (current == Backdrop.Plain) Icon(Icons.Default.Check, contentDescription = "In use") },
                onClick = { store.set(Backdrop.Plain); onDismiss() },
            )
        }
    }
}
