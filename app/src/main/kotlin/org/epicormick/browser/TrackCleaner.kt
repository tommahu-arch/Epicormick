/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.EngineData
import org.epicormick.browser.privacy.ClearChoice
import org.epicormick.browser.privacy.ClearOnExitSites
import org.epicormick.browser.privacy.SiteData
import org.epicormick.browser.privacy.SiteDataTargets

/** What the app keeps itself, cleared by "Cover your tracks" (the engine clears the rest). */
interface AppData {
    /** The addresses in the history, most recent first. */
    fun visitedUrls(): List<String>
    fun historyCount(sinceMs: Long): Int
    fun closedTabsCount(sinceMs: Long): Int
    fun clearHistory(sinceMs: Long)
    fun clearClosedTabs(sinceMs: Long)
    fun clearDownloadList(sinceMs: Long)
    fun clearSitePermissions()
    fun clearIconCache()
}

/**
 * "Cover your tracks": clears browsing data, one site's cookies and data, and the data of the sites listed to
 * be cleared when the app closes ([exitSites], saved in [file]).
 *
 * The list is cleared when the user leaves the app ([clearOnExit]). An app that was swiped away or killed
 * never gets there, so [pending] stays set while the app is in use and the next start clears what was left
 * ([clearLeftovers]).
 */
class TrackCleaner(
    private val engine: BrowserEngine,
    private val app: AppData,
    private val file: File?,
    private val backing: SettingsBacking,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) {
    private val _exitSites = MutableStateFlow(load() ?: ClearOnExitSites.EMPTY)
    val exitSites: StateFlow<ClearOnExitSites> = _exitSites.asStateFlow()

    /** Set while listed sites may hold data that was not cleared yet. */
    val pending: Boolean get() = backing.getBoolean(PENDING, false)

    fun historyCount(sinceMs: Long) = app.historyCount(sinceMs)
    fun closedTabsCount(sinceMs: Long) = app.closedTabsCount(sinceMs)

    /** Clears what [choice] says. [onDone] (true = everything cleared) is called on the main thread. */
    fun clear(choice: ClearChoice, onDone: (Boolean) -> Unit) {
        val since = choice.range.since(clock())
        if (choice.history) app.clearHistory(since)
        if (choice.closedTabs) app.clearClosedTabs(since)
        if (choice.downloads) app.clearDownloadList(since)
        if (choice.permissions) app.clearSitePermissions()
        // The icons cached on disk name the sites visited.
        if (choice.cache) app.clearIconCache()
        engine.clearData(EngineData(cookies = choice.cookies, cache = choice.cache, permissions = choice.permissions), onDone)
    }

    /** Clears the cookies and data of the site of [url]. False (nothing done) for anything but a web page. */
    fun clearSite(url: String, onDone: (Boolean) -> Unit): Boolean {
        clearSite(SiteDataTargets.forUrl(url) ?: return false, onDone)
        return true
    }

    fun clearSite(targets: SiteDataTargets, onDone: (Boolean) -> Unit) = engine.clearSiteData(targets.site, targets.host, onDone)

    /**
     * The sites the search offers: those in the history, most recent first, then the clear-on-exit list. Only
     * sites visited: the engine cannot say which sites hold data. Slow on a long history: call off the main thread.
     */
    fun knownSites(): List<String> =
        (app.visitedUrls().mapNotNull { SiteData.hostOf(it)?.let(SiteData::siteOf) } + _exitSites.value.sorted()).distinct()

    fun addExitSite(site: String) {
        change { it.add(site) }
        backing.put(PENDING, true)
    }

    fun removeExitSite(site: String) = change { it.remove(site) }

    /** The app is in use: listed sites may gather data until it is cleared. */
    fun inUse() {
        if (_exitSites.value.size > 0) backing.put(PENDING, true)
    }

    /** The user left the app: clear the listed sites. */
    fun clearOnExit(onDone: (Boolean) -> Unit = {}) = clearExitSites(onDone)

    /** At start: clear the listed sites if the app was closed without [clearOnExit] running. */
    fun clearLeftovers(onDone: (Boolean) -> Unit = {}) {
        if (pending) clearExitSites(onDone) else onDone(true)
    }

    private fun clearExitSites(onDone: (Boolean) -> Unit) {
        val sites = _exitSites.value.sorted()
        // Cleared before the engine answers: the app may be in use again by then (see inUse).
        backing.put(PENDING, false)
        if (sites.isEmpty()) return onDone(true)
        var left = sites.size
        var allCleared = true
        for (site in sites) {
            val targets = SiteDataTargets.forSite(site)
            engine.clearSiteData(targets.site, targets.host) { ok ->
                if (!ok) {
                    allCleared = false
                    backing.put(PENDING, true) // tried again at the next start
                }
                if (--left == 0) onDone(allCleared)
            }
        }
    }

    private fun change(op: (ClearOnExitSites) -> ClearOnExitSites) {
        val old = _exitSites.value
        val new = op(old)
        if (new == old) return
        _exitSites.value = new
        save(new)
    }

    private fun load(): ClearOnExitSites? =
        try {
            if (file != null && file.exists()) ClearOnExitSites.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    private fun save(sites: ClearOnExitSites) {
        val file = file ?: return
        val text = sites.serialize()
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }

    private companion object {
        const val PENDING = "clear_on_exit_pending"
    }
}

/** The app's [TrackCleaner], for the screens that use it. */
val LocalTrackCleaner = staticCompositionLocalOf<TrackCleaner> { error("No TrackCleaner") }
