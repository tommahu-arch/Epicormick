/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.text

/** The visible text of the page a tab showed last, as the page reported it, and when. */
data class PageText(val url: String, val text: String, val capturedAt: Long)

/**
 * A page whose text contains the search: the [snippet] around the first match, the match inside it
 * ([matchStart], [matchLength]), and how many times the page contains it.
 */
data class PageMatch(val tabId: String, val snippet: String, val matchStart: Int, val matchLength: Int, val count: Int)

/**
 * The text of each tab's page, kept so the tab tree can search inside pages that are no longer loaded. Only
 * the last page of each tab is kept, with its whitespace collapsed, up to [MAX_CHARS]. Pure rules, no Android.
 */
class PageTexts private constructor(private val byTab: Map<String, PageText>) {
    val size: Int get() = byTab.size

    operator fun get(tabId: String): PageText? = byTab[tabId]

    /** Keeps [text] as the page of [tabId]. Text that is empty once tidied removes the entry. */
    fun put(tabId: String, url: String, text: String, nowMs: Long): PageTexts {
        val tidy = tidy(text)
        if (tidy.isEmpty()) return remove(tabId)
        val old = byTab[tabId]
        if (old != null && old.url == url && old.text == tidy) return this
        return PageTexts(byTab + (tabId to PageText(url, tidy, nowMs)))
    }

    fun remove(tabId: String): PageTexts = if (tabId in byTab) PageTexts(byTab - tabId) else this

    /** Keeps only the tabs in [tabIds] (the open ones). */
    fun retain(tabIds: Set<String>): PageTexts =
        if (byTab.keys.all { it in tabIds }) this else PageTexts(byTab.filterKeys { it in tabIds })

    /** Forgets the text captured at or after [sinceMs]. */
    fun clearSince(sinceMs: Long): PageTexts =
        if (byTab.values.none { it.capturedAt >= sinceMs }) this else PageTexts(byTab.filterValues { it.capturedAt < sinceMs })

    /**
     * The pages that contain [query] (letter case ignored, spaces as in the page), in [order] (tab ids; others
     * are left out). Empty for a query shorter than two characters: too many pages would match.
     */
    fun search(query: String, order: List<String>, snippetRadius: Int = 60): List<PageMatch> {
        val q = tidy(query)
        if (q.length < 2) return emptyList()
        val pattern = Regex(Regex.escape(q), RegexOption.IGNORE_CASE)
        return order.mapNotNull { id ->
            val text = byTab[id]?.text ?: return@mapNotNull null
            val first = pattern.find(text) ?: return@mapNotNull null
            val count = pattern.findAll(text).take(MAX_COUNT).count()
            snippetOf(id, text, first.range, count, snippetRadius)
        }
    }

    private fun snippetOf(id: String, text: String, range: IntRange, count: Int, radius: Int): PageMatch {
        var start = (range.first - radius).coerceAtLeast(0)
        var end = (range.last + 1 + radius).coerceAtMost(text.length)
        // Whole words at the edges.
        if (start > 0) text.indexOf(' ', start).takeIf { it in start until range.first }?.let { start = it + 1 }
        if (end < text.length) text.lastIndexOf(' ', end).takeIf { it > range.last }?.let { end = it }
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < text.length) "…" else ""
        return PageMatch(id, prefix + text.substring(start, end) + suffix, prefix.length + range.first - start, range.last + 1 - range.first, count)
    }

    /** A text form for saving to disk: one tab per line. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for ((id, page) in byTab) {
            append(escapeField(id)).append('\t').append(page.capturedAt).append('\t')
                .append(escapeField(page.url)).append('\t').append(escapeField(page.text)).append('\n')
        }
    }

    override fun equals(other: Any?) = other is PageTexts && byTab == other.byTab
    override fun hashCode() = byTab.hashCode()
    override fun toString() = "PageTexts($size)"

    companion object {
        private const val HEADER = "epicormick-page-texts 1"

        /** The most text kept per page, in characters. */
        const val MAX_CHARS = 100_000

        /** Matches counted per page at most ("99+" is enough to show). */
        const val MAX_COUNT = 100

        val EMPTY = PageTexts(emptyMap())

        /** Whitespace collapsed to single spaces, trimmed, cut at [MAX_CHARS]. */
        fun tidy(text: String): String {
            val out = StringBuilder(minOf(text.length, MAX_CHARS))
            var space = false
            for (c in text) {
                if (out.length >= MAX_CHARS) break
                if (c.isWhitespace()) {
                    space = out.isNotEmpty()
                } else {
                    if (space) out.append(' ')
                    space = false
                    out.append(c)
                }
            }
            return out.toString().take(MAX_CHARS)
        }

        /** Null if [text] is not this format; broken lines are skipped. */
        fun parse(text: String): PageTexts? {
            val lines = text.split('\n')
            if (lines.firstOrNull()?.trim() != HEADER) return null
            val map = LinkedHashMap<String, PageText>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != 4) continue
                val id = unescapeField(f[0])?.takeIf { it.isNotEmpty() } ?: continue
                val at = f[1].toLongOrNull() ?: continue
                val url = unescapeField(f[2]) ?: continue
                val body = unescapeField(f[3])?.let(::tidy)?.takeIf { it.isNotEmpty() } ?: continue
                map[id] = PageText(url, body, at)
            }
            return PageTexts(map)
        }
    }
}
