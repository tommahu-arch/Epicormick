/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.content.Context
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class AdBlockStatus { Unknown, NotInstalled, Installing, Enabled, Disabled, Failed }

data class AdBlockState(
    val status: AdBlockStatus = AdBlockStatus.Unknown,
    val error: String? = null,
    /** The installed version, when installed. */
    val version: String? = null,
)

/** Result of the last update check. */
sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data class Updated(val version: String) : UpdateStatus
    data class Failed(val message: String) : UpdateStatus
}

/** The add-on asking for permission to be installed or, with [isUpdate], to be updated. Answer once. */
interface InstallPrompt {
    val name: String
    val isUpdate: Boolean
    val permissions: List<String>
    val origins: List<String>
    fun accept()
    fun deny()
}

/** The extension's popup page (uBlock Origin's panel). Show [createView]; call [close] when it goes away. */
interface ExtensionPopup {
    fun createView(context: Context): View
    fun close()
}

/**
 * uBlock Origin, installed at run time from addons.mozilla.org (Mozilla-signed; its source is not part of
 * this project). The engine does the installing, enabling and showing of the popup; the app only draws the
 * prompt and the popup.
 */
interface AdBlocker {
    val state: StateFlow<AdBlockState>
    val installPrompt: StateFlow<InstallPrompt?>
    val popup: StateFlow<ExtensionPopup?>
    val update: StateFlow<UpdateStatus>

    /** The extension's toolbar badge per tab (uBlock Origin shows the number of blocked requests). */
    val badges: StateFlow<Map<BrowserTab, String>>

    /** The extension wants a page opened in a tab (its dashboard, a welcome page). */
    var onOpenTab: ((String) -> Unit)?

    fun install()
    fun setEnabled(enabled: Boolean)

    /** Asks addons.mozilla.org for a newer version and installs it. Progress shows in [update]. */
    fun checkForUpdate()

    /** Removes the extension and its data. Ask the user first. */
    fun uninstall()

    /** Opens the extension's popup for [tab]. */
    fun openPanel(tab: BrowserTab)
    fun dismissPopup()
}

/** For engines without extension support (tests). */
object NoAdBlocker : AdBlocker {
    override val state: StateFlow<AdBlockState> = MutableStateFlow(AdBlockState(AdBlockStatus.NotInstalled))
    override val installPrompt: StateFlow<InstallPrompt?> = MutableStateFlow(null)
    override val popup: StateFlow<ExtensionPopup?> = MutableStateFlow(null)
    override val update: StateFlow<UpdateStatus> = MutableStateFlow(UpdateStatus.Idle)
    override val badges: StateFlow<Map<BrowserTab, String>> = MutableStateFlow(emptyMap())
    override var onOpenTab: ((String) -> Unit)? = null
    override fun install() {}
    override fun setEnabled(enabled: Boolean) {}
    override fun checkForUpdate() {}
    override fun uninstall() {}
    override fun openPanel(tab: BrowserTab) {}
    override fun dismissPopup() {}
}
