/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.os.Build
import android.util.Log
import org.mozilla.geckoview.GeckoRuntime

private const val TAG = "PasskeyFix"
private const val ID = "passkey-fix@epicormick.org"
private const val LOCATION = "resource://android/assets/passkey-fix/"

/**
 * Installs the small built-in extension in assets/passkey-fix (see its script for what it does and why; the sites
 * it applies to are listed in its manifest). Only from Android 14: before that there is no Credential Manager
 * route, so "yes, a passkey can be used" would not be true.
 */
internal fun installPasskeyFix(runtime: GeckoRuntime) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val controller = runtime.webExtensionController
    controller.ensureBuiltIn(LOCATION, ID).accept(
        { extension ->
            if (extension != null) {
                controller.setAllowedInPrivateBrowsing(extension, true)
                    .accept({}, { Log.w(TAG, "not allowed in private tabs", it) })
            }
        },
        { Log.w(TAG, "not installed", it) },
    )
}
