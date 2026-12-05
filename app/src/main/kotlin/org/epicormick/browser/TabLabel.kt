/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URI

/** What the tree shows for a tab: its title, else the host, else "New tab". */
fun tabLabel(info: TabInfo?): String {
    if (info == null) return NEW_TAB
    if (info.url == SETTINGS_URL) return "Settings"
    if (info.title.isNotBlank()) return info.title.trim()
    val host = hostOf(info.url)
    if (host.isNotEmpty()) return host
    return if (info.url.isBlank() || info.url == "about:blank") NEW_TAB else info.url
}

private const val NEW_TAB = "New tab"

private fun hostOf(url: String): String =
    try {
        URI(url).host.orEmpty().removePrefix("www.")
    } catch (_: java.net.URISyntaxException) {
        ""
    }
