/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.epicormick.browser.engine.UserAgentSpec
import org.epicormick.browser.useragent.SiteUserAgents
import org.epicormick.browser.useragent.UaBrowser
import org.epicormick.browser.useragent.UaChoice
import org.epicormick.browser.useragent.UaSystem

/**
 * Builds the user agent strings the picker offers. Browsers freeze most of the platform part, so only the
 * version numbers below need updating now and then (Chrome, Edge and Safari last checked 2026-11-30). The
 * Firefox number is the engine's own. A pretended browser name makes some sites work and can make others,
 * the ones that check more than the name, treat the browser as suspicious.
 */
object UserAgents {
    const val CHROME_MAJOR = 157
    const val EDGE_MAJOR = 157
    const val SAFARI_MAJOR = 27

    /** Set from the engine when the app starts. */
    var firefoxMajor: Int = 161

    private const val APPLE_VERSION = "18_7" // Apple keeps this part of the string frozen
    private const val MAC = "Macintosh; Intel Mac OS X 10_15_7"
    private const val BLINK_ENGINE = "AppleWebKit/537.36 (KHTML, like Gecko)"
    private const val WEBKIT_ENGINE = "AppleWebKit/605.1.15 (KHTML, like Gecko)"

    val CHROME: String get() = build(true, UaBrowser.Chrome, UaSystem.Windows)
    val EDGE: String get() = build(true, UaBrowser.Edge, UaSystem.Windows)
    val SAFARI: String get() = build(true, UaBrowser.Safari, UaSystem.MacOs)

    private fun build(desktop: Boolean, browser: UaBrowser, system: UaSystem): String {
        val os = if (system == UaSystem.Automatic) UaSystem.Android else system
        val apple = os == UaSystem.Ios || os == UaSystem.Ipados
        // An iPhone or iPad asked for the desktop page says it is a Mac.
        val applePlatform = when {
            desktop -> MAC
            os == UaSystem.Ios -> "iPhone; CPU iPhone OS $APPLE_VERSION like Mac OS X"
            else -> "iPad; CPU OS $APPLE_VERSION like Mac OS X"
        }
        val appleMobile = if (desktop) "" else " Mobile/15E148"
        if (browser == UaBrowser.Safari) {
            val platform = if (apple) applePlatform else MAC
            val mobile = if (apple) appleMobile else ""
            return "Mozilla/5.0 ($platform) $WEBKIT_ENGINE Version/$SAFARI_MAJOR.0$mobile Safari/${if (mobile.isEmpty()) "605.1.15" else "604.1"}"
        }
        if (apple) { // every browser there is built on Apple's engine and names itself with a token of its own
            val token = when (browser) {
                UaBrowser.Chrome -> "CriOS/$CHROME_MAJOR.0.0.0"
                UaBrowser.Edge -> "EdgiOS/$EDGE_MAJOR.0.0.0"
                else -> "FxiOS/$firefoxMajor.0"
            }
            return "Mozilla/5.0 ($applePlatform) $WEBKIT_ENGINE $token$appleMobile Safari/${if (desktop) "605.1.15" else "604.1"}"
        }
        if (browser == UaBrowser.Firefox) {
            val platform = when (os) {
                UaSystem.Linux -> "X11; Linux x86_64"
                UaSystem.MacOs -> "Macintosh; Intel Mac OS X 10.15"
                UaSystem.Windows -> "Windows NT 10.0; Win64; x64"
                else -> "Android 10; ${if (desktop) "Tablet" else "Mobile"}"
            }
            val trail = if (os == UaSystem.Android) "$firefoxMajor.0" else "20100101"
            return "Mozilla/5.0 ($platform; rv:$firefoxMajor.0) Gecko/$trail Firefox/$firefoxMajor.0"
        }
        val platform = when (os) {
            UaSystem.Linux -> "X11; Linux x86_64"
            UaSystem.MacOs -> MAC
            UaSystem.Windows -> "Windows NT 10.0; Win64; x64"
            else -> "Linux; Android 10; K"
        }
        val android = os == UaSystem.Android
        val chrome = "Chrome/$CHROME_MAJOR.0.0.0${if (android && !desktop) " Mobile" else ""} Safari/537.36"
        val edge = if (browser == UaBrowser.Edge) " ${if (android) "EdgA" else "Edg"}/$EDGE_MAJOR.0.0.0" else ""
        return "Mozilla/5.0 ($platform) $BLINK_ENGINE $chrome$edge"
    }

    /** The string sent for a choice, or null when the engine builds it itself (Firefox on the device's own system). */
    fun stringFor(choice: UaChoice): String? = when (choice) {
        is UaChoice.Custom -> choice.userAgent
        is UaChoice.Preset ->
            if (choice.browser == UaBrowser.Firefox && choice.system == UaSystem.Automatic) null
            else build(choice.desktop, choice.browser, choice.system)
    }

    /** What the engine is told for a choice. */
    fun specFor(choice: UaChoice): UserAgentSpec = UserAgentSpec(desktop = choice.desktop, override = stringFor(choice))

    /**
     * The choice a tab is currently on, worked out from what it tells sites. Some combinations send the same
     * string; [hint] (what is remembered for the page) is preferred when it matches.
     */
    fun choiceFor(spec: UserAgentSpec, hint: UaChoice? = null): UaChoice {
        if (hint != null && specFor(hint) == spec) return hint
        val override = spec.override
            ?: return UaChoice.Preset(spec.desktop, UaBrowser.Firefox, UaSystem.Automatic)
        val systems = listOf(UaSystem.Windows, UaSystem.MacOs, UaSystem.Android, UaSystem.Ipados, UaSystem.Ios, UaSystem.Linux, UaSystem.Automatic)
        for (browser in UaBrowser.entries) {
            for (system in systems.filter { it.supports(browser) }) {
                val preset = UaChoice.Preset(spec.desktop, browser, system)
                if (stringFor(preset) == override) return preset
            }
        }
        return UaChoice.Custom(override, spec.desktop)
    }

    /** A short name, for the menu. */
    fun label(choice: UaChoice): String = when {
        choice is UaChoice.Custom -> "Custom"
        choice == UaChoice.Desktop -> "Desktop"
        choice == UaChoice.Mobile -> "Mobile"
        else -> (choice as UaChoice.Preset).browser.label
    }

    /** Everything about a choice in one line, for the list of remembered sites. */
    fun summary(choice: UaChoice): String {
        val layout = if (choice.desktop) "Desktop" else "Mobile"
        return when (choice) {
            is UaChoice.Custom -> "Typed by hand \u00b7 $layout"
            is UaChoice.Preset -> "${choice.browser.label} \u00b7 ${choice.system.label} \u00b7 $layout"
        }
    }
}

/** Where the remembered per-site choices are kept: one private file. */
interface SiteAgentStorage {
    fun load(): SiteUserAgents?
    fun save(rules: SiteUserAgents)
}

class FileSiteAgentStorage(
    private val file: File,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : SiteAgentStorage {
    override fun load(): SiteUserAgents? =
        try {
            if (file.exists()) SiteUserAgents.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    override fun save(rules: SiteUserAgents) {
        val text = rules.serialize()
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }
}

/** The sites with a remembered user agent, for the UI and for the engine. Small, so every change is saved at once. */
class SiteAgents(private val storage: SiteAgentStorage) {
    private val _rules = MutableStateFlow(storage.load() ?: SiteUserAgents.EMPTY)
    val rules: StateFlow<SiteUserAgents> = _rules.asStateFlow()

    /** What a page of [url]'s site should get, or null if the user chose nothing for it. */
    fun specFor(url: String): UserAgentSpec? = _rules.value.choiceFor(url)?.let(UserAgents::specFor)

    fun remember(site: String, choice: UaChoice) = change { it.set(site, choice) }
    fun forget(site: String) = change { it.remove(site) }
    /** Puts [rules] in place of all the present ones (a restore). */
    fun replaceAll(rules: SiteUserAgents) = change { rules }
    /** From a page's dialog: see [SiteUserAgents.remember]. */
    fun update(previous: String?, next: String?, choice: UaChoice) = change { it.remember(previous, next, choice) }
    fun edit(old: String, new: String, choice: UaChoice) = change { it.edit(old, new, choice) }

    private fun change(op: (SiteUserAgents) -> SiteUserAgents) {
        val old = _rules.value
        val new = op(old)
        if (new === old) return
        _rules.value = new
        storage.save(new)
    }
}
