/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.useragent

import java.net.URI
import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/** What a tab says it is to websites. [Custom] carries a full user agent string. */
sealed interface UaChoice {
    data object Desktop : UaChoice
    data object Mobile : UaChoice
    data object Chrome : UaChoice
    data object Edge : UaChoice
    data object Safari : UaChoice
    data class Custom(val userAgent: String) : UaChoice

    /** A text form for saving: "desktop", "chrome", "custom:<string>"... Read it back with [fromKey]. */
    val key: String
        get() = when (this) {
            Desktop -> "desktop"
            Mobile -> "mobile"
            Chrome -> "chrome"
            Edge -> "edge"
            Safari -> "safari"
            is Custom -> "custom:$userAgent"
        }

    companion object {
        fun fromKey(key: String): UaChoice? = when {
            key == "desktop" -> Desktop
            key == "mobile" -> Mobile
            key == "chrome" -> Chrome
            key == "edge" -> Edge
            key == "safari" -> Safari
            key.startsWith("custom:") -> key.removePrefix("custom:").takeIf { isValidUserAgent(it) }?.let(::Custom)
            else -> null
        }

        /** A user agent must be one printable line of reasonable length. */
        fun isValidUserAgent(ua: String): Boolean =
            ua.isNotBlank() && ua.length <= 512 && ua.none { it.isISOControl() } && ua == ua.trim()
    }
}

/**
 * The websites for which the user chose a user agent and asked to remember it. A site is its host without
 * a leading "www.", so www.example.com and example.com are one site. Immutable; pure Kotlin.
 * At most [MAX] sites are kept; adding one more drops the one added longest ago.
 */
class SiteUserAgents private constructor(private val byHost: Map<String, UaChoice>) {
    val size: Int get() = byHost.size

    /** The remembered choice for the site of [url], or null. */
    fun choiceFor(url: String): UaChoice? = siteOf(url)?.let { byHost[it] }

    operator fun get(site: String): UaChoice? = byHost[site]

    /** Every remembered site with its choice, sorted by site. */
    fun entries(): List<Pair<String, UaChoice>> = byHost.entries.map { it.key to it.value }.sortedBy { it.first }

    fun set(site: String, choice: UaChoice): SiteUserAgents {
        require(isValidSite(site)) { "Invalid site: '$site'" }
        if (byHost[site] == choice) return this
        val map = LinkedHashMap(byHost)
        map.remove(site) // re-adding makes it the newest
        map[site] = choice
        while (map.size > MAX) map.remove(map.keys.first())
        return SiteUserAgents(map)
    }

    fun remove(site: String): SiteUserAgents = if (site in byHost) SiteUserAgents(byHost - site) else this

    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for ((site, choice) in byHost) append(site).append('\t').append(escapeField(choice.key)).append('\n')
    }

    override fun toString(): String = "SiteUserAgents($size)"

    companion object {
        const val MAX = 500
        private const val HEADER = "epicormick-useragents 1"
        private val SITE = Regex("[a-z0-9.-]{1,253}")

        val EMPTY = SiteUserAgents(emptyMap())

        fun isValidSite(site: String) = SITE.matches(site) && !site.startsWith(".") && !site.startsWith("www.")

        /** The site of a web address: its lower case host without "www.", or null for anything but http(s). */
        fun siteOf(url: String): String? {
            val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
            if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: return null
            return host.takeIf { isValidSite(it) }
        }

        /** Reads what [serialize] wrote. Returns null if the text is damaged. */
        fun parse(text: String): SiteUserAgents? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != HEADER) return null
            val map = LinkedHashMap<String, UaChoice>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != 2 || !isValidSite(f[0])) return null
                val choice = UaChoice.fromKey(unescapeField(f[1]) ?: return null) ?: return null
                map.remove(f[0])
                map[f[0]] = choice
            }
            while (map.size > MAX) map.remove(map.keys.first())
            return SiteUserAgents(map)
        }
    }
}
