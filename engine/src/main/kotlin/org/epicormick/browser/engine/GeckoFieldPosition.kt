/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.graphics.RectF
import android.util.Log
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

private const val TAG = "FieldPosition"
private const val ID = "field-position@epicormick.org"
private const val LOCATION = "resource://android/assets/field-position/"
private const val NATIVE_APP = "epicormick_field"

/** The built-in extension (assets/field-position) that reports the text field with focus, in every tab and frame. */
internal class GeckoFieldPosition(runtime: GeckoRuntime) {
    private var extension: WebExtension? = null
    private val tabs = LinkedHashMap<GeckoSession, WebExtension.MessageDelegate>()

    init {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn(LOCATION, ID).accept(
            { ext ->
                if (ext != null) {
                    controller.setAllowedInPrivateBrowsing(ext, true).accept({}, { Log.w(TAG, "not allowed in private tabs", it) })
                    extension = ext
                    tabs.forEach { (session, delegate) -> connect(session, delegate, ext) }
                }
            },
            { Log.w(TAG, "not installed", it) },
        )
    }

    /** [onField] gets the field in client coordinates (see GeckoSession.getClientToScreenMatrix), null when it loses focus. */
    fun attach(session: GeckoSession, onField: (RectF?) -> Unit) {
        val delegate = object : WebExtension.MessageDelegate {
            override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                val json = message as? JSONObject ?: return null
                onField(
                    if (json.optString("type") != "field") null
                    else RectF(
                        json.optDouble("left").toFloat(), json.optDouble("top").toFloat(),
                        json.optDouble("right").toFloat(), json.optDouble("bottom").toFloat(),
                    ),
                )
                return null
            }
        }
        tabs[session] = delegate
        extension?.let { connect(session, delegate, it) }
    }

    fun detach(session: GeckoSession) {
        tabs -= session
        extension?.let { session.webExtensionController.setMessageDelegate(it, null, NATIVE_APP) }
    }

    private fun connect(session: GeckoSession, delegate: WebExtension.MessageDelegate, ext: WebExtension) {
        session.webExtensionController.setMessageDelegate(ext, delegate, NATIVE_APP)
    }
}
