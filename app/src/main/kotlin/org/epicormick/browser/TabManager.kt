/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.TabState
import org.epicormick.browser.tree.CloseResult
import org.epicormick.browser.tree.ClosedEntry
import org.epicormick.browser.tree.ClosedTabs
import org.epicormick.browser.tree.TabTree
import org.epicormick.browser.tree.UndoableTree

/** The address of a tab that shows the app's settings. The engine never loads it: the app draws the page. */
const val SETTINGS_URL = "epicormick:settings"

/** What we remember about a tab whether or not it has a live session. */
data class TabInfo(val url: String, val title: String)

data class StoredSession(
    val tree: TabTree,
    val selectedId: String,
    val infos: Map<String, TabInfo>,
    /** The recently closed tabs, newest first. */
    val closed: List<ClosedEntry> = emptyList(),
    /** Split view: the tabs in the first and second pane (null = no split) and how much the first pane takes. */
    val splitFirst: String? = null,
    val splitSecond: String? = null,
    val splitRatio: Float = 0.5f,
)

/** The two tabs of a split view (ids only): the first pane, the second pane, and the first pane's share. */
data class SplitPanes(val firstId: String, val secondId: String, val ratio: Float = 0.5f)

/** For private tabs: nothing is ever written to disk. */
object NoSessionStorage : SessionStorage {
    override fun load(): StoredSession? = null
    override fun save(session: StoredSession) {}
}

interface SessionStorage {
    /** The saved session, or null if there is none or it is damaged. */
    fun load(): StoredSession?
    fun save(session: StoredSession)
}

/** Shown after a bulk close so the user can undo it. [serial] distinguishes one notice from the next. */
data class UndoNotice(val closedCount: Int, val serial: Int)

data class TabsState(
    val tree: TabTree,
    val infos: Map<String, TabInfo>,
    val selectedId: String,
    val current: BrowserTab,
    val undo: UndoNotice?,
    /** Recently closed tabs, newest first (never filled for private tabs). */
    val closed: List<ClosedEntry> = emptyList(),
    /** Split view, when on. The selected tab is always one of its two. */
    val split: SplitView? = null,
)

/** Split view: the tab of each pane (the selected one is the focused pane) and the first pane's share, 0..1. */
data class SplitView(val firstId: String, val secondId: String, val first: BrowserTab, val second: BrowserTab, val ratio: Float)

/**
 * Owns the tab tree, the per-tab info and the live engine sessions.
 *
 * Only tabs that have been selected get a session (restored tabs stay unloaded until selected), and
 * a closed tab's session is closed at once. Call from the main thread.
 */
class TabManager(
    private val engine: BrowserEngine,
    private val storage: SessionStorage,
    private val scope: CoroutineScope,
    /** The address of a tab the manager opens by itself: the first one, and the one replacing the last closed. */
    private val homeUrl: () -> String,
    private val saveDelayMs: Long = 500,
    /** A private manager: its tabs are private sessions, and when the last one closes it calls [onEmptied]. */
    private val privateMode: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Whether a new tab asks for the desktop version of sites (read when the tab is created). */
    private val desktopDefault: () -> Boolean = { true },
    private val newEntryId: () -> String = { UUID.randomUUID().toString() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private class LiveTab(val tab: BrowserTab, val job: Job)

    private val history: UndoableTree
    private val infos = LinkedHashMap<String, TabInfo>()
    private val live = HashMap<String, LiveTab>()
    private var closedList: List<ClosedEntry> = emptyList()
    private var lastCloseEntryId: String? = null // the closed-tabs entry made by the close that Undo would reverse
    private val recent = ArrayList<String>() // tab ids, the one in front first, then the one before it...
    private val recordedUrl = HashMap<String, String>() // per tab: the address last reported as a visit
    // Blank tabs placed under a parent by default (`+`, split view), not by choice. Not saved.
    private val unplaced = HashSet<String>()

    /** A page finished loading in some tab: its address and title. Set by the app to feed the history. */
    var onVisit: ((url: String, title: String) -> Unit)? = null

    /** A page offered a file to download, in some tab. Set by the app. */
    var onDownload: ((org.epicormick.browser.engine.DownloadRequest) -> Unit)? = null

    /** Private mode only: the last tab was closed, so the manager is done (the app discards it). */
    var onEmptied: (() -> Unit)? = null

    /** A tab's page reported its visible text (classic tabs only), for the tab search. Set by the app. */
    var onPageText: ((tabId: String, url: String, text: String) -> Unit)? = null

    /** The title of an already reported page changed or arrived late. */
    var onTitle: ((url: String, title: String) -> Unit)? = null
    private var selectedId: String
    private var split: SplitPanes? = null
    private var lastSelected: String
    private var undoSerial = 0
    private var lastClosedCount = 0
    private var selectionBeforeClose: String? = null
    private var saveJob: Job? = null
    private var ready = false
    private val _state: MutableStateFlow<TabsState>

    val state: StateFlow<TabsState> get() = _state

    init {
        val stored = storage.load()?.takeIf { it.tree.size > 0 }
        closedList = if (privateMode) emptyList() else stored?.closed.orEmpty()
        if (stored != null) {
            history = UndoableTree(stored.tree)
            infos.putAll(stored.infos.filterKeys { it in stored.tree })
            selectedId = stored.selectedId.takeIf { it in stored.tree } ?: stored.tree.preorder().first().id
        } else {
            val id = newId()
            history = UndoableTree(TabTree.EMPTY.add(id, null))
            infos[id] = TabInfo(homeUrl(), "")
            selectedId = id
        }
        for (id in history.tree.ids) infos.putIfAbsent(id, BLANK)
        lastSelected = selectedId
        if (stored?.splitFirst != null && stored.splitSecond != null) {
            val a = stored.splitFirst
            val b = stored.splitSecond
            if (a in history.tree && b in history.tree && a != b && selectedId in setOf(a, b)) {
                split = SplitPanes(a, b, stored.splitRatio.coerceIn(MIN_RATIO, 1 - MIN_RATIO))
            }
        }
        _state = MutableStateFlow(snapshot(ensureLive(selectedId)))
        ready = true
        // A collector may already have run during setup; catch up with what the tabs report now.
        live.forEach { (id, l) -> onTabState(id, l.tab.state.value) }
    }

    // ---- selecting and opening

    fun select(id: String) {
        if (id !in history.tree) return
        selectedId = id
        ensureLive(id)
        commit(saveSoon = true)
    }

    /**
     * A swipe on the address bar: selects the next or previous tab in tree order ([TabTree.neighbour]). In split
     * view the other pane's tab is passed over, so the focus stays in this pane.
     */
    fun selectNeighbour(forward: Boolean) {
        val other = split?.let { if (it.firstId == selectedId) it.secondId else it.firstId }
        history.tree.neighbour(selectedId, forward, skip = other)?.let(::select)
    }

    /**
     * A new child of [parentId] (default: the current tab). Selected, unless [select] is false (a background
     * tab: it loads, but the current tab stays in front). Returns its id.
     */
    fun newChild(parentId: String? = selectedId, uri: String? = null, select: Boolean = true): String =
        addTab(parentId, uri, select)

    fun newRoot(uri: String? = null): String = addTab(null, uri)

    /**
     * The `+` button: a blank child of the current tab. It stays there only if the user builds on it; an address
     * loaded through [openUnrelated] takes it to the top level. Returns its id.
     */
    fun newTab(): String = newChild().also { unplaced += it }

    /**
     * Opens an address that does not come from the page of [tabId]: typed, a suggestion, a bookmark, a history
     * entry or another app. A page stays as it is and the address starts a new top-level branch. A blank tab
     * takes the address itself, and one from [newTab] moves to the top level first.
     */
    fun openUnrelated(uri: String, tabId: String = selectedId) {
        val tab = live[tabId]?.tab
        val url = tab?.state?.value?.url
        val blank = infos[tabId]?.url != SETTINGS_URL && (url == "" || url == "about:blank")
        if (tab == null || !blank) {
            newRoot(uri)
            return
        }
        if (unplaced.remove(tabId) && history.tree[tabId]?.parentId != null) {
            history.tree.moveToNewBranch(tabId)?.let(history::set)
            commit(saveSoon = true)
        }
        tab.load(uri)
    }

    /**
     * A copy of [id]: a new tab on the same address, right after it among its siblings, and selected.
     * Only the address is copied, not the page's history. Returns the new id, or null for an unknown tab.
     */
    fun duplicate(id: String): String? {
        val node = history.tree[id] ?: return null
        val copy = newId()
        var tree = history.tree.add(copy, node.parentId, openedFrom = node.openedFrom)
        val index = tree.children(node.parentId).indexOfFirst { it.id == id }
        tree = tree.move(copy, node.parentId, index + 1) ?: tree
        history.set(tree)
        val info = infos[id]
        infos[copy] = TabInfo(info?.url ?: "about:blank", info?.title ?: "")
        selectedId = copy
        ensureLive(copy) // not "fresh": reloading a page that is already in the history is not a new visit
        commit(saveSoon = true)
        return copy
    }

    /**
     * The page of [parentId] asked for a window (target=_blank, window.open): a new child tab, selected, whose
     * session the engine gives to the page. [uri] may be empty (a blank window the page fills itself).
     */
    private fun openWindow(parentId: String, uri: String): BrowserTab {
        val id = addTab(parentId, uri.ifEmpty { null }, select = true, popup = true)
        return live.getValue(id).tab
    }

    private fun addTab(parentId: String?, uri: String?, select: Boolean = true, popup: Boolean = false): String {
        val id = newId()
        var tree = history.tree
        if (parentId != null && parentId in tree) tree = tree.setCollapsed(parentId, false)
        val parent = parentId?.takeIf { it in tree }
        history.set(tree.add(id, parent, openedFrom = parent))
        infos[id] = TabInfo(uri ?: "about:blank", "")
        if (select) selectedId = id
        ensureLive(id, fresh = true, popup = popup)
        commit(saveSoon = true)
        return id
    }

    // ---- the settings tab

    /** Shows the settings in a tab of their own: the one already open, else a new child of the current tab. */
    fun openSettings() {
        val open = history.tree.preorder().map { it.id }.firstOrNull { infos[it]?.url == SETTINGS_URL }
        if (open != null) select(open) else addTab(selectedId, SETTINGS_URL)
    }

    /**
     * Leaves the settings tab [id] and returns to the tab used before it. It is closed without an undo notice
     * and without going to the closed tabs. A locked one is only left, and the only tab turns into a blank one.
     */
    fun closeSettings(id: String) {
        if (infos[id]?.url != SETTINGS_URL) return
        if (history.tree.size <= 1) {
            infos[id] = BLANK
            commit(saveSoon = true)
            return
        }
        val target = recent.firstOrNull { it != id && it in history.tree }
            ?: history.tree.preorder().map { it.id }.first { it != id }
        if (history.tree[id]?.locked == true) select(target)
        else applyClose(history.tree.closeTab(id), undoable = false, selectAfter = target)
    }

    // ---- split view

    /**
     * Turns split view on. With no [otherId] a new blank tab goes in the second pane (and is focused). With one,
     * that tab goes in the pane that is not focused (the focus stays where it is). Returns false if [otherId]
     * is the focused tab itself, or unknown.
     */
    fun startSplit(otherId: String? = null): Boolean {
        if (otherId == null) {
            val first = selectedId
            val second = addTab(first, null, select = false)
            unplaced += second
            split = SplitPanes(first, second, split?.ratio ?: 0.5f)
            selectedId = second
            ensureLive(second)
            commit(saveSoon = true)
            return true
        }
        if (otherId !in history.tree || otherId == selectedId) return false
        val current = split
        split = if (current == null) SplitPanes(selectedId, otherId)
        else if (current.firstId == selectedId) current.copy(secondId = otherId)
        else current.copy(firstId = otherId)
        ensureLive(otherId)
        commit(saveSoon = true)
        return true
    }

    /** Turns split view off; both tabs stay open and the focused one stays selected. */
    fun endSplit() {
        if (split == null) return
        split = null
        commit(saveSoon = true)
    }

    /** Puts each tab of the split in the other pane; the sizes and the focus stay. False if there is no split. */
    fun swapSplit(): Boolean {
        val current = split ?: return false
        split = current.copy(firstId = current.secondId, secondId = current.firstId)
        commit(saveSoon = true)
        return true
    }

    /** How much of the window the first pane takes (kept between [MIN_RATIO] and 1 - [MIN_RATIO]). */
    fun setSplitRatio(ratio: Float) {
        val current = split ?: return
        split = current.copy(ratio = ratio.coerceIn(MIN_RATIO, 1 - MIN_RATIO))
        commit(saveSoon = true)
    }

    /**
     * Keeps the split valid after any change. When the selection left the split (a new tab, a closed tab's
     * replacement), the pane that was focused takes the new tab; a split that lost a tab ends.
     */
    private fun normalizeSplit() {
        val sp = split ?: return
        val tree = history.tree
        if (selectedId == sp.firstId || selectedId == sp.secondId) {
            if (sp.firstId !in tree || sp.secondId !in tree) split = null
            return
        }
        val focusedWasFirst = lastSelected != sp.secondId
        val kept = if (focusedWasFirst) sp.secondId else sp.firstId
        if (kept !in tree) { split = null; return }
        split = if (focusedWasFirst) sp.copy(firstId = selectedId) else sp.copy(secondId = selectedId)
    }

    // ---- closing

    /** Closes one tab; its children move up. Returns false if nothing closed (locked or unknown). */
    fun closeTab(id: String): Boolean = applyClose(history.tree.closeTab(id), undoable = true)

    /**
     * Back, when the current tab has nothing left to go back to: closes it and selects the tab used before it
     * (the one that was in front last; the next one in the tree if that is gone). A locked tab is not closed,
     * only left. Returns false if this is the only tab: the caller decides what that means (the app exits).
     */
    fun closeSelectedAndReturn(): Boolean {
        val current = selectedId
        if (history.tree.size <= 1) return false
        val target = recent.firstOrNull { it != current && it in history.tree }
            ?: history.tree.preorder().map { it.id }.first { it != current }
        if (history.tree[current]?.locked == true) {
            select(target)
            return true
        }
        return applyClose(history.tree.closeTab(current), undoable = true, selectAfter = target)
    }

    fun closeBranch(id: String): Boolean = applyClose(history.tree.closeBranch(id), undoable = true)

    /** "Close all other tabs": only [keepId] stays (and locked tabs). */
    fun closeAllOtherTabs(keepId: String): Boolean = applyClose(history.tree.closeAllOtherTabs(keepId), undoable = true)

    /** "Close all other branches": [keepId] and its descendants become the first top-level branch. */
    fun closeOthers(keepId: String): Boolean = applyClose(history.tree.closeOthers(keepId), undoable = true)

    private fun applyClose(result: CloseResult, undoable: Boolean, selectAfter: String? = null): Boolean {
        if (result.closed.isEmpty()) return false
        val oldOrder = history.tree.preorder().map { it.id }
        val selectedBefore = selectedId
        if (undoable && !privateMode) {
            // Private tabs are never remembered. Everything else can be brought back from the list.
            val entry = ClosedTabs.snapshot(
                tree = history.tree,
                closed = result.closed,
                infoOf = { id -> infos[id]?.let { it.url to it.title } },
                id = newEntryId(),
                nowMs = clock(),
            )
            lastCloseEntryId = entry?.id
            if (entry != null) closedList = ClosedTabs.push(closedList, entry)
        }
        if (undoable) {
            history.setUndoable(result)
            undoSerial++
            lastClosedCount = result.closed.size
            selectionBeforeClose = selectedBefore
        } else {
            history.set(result.tree)
        }
        result.closed.forEach(::closeLive)

        if (history.tree.size == 0 && privateMode && onEmptied != null) {
            onEmptied?.invoke()
            return true
        }
        if (history.tree.size == 0) {
            // Never leave the user without a tab: open a fresh one (still undoable as part of the same action).
            val id = newId()
            history.replaceKeepingUndo(TabTree.EMPTY.add(id, null))
            infos[id] = TabInfo(homeUrl(), "")
            selectedId = id
        } else if (selectedId in result.closed) {
            selectedId = selectAfter?.takeIf { it in history.tree && it !in result.closed }
                ?: replacementFor(oldOrder, selectedId, result.closed)
        }
        ensureLive(selectedId)
        commit(saveSoon = true)
        return true
    }

    /** The tab that takes over the selection: the next one in tree order that is left, else the previous one. */
    private fun replacementFor(oldOrder: List<String>, closedSelected: String, closed: Set<String>): String {
        val i = oldOrder.indexOf(closedSelected)
        val tree = history.tree
        return oldOrder.drop(i + 1).firstOrNull { it in tree && it !in closed }
            ?: oldOrder.take(i).lastOrNull { it in tree && it !in closed }
            ?: tree.preorder().first().id
    }

    fun undo() {
        if (!history.undo()) return
        // The close is reversed, so it must not also be in the list of closed tabs.
        lastCloseEntryId?.let { id -> closedList = closedList.filterNot { it.id == id } }
        lastCloseEntryId = null
        val tree = history.tree
        live.keys.filter { it !in tree }.forEach(::closeLive)
        for (id in tree.ids) infos.putIfAbsent(id, BLANK)
        selectedId = selectionBeforeClose?.takeIf { it in tree }
            ?: selectedId.takeIf { it in tree }
            ?: tree.preorder().first().id
        ensureLive(selectedId)
        commit(saveSoon = true)
    }

    // ---- recently closed tabs

    /** Brings one entry of the closed list back and selects its first tab. False if it is not in the list. */
    fun restoreClosed(entryId: String): Boolean {
        val entry = closedList.firstOrNull { it.id == entryId } ?: return false
        selectedId = restoreEntry(entry).first()
        ensureLive(selectedId) // a reload of a known page: not a new visit
        commit(saveSoon = true)
        return true
    }

    /**
     * Brings everything back, newest close first (the reverse of the order they were closed in, which is
     * what puts each tab back at its old place), and selects the most recently closed tab.
     */
    fun restoreAllClosed(): Boolean {
        val entries = closedList
        if (entries.isEmpty()) return false
        var first: String? = null
        for (entry in entries) restoreEntry(entry).first().let { if (first == null) first = it }
        selectedId = first!!
        ensureLive(selectedId)
        commit(saveSoon = true)
        return true
    }

    /** Forgets the tabs closed at or after [sinceMs] (0: all of them). */
    fun clearClosedSince(sinceMs: Long) {
        val kept = closedList.filter { it.closedAt < sinceMs }
        if (kept.size == closedList.size) return
        closedList = kept
        commit(saveSoon = true)
    }

    fun clearClosed() {
        if (closedList.isEmpty()) return
        closedList = emptyList()
        commit(saveSoon = true)
    }

    /** Restores one entry into the tree and the infos, and removes it from the list. Returns the new ids. */
    private fun restoreEntry(entry: ClosedEntry): List<String> {
        val restored = ClosedTabs.restore(history.tree, entry, newId)
        history.set(restored.tree)
        entry.nodes.forEachIndexed { i, node ->
            infos[restored.ids[i]] = TabInfo(node.url.ifBlank { "about:blank" }, node.title)
        }
        closedList = closedList.filterNot { it.id == entry.id }
        return restored.ids
    }

    /** Ends the undo window (the notice timed out). */
    fun dismissUndo() {
        if (!history.canUndo) return
        history.set(history.tree)
        commit(saveSoon = false)
    }

    /** Closes every session and stops reporting. The manager is not usable afterwards. */
    fun shutdown() {
        saveJob?.cancel()
        onVisit = null
        onTitle = null
        onPageText = null
        onDownload = null
        onEmptied = null
        live.keys.toList().forEach(::closeLive)
    }

    // ---- locking and folding

    fun setLocked(id: String, locked: Boolean) = change { it.setLocked(id, locked) }

    fun setBranchLocked(id: String, locked: Boolean) = change { it.setBranchLocked(id, locked) }

    fun setCollapsed(id: String, collapsed: Boolean) = change { it.setCollapsed(id, collapsed) }

    /** Unfolds whatever hides [id] in the tree. Changes nothing (so Undo stays) when it already shows. */
    fun reveal(id: String) {
        val folded = history.tree.ancestors(id).filter { history.tree[it]?.collapsed == true }
        if (folded.isNotEmpty()) change { tree -> folded.fold(tree) { t, node -> t.setCollapsed(node, false) } }
    }

    /** Moves [id] and its descendants under [newParentId] (null = top level) at [index]. False if refused. */
    fun move(id: String, newParentId: String?, index: Int): Boolean {
        val moved = history.tree.move(id, newParentId, index) ?: return false
        unplaced -= id // dragged: the user chose its place
        history.set(if (newParentId != null) moved.setCollapsed(newParentId, false) else moved)
        commit(saveSoon = true)
        return true
    }

    private fun change(op: (TabTree) -> TabTree) {
        history.set(op(history.tree))
        commit(saveSoon = true)
    }

    // ---- sessions

    /**
     * The live session of [id], created if needed. A [fresh] tab was just opened by the user, so the page it
     * loads is a visit; a session recreated for an existing tab (after a restart, undo, or being selected
     * again) reloads a page that was visited before, which is not a new visit.
     */
    private fun ensureLive(id: String, fresh: Boolean = false, popup: Boolean = false): BrowserTab {
        live[id]?.let { return it.tab }
        val url = infos[id]?.url?.takeIf { it.isNotEmpty() && it != "about:blank" && it != SETTINGS_URL }
        if (!fresh) recordedUrl[id] = url.orEmpty()
        // A popup is loaded by the engine itself (the page asked for the window), so it gets no address here.
        val tab = engine.createTab(url.takeIf { !popup }, privateMode, org.epicormick.browser.engine.UserAgentSpec(desktop = desktopDefault()), popup)
        tab.onNewWindow = { uri -> if (id in history.tree) openWindow(id, uri) else null }
        tab.onCloseRequested = { if (id in history.tree) closeTab(id) }
        tab.onDownload = { request -> onDownload?.invoke(request) ?: request.close() }
        if (!privateMode) tab.onPageText = { pageUrl, text -> if (id in history.tree) onPageText?.invoke(id, pageUrl, text) }
        val job = scope.launch { tab.state.collect { onTabState(id, it) } }
        live[id] = LiveTab(tab, job)
        return tab
    }

    private fun closeLive(id: String) {
        recordedUrl.remove(id)
        live.remove(id)?.let {
            it.job.cancel()
            it.tab.onNewWindow = null
            it.tab.onCloseRequested = null
            it.tab.onDownload = null
            it.tab.onPageText = null
            it.tab.close()
        }
    }

    private fun onTabState(id: String, state: TabState) {
        if (!ready) return
        reportVisit(id, state)
        val old = infos[id] ?: return
        if (state.url.isEmpty() && state.title.isEmpty()) return // the tab has not reported anything yet
        // The empty session under the settings must not take the tab's address; a real page loaded in it does.
        if (old.url == SETTINGS_URL && (state.url.isEmpty() || state.url == "about:blank")) return
        // A tab that has not reported a title yet (a restored tab still loading) keeps the saved one,
        // as long as it is still on the same URL.
        val url = state.url.ifEmpty { old.url }
        val title = state.title.ifEmpty { if (url == old.url) old.title else "" }
        val new = TabInfo(url, title)
        if (new == old) return
        infos[id] = new
        commit(saveSoon = true)
    }

    /** Tells the history about a page that finished loading, once per address per tab, and about its title. */
    private fun reportVisit(id: String, state: TabState) {
        if (state.loading || state.loadFailed || state.url.isEmpty()) return
        if (recordedUrl[id] != state.url) {
            recordedUrl[id] = state.url
            onVisit?.invoke(state.url, state.title)
        } else if (state.title.isNotEmpty()) {
            onTitle?.invoke(state.url, state.title)
        }
    }

    // ---- state and persistence

    private fun commit(saveSoon: Boolean) {
        normalizeSplit()
        lastSelected = selectedId
        val keep = history.tree.ids + (history.undoSnapshot?.ids ?: emptySet())
        infos.keys.retainAll(keep)
        if (recent.firstOrNull() != selectedId) {
            recent.remove(selectedId)
            recent.add(0, selectedId)
        }
        recent.retainAll(history.tree.ids)
        _state.value = snapshot(live.getValue(selectedId).tab)
        if (saveSoon) scheduleSave()
    }

    private fun snapshot(current: BrowserTab) = TabsState(
        tree = history.tree,
        infos = infos.toMap(),
        selectedId = selectedId,
        current = current,
        undo = if (history.canUndo) UndoNotice(lastClosedCount, undoSerial) else null,
        closed = closedList,
        split = split?.let { sp ->
            SplitView(
                sp.firstId, sp.secondId,
                if (sp.firstId == selectedId) current else ensureLive(sp.firstId),
                if (sp.secondId == selectedId) current else ensureLive(sp.secondId),
                sp.ratio,
            )
        },
    )

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(saveDelayMs)
            writeNow()
        }
    }

    /** Saves immediately. Call when the app goes to the background. */
    fun flush() {
        saveJob?.cancel()
        writeNow()
    }

    private fun writeNow() {
        val tree = history.tree
        storage.save(StoredSession(tree, selectedId, infos.filterKeys { it in tree }, closedList, split?.firstId, split?.secondId, split?.ratio ?: 0.5f))
    }

    private companion object {
        val BLANK = TabInfo("about:blank", "")
        const val MIN_RATIO = 0.2f
    }
}
