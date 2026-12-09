/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.epicormick.browser.engine.BrowserTab

/** The pull indicator's state, moved by hand: the page's pull comes from the engine, not from Compose scrolling. */
private class DrivenPullState : PullToRefreshState {
    val position = Animatable(0f)
    override val distanceFraction: Float get() = position.value
    override val isAnimating: Boolean get() = position.isRunning
    override suspend fun animateToThreshold() = position.animateTo(1f).let {}
    override suspend fun animateToHidden() = position.animateTo(0f).let {}
    override suspend fun snapTo(targetValue: Float) = position.snapTo(targetValue)
}

/**
 * Pull to refresh for a web page: shows Material's indicator while the user pulls the page down from its top, and
 * reloads if they let go past the threshold. Lay it over the page, at the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagePullRefresh(tab: BrowserTab, modifier: Modifier = Modifier) {
    val threshold = with(LocalDensity.current) { PullToRefreshDefaults.PositionalThreshold.toPx() }
    val pull by tab.pull.collectAsStateWithLifecycle()
    val state = remember(tab) { DrivenPullState() }
    var reloading by remember(tab) { mutableStateOf(false) }

    DisposableEffect(tab) {
        tab.onPullReleased = { distance -> if (distance * DRAG >= threshold && !reloading) reloading = true }
        onDispose { tab.onPullReleased = null }
    }
    LaunchedEffect(pull, reloading) {
        if (!reloading) state.snapTo(pull * DRAG / threshold) // follows the finger, slower past the threshold
    }
    LaunchedEffect(reloading) {
        if (!reloading) return@LaunchedEffect
        state.animateToThreshold()
        tab.reload()
        // Spin until the page has loaded again (or the load never started).
        withTimeoutOrNull(START_WAIT_MS) { tab.state.first { it.loading } }?.let { tab.state.first { !it.loading } }
        delay(SETTLE_MS)
        state.animateToHidden()
        reloading = false
    }
    Box(modifier) {
        PullToRefreshDefaults.Indicator(state = state, isRefreshing = reloading)
    }
}

/** Finger travel counts for half: a pull feels heavy, as in other apps. */
private const val DRAG = 0.5f
private const val START_WAIT_MS = 2_000L
private const val SETTLE_MS = 200L

/**
 * Pull to refresh for the bookmarks: syncs, when sync is on. With sync off there is nothing to fetch, so the pull
 * does nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksPullRefresh(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val sync = (context.applicationContext as EpicormickApp).sync
    val status by sync.status.collectAsStateWithLifecycle()
    PullToRefreshBox(
        isRefreshing = status.working,
        onRefresh = sync::requestSync,
        enabled = status.folder != null,
        modifier = modifier,
    ) { content() }
}
