/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.app.Application
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.GeckoBrowserEngine
import org.epicormick.browser.sync.DriveProvider
import org.epicormick.browser.sync.PCloudAccess
import org.epicormick.browser.sync.PCloudProvider
import org.epicormick.browser.sync.UrlHttp

class EpicormickApp : Application() {
    /** The CAs installed in Android when last looked (SHA-256), to notice a change. */
    var knownAuthorities: Set<String>? = null

    val engine: BrowserEngine by lazy {
        GeckoBrowserEngine(this).also { engine ->
            engine.info.version.substringBefore('.').toIntOrNull()?.let { UserAgents.firefoxMajor = it }
            engine.setUserAgentRule { url -> siteAgents.specFor(url) }
            engine.setPermissionPolicy(sitePermissions)
            // Here, not in onCreate: that also runs in the engine's own child processes.
            CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
                engine.media.playback.collect { MediaPlaybackService.follow(this@EpicormickApp, it) }
            }
        }
    }

    /** Sites for which the user chose and remembered a user agent. */
    val siteAgents: SiteAgents by lazy { SiteAgents(FileSiteAgentStorage(File(filesDir, "useragents.txt"))) }

    /** What sites may use: location, camera, microphone, autoplay... */
    val sitePermissions: SitePermissionStore by lazy { SitePermissionStore(File(filesDir, "permissions.txt")) }

    /** Lives as long as the process, so the tabs survive the activity being closed and reopened. */
    val tabs: TabManager by lazy {
        TabManager(
            engine = engine,
            storage = JsonSessionStorage(File(filesDir, "session.json")),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            homeUrl = { startPageUrl(settings.settings.value) },
            desktopDefault = { settings.settings.value.desktopSite },
        ).also {
            it.onVisit = { url, title -> history.visit(url, title) }
            it.onTitle = { url, title -> history.titled(url, title) }
            it.onDownload = { request -> downloader.offer(request) }
            it.onPageText = { id, url, text -> pageTexts.put(id, url, text) }
        }
    }

    /** The text of each classic tab's page, for the tab tree's search. */
    val pageTexts: PageTextStore by lazy {
        PageTextStore(
            file = File(filesDir, "page-texts.txt"),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            enabled = settings.settings.value.keepPageText,
        )
    }

    /** Classic and private tabs. Private tabs are made on demand, with no storage and no history. */
    val spaces: TabSpaces by lazy {
        TabSpaces(
            classic = tabs,
            newPrivate = {
                TabManager(
                    engine = engine,
                    storage = NoSessionStorage,
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                    homeUrl = { "about:blank" },
                    privateMode = true,
                    desktopDefault = { settings.settings.value.desktopSite },
                ).also { it.onDownload = { request -> downloader.offer(request) } }
            },
        ).also {
            it.onPrivateClosed = {
                downloader.forgetPrivate()
                sitePermissions.forgetPrivate()
            }
        }
    }

    /** Fingerprint (or screen lock) before the private tabs are shown. */
    val privateLock = PrivateLock()

    val settings: SettingsStore by lazy {
        SettingsStore(
            PrefsBacking(getSharedPreferences("epicormick", MODE_PRIVATE)),
            // Android's usual line between phone and tablet: the shorter side is at least 600 dp.
            defaultDesktopSite = resources.configuration.smallestScreenWidthDp >= 600,
        )
    }

    /** Whether Mozilla has published a newer engine than the one built in. */
    val engineUpdates: EngineUpdateChecker by lazy {
        EngineUpdateChecker(
            version = engine.info.version,
            buildId = engine.info.buildId,
            backing = PrefsBacking(getSharedPreferences("epicormick", MODE_PRIVATE)),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }

    /** The libraries of this build and what the last check found; a check runs when the screen is opened. */
    val dependencyChecks: DependencyChecks by lazy {
        DependencyChecks(
            readList = { assets.open("dependencies.json").bufferedReader().use { it.readText() } },
            file = File(filesDir, "dependency_check.json"),
            checker = DependencyChecker(UrlDependencyHttp()),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }

    val downloader: Downloader by lazy {
        Downloader(
            engine = engine,
            settings = settings,
            sink = AndroidDownloadSink(this),
            storage = FileDownloadStorage(File(filesDir, "downloads.txt")),
            // Private to the app; sync and backup read only their own named files, never this folder.
            partials = FilePartialStore(File(filesDir, "partial")),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            extensionFor = { mime -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) },
        )
    }

    /** Keeps the app on the network while a download runs; started from [MainActivity], see [DownloadService]. */
    fun followDownloads() {
        if (downloadsFollowed) return
        downloadsFollowed = true
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            downloader.log
                .map { it.running().isNotEmpty() }
                .distinctUntilChanged()
                .collect { if (it) DownloadService.start(this@EpicormickApp) }
        }
    }

    private var downloadsFollowed = false

    val history: HistoryManager by lazy {
        HistoryManager(
            storage = FileHistoryStorage(File(filesDir, "history.txt")),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }

    val bookmarks: BookmarkManager by lazy {
        BookmarkManager(
            storage = FileBookmarkStorage(File(filesDir, "bookmarks.txt")),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }

    val syncVault: AndroidSyncVault by lazy { AndroidSyncVault(this) }

    /** Bookmark sync; off until the user turns it on. */
    val sync: SyncManager by lazy {
        SyncManager(
            bookmarks = bookmarks,
            vault = syncVault,
            providerFor = { folder ->
                when (folder) {
                    GoogleDrive.FOLDER -> DriveProvider(UrlHttp()) { GoogleDrive.token(this) }
                    PCloud.FOLDER -> PCloudProvider(UrlHttp()) {
                        syncVault.pcloud?.let(PCloudAccess::parse) ?: throw IOException("Sign in to pCloud again: turn sync off and on")
                    }
                    else -> LocalFolderProvider(this, folder)
                }
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            backups = AppBackupSource(this, settings, siteAgents, sitePermissions),
        ).also { it.watch() }
    }

    /** "Cover your tracks": browsing data, one site's data, and the sites cleared when the app closes. */
    val trackCleaner: TrackCleaner by lazy {
        TrackCleaner(
            engine = engine,
            app = object : AppData {
                override fun visitedUrls() = history.history.value.entries().map { it.url }
                override fun historyCount(sinceMs: Long) = history.history.value.countSince(sinceMs)
                override fun closedTabsCount(sinceMs: Long) = tabs.state.value.closed.count { it.closedAt >= sinceMs }
                override fun clearHistory(sinceMs: Long) {
                    if (sinceMs <= 0) history.clearAll() else history.clearSince(sinceMs)
                    // The pages' text tells as much as their addresses.
                    pageTexts.clearSince(sinceMs)
                }
                override fun clearClosedTabs(sinceMs: Long) = tabs.clearClosedSince(sinceMs)
                override fun clearDownloadList(sinceMs: Long) = downloader.clearFinishedSince(sinceMs)
                override fun clearSitePermissions() = sitePermissions.forgetAllSites()
                override fun clearIconCache() = favicons.clear()
            },
            file = File(filesDir, "clear-on-exit.txt"),
            backing = PrefsBacking(getSharedPreferences("epicormick", MODE_PRIVATE)),
        )
    }

    /** Bookmark folder icons: imported pictures and icon pack icons. */
    val folderIcons: FolderIcons by lazy {
        FolderIcons(this, File(filesDir, "folder-icons"), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }

    /** What is drawn behind the speed dial. */
    val dialBackdrop: DialBackdrop by lazy {
        DialBackdrop(this, File(filesDir, "backdrop"), PrefsBacking(getSharedPreferences("epicormick", MODE_PRIVATE)))
    }

    val favicons: FaviconStore by lazy {
        FaviconStore(File(cacheDir, "favicons"), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }
}
