/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import org.epicormick.browser.history.HistoryEntry
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.produceState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import org.epicormick.browser.engine.TranslationStatus
import org.epicormick.browser.engine.AdBlockState
import org.epicormick.browser.engine.AdBlockStatus
import org.epicormick.browser.engine.AdBlocker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.EngineInfo
import org.epicormick.browser.engine.LinkPress

@Composable
fun BrowserScreen(
    spaces: TabSpaces,
    lock: PrivateLock,
    bookmarks: BookmarkManager,
    history: HistoryManager,
    favicons: FaviconStore,
    adBlock: AdBlocker,
    settingsStore: SettingsStore,
    downloader: Downloader,
    siteAgents: SiteAgents,
    engineInfo: EngineInfo,
    engineUpdates: EngineUpdateChecker,
) {
    val look by settingsStore.settings.collectAsStateWithLifecycle()
    val dark = when (look.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = appColorScheme(dark, look.accentColor)
    // The status and navigation bar icons follow the theme chosen here, not only Android's.
    val activity = LocalActivity.current as? androidx.activity.ComponentActivity
    LaunchedEffect(activity, dark) {
        val style = if (dark) {
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    MaterialTheme(colorScheme = colors) {
      CompositionLocalProvider(LocalBarColors provides BarChoice(look.barColor, look.privateBarColor)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BrowserContent(spaces, lock, bookmarks, history, favicons, adBlock, settingsStore, downloader, siteAgents, engineInfo, engineUpdates)
        }
      }
    }
}

/** The light or dark scheme with the user's [accent] (ARGB), or the app's own. */
private fun appColorScheme(dark: Boolean, accent: Int?): androidx.compose.material3.ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val argb = accent ?: AppColors.DEFAULT_ACCENT
    val color = Color(argb)
    return base.copy(primary = color, onPrimary = contentOn(argb), surfaceTint = color)
}

/** Near-black or near-white, whichever reads better on [color] (ARGB). */
private fun contentOn(color: Int): Color =
    if (AppColors.wantsDarkContent(color)) Color(0xFF1C1B1F) else Color(0xFFF4EFF4)

/** The address bar colours the user chose (ARGB), null for the defaults. */
private data class BarChoice(val standard: Int?, val private: Int?)

private val LocalBarColors = androidx.compose.runtime.staticCompositionLocalOf { BarChoice(null, null) }

/** What the address bar is drawn with: its background, its content colour, and the scheme for its contents. */
private class BarColors(val background: Color, val content: Color, val scheme: androidx.compose.material3.ColorScheme)

@Composable
private fun barColors(isPrivate: Boolean): BarColors {
    val base = MaterialTheme.colorScheme
    val chosen = LocalBarColors.current.let { if (isPrivate) it.private else it.standard }
    val choice = chosen ?: if (isPrivate) AppColors.DEFAULT_PRIVATE_BAR else AppColors.DEFAULT_BAR
    val background = Color(choice)
    val content = contentOn(choice)
    return BarColors(
        background,
        content,
        base.copy(surface = background, onSurface = content, onSurfaceVariant = content.copy(alpha = 0.75f)),
    )
}

@Composable
private fun BrowserContent(
    spaces: TabSpaces,
    lock: PrivateLock,
    bookmarks: BookmarkManager,
    history: HistoryManager,
    favicons: FaviconStore,
    adBlock: AdBlocker,
    settingsStore: SettingsStore,
    downloader: Downloader,
    siteAgents: SiteAgents,
    engineInfo: EngineInfo,
    engineUpdates: EngineUpdateChecker,
) {
    val manager by spaces.active.collectAsStateWithLifecycle()
    val isPrivate = manager !== spaces.classic
    var confirmClosePrivate by remember { mutableStateOf(false) }
    val tabs by manager.state.collectAsStateWithLifecycle()
    val appSettings by settingsStore.settings.collectAsStateWithLifecycle()
    val pendingDownload by downloader.pending.collectAsStateWithLifecycle()
    var confirmExit by remember { mutableStateOf(false) }
    val adState by adBlock.state.collectAsStateWithLifecycle()
    val installPrompt by adBlock.installPrompt.collectAsStateWithLifecycle()
    val popup by adBlock.popup.collectAsStateWithLifecycle()
    val updateStatus by adBlock.update.collectAsStateWithLifecycle()
    var extensionsOpen by remember { mutableStateOf(false) }
    var closedOpen by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    val activity = LocalActivity.current

    // Look for an extension update at most once a day, once we know whether it is installed.
    LaunchedEffect(adState.status) {
        if (adState.status == AdBlockStatus.Enabled || adState.status == AdBlockStatus.Disabled) {
            val prefs = appContext.getSharedPreferences("epicormick", android.content.Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (UpdateSchedule.isDue(prefs.getLong("extension_update_check", 0L), now)) {
                prefs.edit().putLong("extension_update_check", now).apply()
                adBlock.checkForUpdate()
            }
        }
    }
    // Always enabled: toggling it while a back gesture is in progress crashes in androidx.navigationevent
    // ("This input is not added to any dispatcher"). The focused pane decides what Back does.
    val backHandlers = remember { PaneBackHandlers() }
    val focusedIndex = if (tabs.split?.secondId == tabs.selectedId) 1 else 0
    BackHandler { backHandlers.handlers[focusedIndex]?.invoke() }

    installPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = prompt::deny,
            title = { Text(if (prompt.isUpdate) "Update ${prompt.name}?" else "Add ${prompt.name}?") },
            text = {
                Column {
                    Text(if (prompt.isUpdate) "The new version also asks to:" else "It will be able to:")
                    (prompt.permissions + prompt.origins).forEach { Text("\u2022 $it", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = prompt::accept) { Text(if (prompt.isUpdate) "Update" else "Add") } },
            dismissButton = { TextButton(onClick = prompt::deny) { Text("Cancel") } },
        )
    }
    pendingDownload?.let { pending ->
        val request = pending.request
        val host = try { java.net.URI(request.url).host } catch (_: Exception) { null }
        AlertDialog(
            onDismissRequest = downloader::decline,
            title = { Text("Download file?") },
            text = {
                Column {
                    Text(pending.fileName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        listOfNotNull(
                            request.contentLength.takeIf { it >= 0 }?.let { formatSize(it) },
                            host?.let { "from $it" },
                        ).joinToString(" \u00b7 "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text("Saved to: ${folderLabel(appSettings.downloadFolder?.let { id -> runCatching { android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(id)) }.getOrNull() })}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = downloader::confirm) { Text("Download") } },
            dismissButton = { TextButton(onClick = downloader::decline) { Text("Cancel") } },
        )
    }
    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Exit Epicormick?") },
            text = { Text("Your private tabs will be closed and forgotten. Your other tabs are kept for next time.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    spaces.closePrivate()
                    activity?.finishAndRemoveTask()
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("No") } },
        )
    }
    if (confirmClosePrivate) {
        AlertDialog(
            onDismissRequest = { confirmClosePrivate = false },
            title = { Text("Close all private tabs?") },
            text = { Text("${tabs.tree.size} private ${if (tabs.tree.size == 1) "tab" else "tabs"} will be closed and forgotten. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmClosePrivate = false; spaces.closePrivate() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { confirmClosePrivate = false }) { Text("No") } },
        )
    }
    if (closedOpen) {
        ClosedTabsDialog(
            entries = tabs.closed,
            favicons = favicons,
            onRestore = { manager.restoreClosed(it) },
            onRestoreAll = { manager.restoreAllClosed() },
            onClear = { manager.clearClosed() },
            onDismiss = { closedOpen = false },
        )
    }
    if (extensionsOpen) {
        ExtensionsDialog(
            adBlock = adBlock,
            state = adState,
            update = updateStatus,
            onOpenPanel = { adBlock.openPanel(tabs.current) },
            onDismiss = { extensionsOpen = false },
        )
    }
    popup?.let { p ->
        Dialog(onDismissRequest = adBlock::dismissPopup) {
            Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.width(420.dp).heightIn(max = 640.dp).height(600.dp)) {
                val context = LocalContext.current
                val view = remember(p) { p.createView(context) }
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            }
        }
    }

    val onExit: () -> Unit = {
        if (spaces.hasPrivateTabs) confirmExit = true else activity?.finishAndRemoveTask()
    }
    var swapping by remember { mutableStateOf(false) }
    LaunchedEffect(swapping) {
        if (swapping) {
            androidx.compose.runtime.withFrameNanos { } // the views are gone
            manager.swapSplit()
            swapping = false
        }
    }
    @Composable
    fun Pane(index: Int, tabId: String, tab: BrowserTab, modifier: Modifier) =
        BrowserPane(
            index, tabId, tab, focused = tabs.selectedId == tabId, tabs, manager, spaces, lock, bookmarks, history, favicons,
            adBlock, settingsStore, downloader, siteAgents, engineInfo, engineUpdates, backHandlers,
            onExtensions = { extensionsOpen = true },
            onClosedTabs = { closedOpen = true },
            onExit = onExit,
            onClosePrivate = { confirmClosePrivate = true },
            modifier = modifier,
        )

    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
        val split = tabs.split
        if (split == null) {
            Pane(0, tabs.selectedId, tabs.current, Modifier.fillMaxSize())
        } else if (swapping) {
            // One frame with no page views: see onSwap.
            Box(Modifier.fillMaxSize())
        } else {
            SplitLayout(
                ratio = split.ratio,
                landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE,
                onRatio = manager::setSplitRatio,
                onClose = manager::endSplit,
                // A page's view must let go of the page before another view takes it (GeckoView refuses two at once),
                // so both views go first and come back swapped on the next frame.
                onSwap = { swapping = true },
                first = { m -> Pane(0, split.firstId, split.first, m) },
                second = { m -> Pane(1, split.secondId, split.second, m) },
            )
        }
    }
}

/** What Back does in each pane. The screen has one back handler; it calls the focused pane's. */
private class PaneBackHandlers {
    val handlers = arrayOfNulls<() -> Unit>(2)
}

/**
 * Two panes with a draggable separator: portrait (taller than wide) stacks them with a horizontal separator,
 * landscape puts them side by side with a vertical one. Double-tap the separator to get 50/50 back; long-press it
 * for a menu (close the split, swap the panes, 50/50).
 */
@Composable
private fun SplitLayout(
    ratio: Float,
    landscape: Boolean,
    onRatio: (Float) -> Unit,
    onClose: () -> Unit,
    onSwap: () -> Unit,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    var share by remember(ratio) { mutableStateOf(ratio) }
    var total by remember { mutableStateOf(1) }
    val bar = 20.dp
    val handleColor = MaterialTheme.colorScheme.outline
    @Composable
    fun Separator(modifier: Modifier) {
        var menuOpen by remember { mutableStateOf(false) }
        // Set by a long press, until the next touch: a drag after it must not resize behind the menu.
        var held by remember { mutableStateOf(false) }
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .pointerInput(landscape) {
                    detectTapGestures(
                        onDoubleTap = { share = 0.5f; onRatio(0.5f) },
                        onLongPress = {
                            held = true
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            menuOpen = true
                        },
                        // Reset when a new touch starts: a drag that follows the long press would end the press early.
                        onPress = { held = false },
                    )
                }
                .pointerInput(landscape) {
                    // A long press only fires if the finger has not moved yet, so an ordinary drag never opens the menu.
                    detectDragGestures(
                        onDragEnd = { if (!held) onRatio(share) },
                        onDragCancel = { if (!held) onRatio(share) },
                    ) { change, drag ->
                        change.consume()
                        if (!held) share = (share + (if (landscape) drag.x else drag.y) / total).coerceIn(0.2f, 0.8f)
                    }
                },
        ) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Close split view") },
                    leadingIcon = { SplitIcon() },
                    onClick = { menuOpen = false; onClose() },
                )
                DropdownMenuItem(
                    text = { Text("Swap panes") },
                    leadingIcon = { SwapPanesIcon(landscape) },
                    onClick = { menuOpen = false; onSwap() },
                )
                DropdownMenuItem(
                    text = { Text("Equal sizes") },
                    leadingIcon = { EqualSplitIcon(landscape) },
                    enabled = share != 0.5f,
                    onClick = { menuOpen = false; share = 0.5f; onRatio(0.5f) },
                )
            }
            Box(
                Modifier
                    .then(if (landscape) Modifier.width(4.dp).height(48.dp) else Modifier.height(4.dp).width(48.dp))
                    .background(handleColor, RoundedCornerShape(2.dp)),
            )
        }
    }
    if (landscape) {
        Row(Modifier.fillMaxSize().onSizeChanged { total = it.width.coerceAtLeast(1) }) {
            first(Modifier.weight(share).fillMaxHeight())
            Separator(Modifier.width(bar).fillMaxHeight())
            second(Modifier.weight(1f - share).fillMaxHeight())
        }
    } else {
        Column(Modifier.fillMaxSize().onSizeChanged { total = it.height.coerceAtLeast(1) }) {
            first(Modifier.weight(share).fillMaxWidth())
            Separator(Modifier.height(bar).fillMaxWidth())
            second(Modifier.weight(1f - share).fillMaxWidth())
        }
    }
}

/**
 * One browser pane: the pill, the address bar and the page of one tab, with everything that belongs to that tab
 * (find bar, dialogs, tab tree, history...). Split view shows two of them; the focused one is the selected tab.
 */
@Composable
private fun BrowserPane(
    index: Int,
    tabId: String,
    tab: BrowserTab,
    focused: Boolean,
    tabs: TabsState,
    manager: TabManager,
    spaces: TabSpaces,
    lock: PrivateLock,
    bookmarks: BookmarkManager,
    history: HistoryManager,
    favicons: FaviconStore,
    adBlock: AdBlocker,
    settingsStore: SettingsStore,
    downloader: Downloader,
    siteAgents: SiteAgents,
    engineInfo: EngineInfo,
    engineUpdates: EngineUpdateChecker,
    backHandlers: PaneBackHandlers,
    onExtensions: () -> Unit,
    onClosedTabs: () -> Unit,
    onExit: () -> Unit,
    onClosePrivate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPrivate = manager !== spaces.classic
    val state by tab.state.collectAsStateWithLifecycle()
    val appSettings by settingsStore.settings.collectAsStateWithLifecycle()
    // The engine for this tab's searches: the default for standard or private tabs, unless the icon in the bar changed it.
    var engineOverride by remember(tabId) { mutableStateOf<SearchEngine?>(null) }
    val searchEngine = engineOverride ?: if (isPrivate) appSettings.privateSearchEngine else appSettings.searchEngine
    var aboutOpen by remember { mutableStateOf(false) }
    var dependenciesOpen by remember { mutableStateOf(false) }
    var userAgentOpen by remember { mutableStateOf(false) }
    var sitesOpen by remember { mutableStateOf(false) }
    var permissionsOpen by remember { mutableStateOf(false) }
    var permissionManagerOpen by remember { mutableStateOf(false) }
    val permissionStore = LocalSitePermissions.current
    // Read so the eye follows every change of the answers.
    val permissionRules by permissionStore.rules.collectAsStateWithLifecycle()
    val privatePermissionRules by permissionStore.privateRules.collectAsStateWithLifecycle()
    val permissionsInUse by tab.permissionsInUse.collectAsStateWithLifecycle()
    val permissionRequest by tab.permissionRequest.collectAsStateWithLifecycle()
    val reader by tab.reader.collectAsStateWithLifecycle()
    val readerContext = LocalContext.current
    LaunchedEffect(reader.failed) {
        if (reader.failed) android.widget.Toast.makeText(readerContext, "No article found on this page", android.widget.Toast.LENGTH_SHORT).show()
    }
    var translateOpen by remember { mutableStateOf(false) }
    var siteInfoOpen by remember { mutableStateOf(false) }
    var coverTracksOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findTick by remember { mutableStateOf(0) }
    // The words Find in page starts with (set by the tab search), and the tab they are for until it shows.
    var findPreset by remember { mutableStateOf<String?>(null) }
    var pendingFind by remember { mutableStateOf<Pair<String, String>?>(null) }
    val openFind: () -> Unit = { findPreset = null; findOpen = true; findTick++ }
    val focusedNow by rememberUpdatedState(focused)
    LaunchedEffect(Unit) { KeyCommands.findInPage.collect { if (focusedNow) openFind() } }
    LaunchedEffect(tab) {
        findOpen = false
        pendingFind?.takeIf { it.first == tabId }?.let { (_, words) ->
            pendingFind = null
            findPreset = words
            findOpen = true
            findTick++
        }
    }
    val siteRules by siteAgents.rules.collectAsStateWithLifecycle()
    var downloadsOpen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val addressFocus = remember { FocusRequester() }
    var treeOpen by remember { mutableStateOf(false) }
    val bookmarkTree by bookmarks.tree.collectAsStateWithLifecycle()
    val adState by adBlock.state.collectAsStateWithLifecycle()
    val badges by adBlock.badges.collectAsStateWithLifecycle()
    var historyOpen by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    val activity = LocalActivity.current
    val blank = state.url.isEmpty() || state.url == "about:blank"
    val isSettings = tabs.infos[tabId]?.url == SETTINGS_URL
    var bookmarkDraft by remember { mutableStateOf<BookmarkDraft?>(null) }
    // What the user has typed in the address bar (null when not typing), and the history pages matching it.
    var typedAddress by remember { mutableStateOf<String?>(null) }
    var addressFocused by remember { mutableStateOf(false) }
    // Set by the layout below: a narrow address bar shows its page buttons in a popup while it has the focus.
    var actionsShown by remember { mutableStateOf(false) }
    val visited by history.history.collectAsStateWithLifecycle()
    val suggestions by produceState(emptyList<AddressSuggestion>(), typedAddress, visited, bookmarkTree) {
        val typed = typedAddress
        // Off the main thread: a long history takes a moment to search.
        value = if (typed == null) emptyList() else withContext(Dispatchers.Default) {
            // Bookmarks first, marked with a star; a history page that is also a bookmark appears once, as the bookmark.
            val marked = bookmarkTree.suggest(typed).map { AddressSuggestion(it.url, it.title, true) }
            val seen = marked.map { it.url }.toSet()
            val past = visited.suggest(typed, System.currentTimeMillis())
                .filter { it.url !in seen && bookmarkTree.findByUrl(it.url) == null }
                .map { AddressSuggestion(it.url, it.title, false) }
            (marked + past).take(8)
        }
    }
    var linkPress by remember { mutableStateOf<LinkPress?>(null) }
    // The speed dial's search over all bookmark folders (null = closed).
    var dialQuery by remember(tabId) { mutableStateOf<String?>(null) }

    DisposableEffect(tab) {
        linkPress = null
        tab.onLinkLongPress = { linkPress = it }
        onDispose { tab.onLinkLongPress = null }
    }

    // "Search in new tab" in the page's text selection menu: a child of this tab, with this tab's engine.
    val engineNow by rememberUpdatedState(searchEngine)
    DisposableEffect(tab) {
        tab.onSearchSelection = { text ->
            searchUrl(text, engineNow)?.let { treeOpen = false; manager.newChild(parentId = tabId, uri = it) }
        }
        onDispose { tab.onSearchSelection = null }
    }

    // The engine is out of date: a newer one is published, or (when that cannot be known) this one is old.
    val engineUpdate by engineUpdates.state.collectAsStateWithLifecycle()
    val engineOutdated = engineUpdate.newer != null || engineStatus(engineInfo.buildId, java.time.LocalDate.now())?.outdated == true
    // A library with a known vulnerability or an update nobody held back, from the last check (kept between runs).
    val dependencyChecks = (appContext.applicationContext as EpicormickApp).dependencyChecks
    val dependencyState by dependencyChecks.state.collectAsStateWithLifecycle()
    val dependenciesWarn = engineOutdated || dependencyState.results.any { it.needsAttention(System.currentTimeMillis()) }
    LaunchedEffect(dependenciesOpen) {
        if (dependenciesOpen) {
            engineUpdates.check(force = true)
            dependencyChecks.check()
        }
    }

    // Private tabs fetch no icons: that would leave the visited sites in the icon cache on disk.
    LaunchedEffect(state.url, state.loading, isPrivate) { if (!state.loading && !isPrivate) favicons.request(state.url) }

    // The single back handler of the screen (always enabled, see BrowserContent) asks the focused pane to handle it.
    SideEffect {
        backHandlers.handlers[index] = {
            when {
                typedAddress != null && suggestions.isNotEmpty() -> focusManager.clearFocus()
                actionsShown -> focusManager.clearFocus()
                findOpen -> findOpen = false
                reader.on -> tab.toggleReader()
                dependenciesOpen -> dependenciesOpen = false
                aboutOpen -> aboutOpen = false
                downloadsOpen -> downloadsOpen = false
                historyOpen -> historyOpen = false
                treeOpen -> treeOpen = false
                blank && !isSettings && dialQuery != null -> dialQuery = null
                isSettings -> manager.closeSettings(tabId)
                state.canGoBack -> tab.goBack()
                // Nothing to go back to in a split view: close the split (both tabs stay open).
                tabs.split != null -> manager.endSplit()
                // Nothing to go back to: close this tab and return to the one used before it. Only when it is the
                // last tab does the app exit (in private mode, closing the last private tab goes back to classic).
                else -> if (!manager.closeSelectedAndReturn()) {
                    if (isPrivate) manager.closeTab(tabs.selectedId) else activity?.finish()
                }
            }
        }
    }
    DisposableEffect(index) { onDispose { backHandlers.handlers[index] = null } }

    // Touching a pane gives it the focus (it becomes the selected tab).
    fun Modifier.paneFocus(): Modifier = pointerInput(tabId) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Press && !focusedNow) manager.select(tabId)
            }
        }
    }

    bookmarkDraft?.let { draft ->
        val existing = draft.existingId?.let(bookmarkTree::get)
        FolderPickerDialog(
            tree = bookmarkTree,
            title = if (existing != null) "Edit bookmark" else "Save bookmark",
            confirmLabel = "Save",
            initialFolder = existing?.parentId ?: ROOT_ID,
            name = draft.title,
            onCreateFolder = { parent, folderName -> bookmarks.addFolder(parent, folderName) },
            onConfirm = { folderId, name ->
                val parent = folderId ?: ROOT_ID
                if (existing == null) {
                    bookmarks.addBookmark(parent, name, draft.url)
                } else {
                    bookmarks.rename(existing.id, name)
                    if (existing.parentId != parent) bookmarks.move(existing.id, parent, Int.MAX_VALUE)
                }
                bookmarkDraft = null
            },
            onDismiss = { bookmarkDraft = null },
        )
    }

    if (siteInfoOpen) {
        SiteInfoDialog(
            state = state,
            level = appSettings.trackingProtection,
            // Private tabs' data goes when they close; the controls are for classic tabs.
            siteData = if (isPrivate) null else { { SiteDataControls(state.url, onReload = tab::reload) } },
            onSaveFile = { name, bytes -> downloader.saveGenerated(name, "application/x-pem-file", bytes, isPrivate) },
        ) { siteInfoOpen = false }
    }
    state.certificateReview?.let { url ->
        CertificateReviewDialog(
            url = url,
            trusting = appSettings.trustDeviceCertificates,
            onTrust = settingsStore::setTrustDeviceCertificates,
            onSaveFile = { name, bytes -> downloader.saveGenerated(name, "application/x-x509-ca-cert", bytes, isPrivate) },
            onRetry = { tab.load(url) },
            onDismiss = tab::dismissCertificateReview,
        )
    }
    if (coverTracksOpen) CoverTracksDialog(state.url, settingsStore, onReload = tab::reload) { coverTracksOpen = false }
    val permissionSite = org.epicormick.browser.permissions.SitePermissions.siteOf(state.url)
    val eye = permissionSite?.let {
        // Named so the state is read here: the eye changes with them.
        permissionRules; privatePermissionRules
        eyeState(it, permissionsInUse, permissionStore, isPrivate)
    }
    if (permissionsOpen && permissionSite != null) {
        SitePermissionsDialog(
            site = permissionSite,
            private = isPrivate,
            inUse = permissionsInUse,
            onReload = tab::reload,
            onManage = { permissionsOpen = false; permissionManagerOpen = true },
            onDismiss = { permissionsOpen = false },
        )
    }
    if (permissionManagerOpen) SitePermissionsManager(private = isPrivate) { permissionManagerOpen = false }
    if (translateOpen) {
        var languages by remember { mutableStateOf<Pair<List<Pair<String, String>>, List<Pair<String, String>>>?>(null) }
        var loaded by remember { mutableStateOf(false) }
        LaunchedEffect(tab) { tab.translationLanguages { languages = it; loaded = true } }
        TranslateDialog(
            languages = languages,
            loaded = loaded,
            detected = state.pageLanguage,
            status = state.translation,
            onTranslate = { from, to -> tab.translate(from, to); translateOpen = false },
            onDismiss = { translateOpen = false },
        )
    }
    if (userAgentOpen) {
        var engineUserAgent by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(tab) { tab.readUserAgent { engineUserAgent = it } }
        val covering = siteRules.siteCovering(state.url)
        UserAgentDialog(
            current = UserAgents.choiceFor(state.userAgent, covering?.let { siteRules[it] }),
            currentUserAgent = engineUserAgent,
            host = org.epicormick.browser.useragent.SiteUserAgents.siteOf(state.url),
            remembered = covering,
            canRemember = !isPrivate,
            onApply = { choice, site ->
                if (!isPrivate) siteAgents.update(covering, site, choice)
                tab.setUserAgent(UserAgents.specFor(choice))
                userAgentOpen = false
            },
            onManage = { userAgentOpen = false; sitesOpen = true },
            onDismiss = { userAgentOpen = false },
        )
    }
    if (sitesOpen) {
        RememberedSitesDialog(
            rules = siteRules,
            onSave = siteAgents::edit,
            onDelete = siteAgents::forget,
            onDismiss = { sitesOpen = false },
        )
    }
    // On the home screen an address replaces it; on a page it opens in a new tab, so the page is not lost.
    val openFromAddressBar: (String) -> Unit = { target ->
        if (blank) tab.load(target) else { treeOpen = false; manager.newChild(uri = target) }
        focusManager.clearFocus()
    }
    val bookmarkPage: () -> Unit = {
        val existing = bookmarkTree.findByUrl(state.url)
        bookmarkDraft = BookmarkDraft(
            title = existing?.title ?: state.title.ifEmpty { state.url },
            url = state.url,
            existingId = existing?.id,
        )
    }
    val share: () -> Unit = { shareText(appContext, state.url, state.title) }
    // The address as it was when the button was tapped.
    var qrUrl by remember { mutableStateOf<String?>(null) }
    qrUrl?.let { QrDialog(it) { qrUrl = null } }
    val showQr: () -> Unit = { qrUrl = state.url }
    val copyUrl: () -> Unit = {
        copyToClipboard(appContext, "address", state.url)
        // From Android 13 the system shows what was copied.
        if (android.os.Build.VERSION.SDK_INT < 33) {
            android.widget.Toast.makeText(appContext, "Address copied", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize().paneFocus()) {
    // A phone, or a narrow split pane: the address bar cannot share a row with the pill.
    val compact = maxWidth < COMPACT_WIDTH
    // Gone once typing starts, so the suggestions get the room.
    // On the speed dial (Home), only while there is a page to go back or forward to.
    val showActions = addressFocused && typedAddress == null && !isSettings && (!blank || state.canGoBack || state.canGoForward)
    SideEffect { actionsShown = showActions }
    // There the two bars are thinner: smaller buttons and less room around them.
    val buttonSize = if (compact) COMPACT_BUTTON else LocalMinimumInteractiveComponentSize.current
    val addressBar: @Composable (Modifier) -> Unit = { barModifier ->
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides buttonSize) {
        AddressBar(
            url = state.url.takeIf { it != "about:blank" }.orEmpty(),
            tabId = tabId,
            secure = state.secure,
            siteInfo = state.url.startsWith("http"),
            blockedCount = state.blocked.values.sum(),
            onSiteInfo = { siteInfoOpen = true },
            isPrivate = isPrivate,
            shield = adState.status == AdBlockStatus.Enabled && !blank,
            shieldBadge = badges[tab].orEmpty(),
            onShield = { adBlock.openPanel(tab) },
            eye = eye.takeIf { !isSettings },
            onEye = { permissionsOpen = true },
            reader = reader.takeIf { (it.available || it.on) && !isSettings },
            onReader = tab::toggleReader,
            bookmarked = bookmarkTree.findByUrl(state.url) != null,
            canBookmark = !blank,
            compact = compact,
            onShare = share,
            onCopyUrl = copyUrl,
            onBookmark = bookmarkPage,
            onFocus = { addressFocused = it },
            focusRequester = addressFocus,
            engine = searchEngine,
            favicons = favicons,
            onEngine = { engineOverride = it },
            onSubmit = { text ->
                resolveInput(text, searchEngine)?.let(openFromAddressBar) ?: focusManager.clearFocus()
            },
            onTyped = { typedAddress = it },
            onSwipe = { forward ->
                historyOpen = false; downloadsOpen = false; aboutOpen = false; dependenciesOpen = false
                manager.selectNeighbour(forward)
            },
            modifier = barModifier,
        )
    }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        if (compact) addressBar(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides buttonSize) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else 8.dp, vertical = if (compact) 2.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill(
                tabCount = tabs.tree.size,
                treeOpen = treeOpen,
                adBlock = adState,
                onExtensions = onExtensions,
                onHistory = { historyOpen = true; aboutOpen = false; dependenciesOpen = false; downloadsOpen = false; treeOpen = false },
                onSavePdf = { savePagePdf(appContext, tab, state.url, appSettings.downloadFolder) },
                onPrint = { printPage(activity ?: appContext, tab, state.url, state.title) },
                onFind = openFind,
                onScreenshot = {
                    val toast = { msg: String -> android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(appContext, msg, android.widget.Toast.LENGTH_LONG).show() } }
                    val host = runCatching { java.net.URI(state.url).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: "page"
                    val name = "capture-" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + "-" + host + ".png"
                    val folder = appSettings.downloadFolder
                    toast("Capturing\u2026")
                    tab.captureFullPage { bitmap ->
                        if (bitmap == null) toast("Screenshot failed") else Thread {
                            try {
                                val file = AndroidDownloadSink(appContext).create(name, "image/png", folder)
                                try {
                                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, file.output)
                                    file.commit()
                                    toast("Saved ${file.name}")
                                } catch (e: Exception) { file.abort(); throw e }
                            } catch (e: Exception) { toast("Screenshot failed: ${e.message}") }
                        }.start()
                    }
                },
                translation = state.translation,
                onTranslate = { if (state.translation == TranslationStatus.Translated) tab.restoreOriginal() else translateOpen = true },
                userAgentLabel = UserAgents.label(UserAgents.choiceFor(state.userAgent, siteRules.choiceFor(state.url))),
                onUserAgent = { userAgentOpen = true },
                onSitePermissions = { permissionManagerOpen = true },
                onCoverTracks = { coverTracksOpen = true },
                onDownloads = { downloadsOpen = true; aboutOpen = false; dependenciesOpen = false; historyOpen = false; treeOpen = false },
                onExit = onExit,
                dependenciesWarn = dependenciesWarn,
                onDependencies = { dependenciesOpen = true; aboutOpen = false; downloadsOpen = false; historyOpen = false; treeOpen = false },
                onAbout = { aboutOpen = true; dependenciesOpen = false; downloadsOpen = false; historyOpen = false; treeOpen = false },
                onSettings = { aboutOpen = false; dependenciesOpen = false; downloadsOpen = false; historyOpen = false; treeOpen = false; manager.openSettings() },
                closedCount = tabs.closed.size,
                onClosedTabs = { onClosedTabs(); treeOpen = false },
                onSetAdBlock = adBlock::setEnabled,
                splitActive = tabs.split != null,
                onSplit = { treeOpen = false; if (tabs.split != null) manager.endSplit() else manager.startSplit() },
                isPrivate = isPrivate,
                onTogglePrivate = {
                    treeOpen = false
                    historyOpen = false
                    // Leaving the private tabs is free; going in asks for the fingerprint (or screen lock).
                    if (isPrivate || !appSettings.requirePrivateLock) spaces.togglePrivate()
                    else lock.require(appContext) { spaces.togglePrivate() }
                },
                onClosePrivate = onClosePrivate,
                onToggleTree = { treeOpen = !treeOpen },
                onNewTab = {
                    manager.newChild()
                    treeOpen = false
                    addressFocus.requestFocus()
                },
                onHome = {
                    // The speed dial shows on a blank page; Back returns to the page we left.
                    if (!blank) tab.load("about:blank")
                    treeOpen = false
                    focusManager.clearFocus()
                },
            )
            if (!compact) addressBar(Modifier.weight(1f))
        }
        }
        // The progress bar, the tree and the undo notice overlay the page, so none of them shifts it.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            TabView(tab, modifier = Modifier.fillMaxSize())
            // A new tab shows the speed dial over the (empty) page; typing an address replaces it.
            if (blank && !isSettings) {
                // Pulling the bookmarks down syncs them.
                BookmarksPullRefresh(modifier = Modifier.fillMaxSize()) {
                    SpeedDial(
                        bookmarks, favicons, onOpen = tab::load, query = dialQuery, onQuery = { dialQuery = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else if (!isSettings) {
                // Pulling the page down from its top reloads it.
                PagePullRefresh(tab, modifier = Modifier.align(Alignment.TopCenter))
            }
            if (findOpen) {
                FindBar(
                    tab, findTick, onClose = { findOpen = false; findPreset = null },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp), preset = findPreset,
                )
            }
            // Dialogs and pickers the page asks for (alert, <select>, dates, files, sign-in...).
            if (!isSettings) {
                PagePrompts(tab, site = remember(state.url) { android.net.Uri.parse(state.url).host.orEmpty().removePrefix("www.") })
                // What the page asks to use (location, camera...), at the bottom of the pane.
                permissionRequest?.let { request ->
                    key(request) { PermissionCard(request, isPrivate, Modifier.align(Alignment.BottomCenter)) }
                }
            }
            linkPress?.let { press ->
                LinkMenu(
                    press = press,
                    onOpenInNewTab = { manager.newChild(uri = press.url) },
                    onOpenInBackgroundTab = { manager.newChild(uri = press.url, select = false) },
                    onOpenInSplit = { manager.startSplit(manager.newChild(uri = press.url, select = false)) },
                    onBookmark = { bookmarkDraft = BookmarkDraft(press.url, press.url, bookmarkTree.findByUrl(press.url)?.id) },
                    onDownload = {
                        if (downloader.saveLink(press.url, isPrivate, state.url.takeIf { it.startsWith("http") }) != null) {
                            android.widget.Toast.makeText(appContext, "Downloading\u2026 see Downloads in the menu", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenMedia = { src -> manager.newChild(uri = src) },
                    onLens = { src -> lensUrl(src)?.let { manager.newChild(uri = it) } },
                    onSaveMedia = { src ->
                        if (downloader.saveLink(src, isPrivate, state.url.takeIf { it.startsWith("http") }) != null) {
                            android.widget.Toast.makeText(appContext, "Downloading\u2026 see Downloads in the menu", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCopyImage = { src ->
                        fetchSharedImage(appContext, downloader, src, isPrivate, state.url.takeIf { it.startsWith("http") }) { uri, _ ->
                            copyImage(appContext, uri)
                        }
                    },
                    onShareImage = { src ->
                        fetchSharedImage(appContext, downloader, src, isPrivate, state.url.takeIf { it.startsWith("http") }) { uri, type ->
                            shareImage(appContext, uri, type)
                        }
                    },
                    onDismiss = { linkPress = null },
                )
            }
            if (isSettings) {
                SettingsScreen(settingsStore, onClose = { manager.closeSettings(tabId) }, modifier = Modifier.fillMaxSize())
            }
            if (historyOpen) {
                HistoryScreen(
                    manager = history,
                    favicons = favicons,
                    onOpen = { url -> historyOpen = false; tab.load(url) },
                    onClose = { historyOpen = false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (downloadsOpen) {
                DownloadsScreen(downloader, isPrivate, onClose = { downloadsOpen = false }, modifier = Modifier.fillMaxSize())
            }
            if (aboutOpen) {
                AboutScreen(
                    warn = dependenciesWarn,
                    onOpenLink = { url -> aboutOpen = false; manager.newChild(uri = url) },
                    onDependencies = { aboutOpen = false; dependenciesOpen = true },
                    onClose = { aboutOpen = false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (dependenciesOpen) {
                DependenciesScreen(
                    engine = engineInfo,
                    engineUpdate = engineUpdate,
                    checks = dependencyState,
                    onRefresh = { engineUpdates.check(force = true); dependencyChecks.check(force = true) },
                    onClose = { dependenciesOpen = false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (state.loading) {
                LinearProgressIndicator(
                    progress = { state.progress / 100f },
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                )
            }
            if (typedAddress != null && suggestions.isNotEmpty()) {
                AddressSuggestions(
                    entries = suggestions,
                    favicons = favicons,
                    onOpen = openFromAddressBar,
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (showActions && !treeOpen) {
                AddressActions(
                    compact = compact,
                    page = !blank,
                    loading = state.loading,
                    canGoBack = state.canGoBack,
                    canGoForward = state.canGoForward,
                    onBack = { focusManager.clearFocus(); tab.goBack() },
                    onForward = { focusManager.clearFocus(); tab.goForward() },
                    reader = reader.takeIf { it.available || it.on },
                    onReader = { focusManager.clearFocus(); tab.toggleReader() },
                    bookmarked = bookmarkTree.findByUrl(state.url) != null,
                    onStop = { focusManager.clearFocus(); tab.stop() },
                    onReload = { focusManager.clearFocus(); tab.reload() },
                    onBookmark = { focusManager.clearFocus(); bookmarkPage() },
                    onCopyUrl = { focusManager.clearFocus(); copyUrl() },
                    onShare = { focusManager.clearFocus(); share() },
                    onQr = { focusManager.clearFocus(); showQr() },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                )
            }
            if (treeOpen) {
                TabTreePanel(
                    tabs = tabs,
                    manager = manager,
                    favicons = favicons,
                    pageTexts = if (isPrivate) null else LocalPageTexts.current,
                    onSelected = {
                        focusManager.clearFocus()
                        treeOpen = false
                    },
                    onFoundInPage = { id, words ->
                        focusManager.clearFocus()
                        treeOpen = false
                        if (id == tabId) {
                            findPreset = words; findOpen = true; findTick++
                        } else {
                            pendingFind = id to words
                            manager.select(id)
                        }
                    },
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 4.dp, bottom = 8.dp),
                )
            }
            tabs.undo?.let { notice ->
                UndoBar(
                    notice = notice,
                    onUndo = manager::undo,
                    onTimeout = manager::dismissUndo,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                )
            }
        }
    }
    }
}

/** A bookmark about to be saved ([existingId] null) or edited. */
private data class BookmarkDraft(val title: String, val url: String, val existingId: String?)

/** Long-press menu for a link. */
@Composable
private fun LinkMenu(
    press: LinkPress,
    onOpenInNewTab: () -> Unit,
    onOpenInBackgroundTab: () -> Unit,
    onOpenInSplit: () -> Unit,
    onBookmark: () -> Unit,
    onDownload: () -> Unit,
    onOpenMedia: (String) -> Unit,
    onSaveMedia: (String) -> Unit,
    onCopyImage: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onLens: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val offset = with(density) { DpOffset(press.x.toDp(), press.y.toDp()) }
    val media = press.media
    val isLink = press.url.isNotEmpty()
    // The same drawn icons as the tab tree's and the page's menus; they take the item's colour (greyed when off).
    @Composable fun shareIcon() = ShareGlyph(color = LocalContentColor.current, modifier = Modifier.size(24.dp))
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, offset = offset) {
        // A picture, video or sound first (a linked picture is mostly pressed for the picture), then the link.
        if (media != null) {
            val noun = when (media.kind) {
                org.epicormick.browser.engine.MediaKind.Image -> "image"
                org.epicormick.browser.engine.MediaKind.Video -> "video"
                org.epicormick.browser.engine.MediaKind.Audio -> "audio"
            }
            val web = media.src.startsWith("http://", true) || media.src.startsWith("https://", true)
            val isImage = media.kind == org.epicormick.browser.engine.MediaKind.Image
            val usable = web || (isImage && media.src.startsWith("data:", true))
            DropdownMenuItem(text = { Text("Open $noun in new tab") }, leadingIcon = { NewChildIcon() }, enabled = usable, onClick = { onOpenMedia(media.src); onDismiss() })
            // Only a web address can be fetched as a download (data: and blob: pictures belong to the page).
            DropdownMenuItem(text = { Text("Save $noun") }, leadingIcon = { DownloadIcon() }, enabled = web, onClick = { onSaveMedia(media.src); onDismiss() })
            if (isImage) {
                DropdownMenuItem(text = { Text("Copy image") }, leadingIcon = { CopyIcon() }, enabled = usable, onClick = { onCopyImage(media.src); onDismiss() })
            }
            DropdownMenuItem(
                text = { Text("Copy $noun address") }, leadingIcon = { LinkIcon() },
                enabled = web,
                onClick = { copyToClipboard(context, "$noun address", media.src); onDismiss() },
            )
            if (isImage) {
                // Google fetches the picture from its address, so only a web address will do.
                DropdownMenuItem(
                    text = { Text("Search with Google Lens") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    enabled = lensUrl(media.src) != null,
                    onClick = { onLens(media.src); onDismiss() },
                )
                DropdownMenuItem(text = { Text("Share image") }, leadingIcon = { shareIcon() }, enabled = usable, onClick = { onShareImage(media.src); onDismiss() })
            } else {
                DropdownMenuItem(text = { Text("Share $noun address") }, leadingIcon = { shareIcon() }, enabled = web, onClick = { shareText(context, media.src); onDismiss() })
            }
            if (isLink) androidx.compose.material3.HorizontalDivider()
        }
        if (isLink) {
            DropdownMenuItem(
                text = { Text("Open link in new tab") }, leadingIcon = { NewChildIcon() },
                onClick = { onOpenInNewTab(); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text("Open link in new background tab") }, leadingIcon = { NewChildIcon() },
                onClick = { onOpenInBackgroundTab(); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text("Open link in split view") }, leadingIcon = { SplitIcon() },
                onClick = { onOpenInSplit(); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text("Copy link address") }, leadingIcon = { LinkIcon() },
                onClick = { copyToClipboard(context, "link", press.url); onDismiss() },
            )
            DropdownMenuItem(
                text = { Text("Copy link text") }, leadingIcon = { CopyIcon() },
                enabled = press.text.isNotBlank(),
                onClick = { copyToClipboard(context, "link text", press.text.trim()); onDismiss() },
            )
            DropdownMenuItem(text = { Text("Download link") }, leadingIcon = { DownloadIcon() }, onClick = { onDownload(); onDismiss() })
            DropdownMenuItem(text = { Text("Bookmark link") }, leadingIcon = { StarGlyph(filled = false, color = LocalContentColor.current, modifier = Modifier.size(24.dp)) }, onClick = { onBookmark(); onDismiss() })
            DropdownMenuItem(text = { Text("Share link") }, leadingIcon = { shareIcon() }, onClick = { shareText(context, press.url); onDismiss() })
        }
    }
}

private fun copyToClipboard(context: android.content.Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}

/** Opens the system share sheet with [text] (an address) and, when known, a [subject] (the page title). */
private fun shareText(context: android.content.Context, text: String, subject: String? = null) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
        .apply { subject?.takeIf { it.isNotBlank() }?.let { putExtra(android.content.Intent.EXTRA_SUBJECT, it) } }
    try {
        context.startActivity(android.content.Intent.createChooser(send, null))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app to share with", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun UndoBar(
    notice: UndoNotice,
    onUndo: () -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(notice.serial) {
        delay(UNDO_WINDOW_MS)
        onTimeout()
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 4.dp)) {
            Text(if (notice.closedCount == 1) "1 tab closed" else "${notice.closedCount} tabs closed")
            TextButton(onClick = onUndo) { Text("Undo") }
        }
    }
}

private const val UNDO_WINDOW_MS = 8_000L

/** Narrower than this, the address bar moves to its own row. Half of the tablet in landscape stays above it. */
private val COMPACT_WIDTH = 700.dp
private val COMPACT_BUTTON = 40.dp

@Composable
private fun TabView(tab: BrowserTab, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // One view per tab: key() makes a new AndroidView when the selected tab changes.
    key(tab) {
        val view = remember { tab.createView(context) }
        DisposableEffect(view) { onDispose { tab.releaseView(view) } }
        AndroidView(factory = { view }, modifier = modifier)
    }
}

/** The main island. Buttons for features that do not exist yet are shown disabled. */
@Composable
private fun Pill(
    tabCount: Int,
    treeOpen: Boolean,
    adBlock: AdBlockState,
    onExtensions: () -> Unit,
    onHistory: () -> Unit,
    splitActive: Boolean,
    onSplit: () -> Unit,
    onSavePdf: () -> Unit,
    onPrint: () -> Unit,
    onFind: () -> Unit,
    onScreenshot: () -> Unit,
    translation: TranslationStatus,
    onTranslate: () -> Unit,
    userAgentLabel: String,
    onUserAgent: () -> Unit,
    onSitePermissions: () -> Unit,
    onCoverTracks: () -> Unit,
    onDownloads: () -> Unit,
    onExit: () -> Unit,
    dependenciesWarn: Boolean,
    onDependencies: () -> Unit,
    onAbout: () -> Unit,
    onSettings: () -> Unit,
    closedCount: Int,
    onClosedTabs: () -> Unit,
    onSetAdBlock: (Boolean) -> Unit,
    isPrivate: Boolean,
    onTogglePrivate: () -> Unit,
    onClosePrivate: () -> Unit,
    onToggleTree: () -> Unit,
    onNewTab: () -> Unit,
    onHome: () -> Unit,
) {
    // No background of its own: only the address bar is drawn as an island.
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        // [n]: expands the tab tree
        IconButton(onClick = onToggleTree) {
            val color = if (treeOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(26.dp).border(2.dp, color, RoundedCornerShape(7.dp)),
            ) {
                Text(
                    text = tabCount.toString(),
                    color = color,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
        // +: new child of the current tab, with the address bar focused
        IconButton(onClick = onNewTab) { Icon(Icons.Default.Add, contentDescription = "New tab") }
        // Ghost: grey = classic tabs are shown, white = private tabs are shown
        IconButton(onClick = onTogglePrivate) {
            GhostGlyph(
                color = if (isPrivate) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                modifier = Modifier.size(24.dp),
            )
        }
        // Home: the speed dial (bookmark page), in the current tab
        // Arcticons' house (CC BY-SA 4.0); Material's filled house before, see art/home-backup-v1.
        IconButton(onClick = onHome) {
            ArcticonGlyph(
                Arcticons.home,
                LocalContentColor.current,
                Modifier.size(24.dp).semantics { contentDescription = "Home" },
                line = 3.2f,
            )
        }
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Tab menu")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                when (adBlock.status) {
                    AdBlockStatus.Enabled -> DropdownMenuItem(
                        text = { Text("uBlock Origin: on (turn off)") },
                        leadingIcon = { ShieldGlyph(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp)) },
                        onClick = { menuOpen = false; onSetAdBlock(false) },
                    )
                    AdBlockStatus.Disabled -> DropdownMenuItem(
                        text = { Text("uBlock Origin: off (turn on)") },
                        leadingIcon = { ShieldGlyph(color = LocalContentColor.current.copy(alpha = 0.5f), modifier = Modifier.size(24.dp)) },
                        onClick = { menuOpen = false; onSetAdBlock(true) },
                    )
                    else -> {}
                }
                if (isPrivate) {
                    DropdownMenuItem(
                        text = { Text("Close all private tabs") },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                        onClick = { menuOpen = false; onClosePrivate() },
                    )
                }
                if (!isPrivate) {
                    DropdownMenuItem(
                        text = { Text("Recently closed tabs\u2026") },
                        leadingIcon = { RestoreIcon() },
                        enabled = closedCount > 0,
                        onClick = { menuOpen = false; onClosedTabs() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("History") },
                    leadingIcon = { HistoryIcon() },
                    onClick = { menuOpen = false; onHistory() },
                )
                if (!isPrivate) {
                    DropdownMenuItem(
                        text = { Text("Cover your tracks\u2026") },
                        leadingIcon = { FootprintsIcon() },
                        onClick = { menuOpen = false; onCoverTracks() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Find in page") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    onClick = { menuOpen = false; onFind() },
                )
                DropdownMenuItem(
                    text = { Text(if (splitActive) "Close split view" else "Split view") },
                    leadingIcon = { SplitIcon() },
                    onClick = { menuOpen = false; onSplit() },
                )
                DropdownMenuItem(
                    text = { Text("Save as PDF") },
                    leadingIcon = { PdfIcon() },
                    onClick = { menuOpen = false; onSavePdf() },
                )
                DropdownMenuItem(
                    text = { Text("Print\u2026") },
                    leadingIcon = { PrintIcon() },
                    onClick = { menuOpen = false; onPrint() },
                )
                DropdownMenuItem(
                    text = { Text("Screenshot") },
                    leadingIcon = { ScreenshotIcon() },
                    onClick = { menuOpen = false; onScreenshot() },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            when (translation) {
                                TranslationStatus.Translated -> "Show original"
                                TranslationStatus.Translating -> "Translating\u2026"
                                TranslationStatus.Failed -> "Translate this page\u2026"
                                TranslationStatus.Idle -> "Translate this page\u2026"
                            },
                        )
                    },
                    leadingIcon = { TranslateIcon() },
                    enabled = translation != TranslationStatus.Translating,
                    onClick = { menuOpen = false; onTranslate() },
                )
                DropdownMenuItem(
                    text = { Text("User agent: $userAgentLabel\u2026") },
                    leadingIcon = { UserAgentIcon() },
                    onClick = { menuOpen = false; onUserAgent() },
                )
                DropdownMenuItem(
                    text = { Text("Site permissions\u2026") },
                    leadingIcon = { EyeGlyph(EyeState.Granted, LocalContentColor.current, Modifier.size(24.dp)) },
                    onClick = { menuOpen = false; onSitePermissions() },
                )
                DropdownMenuItem(
                    text = { Text("Downloads") },
                    leadingIcon = { DownloadIcon() },
                    onClick = { menuOpen = false; onDownloads() },
                )
                DropdownMenuItem(
                    text = { Text("Extensions\u2026") },
                    leadingIcon = { ExtensionsIcon() },
                    onClick = { menuOpen = false; onExtensions() },
                )
                DropdownMenuItem(
                    text = { Text("Settings") },
                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    onClick = { menuOpen = false; onSettings() },
                )
                DropdownMenuItem(
                    text = { Text("Software dependencies") },
                    leadingIcon = {
                        if (dependenciesWarn) Icon(Icons.Default.Warning, contentDescription = "Needs attention", tint = WarningYellow)
                        else Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                    },
                    onClick = { menuOpen = false; onDependencies() },
                )
                DropdownMenuItem(
                    text = { Text("About") },
                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                    onClick = { menuOpen = false; onAbout() },
                )
                DropdownMenuItem(
                    text = { Text("Exit") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null) },
                    onClick = { menuOpen = false; onExit() },
                )
            }
        }
    }
}

@Composable
private fun AddressBar(
    url: String,
    tabId: String,
    secure: Boolean,
    siteInfo: Boolean,
    blockedCount: Int,
    onSiteInfo: () -> Unit,
    isPrivate: Boolean,
    shield: Boolean,
    shieldBadge: String,
    onShield: () -> Unit,
    eye: EyeState?,
    onEye: () -> Unit,
    reader: org.epicormick.browser.engine.ReaderState?,
    onReader: () -> Unit,
    engine: SearchEngine,
    onEngine: (SearchEngine) -> Unit,
    favicons: FaviconStore,
    bookmarked: Boolean,
    canBookmark: Boolean,
    onBookmark: () -> Unit,
    onShare: () -> Unit,
    onCopyUrl: () -> Unit,
    focusRequester: FocusRequester,
    onSubmit: (String) -> Unit,
    onTyped: (String?) -> Unit,
    onFocus: (Boolean) -> Unit,
    compact: Boolean,
    /** A sideways swipe on the bar: left to right is [forward] (the next tab), right to left the previous one. */
    onSwipe: (forward: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val text = rememberTextFieldState(url)
    // Tapping the bar to focus it selects the whole URL. The tap itself places the cursor a moment
    // after focus arrives, so select once that has happened; later taps move the cursor as usual.
    LaunchedEffect(focused) {
        if (focused) {
            delay(100)
            text.edit { selectAll() }
        }
    }
    // Follow the page while the user is not editing.
    LaunchedEffect(url, focused) { if (!focused) text.setTextAndPlaceCursorAtEnd(url) }
    // Switching tabs always shows the new tab's address, even while the bar has focus.
    LaunchedEffect(tabId) { text.setTextAndPlaceCursorAtEnd(url) }
    // Report what is typed, once it differs from what the bar held when it was tapped.
    val reportTyped by rememberUpdatedState(onTyped)
    LaunchedEffect(focused, tabId) {
        if (!focused) {
            reportTyped(null)
        } else {
            val before = text.text.toString()
            snapshotFlow { text.text.toString() }.collect { now ->
                reportTyped(now.takeIf { it != before && it.isNotBlank() })
            }
        }
    }

    val bar = barColors(isPrivate)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = bar.background,
        contentColor = bar.content,
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        // While the address is being edited, dragging moves the cursor and the selection instead.
        modifier = modifier.horizontalSwipe(enabled = { !focused }, onSwipe = onSwipe),
    ) {
        // A colour of the user's: the bar's text and icons (drawn in onSurface) take a colour that reads on it.
        MaterialTheme(colorScheme = bar.scheme) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp),
        ) {
            // The search engine: tap to pick another one for this tab.
            var engineMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { engineMenu = true }) { EngineGlyph(engine) }
                DropdownMenu(expanded = engineMenu, onDismissRequest = { engineMenu = false }) {
                    for (e in SearchEngine.entries) {
                        DropdownMenuItem(
                            text = { Text(e.label) },
                            leadingIcon = { EngineGlyph(e) },
                            trailingIcon = { if (e == engine) Text("\u2713") },
                            onClick = { engineMenu = false; onEngine(e) },
                        )
                    }
                }
            }
            // uBlock Origin for this site: opens its panel; the badge is the number of blocked requests.
            // While typing in a narrow bar, the buttons give their room to the text.
            val typing = compact && focused
            if (shield && !typing) {
                IconButton(onClick = onShield) {
                    ShieldGlyph(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(if (shieldBadge.isEmpty()) 24.dp else 28.dp),
                        count = shieldBadge,
                    )
                }
            }
            // What the site may use (location, camera...): red while it uses one of them. Tap to change.
            if (eye != null && !typing) {
                IconButton(onClick = onEye) {
                    EyeGlyph(eye, MaterialTheme.colorScheme.onSurface, Modifier.size(24.dp))
                }
            }
            // The lock (Arcticons; open and in the error colour when the page is not secure), with the number of
            // trackers blocked: tap for the connection, tracking and certificate. The emoji before: art/lock-backup-v1.
            if (siteInfo && !typing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable(onClick = onSiteInfo)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .semantics { contentDescription = if (secure) "Secure connection" else "Not secure" },
                ) {
                    ArcticonGlyph(
                        if (secure) Arcticons.lock else Arcticons.unlock,
                        if (secure) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        Modifier.size(22.dp),
                        line = 3.2f,
                    )
                    if (blockedCount > 0) {
                        Text(" $blockedCount", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            BasicTextField(
                state = text,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                onKeyboardAction = KeyboardActionHandler { onSubmit(text.text.toString()) },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = if (compact) 8.dp else 14.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        focused = it.isFocused
                        onFocus(it.isFocused)
                    },
            )
            // Reader view, when the page looks like an article: highlighted while it shows. Back, reload and
            // forward are in AddressActions, under the bar while it has the focus; a narrow bar has the reader there too.
            if (!compact && reader != null) {
                IconButton(onClick = onReader) {
                    CompositionLocalProvider(
                        LocalContentColor provides if (reader.on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    ) { ReaderIcon(Modifier.semantics { contentDescription = "Reader view" }) }
                }
            }
            if (!compact) IconButton(onClick = onBookmark, enabled = canBookmark) {
                // Empty star: not saved yet. Full star: already a bookmark.
                StarGlyph(
                    filled = bookmarked,
                    color = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    modifier = Modifier.size(24.dp),
                )
            }
            if (!compact) IconButton(onClick = onCopyUrl, enabled = canBookmark) {
                // The drawn glyph takes its colour from the button, which greys it out when disabled.
                LinkIcon(modifier = Modifier.semantics { contentDescription = "Copy address" })
            }
            if (!compact) IconButton(onClick = onShare, enabled = canBookmark) {
                ShareGlyph(
                    color = if (canBookmark) LocalContentColor.current else LocalContentColor.current.copy(alpha = 0.38f),
                    modifier = Modifier.size(24.dp),
                )
            }
            // Clear address: always there, on phone and tablet. The QR code is in AddressActions.
            IconButton(onClick = { text.clearText(); focusRequester.requestFocus() }) {
                Icon(Icons.Default.Close, contentDescription = "Clear address")
            }
        }
        }
    }
}

/**
 * Reports a mostly horizontal swipe of at least 48 dp. It watches before the children do and, once the finger
 * moves sideways, consumes it so no button is clicked and no text is scrolled. Taps pass through untouched.
 */
@Composable
private fun Modifier.horizontalSwipe(enabled: () -> Boolean, onSwipe: (rightwards: Boolean) -> Unit): Modifier {
    val isEnabled by rememberUpdatedState(enabled)
    val report by rememberUpdatedState(onSwipe)
    return pointerInput(Unit) {
        val distance = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!isEnabled()) return@awaitEachGesture
            var swiping = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val moved = change.position - down.position
                if (!swiping) {
                    val x = kotlin.math.abs(moved.x)
                    val y = kotlin.math.abs(moved.y)
                    if (x > viewConfiguration.touchSlop && x > y) swiping = true
                    else if (y > viewConfiguration.touchSlop) break
                }
                if (swiping) change.consume()
                if (!change.pressed) {
                    if (swiping && kotlin.math.abs(moved.x) >= distance) report(moved.x > 0)
                    break
                }
            }
        }
    }
}

/** The page buttons of a narrow address bar, shown under it while it has the focus. */
@Composable
private fun AddressActions(
    compact: Boolean,
    /** A page is showing (not the speed dial): reload and the page buttons make sense. */
    page: Boolean,
    loading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    reader: org.epicormick.browser.engine.ReaderState?,
    onReader: () -> Unit,
    bookmarked: Boolean,
    onStop: () -> Unit,
    onReload: () -> Unit,
    onBookmark: () -> Unit,
    onCopyUrl: () -> Unit,
    onShare: () -> Unit,
    onQr: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The accent outline keeps the bar visible over dark pages (Thomas, 2026-12-26).
    Surface(
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        modifier = modifier,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 16.dp),
            modifier = Modifier.padding(horizontal = if (compact) 6.dp else 12.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = onBack, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            // x stops a load; the same button refreshes once loaded
            if (!page) {
                // Nothing to reload on the speed dial: keep back and forward apart all the same.
            } else if (loading) {
                IconButton(onClick = onStop) { Icon(Icons.Default.Close, contentDescription = "Stop") }
            } else {
                IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, contentDescription = "Reload") }
            }
            IconButton(onClick = onForward, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
            }
            // A wide address bar has the rest itself, except the QR code; the speed dial has no page to save or share.
            if (!page) return@Row
            if (!compact) {
                IconButton(onClick = onQr) {
                    QrGlyph(LocalContentColor.current, Modifier.size(24.dp).semantics { contentDescription = "QR code" })
                }
                return@Row
            }
            if (reader != null) {
                IconButton(onClick = onReader) {
                    CompositionLocalProvider(
                        LocalContentColor provides if (reader.on) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    ) { ReaderIcon(Modifier.semantics { contentDescription = "Reader view" }) }
                }
            }
            IconButton(onClick = onBookmark) {
                StarGlyph(
                    filled = bookmarked,
                    color = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    modifier = Modifier.size(24.dp).semantics { contentDescription = "Bookmark" },
                )
            }
            IconButton(onClick = onCopyUrl) { LinkIcon(modifier = Modifier.semantics { contentDescription = "Copy address" }) }
            IconButton(onClick = onShare) {
                ShareGlyph(color = LocalContentColor.current, modifier = Modifier.size(24.dp).semantics { contentDescription = "Share" })
            }
            IconButton(onClick = onQr) {
                QrGlyph(LocalContentColor.current, Modifier.size(24.dp).semantics { contentDescription = "QR code" })
            }
        }
    }
}

/**
 * The share symbol: Arcticons' share icon ([Arcticons.share], CC BY-SA 4.0), with a thicker line. Our earlier
 * filled-dot version is kept in art/share-backup-v1.
 */
@Composable
private fun ShareGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    ArcticonGlyph(Arcticons.share, color, modifier, line = 3.2f)
}

/**
 * The bookmark button: Arcticons' star in a circle ([Arcticons.bookmark], CC BY-SA 4.0), with a thicker line; the
 * star is filled once the page is saved, so "empty" and "full" stay unmistakable. Our earlier plain star is kept
 * in art/bookmark-backup-v1.
 */
@Composable
private fun StarGlyph(filled: Boolean, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val outline = rememberArcticon(Arcticons.bookmark)
    val star = rememberArcticon(Arcticons.bookmarkStar)
    androidx.compose.foundation.Canvas(modifier) {
        if (filled) fillArcticon(star, color)
        drawArcticon(outline, color, line = 3.2f)
    }
}

/**
 * The uBlock Origin button: the empty shield of Arcticons ([Arcticons.shield], CC BY-SA 4.0), drawn with a thicker
 * line to match the eye beside it. Our earlier shield is kept in
 * art/shield-backup-v1.
 */
@Composable
private fun ShieldGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, count: String = "") {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val shield = rememberArcticon(Arcticons.shield)
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        // A line of 3.8 grid units is 8 % of the width, like the eye.
        drawArcticon(shield, color, line = 3.8f)
        // The count of blocked requests, inside the shield. Sized in dp, not sp, so a large system
        // font cannot push it over the outline; shrunk until it fits the inner width.
        if (count.isNotEmpty()) {
            val room = w * 0.5f
            var px = h * 0.40f
            var layout = measurer.measure(count, shieldCountStyle(color, px.toSp()))
            while (layout.size.width > room && px > h * 0.2f) {
                px *= 0.9f
                layout = measurer.measure(count, shieldCountStyle(color, px.toSp()))
            }
            drawText(
                layout,
                topLeft = androidx.compose.ui.geometry.Offset(
                    (w - layout.size.width) / 2f,
                    h * 0.49f - layout.size.height / 2f,
                ),
            )
        }
    }
}

private fun shieldCountStyle(color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.TextUnit) =
    androidx.compose.ui.text.TextStyle(
        color = color,
        fontSize = size,
        lineHeight = size,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
        ),
    )

/**
 * A ghost: the private tabs button. Arcticons' ghost ([Arcticons.ghost], CC BY-SA 4.0), with a thicker line. Our
 * earlier filled ghost is kept in art/ghost-backup-v1.
 */
@Composable
private fun GhostGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    ArcticonGlyph(Arcticons.ghost, color, modifier, line = 3.2f)
}

/**
 * The engine's mark, as an Arcticons line icon (CC BY-SA 4.0; the logo itself remains the engine's trademark).
 * Drawn here, so nothing is fetched. The favicon version is kept in art/engine-badge-backup-v1.
 */
@Composable
private fun EngineGlyph(engine: SearchEngine) {
    val icon = when (engine) {
        SearchEngine.Google -> Arcticons.google
        SearchEngine.DuckDuckGo -> Arcticons.duckDuckGo
    }
    // A thinner line than the shield: these marks have more detail.
    ArcticonGlyph(icon, LocalContentColor.current, Modifier.size(24.dp), line = 2.4f)
}
