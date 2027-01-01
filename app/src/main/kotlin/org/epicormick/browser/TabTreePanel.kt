/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.epicormick.browser.text.PageMatch
import org.epicormick.browser.text.PageTexts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The tab tree as an indented list: tap to select, the arrow folds a branch, long-press for the menu.
 * (The mind-map drawing with pan and zoom comes later.)
 */
@Composable
fun TabTreePanel(
    tabs: TabsState,
    manager: TabManager,
    favicons: FaviconStore,
    onSelected: () -> Unit,
    modifier: Modifier = Modifier,
    /** The kept page text, to search inside pages; null in private tabs. */
    pageTexts: PageTextStore? = null,
    /** A tab found by its page text was picked: show it and find [words] in it. */
    onFoundInPage: (tabId: String, words: String) -> Unit = { _, _ -> },
) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    // The magnifier: a search field that keeps only the tabs whose title or address contains the text.
    var searchOpen by remember { mutableStateOf(false) }
    val query = rememberTextFieldState()
    val needle = if (searchOpen) query.text.toString().trim() else ""
    val filtering = needle.isNotEmpty()
    val rows = if (filtering) {
        // Matches are listed flat, in tree order, whether or not their branch is folded.
        val all = ArrayList<org.epicormick.browser.tree.TabRow>()
        fun walk(parent: String?) {
            for (child in tabs.tree.children(parent)) {
                val info = tabs.infos[child.id]
                if (tabLabel(info).contains(needle, ignoreCase = true) || info?.url.orEmpty().contains(needle, ignoreCase = true)) {
                    all += org.epicormick.browser.tree.TabRow(child, 0, false)
                }
                walk(child.id)
            }
        }
        walk(null)
        all
    } else tabs.tree.visibleRows()
    // Pages that contain the text, for the tabs not already found by title or address.
    val texts = pageTexts?.texts?.collectAsStateWithLifecycle()?.value
    val treeOrder = remember(tabs.tree) {
        val ids = ArrayList<String>()
        fun walk(parent: String?) { for (child in tabs.tree.children(parent)) { ids += child.id; walk(child.id) } }
        walk(null)
        ids
    }
    val found by produceState(emptyList<PageMatch>(), needle, texts, treeOrder) {
        value = if (texts == null || needle.length < 2) {
            emptyList()
        } else {
            delay(150) // typing: wait for a pause
            withContext(Dispatchers.Default) { texts.search(needle, treeOrder) }
        }
    }
    val titleIds = rows.mapTo(HashSet()) { it.node.id }
    val pageMatches = if (filtering) found.filter { it.tabId !in titleIds && it.tabId in tabs.tree } else emptyList()
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(searchOpen) { if (searchOpen) searchFocus.requestFocus() }
    val rowsNow by rememberUpdatedState(rows)
    val tabsNow by rememberUpdatedState(tabs)
    val rowHeightPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    // The tree opens with the current tab in the middle of the list.
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        val current = tabsNow.selectedId
        manager.reveal(current)
        val index = snapshotFlow { rowsNow.indexOfFirst { it.node.id == current } }.first { it >= 0 }
        val height = snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        list.scrollToItem(index, -((height - rowHeightPx.toInt()) / 2).coerceAtLeast(0))
    }
    // Drag and drop: the tab being dragged, how far it has moved, and where it would land.
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragStart by remember { mutableStateOf(0) }
    var dragDy by remember { mutableStateOf(0f) }
    var dragDx by remember { mutableStateOf(0f) }
    val indentPx = with(LocalDensity.current) { INDENT.toPx() }
    // A deep tree draws its levels closer together, so that titles keep their room. Dragging sideways still
    // takes a full INDENT of finger travel per level.
    var listWidthPx by remember { mutableStateOf(0) }
    val deepest = rows.maxOfOrNull { it.depth } ?: 0
    val indent = if (listWidthPx == 0) INDENT else indentStep(with(LocalDensity.current) { listWidthPx.toDp() }, deepest)
    fun dropFor(id: String, tree: org.epicormick.browser.tree.TabTree, current: List<org.epicormick.browser.tree.TabRow>) =
        resolveDrop(tree, current, id, dragStart * rowHeightPx + rowHeightPx / 2 + dragDy, dragDx, rowHeightPx, indentPx)
    val drop = dragId?.let { dropFor(it, tabs.tree, rows) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = modifier.widthIn(max = 460.dp),
    ) {
        Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp)) {
            IconButton(onClick = { searchOpen = !searchOpen; query.clearText() }) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = "Filter tabs",
                    tint = if (searchOpen) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            if (searchOpen) {
                BasicTextField(
                    state = query,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorator = { inner ->
                        if (query.text.isEmpty()) Text(if (pageTexts != null) "Find tabs and page text" else "Filter tabs", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    },
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                )
                Text("${rows.size + pageMatches.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
                IconButton(onClick = { query.clearText() }, enabled = query.text.isNotEmpty()) {
                    Icon(Icons.Default.Close, contentDescription = "Clear filter")
                }
            }
        }
        LazyColumn(
            state = list,
            userScrollEnabled = dragId == null,
            modifier = Modifier.padding(bottom = 8.dp).onSizeChanged { listWidthPx = it.width },
        ) {
            items(rows, key = { it.node.id }) { row ->
                val node = row.node
                val selected = node.id == tabs.selectedId
                val dragging = dragId == node.id
                val rowIndex = rows.indexOf(row)
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .zIndex(if (dragging) 1f else 0f)
                        .drawBehind {
                            // The insertion line: above this row, or below the last row of the list.
                            val d = drop
                            if (d != null && d.highlightId == null) {
                                val y = when {
                                    d.gap == rowIndex -> 0f
                                    d.gap == rowIndex + 1 && rowIndex == rows.lastIndex -> size.height
                                    else -> null
                                }
                                if (y != null) {
                                    val x = (8.dp + indent * d.depth).toPx()
                                    drawLine(accent, Offset(x, y), Offset(size.width, y), strokeWidth = 4f)
                                }
                            }
                        }
                        .graphicsLayer { translationY = if (dragging) dragDy else 0f; alpha = if (dragging) 0.8f else 1f },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ROW_HEIGHT)
                            .background(
                                when {
                                    drop?.highlightId == node.id ->
                                        accent.copy(alpha = 0.25f)
                                    selected -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f)
                                },
                            )
                            .combinedClickable(
                                onClick = {
                                    manager.select(node.id)
                                    onSelected()
                                },
                                onLongClick = { menuFor = node.id },
                            )
                            .padding(start = 4.dp + indent * row.depth),
                    ) {
                        // The grip: drag it to move the tab, with its children, onto another branch.
                        Text(
                            text = "⠿",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .width(28.dp)
                                // The grip sits near the screen edge: keep the back gesture from taking the drag.
                                .systemGestureExclusion()
                                .pointerInput(node.id, filtering) {
                                    if (filtering) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = {
                                            dragId = node.id
                                            dragStart = rowsNow.indexOfFirst { r -> r.node.id == node.id }
                                            dragDy = 0f
                                            dragDx = 0f
                                        },
                                        onDrag = { change, amount -> change.consume(); dragDy += amount.y; dragDx += amount.x },
                                        onDragEnd = {
                                            val id = dragId
                                            val place = id?.let { dropFor(it, tabsNow.tree, rowsNow) }?.placement
                                            if (id != null && place != null) manager.move(id, place.parentId, place.index)
                                            dragId = null
                                        },
                                        onDragCancel = { dragId = null },
                                    )
                                },
                        )
                        if (row.hasChildren && !filtering) {
                            Text(
                                text = if (node.collapsed) "▸" else "▾",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clickable { manager.setCollapsed(node.id, !node.collapsed) }
                                    .padding(top = 4.dp),
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Spacer(Modifier.width(32.dp))
                        }
                        if (node.locked) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = "Locked",
                                modifier = Modifier.padding(end = 6.dp).size(16.dp),
                            )
                        }
                        if (tabs.infos[node.id]?.url == SETTINGS_URL) {
                            SettingsTabIcon()
                        } else {
                            Favicon(
                                icon = tabs.infos[node.id]?.url?.let(favicons::iconFor),
                                fallback = tabLabel(tabs.infos[node.id]),
                            )
                        }
                        Text(
                            text = tabLabel(tabs.infos[node.id]),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        IconButton(onClick = { manager.closeTab(node.id) }, enabled = !node.locked) {
                            Icon(Icons.Default.Close, contentDescription = "Close tab")
                        }
                    }
                    DropdownMenu(expanded = menuFor == node.id, onDismissRequest = { menuFor = null }) {
                        @Composable
                        fun item(label: String, icon: @Composable () -> Unit, enabled: Boolean = true, action: () -> Unit) =
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = icon,
                                enabled = enabled,
                                onClick = { menuFor = null; action() },
                            )
                        item("New child", { NewChildIcon() }) { manager.newChild(node.id); onSelected() }
                        item("Open in split view", { SplitIcon() }, enabled = node.id != tabs.selectedId) {
                            if (manager.startSplit(node.id)) onSelected()
                        }
                        item("Duplicate tab", { CopyIcon() }) { manager.duplicate(node.id); onSelected() }
                        item("Close tab", { CloseTabIcon() }, enabled = !node.locked) { manager.closeTab(node.id) }
                        item("Close branch", { CloseBranchIcon() }) { manager.closeBranch(node.id) }
                        item("Close all other branches", { CloseOtherBranchesIcon() }) { manager.closeOthers(node.id) }
                        item("Close all other tabs", { CloseOtherTabsIcon() }) { manager.closeAllOtherTabs(node.id) }
                        // The icon shows what the entry does: an open padlock unlocks.
                        item(if (node.locked) "Unlock tab" else "Lock tab", { LockIcon(open = node.locked) }) {
                            manager.setLocked(node.id, !node.locked)
                        }
                        item(if (node.locked) "Unlock branch" else "Lock branch", { LockBranchIcon(open = node.locked) }) {
                            manager.setBranchLocked(node.id, !node.locked)
                        }
                    }
                }
            }
            if (pageMatches.isNotEmpty()) {
                item(key = "page-header") {
                    Text(
                        "Found in page",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
                items(pageMatches, key = { "page:" + it.tabId }) { match ->
                    PageMatchRow(
                        match = match,
                        info = tabs.infos[match.tabId],
                        icon = tabs.infos[match.tabId]?.url?.let(favicons::iconFor),
                        selected = match.tabId == tabs.selectedId,
                        onClick = { onFoundInPage(match.tabId, needle) },
                    )
                }
            }
        }
        }
    }
}

/** A tab found by its page text: its title, and the words around the match with the match in bold. */
@Composable
private fun PageMatchRow(match: PageMatch, info: TabInfo?, icon: ImageBitmap?, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Favicon(icon = icon, fallback = tabLabel(info))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(tabLabel(info), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                buildAnnotatedString {
                    append(match.snippet.substring(0, match.matchStart))
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)) {
                        append(match.snippet.substring(match.matchStart, match.matchStart + match.matchLength))
                    }
                    append(match.snippet.substring(match.matchStart + match.matchLength))
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (match.count > 1) {
            Text(
                if (match.count >= PageTexts.MAX_COUNT) "${PageTexts.MAX_COUNT}+" else "\u00d7${match.count}",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

private val ROW_HEIGHT = 48.dp
private val INDENT = 20.dp

/** What a row needs besides its indent: grip, arrow, site icon, close button and margins. */
private val ROW_FIXED = 140.dp
private val MIN_TITLE = 160.dp

/** The indent of one level in a list [width] wide whose deepest row is at depth [deepest]. */
private fun indentStep(width: Dp, deepest: Int): Dp {
    if (deepest == 0) return INDENT
    val room = (width - ROW_FIXED - MIN_TITLE).coerceAtLeast(0.dp)
    return minOf(INDENT, room / deepest)
}

/** The icon of a settings tab: the gear of the Settings menu entry. */
@Composable
fun SettingsTabIcon() {
    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
}

/** The site icon, or the first letter of the label on a round background when there is none. */
@Composable
private fun Favicon(icon: ImageBitmap?, fallback: String) {
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)))
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Text(
                text = fallback.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
