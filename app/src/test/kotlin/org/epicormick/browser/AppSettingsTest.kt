/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    private class MapBacking(val map: MutableMap<String, Any> = HashMap()) : SettingsBacking {
        override fun getString(key: String) = map[key] as String?
        override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        override fun put(key: String, value: Boolean) { map[key] = value }
    }

    @Test fun `text size follows Android until chosen, and is restored only between devices of the same type`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        assertNull(store.settings.value.textSize)
        store.setTextSize(150)
        assertEquals(150, SettingsStore(backing).settings.value.textSize)
        val other = SettingsStore(MapBacking())
        other.restore(store.export(), sameType = false)
        assertNull(other.settings.value.textSize)
        other.restore(store.export(), sameType = true)
        assertEquals(150, other.settings.value.textSize)
        store.setTextSize(null)
        other.restore(store.export(), sameType = true)
        assertNull(other.settings.value.textSize)
        // An odd saved value falls back to following Android.
        assertNull(SettingsStore(MapBacking(mutableMapOf("text_size" to "137"))).settings.value.textSize)
    }

    @Test fun `cookie policy is saved and restored on any device, the clear choice is not backed up`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        assertEquals(org.epicormick.browser.engine.CookiePolicy.CrossSiteIsolated, store.settings.value.cookiePolicy)
        store.setCookiePolicy(org.epicormick.browser.engine.CookiePolicy.NoCrossSite)
        assertEquals(org.epicormick.browser.engine.CookiePolicy.NoCrossSite, SettingsStore(backing).settings.value.cookiePolicy)
        val other = SettingsStore(MapBacking())
        other.restore(store.export(), sameType = false)
        assertEquals(org.epicormick.browser.engine.CookiePolicy.NoCrossSite, other.settings.value.cookiePolicy)

        val choice = org.epicormick.browser.privacy.ClearChoice(range = org.epicormick.browser.privacy.ClearRange.LastWeek, cache = false)
        store.setClearChoice(choice)
        assertEquals(choice, SettingsStore(backing).clearChoice())
        assertTrue(store.export().values.none { "range=" in it })
    }

    @Test fun `page text for the tab search is kept by default and the choice is backed up`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        assertTrue(store.settings.value.keepPageText)
        store.setKeepPageText(false)
        assertEquals(false, SettingsStore(backing).settings.value.keepPageText)
        val other = SettingsStore(MapBacking())
        other.restore(store.export(), sameType = false)
        assertEquals(false, other.settings.value.keepPageText)
    }

    @Test fun `defaults`() {
        val s = SettingsStore(MapBacking()).settings.value
        assertEquals(SearchEngine.Google, s.searchEngine)
        assertEquals(SearchEngine.DuckDuckGo, s.privateSearchEngine)
        assertNull(s.downloadFolder)
        assertTrue(s.askBeforeDownload)
        assertTrue(s.requirePrivateLock)
        assertTrue(s.desktopSite)
    }

    @Test fun `changes are saved and read back by the next store`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        store.setSearchEngine(SearchEngine.Google)
        store.setDownloadFolder("content://tree/x")
        store.setAskBeforeDownload(false)
        store.setRequirePrivateLock(false)
        store.setDesktopSite(false)
        assertEquals(SearchEngine.Google, store.settings.value.searchEngine)
        val again = SettingsStore(backing).settings.value
        assertEquals(SearchEngine.Google, again.searchEngine)
        assertEquals("content://tree/x", again.downloadFolder)
        assertEquals(false, again.askBeforeDownload)
        assertEquals(false, again.requirePrivateLock)
        assertEquals(false, again.desktopSite)
    }

    @Test fun `resetting the folder goes back to the default`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        store.setDownloadFolder("content://tree/x")
        store.setDownloadFolder(null)
        assertNull(SettingsStore(backing).settings.value.downloadFolder)
    }

    @Test fun `an unknown saved engine falls back`() {
        val s = SettingsStore(MapBacking(mutableMapOf("search_engine" to "Bing"))).settings.value
        assertEquals(SearchEngine.Google, s.searchEngine)
    }

    @Test fun `the private engine is saved separately`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        store.setPrivateSearchEngine(SearchEngine.Google)
        assertEquals(SearchEngine.Google, SettingsStore(backing).settings.value.privateSearchEngine)
        assertEquals(SearchEngine.Google, SettingsStore(backing).settings.value.searchEngine) // the standard one is still its default
    }

    @Test fun `a phone asks for mobile sites until the user chooses`() {
        val backing = MapBacking()
        assertEquals(false, SettingsStore(backing, defaultDesktopSite = false).settings.value.desktopSite)
        SettingsStore(backing, defaultDesktopSite = false).setDesktopSite(true)
        assertEquals(true, SettingsStore(backing, defaultDesktopSite = false).settings.value.desktopSite)
    }

    @Test fun `a restore copies what it should and no more`() {
        val from = SettingsStore(MapBacking(), defaultDesktopSite = true)
        from.setSearchEngine(SearchEngine.DuckDuckGo)
        from.setRequirePrivateLock(false)
        from.setDownloadFolder("content://there")
        val to = SettingsStore(MapBacking(), defaultDesktopSite = false)
        to.restore(from.export(), sameType = false)
        assertEquals(SearchEngine.DuckDuckGo, to.settings.value.searchEngine)
        assertEquals(false, to.settings.value.desktopSite)
        assertEquals(true, to.settings.value.requirePrivateLock)
        assertNull(to.settings.value.downloadFolder)
        to.restore(from.export(), sameType = true)
        assertEquals(true, to.settings.value.desktopSite)
        to.restore(from.export(), sameType = true, exact = true)
        assertEquals(false, to.settings.value.requirePrivateLock)
        to.restore(mapOf("search_engine" to "Bing"), sameType = true)
        assertEquals(SearchEngine.DuckDuckGo, to.settings.value.searchEngine)
    }

    @Test fun `colours default to the theme's, are saved, reset together and backed up`() {
        val backing = MapBacking()
        val store = SettingsStore(backing)
        with(store.settings.value) {
            assertEquals(ThemeMode.System, theme)
            assertNull(accentColor)
            assertNull(barColor)
            assertNull(privateBarColor)
            assertEquals(false, customColors)
        }
        store.setTheme(ThemeMode.Dark)
        store.setAccentColor(0xFF9CC8B0.toInt())
        store.setBarColor(0xFF424F52.toInt())
        store.setPrivateBarColor(0xFF3B2A4A.toInt())
        with(SettingsStore(backing).settings.value) {
            assertEquals(ThemeMode.Dark, theme)
            assertEquals(0xFF9CC8B0.toInt(), accentColor)
            assertEquals(0xFF424F52.toInt(), barColor)
            assertEquals(0xFF3B2A4A.toInt(), privateBarColor)
            assertTrue(customColors)
        }

        val other = SettingsStore(MapBacking())
        other.restore(store.export(), sameType = false)
        assertEquals(store.settings.value, other.settings.value.copy(desktopSite = store.settings.value.desktopSite))

        // Reset: the three colours go back to the defaults, on this device and through the backup; the theme stays.
        store.resetColors()
        with(SettingsStore(backing).settings.value) {
            assertEquals(ThemeMode.Dark, theme)
            assertNull(accentColor)
            assertNull(barColor)
            assertNull(privateBarColor)
        }
        other.restore(store.export(), sameType = false)
        assertNull(other.settings.value.accentColor)
        assertNull(other.settings.value.privateBarColor)

        // A backup from an older version (no colours in it) or with an odd value changes nothing.
        other.setAccentColor(0xFFEF9A9A.toInt())
        other.restore(mapOf("accent_color" to "pink", "theme" to "Sepia"), sameType = true)
        assertEquals(0xFFEF9A9A.toInt(), other.settings.value.accentColor)
        assertEquals(ThemeMode.Dark, other.settings.value.theme)
        // An odd saved value falls back to the default.
        assertNull(SettingsStore(MapBacking(mutableMapOf("bar_color" to "#12"))).settings.value.barColor)
    }
}
