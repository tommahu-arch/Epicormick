/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.history

import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/** A page the user visited: the last visit time ([lastVisit], epoch milliseconds) and how many visits. */
data class HistoryEntry(val url: String, val title: String, val lastVisit: Long, val visits: Int)

/**
 * The browsing history: one entry per address, newest visit first. Immutable; every change returns a new
 * history. Pure Kotlin on purpose: no Android, no Gecko.
 *
 * - Only http and https pages are recorded (not about:, moz-extension:, file: ...).
 * - At most [MAX_ENTRIES] are kept; the least recently visited go first.
 * - Nothing is deleted by age: the user clears history.
 */
class History private constructor(private val byUrl: Map<String, HistoryEntry>) {

    val size: Int get() = byUrl.size
    operator fun get(url: String): HistoryEntry? = byUrl[url]
    operator fun contains(url: String): Boolean = url in byUrl

    /** Every entry, most recent visit first. */
    fun entries(): List<HistoryEntry> = byUrl.values.sortedWith(NEWEST_FIRST)

    /** Entries whose title or address contains every word of [query] (ignoring case), newest first. */
    fun search(query: String): List<HistoryEntry> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return entries()
        return entries().filter { e ->
            val text = (e.title + "\n" + e.url).lowercase()
            words.all { it in text }
        }
    }

    /**
     * Up to [limit] pages the user may be typing the address of. An address that starts with [typed] comes first,
     * then a host with a part that starts with it ("google" in mail.google.com), then pages whose title or address
     * contain every typed word. Within each group, pages visited often and recently lead. The scheme and a leading
     * "www." are ignored.
     */
    fun suggest(typed: String, nowMs: Long, limit: Int = 6): List<HistoryEntry> {
        val query = bare(typed.trim())
        if (query.isEmpty()) return emptyList()
        val words = query.split(Regex("\\s+"))
        return byUrl.values.mapNotNull { e ->
            val address = bare(e.url)
            val rank = when {
                address.startsWith(query, ignoreCase = true) -> 0
                hostPartStarts(address, query) -> 1
                words.all { e.url.contains(it, ignoreCase = true) || e.title.contains(it, ignoreCase = true) } -> 2
                else -> return@mapNotNull null
            }
            Triple(rank, e.visits.toLong() * recency(nowMs - e.lastVisit), e)
        }
            .sortedWith(
                compareBy<Triple<Int, Long, HistoryEntry>> { it.first }
                    .thenByDescending { it.second }
                    .thenBy { it.third.url.length }
                    .thenBy { it.third.url },
            )
            .take(limit)
            .map { it.third }
    }

    private fun bare(address: String): String {
        var s = address
        for (prefix in listOf("https://", "http://", "www.")) {
            if (s.startsWith(prefix, ignoreCase = true)) s = s.substring(prefix.length)
        }
        return s
    }

    private fun hostPartStarts(address: String, query: String): Boolean {
        val end = address.indexOf('/').let { if (it < 0) address.length else it }
        return (1 until end).any { address[it - 1] == '.' && address.startsWith(query, it, ignoreCase = true) }
    }

    private fun recency(ageMs: Long): Long = when {
        ageMs < 4 * DAY_MS -> 100
        ageMs < 14 * DAY_MS -> 70
        ageMs < 31 * DAY_MS -> 50
        ageMs < 90 * DAY_MS -> 30
        else -> 10
    }

    /** Notes a visit to [url] at [nowMs]. A blank [title] keeps the one already known. */
    fun record(url: String, title: String, nowMs: Long): History {
        if (!isRecordable(url)) return this
        val old = byUrl[url]
        val entry = HistoryEntry(url, title.ifBlank { old?.title.orEmpty() }, nowMs, (old?.visits ?: 0) + 1)
        return trimmed(byUrl + (url to entry))
    }

    /** Sets the title of an already recorded page (the title often arrives after the visit). */
    fun updateTitle(url: String, title: String): History {
        val old = byUrl[url] ?: return this
        if (title.isBlank() || title == old.title) return this
        return History(byUrl + (url to old.copy(title = title)))
    }

    fun remove(url: String): History = if (url in byUrl) History(byUrl - url) else this

    /** Removes everything last visited at or after [sinceMs]. */
    fun clearSince(sinceMs: Long): History = History(byUrl.filterValues { it.lastVisit < sinceMs })

    /** How many entries [clearSince] would remove. */
    fun countSince(sinceMs: Long): Int = byUrl.values.count { it.lastVisit >= sinceMs }

    fun clear(): History = EMPTY

    /** A text form for saving to disk. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (e in byUrl.values.sortedWith(NEWEST_FIRST.reversed())) { // oldest first: a plain append order
            append(escapeField(e.url)).append('\t').append(escapeField(e.title)).append('\t')
                .append(e.lastVisit).append('\t').append(e.visits).append('\n')
        }
    }

    override fun toString(): String = "History($size entries)"

    private fun trimmed(map: Map<String, HistoryEntry>): History {
        if (map.size <= MAX_ENTRIES) return History(map)
        val keep = map.values.sortedWith(NEWEST_FIRST).take(MAX_ENTRIES)
        return History(keep.associateBy { it.url })
    }

    companion object {
        const val MAX_ENTRIES = 50_000
        private const val MAX_URL = 2048
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val HEADER = "epicormick-history 1"
        private val NEWEST_FIRST = compareByDescending<HistoryEntry> { it.lastVisit }.thenBy { it.url }

        val EMPTY = History(emptyMap())

        fun isRecordable(url: String): Boolean =
            url.length <= MAX_URL && (url.startsWith("https://", true) || url.startsWith("http://", true))

        /** Reads what [serialize] wrote. Returns null if the text is damaged. */
        fun parse(text: String): History? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != HEADER) return null
            val map = LinkedHashMap<String, HistoryEntry>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != 4) return null
                val url = unescapeField(f[0]) ?: return null
                val title = unescapeField(f[1]) ?: return null
                val last = f[2].toLongOrNull() ?: return null
                val visits = f[3].toIntOrNull()?.takeIf { it >= 1 } ?: return null
                if (!isRecordable(url)) return null
                val entry = HistoryEntry(url, title, last, visits)
                val old = map[url]
                if (old == null || old.lastVisit <= last) map[url] = entry // a duplicate keeps the newer
            }
            return History(map).let { if (it.size > MAX_ENTRIES) it.trimmed(it.byUrl) else it }
        }
    }
}
