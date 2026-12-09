/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val tabs: TabManager get() = (application as EpicormickApp).tabs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val favicons = (application as EpicormickApp).favicons
        val bookmarks = (application as EpicormickApp).bookmarks
        val adBlock = (application as EpicormickApp).engine.adBlock
        // Made now, before any bookmark can change: see SyncManager's start.
        (application as EpicormickApp).sync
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
        if (savedInstanceState == null) openLink(intent)
        setContent { BrowserScreen(
                spaces, (application as EpicormickApp).privateLock, bookmarks, history, favicons, adBlock,
                (application as EpicormickApp).settings, (application as EpicormickApp).downloader,
                (application as EpicormickApp).siteAgents, (application as EpicormickApp).engine.info,
                (application as EpicormickApp).engineUpdates,
            ) }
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

    /** A web link from another app opens in a new top-level tab of the classic tabs (never a private one). */
    private fun openLink(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return
        if (intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uri = intent.data ?: return
        if (uri.scheme != "http" && uri.scheme != "https") return
        val spaces = (application as EpicormickApp).spaces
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
        applySecure()
        (application as EpicormickApp).engineUpdates.check() // at most once a day
        (application as EpicormickApp).sync.requestSync() // does nothing while sync is off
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
        (application as EpicormickApp).downloader.flush()
    }
}

/** Commands that come from the keyboard and are handled by the Compose UI. */
object KeyCommands {
    val findInPage = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}
