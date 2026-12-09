/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

private const val TAG = "Reader"
private const val ID = "reader@epicormick.org"
private const val LOCATION = "resource://android/assets/reader/"
private const val NATIVE_APP = "epicormick_reader"

/**
 * The built-in reader view extension (assets/reader): installed once, then connected to every tab, including
 * tabs made before it was ready.
 */
internal class GeckoReader(runtime: GeckoRuntime) {
    private var extension: WebExtension? = null
    private val tabs = LinkedHashSet<ReaderTab>()

    init {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn(LOCATION, ID).accept(
            { ext ->
                if (ext != null) {
                    controller.setAllowedInPrivateBrowsing(ext, true).accept({}, { Log.w(TAG, "not allowed in private tabs", it) })
                    extension = ext
                    tabs.forEach { connect(it, ext) }
                }
            },
            { Log.w(TAG, "not installed", it) },
        )
    }

    fun attach(tab: ReaderTab) {
        tabs += tab
        extension?.let { connect(tab, it) }
    }

    fun detach(tab: ReaderTab) {
        tabs -= tab
        extension?.let { tab.session.webExtensionController.setMessageDelegate(it, null, NATIVE_APP) }
    }

    private fun connect(tab: ReaderTab, ext: WebExtension) {
        tab.session.webExtensionController.setMessageDelegate(ext, tab, NATIVE_APP)
    }
}

/** One tab's side of the reader view: the page's content script connects here once the page is loaded. */
internal class ReaderTab(val session: GeckoSession) : WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private var port: WebExtension.Port? = null
    private val _state = MutableStateFlow(ReaderState())
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    /** The page's visible text, for the tab search (never sent by private tabs). */
    var onText: ((url: String, text: String) -> Unit)? = null

    override fun onConnect(port: WebExtension.Port) {
        this.port = port
        port.setDelegate(this)
        _state.value = ReaderState()
    }

    override fun onPortMessage(message: Any, port: WebExtension.Port) {
        if (port !== this.port) return
        val json = message as? JSONObject ?: return
        when (json.optString("type")) {
            "readerable" -> _state.value = _state.value.copy(available = json.optBoolean("value"))
            "reader" -> _state.value = _state.value.copy(on = json.optBoolean("on"), failed = json.optBoolean("failed"))
            "text" -> onText?.invoke(json.optString("url"), json.optString("text"))
        }
    }

    override fun onDisconnect(port: WebExtension.Port) {
        if (port !== this.port) return
        this.port = null
        _state.value = ReaderState()
    }

    fun toggle() {
        port?.postMessage(JSONObject().put("action", "toggle"))
    }
}
