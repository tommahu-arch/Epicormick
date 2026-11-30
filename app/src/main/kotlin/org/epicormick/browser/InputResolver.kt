/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URLEncoder

enum class SearchEngine(val label: String, val queryUrl: String) {
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q="),
    Google("Google", "https://www.google.com/search?q="),
}

/** Turns what the user typed in the address bar into something to load. */
fun resolveInput(raw: String, engine: SearchEngine): String? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (hasLoadableScheme(text)) return text
    if (looksLikeHost(text)) return "https://$text"
    return engine.queryUrl + URLEncoder.encode(text, "UTF-8")
}

private fun hasLoadableScheme(text: String): Boolean =
    !text.contains(' ') && listOf("http://", "https://", "about:", "file://").any { text.startsWith(it, ignoreCase = true) }

private fun looksLikeHost(text: String): Boolean {
    if (text.contains(' ')) return false
    val host = text.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
    if (host == "localhost") return true
    // 1.2.3.4 or name.tld; a bare word is a search
    return host.contains('.') && !host.startsWith('.') && !host.endsWith('.')
}
