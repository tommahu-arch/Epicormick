/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.engine.UserAgentSpec
import org.epicormick.browser.useragent.SiteUserAgents
import org.epicormick.browser.useragent.UaBrowser
import org.epicormick.browser.useragent.UaChoice
import org.epicormick.browser.useragent.UaSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserAgentsTest {
    private class MemoryAgents(var saved: SiteUserAgents? = null, var saves: Int = 0) : SiteAgentStorage {
        override fun load() = saved
        override fun save(rules: SiteUserAgents) { saved = rules; saves++ }
    }

    @Test fun `every preset maps to a spec and back`() {
        for (c in listOf(UaChoice.Desktop, UaChoice.Mobile, UaChoice.Chrome, UaChoice.Edge, UaChoice.Safari, UaChoice.Custom("Foo/1.0"))) {
            assertEquals(c, UserAgents.choiceFor(UserAgents.specFor(c)))
        }
    }

    @Test fun `every combination gives a usable string that is recognised again`() {
        for (desktop in listOf(true, false)) for (b in UaBrowser.entries) for (s in UaSystem.entries.filter { it.supports(b) }) {
            val c = UaChoice.Preset(desktop, b, s)
            val ua = UserAgents.stringFor(c)
            if (ua != null) assertTrue(ua, UaChoice.isValidUserAgent(ua) && ua.startsWith("Mozilla/5.0 ("))
            assertEquals(c, UserAgents.choiceFor(UserAgents.specFor(c), hint = c))
            assertEquals(UserAgents.specFor(c), UserAgents.specFor(UserAgents.choiceFor(UserAgents.specFor(c))))
        }
    }

    @Test fun `strings name the system and browser chosen`() {
        fun ua(desktop: Boolean, b: UaBrowser, s: UaSystem) = UserAgents.stringFor(UaChoice.Preset(desktop, b, s))!!
        assertEquals("Mozilla/5.0 (Android 10; Mobile; rv:161.0) Gecko/161.0 Firefox/161.0", ua(false, UaBrowser.Firefox, UaSystem.Android))
        assertEquals("Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:161.0) Gecko/20100101 Firefox/161.0", ua(true, UaBrowser.Firefox, UaSystem.Windows))
        assertEquals(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Mobile Safari/537.36",
            ua(false, UaBrowser.Chrome, UaSystem.Automatic),
        )
        assertTrue(ua(false, UaBrowser.Edge, UaSystem.Android).endsWith("EdgA/157.0.0.0"))
        assertTrue(ua(false, UaBrowser.Chrome, UaSystem.Ios).let { "iPhone" in it && "CriOS/157" in it })
        assertTrue(ua(true, UaBrowser.Safari, UaSystem.Ipados).startsWith("Mozilla/5.0 (Macintosh"))
        assertTrue("iPad" in ua(false, UaBrowser.Safari, UaSystem.Ipados))
    }

    @Test fun `only mobile asks for the mobile page`() {
        assertTrue(!UserAgents.specFor(UaChoice.Mobile).desktop)
        assertEquals(null, UserAgents.specFor(UaChoice.Mobile).override)
        for (c in listOf(UaChoice.Desktop, UaChoice.Chrome, UaChoice.Edge, UaChoice.Safari, UaChoice.Custom("Foo/1.0"))) {
            assertTrue(UserAgents.specFor(c).desktop)
        }
        assertNull(UserAgents.specFor(UaChoice.Desktop).override) // the engine's own desktop agent
    }

    @Test fun `the presets say who they are`() {
        assertTrue(UserAgents.CHROME.contains("Chrome/${UserAgents.CHROME_MAJOR}.0.0.0") && !UserAgents.CHROME.contains("Edg/"))
        assertTrue(UserAgents.EDGE.contains("Edg/${UserAgents.EDGE_MAJOR}.0.0.0") && UserAgents.EDGE.contains("Chrome/"))
        assertTrue(UserAgents.SAFARI.contains("Version/${UserAgents.SAFARI_MAJOR}.0") && UserAgents.SAFARI.endsWith("Safari/605.1.15"))
        assertTrue(listOf(UserAgents.CHROME, UserAgents.EDGE, UserAgents.SAFARI).all { UaChoice.isValidUserAgent(it) })
        assertTrue(listOf(UserAgents.CHROME, UserAgents.EDGE, UserAgents.SAFARI).all { it.startsWith("Mozilla/5.0 (") })
    }

    @Test fun `the engine builds the desktop and mobile strings, the others are known`() {
        assertNull(UserAgents.stringFor(UaChoice.Desktop))
        assertNull(UserAgents.stringFor(UaChoice.Mobile))
        assertEquals(UserAgents.CHROME, UserAgents.stringFor(UaChoice.Chrome))
        assertEquals("Foo/1.0", UserAgents.stringFor(UaChoice.Custom("Foo/1.0")))
    }

    @Test fun `an unknown agent string is a custom choice`() {
        assertEquals(UaChoice.Custom("Foo/1.0"), UserAgents.choiceFor(UserAgentSpec(desktop = true, override = "Foo/1.0")))
    }

    @Test fun `remembered sites give their spec and are saved at once`() {
        val storage = MemoryAgents()
        val agents = SiteAgents(storage)
        assertNull(agents.specFor("https://www.example.com/"))
        agents.remember("example.com", UaChoice.Chrome)
        assertEquals(UserAgentSpec(true, UserAgents.CHROME), agents.specFor("https://www.example.com/page"))
        assertEquals(1, storage.saves)
        agents.remember("example.com", UaChoice.Chrome) // no change, nothing to save
        assertEquals(1, storage.saves)
        assertEquals(UaChoice.Chrome, SiteAgents(storage).rules.value["example.com"]) // the next run sees it
        agents.forget("example.com")
        assertNull(agents.specFor("https://example.com/"))
        assertEquals(2, storage.saves)
    }
}
