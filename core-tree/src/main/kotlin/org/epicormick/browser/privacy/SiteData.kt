/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.privacy

import java.net.URI

/**
 * Cookies and site data: which site a page belongs to, the sites cleared when the app closes, and what
 * "Cover your tracks" clears. Pure rules, no Android.
 */
object SiteData {
    /** The host of a web address (http or https), lower case, without a final dot; null for anything else. */
    fun hostOf(url: String): String? {
        val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        return uri.host?.lowercase()?.removeSuffix(".")?.takeIf { it.isNotEmpty() && isValidHost(it) }
    }

    /**
     * The site whose cookies and data belong together: the host's registrable domain, guessed without a
     * public suffix list ("mail.google.com" -> "google.com", "news.bbc.co.uk" -> "bbc.co.uk"). Addresses
     * given as numbers and single names ("localhost") are their own site. Shared hosting names
     * ("user.github.io") are guessed too wide ("github.io"): see [SiteDataTargets].
     */
    fun siteOf(host: String): String {
        val h = host.lowercase().removeSuffix(".")
        if (h.startsWith("[") || h.all { it.isDigit() || it == '.' }) return h
        val labels = h.split('.')
        if (labels.size <= 2) return h
        val shared = labels[labels.size - 1].length == 2 && labels[labels.size - 2] in SHARED_SECOND_LEVEL
        return labels.takeLast(if (shared) 3 else 2).joinToString(".")
    }

    /** Normalises what the user typed ("https://www.Example.com/x") to a site, or null if it is not one. */
    fun parseSite(input: String): String? {
        val text = input.trim().lowercase()
        val host = (if ("://" in text) hostOf(text) else text.substringBefore('/').substringBefore(':').removeSuffix("."))
            ?.takeIf { isValidHost(it) && ".." !in it && !it.startsWith(".") && !it.startsWith("-") }
            ?: return null
        val site = siteOf(host.removePrefix("www."))
        val labels = site.split('.')
        // A bare ending ("com", "co.uk") is not a site.
        if (labels.size == 1 && site != "localhost") return null
        if (labels.size == 2 && labels[1].length == 2 && labels[0] in SHARED_SECOND_LEVEL) return null
        // A name ends in letters (two at least), unless it is an address in numbers.
        val ending = labels.last()
        val numeric = site.all { it.isDigit() || it == '.' } && labels.size == 4
        if (!numeric && site != "localhost" && !site.startsWith("[") && (ending.length < 2 || !ending.all { it in 'a'..'z' })) return null
        return site
    }

    /**
     * The sites matching [query] among [known] (in the caller's order, most recent first; repeats dropped):
     * those starting with it first, then those containing it. A [query] that is itself a site and not
     * [known] comes first, so any site can be picked. An empty query lists [known].
     */
    fun searchSites(known: Iterable<String>, query: String, limit: Int = 50): List<String> {
        val sites = known.distinct()
        val q = query.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
        if (q.isEmpty()) return sites.take(limit)
        val starting = sites.filter { it.startsWith(q) }
        val containing = sites.filter { q in it && !it.startsWith(q) }
        val typed = parseSite(query)?.takeIf { it !in sites }
        return (listOfNotNull(typed) + starting + containing).take(limit)
    }

    private val HOST = Regex("\\[[0-9a-f:.]+]|[a-z0-9.-]{1,253}")
    private fun isValidHost(host: String) = HOST.matches(host)

    private val SHARED_SECOND_LEVEL = setOf("ac", "co", "com", "edu", "gov", "net", "org", "ne", "or", "go")
}

/**
 * What the engine is asked to clear for one site: everything under [site] (its base domain), and the exact
 * [host] too, in case the guessed base domain is wider than the engine's (shared hosting names).
 */
data class SiteDataTargets(val site: String, val host: String) {
    companion object {
        fun forUrl(url: String): SiteDataTargets? = SiteData.hostOf(url)?.let { SiteDataTargets(SiteData.siteOf(it), it) }
        fun forSite(site: String) = SiteDataTargets(site, site)
    }
}

/** Sites whose cookies and data are cleared when the app closes. A site covers its subdomains. */
class ClearOnExitSites private constructor(val sites: Set<String>) {
    val size: Int get() = sites.size

    operator fun contains(site: String) = site in sites

    /** Whether the page at [url] belongs to a listed site. */
    fun covers(url: String): Boolean = SiteData.hostOf(url)?.let { SiteData.siteOf(it) in sites } == true

    fun add(site: String): ClearOnExitSites = if (site in sites) this else ClearOnExitSites(sites + site)

    fun remove(site: String): ClearOnExitSites = if (site in sites) ClearOnExitSites(sites - site) else this

    /** The sites in alphabetical order. */
    fun sorted(): List<String> = sites.sorted()

    /** A text form for saving to disk. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (site in sorted()) append(site).append('\n')
    }

    override fun equals(other: Any?) = other is ClearOnExitSites && sites == other.sites
    override fun hashCode() = sites.hashCode()
    override fun toString() = "ClearOnExitSites($size)"

    companion object {
        private const val HEADER = "epicormick-clear-on-exit 1"
        val EMPTY = ClearOnExitSites(emptySet())

        /** Null if [text] is not this format; lines that are not sites are skipped. */
        fun parse(text: String): ClearOnExitSites? {
            val lines = text.lines()
            if (lines.firstOrNull()?.trim() != HEADER) return null
            return ClearOnExitSites(lines.drop(1).mapNotNull { it.trim().takeIf(String::isNotEmpty)?.let(SiteData::parseSite) }.toSet())
        }
    }
}

/** How far back "Cover your tracks" clears what the app keeps itself (history, closed tabs, downloads). */
enum class ClearRange(val key: String, val label: String, private val spanMs: Long?) {
    LastHour("hour", "Last hour", 3_600_000L),
    LastDay("day", "Last 24 hours", 86_400_000L),
    LastWeek("week", "Last 7 days", 7 * 86_400_000L),
    Everything("all", "Everything", null);

    /** The earliest time cleared: entries from then on go. 0 for [Everything]. */
    fun since(nowMs: Long): Long = spanMs?.let { (nowMs - it).coerceAtLeast(0) } ?: 0L

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/**
 * What "Cover your tracks" clears. History, closed tabs and the download list follow [range]; the engine
 * can only clear cookies, cache and permissions all at once, so those ignore it.
 */
data class ClearChoice(
    val range: ClearRange = ClearRange.Everything,
    val history: Boolean = true,
    val closedTabs: Boolean = true,
    val downloads: Boolean = false,
    val cookies: Boolean = true,
    val cache: Boolean = true,
    val permissions: Boolean = false,
) {
    val anything: Boolean get() = history || closedTabs || downloads || cookies || cache || permissions

    /** Whether something chosen is cleared for all time although a shorter [range] is chosen. */
    val engineIgnoresRange: Boolean get() = range != ClearRange.Everything && (cookies || cache || permissions)

    /** A one-line form for the settings. Read it back with [parse]. */
    fun serialize(): String = buildList {
        add("range=${range.key}")
        if (history) add(HISTORY)
        if (closedTabs) add(CLOSED_TABS)
        if (downloads) add(DOWNLOADS)
        if (cookies) add(COOKIES)
        if (cache) add(CACHE)
        if (permissions) add(PERMISSIONS)
    }.joinToString(",")

    companion object {
        private const val HISTORY = "history"
        private const val CLOSED_TABS = "closed"
        private const val DOWNLOADS = "downloads"
        private const val COOKIES = "cookies"
        private const val CACHE = "cache"
        private const val PERMISSIONS = "permissions"

        /** The default for anything unreadable. */
        fun parse(text: String?): ClearChoice {
            if (text.isNullOrBlank()) return ClearChoice()
            val parts = text.split(',').map { it.trim() }.toSet()
            val range = parts.firstOrNull { it.startsWith("range=") }?.removePrefix("range=")?.let(ClearRange::fromKey)
                ?: return ClearChoice()
            return ClearChoice(
                range = range,
                history = HISTORY in parts,
                closedTabs = CLOSED_TABS in parts,
                downloads = DOWNLOADS in parts,
                cookies = COOKIES in parts,
                cache = CACHE in parts,
                permissions = PERMISSIONS in parts,
            )
        }
    }
}
