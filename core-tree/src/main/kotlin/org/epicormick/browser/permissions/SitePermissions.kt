/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.permissions

import java.net.URI

/** What a site can be allowed to do. [critical] ones turn the address bar's eye red while they are in use. */
enum class SitePermission(val key: String, val label: String, val critical: Boolean, val defaultSetting: Setting) {
    Location("location", "Location", true, Setting.Ask),
    Camera("camera", "Camera", true, Setting.Ask),
    Microphone("microphone", "Microphone", true, Setting.Ask),
    Autoplay("autoplay", "Autoplay", false, Setting.Block),
    ProtectedContent("drm", "Protected content (DRM)", false, Setting.Ask),
    LocalNetwork("local-network", "Devices on your network", false, Setting.Ask),
    ;

    /** What the default for this permission may be: never "allow every site" for the critical ones. */
    val defaultChoices: List<Setting>
        get() = if (critical) listOf(Setting.Ask, Setting.Block) else Setting.entries

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** How a request is answered: ask the user, or answer without asking. */
enum class Setting(val key: String, val label: String) {
    Ask("ask", "Ask"), Allow("allow", "Allow"), Block("block", "Block");

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

/**
 * The user's answers, site by site, and the default for each permission. A site is an origin: scheme, host and
 * port ("https://example.com", "http://localhost:8765"). Unlike the remembered user agents, an answer never
 * covers subdomains: what example.com was given, mail.example.com was not. A site's answer is [Setting.Allow]
 * or [Setting.Block]; without one, the default applies. Immutable; pure Kotlin. At most [MAX] sites are kept;
 * one more drops the site changed longest ago.
 */
class SitePermissions private constructor(
    private val bySite: Map<String, Map<SitePermission, Setting>>,
    private val defaults: Map<SitePermission, Setting>,
) {
    val size: Int get() = bySite.size

    /** The default for [permission]. */
    fun default(permission: SitePermission): Setting = defaults[permission] ?: permission.defaultSetting

    /** The site's own answer (allow or block), or null when the default applies. */
    fun answer(site: String, permission: SitePermission): Setting? = bySite[site]?.get(permission)

    /** What applies to [site]: its own answer, else the default. */
    fun effective(site: String, permission: SitePermission): Setting = answer(site, permission) ?: default(permission)

    /** The site's own answers. */
    fun answers(site: String): Map<SitePermission, Setting> = bySite[site].orEmpty()

    /** Whether anything is allowed to [site], by its own answers or by a default. */
    fun anyAllowed(site: String): Boolean = SitePermission.entries.any { effective(site, it) == Setting.Allow }

    /** Gives [site] its own answer to [permission]; null removes it, so the default applies again. */
    fun set(site: String, permission: SitePermission, answer: Setting?): SitePermissions {
        require(answer != Setting.Ask) { "A site's answer is allow or block" }
        require(isValidSite(site)) { "Invalid site: '$site'" }
        val old = bySite[site].orEmpty()
        val new = if (answer == null) old - permission else old + (permission to answer)
        if (new == old) return this
        val map = LinkedHashMap(bySite)
        map.remove(site) // re-adding makes it the newest
        if (new.isNotEmpty()) map[site] = new
        while (map.size > MAX) map.remove(map.keys.first())
        return SitePermissions(map, defaults)
    }

    /** Forgets every answer of [site]. */
    fun forget(site: String): SitePermissions = if (site in bySite) SitePermissions(bySite - site, defaults) else this

    /** Forgets every site's own answers; the defaults stay. */
    fun forgetAllSites(): SitePermissions = if (bySite.isEmpty()) this else SitePermissions(emptyMap(), defaults)

    fun setDefault(permission: SitePermission, setting: Setting): SitePermissions {
        require(setting in permission.defaultChoices) { "${permission.label} cannot default to ${setting.label}" }
        if (default(permission) == setting) return this
        return SitePermissions(bySite, defaults + (permission to setting))
    }

    /** The sites with answers whose name contains [query] (case ignored; empty = all), sorted by host. */
    fun sites(query: String = ""): List<String> {
        val q = query.trim().lowercase()
        return bySite.keys.filter { q.isEmpty() || q in it }.sortedWith(compareBy({ hostOf(it) }, { it }))
    }

    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (p in SitePermission.entries) {
            defaults[p]?.takeIf { it != p.defaultSetting }?.let { append("D\t").append(p.key).append('\t').append(it.key).append('\n') }
        }
        for ((site, answers) in bySite) {
            for ((p, s) in answers.entries.sortedBy { it.key.ordinal }) {
                append("S\t").append(site).append('\t').append(p.key).append('\t').append(s.key).append('\n')
            }
        }
    }

    override fun equals(other: Any?) = other is SitePermissions && bySite == other.bySite && defaultsEqual(other)

    private fun defaultsEqual(other: SitePermissions) = SitePermission.entries.all { default(it) == other.default(it) }

    override fun hashCode() = bySite.hashCode()

    override fun toString(): String = "SitePermissions($size)"

    companion object {
        const val MAX = 2000
        private const val HEADER = "epicormick-permissions 1"

        val EMPTY = SitePermissions(emptyMap(), emptyMap())

        /** The site of a web address (its origin), or null for anything but http(s). */
        fun siteOf(url: String): String? {
            val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase()?.removeSuffix(".")?.takeIf { it.isNotEmpty() } ?: return null
            val port = uri.port.takeIf { it != -1 && it != if (scheme == "https") 443 else 80 }
            val site = "$scheme://$host" + (port?.let { ":$it" } ?: "")
            return site.takeIf { isValidSite(it) }
        }

        private val SITE = Regex("https?://(\\[[0-9a-f:.]+]|[a-z0-9.-]{1,253})(:[0-9]{1,5})?")

        fun isValidSite(site: String) = SITE.matches(site)

        /** How a site is shown: its host, with the scheme only when it is not https and the port if any. */
        fun display(site: String): String = if (site.startsWith("https://")) site.removePrefix("https://") else site

        private fun hostOf(site: String) = site.substringAfter("://").substringBefore(':').removePrefix("www.")

        /** Reads what [serialize] wrote. Returns null if the text is damaged. */
        fun parse(text: String): SitePermissions? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != HEADER) return null
            val defaults = HashMap<SitePermission, Setting>()
            val sites = LinkedHashMap<String, MutableMap<SitePermission, Setting>>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                when {
                    f[0] == "D" && f.size == 3 -> {
                        val p = SitePermission.fromKey(f[1]) ?: return null
                        val s = Setting.fromKey(f[2])?.takeIf { it in p.defaultChoices } ?: return null
                        defaults[p] = s
                    }
                    f[0] == "S" && f.size == 4 -> {
                        if (!isValidSite(f[1])) return null
                        val p = SitePermission.fromKey(f[2]) ?: return null
                        val s = Setting.fromKey(f[3])?.takeIf { it != Setting.Ask } ?: return null
                        sites.getOrPut(f[1]) { LinkedHashMap() }[p] = s
                    }
                    else -> return null
                }
            }
            while (sites.size > MAX) sites.remove(sites.keys.first())
            return SitePermissions(sites, defaults)
        }
    }
}
