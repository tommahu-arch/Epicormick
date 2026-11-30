/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The classic tabs and, once the user asks for them, the private tabs: two separate trees, only one of
 * which is shown at a time ([active]). Private tabs live in memory only: they are not saved, not recorded
 * in the history, and are gone when the app is killed or the last one is closed.
 */
class TabSpaces(val classic: TabManager, private val newPrivate: () -> TabManager) {
    private val _active = MutableStateFlow(classic)
    val active: StateFlow<TabManager> = _active.asStateFlow()

    private var privateManager: TabManager? = null

    /** The private tabs were closed (or the last one was): forget what belongs to them. */
    var onPrivateClosed: (() -> Unit)? = null

    val isPrivate: Boolean get() = _active.value !== classic

    /** True while private tabs exist (shown or not). */
    val hasPrivateTabs: Boolean get() = privateManager != null

    /** Switches between the classic tabs and the private ones, opening a first private tab if there is none. */
    fun togglePrivate() {
        if (isPrivate) {
            _active.value = classic
            return
        }
        val manager = privateManager ?: newPrivate().also { created ->
            created.onEmptied = { closePrivate() }
            privateManager = created
        }
        _active.value = manager
    }

    /**
     * Hides the private tabs without closing them: the classic tabs are shown again, and getting back to the
     * private ones means going through the ghost (and the lock) again. For when the app goes to the background.
     */
    fun hidePrivate() {
        _active.value = classic
    }

    /** Closes every private tab and goes back to the classic tabs. */
    fun closePrivate() {
        _active.value = classic
        privateManager?.shutdown()
        privateManager = null
        onPrivateClosed?.invoke()
    }
}
