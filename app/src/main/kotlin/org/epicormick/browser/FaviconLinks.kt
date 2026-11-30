/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.MalformedURLException
import java.net.URL

private val LINK_TAG = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
private val ATTRIBUTE = Regex("([a-zA-Z-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
private val SIZE = Regex("(\\d+)x(\\d+)", RegexOption.IGNORE_CASE)

private data class IconLink(val url: URL, val size: Int, val apple: Boolean)

/**
 * The best icon a page declares in its `<link>` tags: `rel="icon"` (or "shortcut icon") first,
 * `apple-touch-icon` as a fallback. Only https links on [host] are accepted (the same-site rule of the
 * favicon fetcher), SVG is skipped (it cannot be decoded here), and sizes near 32..128 px win.
 * Returns null if there is none.
 */
internal fun pickIconLink(html: String, base: URL, host: String): URL? {
    val candidates = LINK_TAG.findAll(html).mapNotNull { tag ->
        val attrs = ATTRIBUTE.findAll(tag.value).associate { m ->
            m.groupValues[1].lowercase() to (m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } })
        }
        val rel = attrs["rel"]?.lowercase()?.split(Regex("\\s+")).orEmpty()
        val apple = rel.any { it.startsWith("apple-touch-icon") }
        if (!apple && "icon" !in rel) return@mapNotNull null
        val href = attrs["href"]?.replace("&amp;", "&")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val url = try { URL(base, href) } catch (_: MalformedURLException) { return@mapNotNull null }
        if (url.protocol != "https" || url.host.lowercase() != host) return@mapNotNull null
        if (url.path.endsWith(".svg", ignoreCase = true) || attrs["type"]?.contains("svg", ignoreCase = true) == true) {
            return@mapNotNull null
        }
        val size = attrs["sizes"]?.let { SIZE.find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
        IconLink(url, size, apple)
    }.toList()

    // Real icons before touch icons; then 32..128 px (smallest first), unknown size, bigger, smaller.
    return candidates.sortedWith(
        compareBy<IconLink> { it.apple }
            .thenBy {
                when {
                    it.size in 32..128 -> 0
                    it.size == 0 -> 1
                    it.size > 128 -> 2
                    else -> 3
                }
            }
            .thenBy { if (it.size in 1..31) -it.size else it.size },
    ).firstOrNull()?.url
}
