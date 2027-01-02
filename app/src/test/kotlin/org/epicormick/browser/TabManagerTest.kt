/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.TabState
import org.epicormick.browser.tree.TabTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTab(
    val initialUri: String?,
    val isPrivate: Boolean = false,
    val desktop: Boolean = true,
    val popup: Boolean = false,
) : BrowserTab {
    val mutableState = MutableStateFlow(TabState(url = initialUri.orEmpty()))
    override val state: StateFlow<TabState> get() = mutableState
    override var onNewWindow: ((String) -> BrowserTab?)? = null
    override var onCloseRequested: (() -> Unit)? = null
    override var onLinkLongPress: ((org.epicormick.browser.engine.LinkPress) -> Unit)? = null
    override var onDownload: ((org.epicormick.browser.engine.DownloadRequest) -> Unit)? = null
    var closed = false

    override fun readUserAgent(onResult: (String?) -> Unit) = onResult(null)
    override fun setUserAgent(spec: org.epicormick.browser.engine.UserAgentSpec) {}
    override fun load(uri: String) { mutableState.value = mutableState.value.copy(url = uri) }
    override fun reload() {}
    override fun stop() {}
    override fun goBack() {}
    override fun goForward() {}
    override fun createView(context: Context): View = throw UnsupportedOperationException()
    override fun releaseView(view: View) {}
    override fun close() { closed = true }
}

private class FakeEngine : BrowserEngine {
    val created = ArrayList<FakeTab>()
    override fun createTab(initialUri: String?, private: Boolean, userAgent: org.epicormick.browser.engine.UserAgentSpec, popup: Boolean): BrowserTab =
        FakeTab(initialUri, private, userAgent.desktop, popup).also { created += it }
}

private class MemoryStorage(var saved: StoredSession? = null) : SessionStorage {
    override fun load(): StoredSession? = saved
    override fun save(session: StoredSession) { saved = session }
}

class TabManagerTest {
    private var counter = 0
    private val engine = FakeEngine()
    private val storage = MemoryStorage()

    private fun manager(engine: FakeEngine = this.engine, storage: MemoryStorage = this.storage) = TabManager(
        engine = engine,
        storage = storage,
        scope = CoroutineScope(Dispatchers.Unconfined),
        homeUrl = { HOME },
        saveDelayMs = 3_600_000, // never fires by itself in a test; flush() is explicit
        newId = { "t${++counter}" },
    )

    private fun TabManager.shape(parent: String? = null): String =
        state.value.tree.children(parent).joinToString(",") { n ->
            val kids = shape(n.id)
            if (kids.isEmpty()) n.id else "${n.id}($kids)"
        }

    private val TabManager.selected get() = state.value.selectedId
    private fun FakeEngine.tabFor(url: String) = created.last { it.initialUri == url }

    @Test fun anUnrelatedAddressOnAPageStartsANewBranch() {
        val m = manager()
        val child = m.newChild(uri = "https://a.example/")
        m.openUnrelated("https://b.example/")
        assertEquals("t1($child),t3", m.shape())
        assertEquals("t3", m.selected)
        assertEquals("https://a.example/", engine.tabFor("https://a.example/").state.value.url)
    }

    @Test fun aPlusTabMovesToANewBranchWhenItGetsAnAddress() {
        val m = manager()
        val plus = m.newTab()
        assertEquals("t1($plus)", m.shape())
        m.openUnrelated("https://b.example/")
        assertEquals("t1,$plus", m.shape())
        assertNull(m.state.value.tree[plus]!!.openedFrom)
        assertEquals("https://b.example/", m.state.value.current.state.value.url)
        // Placed now: going home and picking something else stays in this tab.
        m.state.value.current.load("about:blank")
        m.openUnrelated("https://c.example/")
        assertEquals("t1,$plus", m.shape())
    }

    @Test fun aNewChildFromTheTreeKeepsItsPlace() {
        val m = manager()
        val child = m.newChild()
        m.openUnrelated("https://b.example/")
        assertEquals("t1($child)", m.shape())
    }

    @Test fun swipingInSplitViewKeepsTheOtherPaneAndTheFocus() {
        val m = manager()
        val second = m.newChild()
        val third = m.newChild("t1")
        m.select("t1")
        assertTrue(m.startSplit(second))
        m.selectNeighbour(forward = true)
        assertEquals(third, m.selected)
        assertEquals(third, m.state.value.split?.firstId)
        assertEquals(second, m.state.value.split?.secondId)
    }

    @Test fun revealUnfoldsEveryFoldedAncestor() {
        val m = manager()
        val child = m.newChild()
        val grandchild = m.newChild(child)
        m.setCollapsed(child, true)
        m.setCollapsed("t1", true)
        m.reveal(grandchild)
        assertFalse(m.state.value.tree["t1"]!!.collapsed)
        assertFalse(m.state.value.tree[child]!!.collapsed)
    }

    @Test fun startsWithOneHomeTabSelectedAndLive() {
        val m = manager()
        assertEquals("t1", m.selected)
        assertEquals("t1", m.shape())
        assertEquals(1, engine.created.size)
        assertEquals(HOME, engine.created.single().initialUri)
    }

    @Test fun newChildIsAChildOfTheCurrentTabAndSelected() {
        val m = manager()
        val child = m.newChild()
        assertEquals("t1(t2)", m.shape())
        assertEquals(child, m.selected)
        assertEquals("t2", m.state.value.tree[child]!!.id)
        assertEquals("t1", m.state.value.tree[child]!!.openedFrom)
    }

    private fun FakeTab.finishLoad(url: String, title: String = "") {
        mutableState.value = mutableState.value.copy(url = url, title = title, loading = false)
    }

    @Test fun `a finished page load is a visit, a reload or a late title is not`() {
        val m = manager()
        val visits = ArrayList<Pair<String, String>>()
        val titles = ArrayList<Pair<String, String>>()
        m.onVisit = { u, t -> visits += u to t }
        m.onTitle = { u, t -> titles += u to t }
        val tab = engine.created.single()
        tab.mutableState.value = tab.mutableState.value.copy(url = "https://a.example/", loading = true)
        assertEquals(emptyList<Pair<String, String>>(), visits) // still loading
        tab.finishLoad("https://a.example/", "A")
        assertEquals(listOf("https://a.example/" to "A"), visits)
        tab.finishLoad("https://a.example/", "A") // same state again: nothing new
        tab.finishLoad("https://a.example/", "A2") // title changed later
        assertEquals(1, visits.size)
        assertEquals(listOf("https://a.example/" to "A2"), titles)
        tab.finishLoad("https://b.example/", "B")
        assertEquals(2, visits.size)
    }

    @Test fun `the page of a restored tab is not a new visit, a new tab's page is`() {
        val saved = MemoryStorage()
        manager(storage = saved).flush()
        val restoredEngine = FakeEngine()
        val m = manager(engine = restoredEngine, storage = saved)
        val visits = ArrayList<String>()
        m.onVisit = { u, _ -> visits += u }
        restoredEngine.created.single().finishLoad(HOME) // the restored tab reloads its own page
        assertEquals(emptyList<String>(), visits)
        m.newChild(uri = "https://new.example/")
        restoredEngine.tabFor("https://new.example/").finishLoad("https://new.example/", "New")
        assertEquals(listOf("https://new.example/"), visits)
    }

    @Test fun `duplicate puts a copy right after the original, selects it and loads the same page`() {
        val m = manager()
        val a = m.selected
        val b = m.newChild(uri = "https://b.example/")
        m.select(a)
        val c = m.newChild(uri = "https://c.example/")
        // t1(b, c): duplicate b -> the copy sits between b and c
        val copy = m.duplicate(b)!!
        assertEquals("$a($b,$copy,$c)", m.shape())
        assertEquals(copy, m.selected)
        assertEquals("https://b.example/", engine.created.last().initialUri)
        assertEquals("https://b.example/", m.state.value.infos[copy]!!.url)
    }

    @Test fun `duplicating a top level tab keeps it at the top level, and a tab with children does not copy them`() {
        val m = manager()
        val a = m.selected
        val child = m.newChild(uri = "https://b.example/")
        val copy = m.duplicate(a)!!
        assertEquals("$a($child),$copy", m.shape())
    }

    @Test fun `duplicating an unknown tab does nothing`() {
        val m = manager()
        assertNull(m.duplicate("nope"))
        assertEquals(1, m.state.value.tree.size)
    }

    @Test fun `a duplicate is not a new visit`() {
        val m = manager()
        val visits = ArrayList<String>()
        m.onVisit = { u, _ -> visits += u }
        val copy = m.duplicate(m.selected)!!
        engine.created.last().finishLoad(HOME, "Home")
        assertEquals(emptyList<String>(), visits)
        assertEquals(copy, m.selected)
    }

    @Test fun `new tabs follow the desktop default, read when each tab is created`() {
        var desktop = true
        val e = FakeEngine()
        val m = TabManager(
            engine = e, storage = MemoryStorage(), scope = CoroutineScope(Dispatchers.Unconfined), homeUrl = { HOME },
            saveDelayMs = 3_600_000, desktopDefault = { desktop }, newId = { "u${++counter}" },
        )
        assertTrue(e.created.single().desktop)
        desktop = false
        m.newChild(uri = "https://x.example/")
        assertTrue(!e.created.last().desktop)
    }

    // ---- back with nothing to go back to

    @Test fun `back closes the tab and returns to the one used before it, not the next in the tree`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        val c = m.open("https://c.example/", a)
        val d = m.open("https://d.example/", a)
        m.select(d)
        m.select(b) // used last before b: d. In tree order the next one after b would be c.
        assertTrue(m.closeSelectedAndReturn())
        assertEquals(d, m.selected)
        assertEquals("$a($c,$d)", m.shape())
    }

    @Test fun `back keeps going through the tabs in the order they were used`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        val c = m.open("https://c.example/", a) // selected: c, before it b, before that a
        assertTrue(m.closeSelectedAndReturn())
        assertEquals(b, m.selected)
        assertTrue(m.closeSelectedAndReturn())
        assertEquals(a, m.selected)
        assertTrue(!m.closeSelectedAndReturn()) // the only tab left: the caller exits
        assertEquals(1, m.state.value.tree.size)
    }

    @Test fun `back from a tab opened by a page returns to the page`() {
        val m = manager()
        val page = m.selected
        engine.created.first().onNewWindow!!.invoke("https://example.org/popup")
        assertTrue(m.selected != page)
        assertTrue(m.closeSelectedAndReturn())
        assertEquals(page, m.selected)
    }

    @Test fun `back on the only tab closes nothing`() {
        val m = manager()
        assertTrue(!m.closeSelectedAndReturn())
        assertEquals("t1", m.shape())
        assertTrue(engine.created.none { it.closed })
    }

    @Test fun `back on a locked tab leaves it open and goes to the last used one`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        m.setLocked(b, true)
        assertTrue(m.closeSelectedAndReturn())
        assertEquals(a, m.selected)
        assertEquals("$a($b)", m.shape()) // not closed
    }

    @Test fun `a tab closed by back can be undone`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        m.closeSelectedAndReturn()
        assertNotNull(m.state.value.undo)
        m.undo()
        assertEquals("$a($b)", m.shape())
    }

    // ---- recently closed tabs

    private val TabManager.closed get() = state.value.closed
    private fun TabManager.titleOf(entryIndex: Int) = closed[entryIndex].nodes.first().url

    private fun TabManager.open(url: String, parent: String? = selected): String {
        val id = newChild(parentId = parent, uri = url)
        engine.created.last().mutableState.value = TabState(url = url, title = url.substringAfter("//").substringBefore("."))
        return id
    }

    @Test fun `closing a tab puts it in the closed list, a blank tab is not worth it`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/")
        m.select(a)
        val blank = m.newChild(parentId = a)
        m.closeTab(blank)
        assertEquals(0, m.closed.size)
        m.closeTab(b)
        assertEquals(1, m.closed.size)
        assertEquals("https://b.example/", m.titleOf(0))
    }

    @Test fun `restoring a closed tab brings it back at its old place, selected, and empties the list`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        val c = m.open("https://c.example/", a)
        m.closeTab(b)
        assertEquals("$a($c)", m.shape())
        assertTrue(m.restoreClosed(m.closed.single().id))
        val back = m.selected
        assertEquals("$a($back,$c)", m.shape()) // b was the first child
        assertEquals("https://b.example/", m.state.value.infos[back]!!.url)
        assertEquals(0, m.closed.size)
        assertEquals("https://b.example/", engine.created.last().initialUri)
    }

    @Test fun `a closed branch is one entry and comes back whole`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        val d = m.open("https://d.example/", b)
        m.closeBranch(b)
        assertEquals(1, m.closed.size)
        assertEquals(2, m.closed.single().nodes.size)
        m.restoreClosed(m.closed.single().id)
        val tree = m.state.value.tree
        assertEquals(3, tree.size)
        val restoredB = tree.children(a).single().id
        assertEquals(1, tree.children(restoredB).size)
        assertEquals("https://d.example/", m.state.value.infos[tree.children(restoredB).single().id]!!.url)
    }

    @Test fun `restoring all brings back every close, newest first selected`() {
        val m = manager()
        val a = m.selected
        val b = m.open("https://b.example/", a)
        val c = m.open("https://c.example/", a)
        m.closeTab(b)
        m.closeTab(c)
        assertEquals(2, m.closed.size)
        assertTrue(m.restoreAllClosed())
        assertEquals(0, m.closed.size)
        assertEquals(3, m.state.value.tree.size)
        assertEquals("https://c.example/", m.state.value.infos[m.selected]!!.url) // closed last
    }

    @Test fun `undo takes the close out of the list again`() {
        val m = manager()
        val b = m.open("https://b.example/")
        m.closeTab(b)
        assertEquals(1, m.closed.size)
        m.undo()
        assertEquals(0, m.closed.size)
        assertEquals(2, m.state.value.tree.size)
    }

    @Test fun `clearing the list forgets everything`() {
        val m = manager()
        m.closeTab(m.open("https://b.example/"))
        m.clearClosed()
        assertEquals(0, m.closed.size)
        assertTrue(!m.restoreAllClosed())
    }

    @Test fun `the closed list survives a restart`() {
        val saved = MemoryStorage()
        val m = manager(storage = saved)
        m.closeTab(m.open("https://b.example/"))
        m.flush()
        val again = manager(engine = FakeEngine(), storage = saved)
        assertEquals(1, again.closed.size)
        assertEquals("https://b.example/", again.titleOf(0))
        assertTrue(again.restoreClosed(again.closed.single().id))
    }

    @Test fun `the list keeps only the newest 25`() {
        val m = manager()
        repeat(30) { i -> m.closeTab(m.open("https://t$i.example/")) }
        assertEquals(25, m.closed.size)
        assertEquals("https://t29.example/", m.titleOf(0))
    }

    @Test fun `private tabs are never remembered`() {
        val p = privateManager()
        val child = p.newChild(uri = "https://p.example/")
        engine.created.last().mutableState.value = TabState(url = "https://p.example/")
        p.closeTab(child)
        assertEquals(0, p.closed.size)
    }

    // ---- private tabs

    private fun privateManager(engine: FakeEngine = this.engine) = TabManager(
        engine = engine,
        storage = NoSessionStorage,
        scope = CoroutineScope(Dispatchers.Unconfined),
        homeUrl = { "about:blank" },
        privateMode = true,
        newId = { "p${++counter}" },
    )

    @Test fun `classic tabs are not private, private tabs are, including their children`() {
        manager()
        assertTrue(engine.created.none { it.isPrivate })
        val p = privateManager()
        p.newChild(uri = "https://p.example/")
        assertTrue(engine.created.filter { it.initialUri != HOME }.all { it.isPrivate })
        assertTrue(engine.created.last().isPrivate)
    }

    @Test fun `closing the last private tab reports the manager as emptied instead of opening a new tab`() {
        val p = privateManager()
        var emptied = 0
        p.onEmptied = { emptied++ }
        val before = engine.created.size
        assertTrue(p.closeTab(p.selected))
        assertEquals(1, emptied)
        assertEquals(before, engine.created.size) // no replacement tab
    }

    @Test fun `closing one of several private tabs keeps the manager`() {
        val p = privateManager()
        var emptied = 0
        p.onEmptied = { emptied++ }
        val child = p.newChild(uri = "https://p.example/")
        p.closeTab(child)
        assertEquals(0, emptied)
    }

    @Test fun `a classic manager still opens a fresh tab when its last one closes`() {
        val m = manager()
        m.closeTab(m.selected)
        assertEquals(1, m.state.value.tree.size)
    }

    @Test fun `shutdown closes every private session`() {
        val e = FakeEngine()
        val p = privateManager(e)
        p.newChild(uri = "https://p.example/")
        p.shutdown()
        assertTrue(e.created.all { it.closed })
    }

    @Test fun `private storage keeps nothing`() {
        NoSessionStorage.save(StoredSession(org.epicormick.browser.tree.TabTree.EMPTY.add("a", null), "a", emptyMap()))
        assertNull(NoSessionStorage.load())
    }

    @Test fun `the ghost switches between classic and private, keeping the private tabs`() {
        val e = FakeEngine()
        val classic = manager(engine = e)
        var made = 0
        val spaces = TabSpaces(classic) { made++; privateManager(e) }
        assertTrue(!spaces.isPrivate)
        spaces.togglePrivate()
        assertTrue(spaces.isPrivate)
        val p = spaces.active.value
        p.newChild(uri = "https://p.example/")
        spaces.togglePrivate()
        assertTrue(!spaces.isPrivate)
        assertTrue(spaces.active.value === classic)
        spaces.togglePrivate()
        assertTrue(spaces.active.value === p) // same private tabs, not new ones
        assertEquals(1, made)
        assertEquals(2, p.state.value.tree.size)
    }

    @Test fun `private tabs exist from the first ghost tap until they are closed`() {
        val e = FakeEngine()
        val spaces = TabSpaces(manager(engine = e)) { privateManager(e) }
        assertTrue(!spaces.hasPrivateTabs)
        spaces.togglePrivate()
        assertTrue(spaces.hasPrivateTabs)
        spaces.hidePrivate()
        assertTrue(spaces.hasPrivateTabs) // hidden, not closed
        spaces.closePrivate()
        assertTrue(!spaces.hasPrivateTabs)
    }

    @Test fun `hiding the private tabs shows classic again but keeps them`() {
        val e = FakeEngine()
        val spaces = TabSpaces(manager(engine = e)) { privateManager(e) }
        spaces.togglePrivate()
        val p = spaces.active.value
        spaces.hidePrivate()
        assertTrue(!spaces.isPrivate)
        assertTrue(e.created.filter { it.isPrivate }.none { it.closed })
        spaces.togglePrivate()
        assertTrue(spaces.active.value === p)
        spaces.hidePrivate() // hiding twice, or from classic, is harmless
        spaces.hidePrivate()
        assertTrue(!spaces.isPrivate)
    }

    @Test fun `closing all private tabs, or the last one, goes back to classic and forgets them`() {
        val e = FakeEngine()
        val classic = manager(engine = e)
        val spaces = TabSpaces(classic) { privateManager(e) }
        spaces.togglePrivate()
        val first = spaces.active.value
        spaces.closePrivate()
        assertTrue(spaces.active.value === classic)
        assertTrue(e.created.filter { it.isPrivate }.all { it.closed })
        spaces.togglePrivate()
        assertTrue(spaces.active.value !== first) // a new private manager

        val only = spaces.active.value
        only.closeTab(only.state.value.selectedId) // the last private tab
        assertTrue(spaces.active.value === classic)
    }

    @Test fun aBackgroundChildKeepsTheSelectionAndStillLoads() {
        val m = manager()
        val child = m.newChild(uri = "https://bg.example/", select = false)
        assertEquals("t1", m.selected)
        assertEquals("t1($child)", m.shape())
        assertEquals("https://bg.example/", engine.tabFor("https://bg.example/").initialUri)
    }

    @Test fun newChildUnfoldsACollapsedParent() {
        val m = manager()
        m.newChild()
        m.setCollapsed("t1", true)
        m.select("t1")
        m.newChild()
        assertFalse(m.state.value.tree["t1"]!!.collapsed)
    }

    @Test fun newRootIsATopLevelTab() {
        val m = manager()
        m.newChild()
        m.newRoot()
        assertEquals("t1(t2),t3", m.shape())
    }

    @Test fun aPageOpeningANewWindowGetsAChildTabThatIsSelected() {
        val m = manager()
        val answer = engine.created.first().onNewWindow!!.invoke("https://example.org/popup")
        assertEquals("t1(t2)", m.shape())
        assertEquals("t2", m.selected)
        // The page gets the new tab's own session (the engine loads the address into it), not a copy.
        assertTrue(answer === engine.created.last())
        assertTrue(engine.created.last().popup)
        assertNull(engine.created.last().initialUri) // the engine loads the page; the tab is not given it twice
        assertEquals("https://example.org/popup", m.state.value.infos["t2"]!!.url)
    }

    @Test fun `a blank window request, as window open of nothing, still gives the page a tab`() {
        val m = manager()
        val answer = engine.created.first().onNewWindow!!.invoke("")
        assertTrue(answer === engine.created.last() && engine.created.last().popup)
        assertEquals("t1(t2)", m.shape())
        assertEquals("about:blank", m.state.value.infos["t2"]!!.url)
    }

    @Test fun `a window request from a tab that is gone gets no tab`() {
        val m = manager()
        val first = engine.created.first()
        m.closeTab("t1")
        assertNull(first.onNewWindow) // detached when its tab closed
        assertEquals(1, m.state.value.tree.size)
    }

    @Test fun `a page closing its own window closes the tab`() {
        val m = manager()
        engine.created.first().onNewWindow!!.invoke("https://example.org/popup")
        engine.created.last().onCloseRequested!!.invoke()
        assertEquals("t1", m.shape())
    }

    @Test fun closingTheSelectedTabSelectsTheNextOneInTreeOrder() {
        val m = manager()
        m.newChild()            // t2 under t1
        m.newChild("t1")        // t3 under t1
        m.select("t2")
        assertTrue(m.closeTab("t2"))
        assertEquals("t3", m.selected)
        assertEquals("t1(t3)", m.shape())
    }

    @Test fun closingASingleTabCanBeUndoneToo() {
        val m = manager()
        m.newChild()
        assertTrue(m.closeTab("t2"))
        assertEquals(1, m.state.value.undo!!.closedCount)
        m.undo()
        assertEquals("t1(t2)", m.shape())
        assertEquals("t2", m.selected)
    }

    @Test fun movingATabBringsItsChildrenAlongAndEndsUndo() {
        val m = manager()
        m.newChild()              // t2
        m.newChild()              // t3 under t2
        m.newRoot()               // t4
        m.closeTab("t4"); m.newRoot()   // t5; the undo window is now over
        assertTrue(m.move("t2", "t5", 0))
        assertEquals("t1,t5(t2(t3))", m.shape())
        assertNull(m.state.value.undo)
    }

    @Test fun movingATabUnderItsOwnDescendantIsRefused() {
        val m = manager()
        m.newChild()
        m.newChild()
        assertFalse(m.move("t2", "t3", 0))
        assertEquals("t1(t2(t3))", m.shape())
    }

    @Test fun closingTheLastTabInOrderSelectsThePreviousOne() {
        val m = manager()
        m.newChild()
        m.newChild("t1")
        assertEquals("t3", m.selected)
        m.closeTab("t3")
        assertEquals("t2", m.selected)
    }

    @Test fun closingATabClosesItsSessionButKeepsChildrenAlive() {
        val m = manager()
        m.newChild()   // t2 (live)
        m.newChild()   // t3 under t2 (live)
        val tabs = engine.created.toList()
        m.closeTab("t2")
        assertTrue(tabs[1].closed)
        assertFalse(tabs[2].closed)
        assertEquals("t1(t3)", m.shape())
    }

    @Test fun closingTheOnlyTabOpensAFreshHomeTab() {
        val m = manager()
        assertTrue(m.closeTab("t1"))
        assertEquals("t2", m.selected)
        assertEquals("t2", m.shape())
        assertEquals(HOME, engine.created.last().initialUri)
    }

    @Test fun aLockedTabCannotBeClosed() {
        val m = manager()
        m.newChild()
        m.setLocked("t2", true)
        assertFalse(m.closeTab("t2"))
        assertEquals("t1(t2)", m.shape())
        assertNull(m.state.value.undo)
    }

    @Test fun closeBranchOffersUndoAndUndoBringsTheBranchBack() {
        val m = manager()
        m.newChild()                  // t2
        m.newChild()                  // t3 under t2
        m.select("t1")
        m.newChild("t1")              // t4 under t1
        m.select("t3")
        assertTrue(m.closeBranch("t2"))
        assertEquals("t1(t4)", m.shape())
        assertTrue(engine.created[1].closed && engine.created[2].closed)   // t2 and t3
        assertFalse(engine.created[3].closed)                              // t4
        assertEquals(2, m.state.value.undo!!.closedCount)
        assertEquals("t4", m.selected) // t3 was selected; next tab in order

        m.undo()
        assertEquals("t1(t2(t3),t4)", m.shape())
        assertEquals("t3", m.selected)       // the selection from before the close comes back
        assertNull(m.state.value.undo)
        assertNotNull(m.state.value.infos["t3"])
    }

    @Test fun undoRecreatesTheRestoredTabsSessionsFromTheirUrls() {
        val m = manager()
        m.newChild(uri = "https://example.org/a")
        m.select("t1")
        m.closeBranch("t2")
        m.undo()
        m.select("t2")
        assertEquals("https://example.org/a", engine.tabFor("https://example.org/a").initialUri)
        assertEquals(2, engine.created.count { it.initialUri == "https://example.org/a" })
    }

    @Test fun closeOthersLeavesTheCurrentTabAsTheOnlyRootAndCanBeUndone() {
        val m = manager()
        m.newChild()              // t2
        m.select("t1")
        m.newChild("t1")          // t3
        m.newRoot()               // t4
        m.select("t2")
        assertTrue(m.closeOthers("t2"))
        assertEquals("t2", m.shape())
        assertEquals("t2", m.selected)
        m.undo()
        assertEquals("t1(t2,t3),t4", m.shape())
    }

    @Test fun closeAllOtherTabsKeepsOnlyTheTabAndLockedOnesAndCanBeUndone() {
        val m = manager()
        m.newChild()              // t2
        m.select("t1")
        m.newChild("t1")          // t3
        m.newRoot()               // t4
        m.setLocked("t3", true)
        m.select("t2")
        assertTrue(m.closeAllOtherTabs("t2"))
        assertEquals("t2,t3", m.shape())
        assertEquals("t2", m.selected)
        m.undo()
        assertEquals("t1(t2,t3),t4", m.shape())
    }

    @Test fun lockedTabsSurviveCloseOthers() {
        val m = manager()
        m.newRoot()      // t2
        m.newRoot()      // t3
        m.setLocked("t2", true)
        m.closeOthers("t3")
        assertEquals("t3,t2", m.shape())
    }

    @Test fun anyOtherChangeEndsTheUndoWindow() {
        val m = manager()
        m.newChild()
        m.closeBranch("t2")
        assertNotNull(m.state.value.undo)
        m.newRoot()
        assertNull(m.state.value.undo)
        m.undo() // nothing to undo: must not throw or change anything
        assertEquals("t1,t3", m.shape())
    }

    @Test fun dismissUndoEndsTheWindowAndForgetsTheClosedTabs() {
        val m = manager()
        m.newChild(uri = "https://example.org/a")
        m.select("t1")
        m.closeBranch("t2")
        assertNotNull(m.state.value.infos["t2"])   // kept while undo is possible
        m.dismissUndo()
        assertNull(m.state.value.undo)
        assertNull(m.state.value.infos["t2"])
    }

    @Test fun emptyingTheTreeWithABulkCloseStillAllowsUndo() {
        val m = manager()
        m.newChild()
        assertTrue(m.closeBranch("t1"))
        assertEquals("t3", m.shape())              // fresh home tab
        m.undo()
        assertEquals("t1(t2)", m.shape())
        assertTrue(engine.created.last { it.initialUri == HOME }.closed)   // the fresh home tab is gone
        assertEquals("t2", m.selected)
    }

    @Test fun tabInfoFollowsWhatThePageReports() {
        val m = manager()
        val tab = engine.created.single()
        tab.mutableState.value = TabState(url = "https://example.org/", title = "Example")
        assertEquals(TabInfo("https://example.org/", "Example"), m.state.value.infos["t1"])
    }

    // ---- persistence

    @Test fun flushSavesAndANewManagerRestoresTreeSelectionAndInfo() {
        val m = manager()
        m.newChild(uri = "https://example.org/a")
        engine.created.last().mutableState.value = TabState(url = "https://example.org/a", title = "A page")
        m.newRoot()
        m.setLocked("t2", true)
        m.setCollapsed("t1", true)
        m.select("t2")
        m.flush()

        val engine2 = FakeEngine()
        val restored = manager(engine2, storage)
        assertEquals("t1(t2),t3", restored.shape())
        assertEquals("t2", restored.selected)
        assertTrue(restored.state.value.tree["t2"]!!.locked)
        assertTrue(restored.state.value.tree["t1"]!!.collapsed)
        assertEquals(TabInfo("https://example.org/a", "A page"), restored.state.value.infos["t2"])
    }

    @Test fun restoredTabsStayUnloadedUntilSelected() {
        val m = manager()
        m.newChild(uri = "https://example.org/a")
        m.newRoot(uri = "https://example.org/b")
        m.flush()

        val engine2 = FakeEngine()
        val restored = manager(engine2, storage)
        assertEquals(1, engine2.created.size)                 // only the selected tab
        assertEquals("https://example.org/b", engine2.created.single().initialUri)
        restored.select("t2")
        assertEquals(2, engine2.created.size)
        assertEquals("https://example.org/a", engine2.created.last().initialUri)
    }

    @Test fun aBrokenSavedSessionStartsFresh() {
        val m = manager(storage = MemoryStorage(null))
        assertEquals("t1", m.shape())
    }

    @Test fun aSavedSessionWithAnUnknownSelectionFallsBackToTheFirstTab() {
        val tree = TabTree.EMPTY.add("a", null).add("b", null)
        val s = MemoryStorage(StoredSession(tree, "gone", mapOf("a" to TabInfo("https://a.example/", "A"))))
        val m = manager(storage = s)
        assertEquals("a", m.selected)
        assertEquals(BLANK, m.state.value.infos["b"])   // missing info is filled in
    }

    @Test fun savedInfoIsLimitedToTabsThatExist() {
        val m = manager()
        m.newChild(uri = "https://example.org/a")
        m.closeTab("t2")
        m.flush()
        assertEquals(setOf("t1"), storage.saved!!.infos.keys)
    }

    private companion object {
        const val HOME = "https://duckduckgo.com"
        val BLANK = TabInfo("about:blank", "")
    }

    // ---- split view

    @Test fun `starting a split puts a new tab in the second pane and focuses it`() {
        val m = manager()
        assertTrue(m.startSplit())
        val split = m.state.value.split!!
        assertEquals("t1", split.firstId)
        assertEquals("t2", split.secondId)
        assertEquals("t2", m.selected)
        assertEquals("t1(t2)", m.shape())
    }

    @Test fun `swapping the panes keeps the sizes and the focused tab`() {
        val m = manager()
        m.startSplit() // panes t1 | t2, focus t2
        m.setSplitRatio(0.3f)
        assertTrue(m.swapSplit())
        val split = m.state.value.split!!
        assertEquals("t2" to "t1", split.firstId to split.secondId)
        assertEquals(0.3f, split.ratio, 0f)
        assertEquals("t2", m.selected)
        m.endSplit()
        assertFalse(m.swapSplit())
    }

    @Test fun `selecting the other pane's tab only moves the focus`() {
        val m = manager()
        m.startSplit()
        m.select("t1")
        val split = m.state.value.split!!
        assertEquals("t1", m.selected)
        assertEquals("t1" to "t2", split.firstId to split.secondId)
    }

    @Test fun `a new tab opened in the focused pane replaces that pane's tab`() {
        val m = manager()
        m.startSplit() // panes t1 | t2, focus t2
        m.select("t1")
        val opened = m.newChild() // from the focused first pane
        val split = m.state.value.split!!
        assertEquals(opened to "t2", split.firstId to split.secondId)
        assertEquals(opened, m.selected)
    }

    @Test fun `selecting a tab outside the split replaces the focused pane's tab`() {
        val m = manager()
        val c = m.newChild(select = false) // t2, not in the split
        m.startSplit(c) // panes t1 | t2? no: t2 is c
        assertEquals("t1" to c, m.state.value.split!!.let { it.firstId to it.secondId })
        val third = m.newChild(parentId = null, select = false)
        m.select(third)
        val split = m.state.value.split!!
        assertEquals(third to c, split.firstId to split.secondId)
    }

    @Test fun `closing a tab of the split ends it and keeps the other tab`() {
        val m = manager()
        m.startSplit()
        m.closeTab("t2")
        assertNull(m.state.value.split)
        assertEquals("t1", m.selected)
        assertEquals("t1", m.shape())
    }

    @Test fun `closing the unfocused pane's tab ends the split`() {
        val m = manager()
        m.startSplit()
        m.select("t1")
        m.closeTab("t2")
        assertNull(m.state.value.split)
        assertEquals("t1", m.selected)
    }

    @Test fun `the focused tab cannot be put in the other pane`() {
        val m = manager()
        assertFalse(m.startSplit("t1"))
        assertFalse(m.startSplit("nope"))
        assertNull(m.state.value.split)
    }

    @Test fun `ending the split keeps both tabs`() {
        val m = manager()
        m.startSplit()
        m.endSplit()
        assertNull(m.state.value.split)
        assertEquals("t1(t2)", m.shape())
    }

    @Test fun `the split ratio is limited`() {
        val m = manager()
        m.startSplit()
        m.setSplitRatio(0.01f)
        assertEquals(0.2f, m.state.value.split!!.ratio, 0.0001f)
        m.setSplitRatio(0.9f)
        assertEquals(0.8f, m.state.value.split!!.ratio, 0.0001f)
    }

    @Test fun `a split survives a restart`() {
        val saved = MemoryStorage()
        val m = manager(storage = saved)
        m.startSplit()
        m.setSplitRatio(0.35f)
        m.flush()
        val restored = manager(engine = FakeEngine(), storage = saved)
        val split = restored.state.value.split!!
        assertEquals("t1" to "t2", split.firstId to split.secondId)
        assertEquals(0.35f, split.ratio, 0.0001f)
        assertEquals("t2", restored.selected)
    }

    // ---- the settings tab

    @Test fun `settings open in one child tab that the engine never loads`() {
        val m = manager()
        m.openSettings()
        assertEquals("t1(t2)", m.shape())
        assertEquals("t2", m.selected)
        assertEquals(null, engine.created.last().initialUri)
        engine.created.last().mutableState.value = TabState(url = "about:blank")
        assertEquals(SETTINGS_URL, m.state.value.infos["t2"]!!.url)
        assertEquals("Settings", tabLabel(m.state.value.infos["t2"]))
        m.select("t1")
        m.openSettings()
        assertEquals("t1(t2)", m.shape())
        assertEquals("t2", m.selected)
    }

    @Test fun `leaving the settings returns without undo or a closed entry`() {
        val m = manager()
        m.openSettings()
        m.closeSettings("t2")
        assertEquals("t1", m.shape())
        assertEquals("t1", m.selected)
        assertNull(m.state.value.undo)
        assertTrue(m.state.value.closed.isEmpty())
    }

    @Test fun `the settings tab survives a restart and a page loaded in it replaces it`() {
        val saved = MemoryStorage()
        val m = manager(storage = saved)
        m.openSettings()
        m.flush()
        val fresh = FakeEngine()
        val restored = manager(engine = fresh, storage = saved)
        assertEquals(SETTINGS_URL, restored.state.value.infos["t2"]!!.url)
        assertEquals(null, fresh.created.single().initialUri)
        restored.state.value.current.load("https://example.com/")
        assertEquals("https://example.com/", restored.state.value.infos["t2"]!!.url)
    }

    @Test fun `closing the settings as the only tab leaves a blank one, a locked one is only left`() {
        val m = manager()
        m.openSettings()
        m.setLocked("t2", true)
        m.closeSettings("t2")
        assertEquals("t1(t2)", m.shape())
        assertEquals("t1", m.selected)
        m.setLocked("t2", false)
        m.closeTab("t1")
        m.closeSettings("t2")
        assertEquals("t2", m.shape())
        assertEquals("about:blank", m.state.value.infos["t2"]!!.url)
    }
}
