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
import org.epicormick.browser.useragent.UaChoice

/**
 * The user agents the picker offers. Chrome, Edge and Safari send a frozen platform part and only their major
 * version changes, so those three numbers are all that needs updating now and then (last checked 2026-11-30:
 * Chrome and Edge 157, Safari 27). A pretended browser name makes some sites work and can make
 * others, the ones that check more than the name, treat the browser as suspicious.
 */
object UserAgents {
    const val CHROME_MAJOR = 157
    const val EDGE_MAJOR = 157
    const val SAFARI_MAJOR = 27

    private const val WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko)"
    const val CHROME = "$WINDOWS Chrome/$CHROME_MAJOR.0.0.0 Safari/537.36"
    const val EDGE = "$WINDOWS Chrome/$EDGE_MAJOR.0.0.0 Safari/537.36 Edg/$EDGE_MAJOR.0.0.0"
    const val SAFARI = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/$SAFARI_MAJOR.0 Safari/605.1.15"

    /** What the engine is told for a choice. Everything but "mobile" is a desktop-sized page. */
    fun specFor(choice: UaChoice): UserAgentSpec = when (choice) {
        UaChoice.Desktop -> UserAgentSpec(desktop = true)
        UaChoice.Mobile -> UserAgentSpec(desktop = false)
        UaChoice.Chrome -> UserAgentSpec(desktop = true, override = CHROME)
        UaChoice.Edge -> UserAgentSpec(desktop = true, override = EDGE)
        UaChoice.Safari -> UserAgentSpec(desktop = true, override = SAFARI)
        is UaChoice.Custom -> UserAgentSpec(desktop = true, override = choice.userAgent)
    }

    /** The string sent for a choice, or null when the engine builds it itself (Desktop and Mobile). */
    fun stringFor(choice: UaChoice): String? = specFor(choice).override

    /** The choice a tab is currently on, worked out from what it tells sites. */
    fun choiceFor(spec: UserAgentSpec): UaChoice {
        val override = spec.override
        return when (override) {
            null -> if (spec.desktop) UaChoice.Desktop else UaChoice.Mobile
            CHROME -> UaChoice.Chrome
            EDGE -> UaChoice.Edge
            SAFARI -> UaChoice.Safari
            else -> UaChoice.Custom(override)
        }
    }

    fun label(choice: UaChoice): String = when (choice) {
        UaChoice.Desktop -> "Desktop"
        UaChoice.Mobile -> "Mobile"
        UaChoice.Chrome -> "Chrome"
        UaChoice.Edge -> "Edge"
        UaChoice.Safari -> "Safari"
        is UaChoice.Custom -> "Custom"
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

    private fun change(op: (SiteUserAgents) -> SiteUserAgents) {
        val old = _rules.value
        val new = op(old)
        if (new === old) return
        _rules.value = new
        storage.save(new)
    }
}
