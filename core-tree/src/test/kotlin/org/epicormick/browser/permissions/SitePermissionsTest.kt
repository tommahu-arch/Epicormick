/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.permissions

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue

class SitePermissionsTest {
    private val site = "https://example.com"

    @Test
    fun sitesAreOrigins() {
        assertEquals("https://example.com", SitePermissions.siteOf("https://Example.com/a/b?c#d"))
        assertEquals("https://example.com", SitePermissions.siteOf("https://example.com:443/"))
        assertEquals("http://localhost:8765", SitePermissions.siteOf("http://localhost:8765/p.html"))
        assertEquals("http://example.com", SitePermissions.siteOf("http://example.com:80"))
        assertEquals("https://www.example.com", SitePermissions.siteOf("https://www.example.com/"))
        assertNull(SitePermissions.siteOf("about:blank"))
        assertNull(SitePermissions.siteOf("file:///sdcard/x.html"))
        assertNull(SitePermissions.siteOf("not a url"))
        assertEquals("example.com", SitePermissions.display("https://example.com"))
        assertEquals("http://example.com", SitePermissions.display("http://example.com"))
    }

    @Test
    fun forgettingAllSitesKeepsTheDefaults() {
        val p = SitePermissions.EMPTY
            .setDefault(SitePermission.Autoplay, Setting.Allow)
            .set(site, SitePermission.Camera, Setting.Allow)
            .set("https://other.example", SitePermission.Location, Setting.Block)
        val forgotten = p.forgetAllSites()
        assertEquals(0, forgotten.size)
        assertNull(forgotten.answer(site, SitePermission.Camera))
        assertEquals(Setting.Allow, forgotten.default(SitePermission.Autoplay))
        assertSame(forgotten, forgotten.forgetAllSites())
    }

    @Test
    fun defaults() {
        val p = SitePermissions.EMPTY
        assertEquals(Setting.Ask, p.effective(site, SitePermission.Location))
        assertEquals(Setting.Ask, p.effective(site, SitePermission.Camera))
        assertEquals(Setting.Ask, p.effective(site, SitePermission.Microphone))
        assertEquals(Setting.Block, p.effective(site, SitePermission.Autoplay))
        assertFalse(p.anyAllowed(site))
        // Location, camera and microphone are never allowed to every site.
        assertThrows(IllegalArgumentException::class.java) { p.setDefault(SitePermission.Camera, Setting.Allow) }
        val q = p.setDefault(SitePermission.Autoplay, Setting.Allow)
        assertEquals(Setting.Allow, q.effective(site, SitePermission.Autoplay))
        assertTrue(q.anyAllowed(site))
    }

    @Test
    fun answersAreForOneOriginOnly() {
        val p = SitePermissions.EMPTY.set(site, SitePermission.Camera, Setting.Allow)
        assertEquals(Setting.Allow, p.effective(site, SitePermission.Camera))
        assertEquals(Setting.Ask, p.effective("https://mail.example.com", SitePermission.Camera))
        assertEquals(Setting.Ask, p.effective("http://example.com", SitePermission.Camera))
        assertTrue(p.anyAllowed(site))
        assertFalse(p.anyAllowed("https://mail.example.com"))
    }

    @Test
    fun removingTheLastAnswerForgetsTheSite() {
        val p = SitePermissions.EMPTY
            .set(site, SitePermission.Camera, Setting.Allow)
            .set(site, SitePermission.Autoplay, Setting.Allow)
        assertEquals(listOf(site), p.sites())
        val q = p.set(site, SitePermission.Camera, null).set(site, SitePermission.Autoplay, null)
        assertEquals(emptyList<String>(), q.sites())
        assertSame(q, q.set(site, SitePermission.Camera, null))
        assertThrows(IllegalArgumentException::class.java) { p.set(site, SitePermission.Camera, Setting.Ask) }
        assertEquals(0, p.forget(site).size)
    }

    @Test
    fun searchAndOrder() {
        val p = SitePermissions.EMPTY
            .set("https://www.zeta.org", SitePermission.Location, Setting.Block)
            .set("https://alpha.net", SitePermission.Location, Setting.Allow)
            .set("http://localhost:8765", SitePermission.Camera, Setting.Allow)
        assertEquals(listOf("https://alpha.net", "http://localhost:8765", "https://www.zeta.org"), p.sites())
        assertEquals(listOf("https://www.zeta.org"), p.sites(" ZETA "))
        assertEquals(listOf("http://localhost:8765"), p.sites("8765"))
    }

    @Test
    fun oldestSiteDropsOutPastTheLimit() {
        var p = SitePermissions.EMPTY
        for (i in 0..SitePermissions.MAX) p = p.set("https://s$i.example", SitePermission.Location, Setting.Block)
        assertEquals(SitePermissions.MAX, p.size)
        assertNull(p.answer("https://s0.example", SitePermission.Location))
        assertEquals(Setting.Block, p.answer("https://s${SitePermissions.MAX}.example", SitePermission.Location))
    }

    @Test
    fun saveAndRead() {
        val p = SitePermissions.EMPTY
            .setDefault(SitePermission.Autoplay, Setting.Ask)
            .setDefault(SitePermission.Location, Setting.Block)
            .set(site, SitePermission.Camera, Setting.Allow)
            .set(site, SitePermission.Microphone, Setting.Block)
            .set("http://[::1]:8080", SitePermission.LocalNetwork, Setting.Allow)
        val back = SitePermissions.parse(p.serialize())
        assertEquals(p, back)
        assertEquals(Setting.Ask, back!!.default(SitePermission.Autoplay))
        assertEquals(Setting.Block, back.effective(site, SitePermission.Microphone))
        assertEquals(p, SitePermissions.parse(SitePermissions.parse(p.serialize())!!.serialize()))
        assertEquals(SitePermissions.EMPTY, SitePermissions.parse(SitePermissions.EMPTY.serialize()))
    }

    @Test
    fun damagedTextIsRefused() {
        val header = "epicormick-permissions 1\n"
        assertNull(SitePermissions.parse("something else\n"))
        assertNull(SitePermissions.parse(header + "S\thttps://example.com\tcamera\task\n"))
        assertNull(SitePermissions.parse(header + "S\texample.com\tcamera\tallow\n"))
        assertNull(SitePermissions.parse(header + "S\thttps://example.com\tteleport\tallow\n"))
        assertNull(SitePermissions.parse(header + "D\tcamera\tallow\n"))
        assertNull(SitePermissions.parse(header + "X\n"))
    }
}
