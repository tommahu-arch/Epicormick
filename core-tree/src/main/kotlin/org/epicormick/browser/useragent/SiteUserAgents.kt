/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.useragent

import java.net.URI
import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/** The browser a user agent string names. Firefox is what the engine really is. */
enum class UaBrowser(val label: String) { Firefox("Firefox"), Chrome("Chrome"), Edge("Edge"), Safari("Safari") }

/** The operating system a user agent string names. [Automatic] is the device's own. */
enum class UaSystem(val label: String) {
    Automatic("Automatic"), Android("Android"), Ios("iOS"), Ipados("iPadOS"), Linux("Linux"), MacOs("macOS"), Windows("Windows");

    /** Safari exists on Apple's systems only; the other browsers exist everywhere. */
    fun supports(browser: UaBrowser): Boolean = browser != UaBrowser.Safari || this == Ios || this == Ipados || this == MacOs
}

/** What a tab says it is to websites. [desktop] is the layout asked for: desktop or mobile. */
sealed interface UaChoice {
    val desktop: Boolean

    data class Preset(override val desktop: Boolean, val browser: UaBrowser, val system: UaSystem) : UaChoice {
        init {
            require(system.supports(browser)) { "No ${browser.label} on ${system.label}" }
        }
    }

    /** A full user agent string typed by hand. */
    data class Custom(val userAgent: String, override val desktop: Boolean = true) : UaChoice

    /** A text form for saving: "ua:desktop:chrome:windows", "custom:<string>"... Read it back with [fromKey]. */
    val key: String
        get() = when (this) {
            is Preset -> "ua:${layout(desktop)}:${browser.name.lowercase()}:${system.name.lowercase()}"
            is Custom -> (if (desktop) "custom:" else "custom-mobile:") + userAgent
        }

    companion object {
        /** The engine's own user agents. */
        val Desktop = Preset(true, UaBrowser.Firefox, UaSystem.Automatic)
        val Mobile = Preset(false, UaBrowser.Firefox, UaSystem.Automatic)
        val Chrome = Preset(true, UaBrowser.Chrome, UaSystem.Windows)
        val Edge = Preset(true, UaBrowser.Edge, UaSystem.Windows)
        val Safari = Preset(true, UaBrowser.Safari, UaSystem.MacOs)

        private fun layout(desktop: Boolean) = if (desktop) "desktop" else "mobile"

        fun fromKey(key: String): UaChoice? = when {
            // The names saved before 0.0.3.
            key == "desktop" -> Desktop
            key == "mobile" -> Mobile
            key == "chrome" -> Chrome
            key == "edge" -> Edge
            key == "safari" -> Safari
            key.startsWith("ua:") -> presetFromKey(key)
            key.startsWith("custom:") -> custom(key.removePrefix("custom:"), desktop = true)
            key.startsWith("custom-mobile:") -> custom(key.removePrefix("custom-mobile:"), desktop = false)
            else -> null
        }

        private fun custom(userAgent: String, desktop: Boolean) =
            if (isValidUserAgent(userAgent)) Custom(userAgent, desktop) else null

        private fun presetFromKey(key: String): Preset? {
            val parts = key.split(':')
            if (parts.size != 4) return null
            val desktop = when (parts[1]) { "desktop" -> true; "mobile" -> false; else -> return null }
            val browser = UaBrowser.entries.firstOrNull { it.name.lowercase() == parts[2] } ?: return null
            val system = UaSystem.entries.firstOrNull { it.name.lowercase() == parts[3] } ?: return null
            return if (system.supports(browser)) Preset(desktop, browser, system) else null
        }

        /** A user agent must be one printable line of reasonable length. */
        fun isValidUserAgent(ua: String): Boolean =
            ua.isNotBlank() && ua.length <= 512 && ua.none { it.isISOControl() } && ua == ua.trim()
    }
}

/**
 * The websites for which the user chose a user agent and asked to remember it. A site is a host or domain
 * without a leading "www.". It covers its subdomains too (microsoft.com covers login.microsoft.com); when
 * several remembered sites cover a page, the most specific one wins. Immutable; pure Kotlin.
 * At most [MAX] sites are kept; adding one more drops the one added longest ago.
 */
class SiteUserAgents private constructor(private val byHost: Map<String, UaChoice>) {
    val size: Int get() = byHost.size

    /** The remembered choice that applies to [url], or null. */
    fun choiceFor(url: String): UaChoice? = siteCovering(url)?.let { byHost[it] }

    /** The remembered site that applies to [url], or null. */
    fun siteCovering(url: String): String? {
        val host = siteOf(url) ?: return null
        return byHost.keys.filter { covers(it, host) }.maxByOrNull { it.length }
    }

    operator fun get(site: String): UaChoice? = byHost[site]

    /**
     * What "remember" in a page's dialog does. [previous] is the remembered site that applied to the page (if
     * any), [next] the one to remember now (null = remember nothing). Widening a rule (login.example.com to
     * example.com) replaces it, or the old one would still win; narrowing keeps the wider one for other pages.
     */
    fun remember(previous: String?, next: String?, choice: UaChoice): SiteUserAgents {
        if (next == null) return if (previous == null) this else remove(previous)
        val base = if (previous != null && previous != next && covers(next, previous)) remove(previous) else this
        return base.set(next, choice)
    }

    /** Changes the remembered site [old]: its name, its choice or both. */
    fun edit(old: String, new: String, choice: UaChoice): SiteUserAgents =
        if (old == new) set(new, choice) else remove(old).set(new, choice)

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

        /** Whether the rule for [site] applies to [host]: the same name, or a subdomain of it (never for numbers). */
        fun covers(site: String, host: String): Boolean =
            site == host || (site.contains('.') && !isNumeric(site) && host.endsWith(".$site"))

        private fun isNumeric(host: String) = host.substringAfterLast('.').all { it.isDigit() }

        /**
         * What the user typed as a site ("https://www.Example.com/x", "*.example.com") as a site name, or null.
         * Endings shared by unrelated owners ("com", "co.uk") are refused.
         */
        fun normalizeSite(input: String): String? {
            val host = input.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore(':')
                .removePrefix("*.").removePrefix("www.").removeSuffix(".")
            if (!isValidSite(host) || ".." in host) return null
            val labels = host.split('.')
            if (labels.size == 1) return host.takeIf { it == "localhost" }
            val sharedEnding = labels.size == 2 && labels[1].length == 2 && labels[0] in SHARED_SECOND_LEVEL
            return if (sharedEnding) null else host
        }

        private val SHARED_SECOND_LEVEL = setOf("ac", "co", "com", "edu", "gov", "net", "org")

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
