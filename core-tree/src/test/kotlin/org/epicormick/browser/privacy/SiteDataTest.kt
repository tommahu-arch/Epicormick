/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteDataTest {
    @Test fun `hosts of web addresses only`() {
        assertEquals("mail.google.com", SiteData.hostOf("https://Mail.Google.com/u/0/#inbox"))
        assertEquals("example.com", SiteData.hostOf("http://example.com.:8080/"))
        assertNull(SiteData.hostOf("about:blank"))
        assertNull(SiteData.hostOf("file:///sdcard/a.html"))
        assertNull(SiteData.hostOf("moz-extension://abc/page.html"))
        assertNull(SiteData.hostOf("not an address"))
    }

    @Test fun `a site is the guessed registrable domain`() {
        assertEquals("google.com", SiteData.siteOf("mail.google.com"))
        assertEquals("google.com", SiteData.siteOf("google.com"))
        assertEquals("bbc.co.uk", SiteData.siteOf("news.bbc.co.uk"))
        assertEquals("example.org.au", SiteData.siteOf("www.example.org.au"))
        assertEquals("example.jp", SiteData.siteOf("a.b.example.jp"))
        assertEquals("localhost", SiteData.siteOf("localhost"))
        assertEquals("192.168.1.10", SiteData.siteOf("192.168.1.10"))
        assertEquals("[::1]", SiteData.siteOf("[::1]"))
        // Known limit without a public suffix list: shared hosting names are guessed too wide.
        assertEquals("github.io", SiteData.siteOf("user.github.io"))
    }

    @Test fun `targets clear the site and the exact host`() {
        assertEquals(SiteDataTargets("github.io", "user.github.io"), SiteDataTargets.forUrl("https://user.github.io/x"))
        assertEquals(SiteDataTargets("google.com", "www.google.com"), SiteDataTargets.forUrl("https://www.google.com/"))
        assertNull(SiteDataTargets.forUrl("about:blank"))
    }

    @Test fun `typed sites are normalised, bare endings refused`() {
        assertEquals("example.com", SiteData.parseSite(" https://www.Example.com/path "))
        assertEquals("example.com", SiteData.parseSite("shop.example.com"))
        assertEquals("bbc.co.uk", SiteData.parseSite("bbc.co.uk/news"))
        assertEquals("localhost", SiteData.parseSite("localhost:8080"))
        assertNull(SiteData.parseSite("com"))
        assertNull(SiteData.parseSite("co.uk"))
        assertNull(SiteData.parseSite(""))
        assertNull(SiteData.parseSite("exa mple.com"))
        assertNull(SiteData.parseSite("a..b.com"))
        assertNull(SiteData.parseSite(".example.com"))
        assertNull(SiteData.parseSite("www.goo"))
        assertNull(SiteData.parseSite("wiki.o"))
        assertNull(SiteData.parseSite("example.c0m"))
        assertEquals("192.168.1.10", SiteData.parseSite("192.168.1.10"))
    }

    @Test fun `clear on exit list covers subdomains and survives a round trip`() {
        val list = ClearOnExitSites.EMPTY.add("google.com").add("bbc.co.uk")
        assertSame(list, list.add("google.com"))
        assertTrue(list.covers("https://mail.google.com/"))
        assertTrue(list.covers("https://www.bbc.co.uk/news"))
        assertFalse(list.covers("https://notgoogle.com/"))
        assertFalse(list.covers("about:blank"))
        assertEquals(listOf("bbc.co.uk", "google.com"), list.sorted())
        assertEquals(list, ClearOnExitSites.parse(list.serialize()))
        assertEquals(listOf("bbc.co.uk"), list.remove("google.com").sorted())
        assertSame(list, list.remove("absent.org"))
    }

    @Test fun `clear on exit parsing skips bad lines and refuses other files`() {
        assertNull(ClearOnExitSites.parse("something else\nexample.com\n"))
        val parsed = ClearOnExitSites.parse("epicormick-clear-on-exit 1\nexample.com\n\nco.uk\nnot a site\nWWW.Example.org\n")
        assertEquals(listOf("example.com", "example.org"), parsed!!.sorted())
    }

    @Test fun `ranges reach back from now`() {
        val now = 10 * 86_400_000L
        assertEquals(now - 3_600_000L, ClearRange.LastHour.since(now))
        assertEquals(now - 86_400_000L, ClearRange.LastDay.since(now))
        assertEquals(now - 7 * 86_400_000L, ClearRange.LastWeek.since(now))
        assertEquals(0L, ClearRange.Everything.since(now))
        assertEquals(0L, ClearRange.LastWeek.since(1000))
    }

    @Test fun `choice round trip and defaults`() {
        val choice = ClearChoice(ClearRange.LastDay, history = true, closedTabs = false, downloads = true, cookies = false, cache = true, permissions = true)
        assertEquals(choice, ClearChoice.parse(choice.serialize()))
        val none = ClearChoice(history = false, closedTabs = false, downloads = false, cookies = false, cache = false, permissions = false)
        assertEquals(none, ClearChoice.parse(none.serialize()))
        assertFalse(none.anything)
        assertEquals(ClearChoice(), ClearChoice.parse(null))
        assertEquals(ClearChoice(), ClearChoice.parse("garbage"))
        assertEquals(ClearChoice(), ClearChoice.parse("range=decade,history"))
    }

    @Test fun `the engine clears cookies, cache and permissions for all time`() {
        assertFalse(ClearChoice(range = ClearRange.Everything).engineIgnoresRange)
        assertTrue(ClearChoice(range = ClearRange.LastHour).engineIgnoresRange)
        assertFalse(ClearChoice(range = ClearRange.LastHour, cookies = false, cache = false, permissions = false).engineIgnoresRange)
    }

    @Test fun `site search puts prefixes first, keeps recency and offers a typed site`() {
        val known = listOf("wikipedia.org", "example.com", "google.com", "wikipedia.org", "mywiki.net")
        assertEquals(listOf("wikipedia.org", "example.com", "google.com", "mywiki.net"), SiteData.searchSites(known, " "))
        assertEquals(listOf("wikipedia.org", "mywiki.net"), SiteData.searchSites(known, "wiki"))
        assertEquals(listOf("google.com"), SiteData.searchSites(known, "https://www.goo"))
        // Not known but a site: offered first, so any site can be cleared.
        assertEquals(listOf("wiki.org"), SiteData.searchSites(known, "wiki.org"))
        assertEquals(listOf("example.com"), SiteData.searchSites(known, "example.com"))
        assertEquals(emptyList<String>(), SiteData.searchSites(known, "zzz"))
        assertEquals(listOf("wikipedia.org"), SiteData.searchSites(known, "", limit = 1))
    }
}
