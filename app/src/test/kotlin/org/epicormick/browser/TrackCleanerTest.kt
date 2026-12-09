/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.nio.file.Files
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.EngineData
import org.epicormick.browser.privacy.ClearChoice
import org.epicormick.browser.privacy.ClearRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Records what it is asked to clear; answers later, when [answer] is called, so the order can be checked. */
private class ClearingEngine : BrowserEngine {
    val cleared = ArrayList<EngineData>()
    val sites = ArrayList<Pair<String, String>>()
    private val waiting = ArrayList<(Boolean) -> Unit>()
    override fun createTab(initialUri: String?, private: Boolean, userAgent: org.epicormick.browser.engine.UserAgentSpec, popup: Boolean): BrowserTab =
        throw UnsupportedOperationException()
    override fun clearData(what: EngineData, onDone: (Boolean) -> Unit) { cleared += what; waiting += onDone }
    override fun clearSiteData(baseDomain: String, host: String, onDone: (Boolean) -> Unit) { sites += baseDomain to host; waiting += onDone }
    fun answer(ok: Boolean) { val all = waiting.toList(); waiting.clear(); all.forEach { it(ok) } }
}

private class RecordingAppData : AppData {
    val calls = ArrayList<String>()
    var visited = listOf<String>()
    override fun visitedUrls() = visited
    override fun historyCount(sinceMs: Long) = 0
    override fun closedTabsCount(sinceMs: Long) = 0
    override fun clearHistory(sinceMs: Long) { calls += "history $sinceMs" }
    override fun clearClosedTabs(sinceMs: Long) { calls += "closed $sinceMs" }
    override fun clearDownloadList(sinceMs: Long) { calls += "downloads $sinceMs" }
    override fun clearSitePermissions() { calls += "permissions" }
    override fun clearIconCache() { calls += "icons" }
}

private class MapBacking(val map: MutableMap<String, Any> = HashMap()) : SettingsBacking {
    override fun getString(key: String) = map[key] as String?
    override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
    override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    override fun put(key: String, value: Boolean) { map[key] = value }
}

class TrackCleanerTest {
    private val now = 100 * 86_400_000L
    private val engine = ClearingEngine()
    private val app = RecordingAppData()
    private val backing = MapBacking()
    private fun tempFile(): File = Files.createTempFile("clear-on-exit", ".txt").toFile().also { it.delete(); it.deleteOnExit() }
    private fun cleaner(file: File? = null) = TrackCleaner(engine, app, file, backing, clock = { now }, io = { it.run() })

    @Test fun `clears what was chosen, the app's own data by range and the engine's for all time`() {
        var result: Boolean? = null
        cleaner().clear(ClearChoice(ClearRange.LastHour, history = true, closedTabs = false, downloads = true, cookies = true, cache = true, permissions = false)) { result = it }
        val since = now - 3_600_000L
        assertEquals(listOf("history $since", "downloads $since", "icons"), app.calls)
        assertEquals(listOf(EngineData(cookies = true, cache = true, permissions = false)), engine.cleared)
        assertEquals(null, result)
        engine.answer(true)
        assertEquals(true, result)
    }

    @Test fun `everything means from the start`() {
        cleaner().clear(ClearChoice(ClearRange.Everything, history = true, closedTabs = true, downloads = false, cookies = false, cache = false, permissions = true)) {}
        assertEquals(listOf("history 0", "closed 0", "permissions"), app.calls)
        assertEquals(listOf(EngineData(permissions = true)), engine.cleared)
    }

    @Test fun `one site is cleared by its base domain and its host`() {
        val c = cleaner()
        assertTrue(c.clearSite("https://mail.google.com/u/0") {})
        assertFalse(c.clearSite("about:blank") {})
        assertEquals(listOf("google.com" to "mail.google.com"), engine.sites)
    }

    @Test fun `listed sites are cleared on exit, and at the next start only if exit did not run`() {
        val file = tempFile()
        val c = cleaner(file)
        c.inUse()
        assertFalse("nothing listed, nothing pending", c.pending)
        c.addExitSite("example.com")
        c.addExitSite("bbc.co.uk")
        assertTrue(c.pending)

        var done: Boolean? = null
        c.clearOnExit { done = it }
        assertEquals(listOf("bbc.co.uk" to "bbc.co.uk", "example.com" to "example.com"), engine.sites)
        assertFalse(c.pending)
        engine.answer(true)
        assertEquals(true, done)

        // Started again after a real exit: nothing to clear.
        engine.sites.clear()
        c.clearLeftovers {}
        assertTrue(engine.sites.isEmpty())

        // In use, then killed: the next start clears.
        c.inUse()
        val restarted = cleaner(file)
        restarted.clearLeftovers {}
        assertEquals(2, engine.sites.size)
        // Back in use while the engine is still clearing: pending again, and a success does not undo that.
        restarted.inUse()
        engine.answer(true)
        assertTrue(restarted.pending)
    }

    @Test fun `a failed clear is tried again at the next start`() {
        val c = cleaner()
        c.addExitSite("example.com")
        c.clearOnExit {}
        engine.answer(false)
        assertTrue(c.pending)
    }

    @Test fun `the list is saved`() {
        val file = tempFile()
        val c = cleaner(file)
        c.addExitSite("example.com")
        c.addExitSite("example.org")
        c.removeExitSite("example.com")
        assertEquals(listOf("example.org"), cleaner(file).exitSites.value.sorted())
    }

    @Test fun `the search knows visited sites, most recent first, then the exit list`() {
        val c = cleaner()
        app.visited = listOf("https://mail.google.com/", "about:blank", "https://www.google.com/search", "https://bbc.co.uk/news")
        c.addExitSite("example.org")
        c.addExitSite("bbc.co.uk")
        assertEquals(listOf("google.com", "bbc.co.uk", "example.org"), c.knownSites())
    }
}
