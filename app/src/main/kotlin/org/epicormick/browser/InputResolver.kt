/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URLEncoder

enum class SearchEngine(val label: String, val queryUrl: String, val homeUrl: String) {
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com"),
    Google("Google", "https://www.google.com/search?q=", "https://www.google.com"),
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

/** A search for [text] (a selection on a page), even when it looks like an address. Null if there is nothing to search. */
fun searchUrl(text: String, engine: SearchEngine): String? {
    val query = text.replace(Regex("\\s+"), " ").trim().take(MAX_SEARCH_CHARS)
    return if (query.isEmpty()) null else engine.queryUrl + URLEncoder.encode(query, "UTF-8")
}

const val MAX_SEARCH_CHARS = 1000

/**
 * Google Lens for the picture at [imageUrl] (http or https: Google fetches it itself, nothing is uploaded from the
 * device). Null for any other address (data:, blob:), which Google could not reach.
 */
fun lensUrl(imageUrl: String): String? {
    if (!imageUrl.startsWith("https://", true) && !imageUrl.startsWith("http://", true)) return null
    if (imageUrl.substringAfter("//").isEmpty()) return null
    return "https://lens.google.com/uploadbyurl?url=" + URLEncoder.encode(imageUrl, "UTF-8")
}

/**
 * What to open for text shared by another app: the first http(s) link in it (apps often share "Title https://…"),
 * else a search for the text. Null if nothing was shared.
 */
fun sharedTarget(text: String?, engine: SearchEngine): String? {
    if (text.isNullOrBlank()) return null
    val link = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)?.value
        // Punctuation that ends a sentence or closes a bracket around the link is not part of it.
        ?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '"', '\'', '\u00bb', '\u201d', '\u2019')
    if (link != null && link.substringAfter("//").isNotEmpty()) return link
    return searchUrl(text, engine)
}

/** What a tab opened by the app itself shows (first start, or after the last tab was closed). */
enum class StartPage(val label: String) {
    Bookmarks("Bookmarks"),
    SearchEnginePage("Default search engine page"),
    Custom("Custom page"),
}

/** A web page address as typed in Settings ("example.org" or with http/https), or null if it is not one. */
fun pageAddress(raw: String): String? {
    val text = raw.trim()
    if (text.contains(' ')) return null
    if (listOf("http://", "https://").any { text.startsWith(it, ignoreCase = true) }) return text.takeIf { it.substringAfter("//").isNotEmpty() }
    // "javascript:..." and other schemes are not pages; a colon is only allowed before a port number.
    val authority = text.substringBefore('/')
    if (authority.contains(':') && authority.substringAfter(':').toIntOrNull() == null) return null
    return if (looksLikeHost(text)) "https://$text" else null
}

/** The address a bookmark would get from what was typed, or null. What it already has is always accepted. */
fun bookmarkAddress(raw: String, current: String): String? =
    if (raw.trim() == current) current else pageAddress(raw)

fun startPageUrl(settings: AppSettings): String = when (settings.startPage) {
    StartPage.Bookmarks -> BOOKMARKS_PAGE
    StartPage.SearchEnginePage -> settings.searchEngine.homeUrl
    StartPage.Custom -> pageAddress(settings.customStartPage) ?: BOOKMARKS_PAGE
}

/** A blank page: the speed dial is shown over it. */
private const val BOOKMARKS_PAGE = "about:blank"
