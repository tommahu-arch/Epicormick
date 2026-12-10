/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URI

/**
 * What the tree shows for a tab: "Bookmarks" while it shows the speed dial (an empty page: a new tab, or Home),
 * else its title, else the host. A title kept from the page before the speed dial is ignored.
 */
fun tabLabel(info: TabInfo?): String {
    if (info == null) return BOOKMARKS
    if (info.url == SETTINGS_URL) return "Settings"
    if (info.url.isBlank() || info.url == "about:blank") return BOOKMARKS
    if (info.title.isNotBlank()) return info.title.trim()
    val host = hostOf(info.url)
    return host.ifEmpty { info.url }
}

private const val BOOKMARKS = "Bookmarks"

private fun hostOf(url: String): String =
    try {
        URI(url).host.orEmpty().removePrefix("www.")
    } catch (_: java.net.URISyntaxException) {
        ""
    }
