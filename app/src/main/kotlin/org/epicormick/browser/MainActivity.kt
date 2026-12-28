/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.Manifest
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import org.epicormick.browser.engine.AndroidPermissionRequester
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val tabs: TabManager get() = (application as EpicormickApp).tabs

    // Android's own permission dialog, for a page the user allowed to use location, camera or microphone.
    private var permissionResult: ((Boolean) -> Unit)? = null
    private val androidPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val done = permissionResult ?: return@registerForActivityResult
        permissionResult = null
        // Approximate location (coarse only) is enough: the page gets a less precise position.
        val location = setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val others = results.filterKeys { it !in location }
        val locationOk = results.keys.none { it in location } || results.filterKeys { it in location }.values.any { it }
        done(results.isNotEmpty() && others.values.all { it } && locationOk)
    }
    // Android 13 and later show no notification until the user allows it: asked when a download starts, so its
    // progress (size, speed, time left) can show. A refusal is respected; the downloads still run.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var askedNotifications = false

    private fun askForNotificationsOnce() {
        if (askedNotifications || android.os.Build.VERSION.SDK_INT < 33) return
        askedNotifications = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private val permissionRequester = AndroidPermissionRequester { permissions, onResult ->
        if (permissionResult != null) {
            onResult(false) // one at a time
        } else {
            permissionResult = onResult
            val asked = if (Manifest.permission.ACCESS_FINE_LOCATION in permissions) {
                // Android 12 and later offer "approximate" only when both are asked together.
                (permissions.toList() + Manifest.permission.ACCESS_COARSE_LOCATION).distinct()
            } else {
                permissions.toList()
            }
            androidPermissions.launch(asked.toTypedArray())
        }
    }

    override fun onDestroy() {
        permissionResult?.invoke(false)
        permissionResult = null
        (application as EpicormickApp).engine.setAndroidPermissionRequester(null)
        // Leaving the app (Exit, or back from the last tab), not a rotation: clear the sites listed for it.
        if (isFinishing) {
            // Closing the app ends the listening too; leaving it for another app does not.
            (application as EpicormickApp).engine.media.pause()
            stopService(android.content.Intent(this, MediaPlaybackService::class.java))
            (application as EpicormickApp).trackCleaner.clearOnExit()
        }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Before the tabs are restored: the sites to clear on exit, if the app was last closed without exiting.
        if (savedInstanceState == null) (application as EpicormickApp).trackCleaner.clearLeftovers()
        val favicons = (application as EpicormickApp).favicons
        val bookmarks = (application as EpicormickApp).bookmarks
        val adBlock = (application as EpicormickApp).engine.adBlock
        // Made now, before any bookmark can change: see SyncManager's start.
        (application as EpicormickApp).sync
        (application as EpicormickApp).followDownloads()
        lifecycleScope.launch {
            (application as EpicormickApp).downloader.log
                .map { it.running().isNotEmpty() }
                .distinctUntilChanged()
                .collect { if (it) askForNotificationsOnce() }
        }
        // Not in Application.onCreate: that runs in every Gecko child process too, and must not start Gecko.
        // Pages the add-on wants to show (its dashboard) open as child tabs.
        val spaces = (application as EpicormickApp).spaces
        adBlock.onOpenTab = { uri -> spaces.active.value.newChild(uri = uri) }
        val history = (application as EpicormickApp).history
        // Private tabs: no screenshots, no screen recording, and a blank thumbnail in the recent apps.
        lifecycleScope.launch { spaces.active.collect { applySecure() } }
        val app = application as EpicormickApp
        lifecycleScope.launch {
            app.settings.settings.map { it.trackingProtection }.distinctUntilChanged()
                .collect { app.engine.setTrackingProtection(it) }
        }
        lifecycleScope.launch {
            app.settings.settings.map { it.keepPageText }.distinctUntilChanged().collect { app.pageTexts.setEnabled(it) }
        }
        // Closed tabs take their page text with them.
        lifecycleScope.launch {
            app.tabs.state.map { it.tree.ids }.distinctUntilChanged().collect { app.pageTexts.retain(it) }
        }
        lifecycleScope.launch {
            app.settings.settings.map { it.cookiePolicy }.distinctUntilChanged().collect { app.engine.setCookiePolicy(it) }
        }
        lifecycleScope.launch {
            app.settings.settings.map { it.trustDeviceCertificates }.distinctUntilChanged()
                .collect { app.engine.setTrustDeviceCertificates(it) }
        }
        lifecycleScope.launch {
            app.settings.settings.map { it.textSize }.distinctUntilChanged().collect { app.engine.setTextSize(it) }
        }
        lifecycleScope.launch {
            app.settings.settings.map {
                (it.accentColor ?: AppColors.DEFAULT_ACCENT) to (it.barColor ?: AppColors.DEFAULT_BAR)
            }.distinctUntilChanged().collect { (accent, bar) ->
                fun textOn(color: Int) = if (AppColors.wantsDarkContent(color)) 0x1C1B1F else 0xF4EFF4
                val selection = AppColors.selection(accent, bar)
                app.engine.setSelectionColors(selection, textOn(selection), accent, textOn(accent))
            }
        }
        app.engine.setAndroidPermissionRequester(permissionRequester)
        if (savedInstanceState == null) openLink(intent)
        setContent { CompositionLocalProvider(LocalSitePermissions provides app.sitePermissions, LocalTrackCleaner provides app.trackCleaner, LocalPageTexts provides app.pageTexts, LocalFolderIcons provides app.folderIcons, LocalDialBackdrop provides app.dialBackdrop) { BrowserScreen(
                spaces, (application as EpicormickApp).privateLock, bookmarks, history, favicons, adBlock,
                (application as EpicormickApp).settings, (application as EpicormickApp).downloader,
                (application as EpicormickApp).siteAgents, (application as EpicormickApp).engine.info,
                (application as EpicormickApp).engineUpdates,
            ) } }
    }

    /** Ctrl+F: find in page. Taken here because the page's own view would otherwise swallow the key. */
    // Lint flags ComponentActivity.dispatchKeyEvent as restricted, but it is the earliest point a hardware key can be taken.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_F && event.isCtrlPressed && !event.isAltPressed) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) KeyCommands.findInPage.tryEmit(Unit)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * A web link from another app, or text shared with Epicormick (its first link, else a search with the standard
     * tabs' engine), opens in a new top-level tab of the classic tabs (never a private one).
     */
    private fun openLink(intent: android.content.Intent?) {
        if (intent == null) return
        if (intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val app = application as EpicormickApp
        val target = when (intent.action) {
            android.content.Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "http" || it.scheme == "https" }?.toString()
            android.content.Intent.ACTION_SEND ->
                sharedTarget(intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString(), app.settings.settings.value.searchEngine)
            else -> null
        } ?: return
        val uri = android.net.Uri.parse(target)
        val spaces = app.spaces
        spaces.hidePrivate()
        // The home screen (a blank tab) takes the link; a page in front is kept, and the link gets a tab of its own.
        val current = spaces.classic.state.value.current
        val url = current.state.value.url
        if (url.isEmpty() || url == "about:blank") current.load(uri.toString()) else spaces.classic.newRoot(uri = uri.toString())
        // Handled: a later recreation of the activity must not open it again.
        intent.action = null
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLink(intent)
    }

    override fun onStart() {
        super.onStart()
        // A CA may have been installed or removed in Android's settings while we were away.
        lifecycleScope.launch {
            val app = application as EpicormickApp
            val now = withContext(Dispatchers.IO) { installedAuthorities().map { sha256Of(it) }.toSet() }
            if (app.knownAuthorities?.let { it != now } == true) app.engine.reloadDeviceCertificates()
            app.knownAuthorities = now
        }
        applySecure()
        (application as EpicormickApp).engineUpdates.check() // at most once a day
        (application as EpicormickApp).sync.requestSync() // does nothing while sync is off
        (application as EpicormickApp).trackCleaner.inUse()
    }

    /**
     * The window is secure while private tabs are shown. When the app leaves the screen the private tabs are
     * hidden (see [onStop]), but the flag stays until the app is back in front: the recent-apps thumbnail may
     * be taken after that switch, and it must not show a private page.
     */
    private fun applySecure() {
        val spaces = (application as EpicormickApp).spaces
        if (spaces.isPrivate) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            // Back from the background, the private tabs are hidden until the user unlocks them again.
            (application as EpicormickApp).privateLock.cancel()
            (application as EpicormickApp).spaces.hidePrivate()
        }
        // The process can be killed once we are in the background: save the tabs now.
        tabs.flush()
        (application as EpicormickApp).bookmarks.flush()
        (application as EpicormickApp).history.flush()
        (application as EpicormickApp).pageTexts.flush()
        (application as EpicormickApp).downloader.flush()
    }
}

/** Commands that come from the keyboard and are handled by the Compose UI. */
object KeyCommands {
    val findInPage = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}
