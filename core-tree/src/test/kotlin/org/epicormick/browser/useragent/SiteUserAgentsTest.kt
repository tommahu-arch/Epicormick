/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.useragent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SiteUserAgentsTest {
    @Test fun `the site is the host without www, in lower case, for web addresses only`() {
        assertEquals("example.com", SiteUserAgents.siteOf("https://www.Example.com/a?b=1"))
        assertEquals("login.example.com", SiteUserAgents.siteOf("http://login.example.com:8080/"))
        assertNull(SiteUserAgents.siteOf("about:blank"))
        assertNull(SiteUserAgents.siteOf("moz-extension://abc/page.html"))
        assertNull(SiteUserAgents.siteOf("file:///etc/passwd"))
        assertNull(SiteUserAgents.siteOf("not a url"))
        assertNull(SiteUserAgents.siteOf("https://[::1]/"))
    }

    @Test fun `a remembered choice applies to the whole site, www or not`() {
        val rules = SiteUserAgents.EMPTY.set("example.com", UaChoice.Chrome)
        assertEquals(UaChoice.Chrome, rules.choiceFor("https://www.example.com/x"))
        assertEquals(UaChoice.Chrome, rules.choiceFor("https://example.com/"))
        assertEquals(UaChoice.Chrome, rules.choiceFor("https://other.example.com/")) // subdomains are covered
        assertNull(rules.choiceFor("https://badexample.com/"))
        assertNull(rules.choiceFor("https://example.org/"))
        assertNull(rules.choiceFor("about:blank"))
    }

    @Test fun `the most specific site wins, and a subdomain rule does not climb`() {
        val rules = SiteUserAgents.EMPTY.set("example.com", UaChoice.Chrome).set("login.example.com", UaChoice.Edge)
        assertEquals(UaChoice.Edge, rules.choiceFor("https://a.login.example.com/"))
        assertEquals(UaChoice.Chrome, rules.choiceFor("https://mail.example.com/"))
        assertEquals("login.example.com", rules.siteCovering("https://login.example.com/"))
        assertNull(SiteUserAgents.EMPTY.set("login.example.com", UaChoice.Edge).choiceFor("https://example.com/"))
    }

    @Test fun `single names and numbers cover only themselves`() {
        assertFalse(SiteUserAgents.covers("com", "example.com"))
        assertFalse(SiteUserAgents.covers("1.1", "192.168.1.1"))
        assertTrue(SiteUserAgents.covers("192.168.1.1", "192.168.1.1"))
    }

    @Test fun `what is typed becomes a site name`() {
        assertEquals("example.com", SiteUserAgents.normalizeSite(" https://www.Example.com/a "))
        assertEquals("microsoft.com", SiteUserAgents.normalizeSite("*.microsoft.com"))
        assertEquals("bbc.co.uk", SiteUserAgents.normalizeSite("bbc.co.uk"))
        for (bad in listOf("", "com", "co.uk", "com.au", "two words", "a..b", "*")) assertNull(bad, SiteUserAgents.normalizeSite(bad))
    }

    @Test fun `remembering from a page widens, narrows or forgets`() {
        val narrow = SiteUserAgents.EMPTY.set("login.example.com", UaChoice.Edge)
        val widened = narrow.remember("login.example.com", "example.com", UaChoice.Chrome)
        assertEquals(listOf("example.com" to UaChoice.Chrome), widened.entries())
        assertEquals(2, widened.remember("example.com", "login.example.com", UaChoice.Safari).size)
        assertEquals(0, widened.remember("example.com", null, UaChoice.Chrome).size)
        assertSame(widened, widened.remember(null, null, UaChoice.Chrome))
    }

    @Test fun `editing renames and changes a rule`() {
        val rules = SiteUserAgents.EMPTY.set("a.example", UaChoice.Chrome)
        assertEquals(listOf("b.example" to UaChoice.Edge), rules.edit("a.example", "b.example", UaChoice.Edge).entries())
        assertEquals(listOf("a.example" to UaChoice.Edge), rules.edit("a.example", "a.example", UaChoice.Edge).entries())
    }

    @Test fun `setting again replaces, remove forgets`() {
        val rules = SiteUserAgents.EMPTY.set("a.example", UaChoice.Chrome).set("a.example", UaChoice.Edge)
        assertEquals(1, rules.size)
        assertEquals(UaChoice.Edge, rules["a.example"])
        assertEquals(0, rules.remove("a.example").size)
        assertSame(rules, rules.remove("nope.example"))
        assertSame(rules, rules.set("a.example", UaChoice.Edge)) // the same choice again changes nothing
    }

    @Test fun `sites must be valid`() {
        for (bad in listOf("", "www.example.com", "Example.com", ".example.com", "a b", "a/b")) {
            try { SiteUserAgents.EMPTY.set(bad, UaChoice.Mobile); fail("expected IllegalArgumentException for '$bad'") }
            catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `entries are sorted by site`() {
        val rules = SiteUserAgents.EMPTY.set("b.example", UaChoice.Mobile).set("a.example", UaChoice.Safari)
        assertEquals(listOf("a.example", "b.example"), rules.entries().map { it.first })
    }

    @Test fun `the oldest site goes when the cap is exceeded`() {
        var rules = SiteUserAgents.EMPTY
        for (i in 1..SiteUserAgents.MAX) rules = rules.set("s$i.example", UaChoice.Desktop)
        rules = rules.set("s1.example", UaChoice.Mobile) // touching s1 makes it the newest
        rules = rules.set("new.example", UaChoice.Chrome)
        assertEquals(SiteUserAgents.MAX, rules.size)
        assertNull(rules["s2.example"])
        assertNotNull(rules["s1.example"])
        assertNotNull(rules["new.example"])
    }

    // ---- choices and their keys

    @Test fun `choices round trip through their keys`() {
        for (c in listOf(UaChoice.Desktop, UaChoice.Mobile, UaChoice.Chrome, UaChoice.Edge, UaChoice.Safari, UaChoice.Custom("MyAgent/1.0 (x; y)"))) {
            assertEquals(c, UaChoice.fromKey(c.key))
        }
        assertNull(UaChoice.fromKey("firefox"))
        assertNull(UaChoice.fromKey("custom:"))
        assertNull(UaChoice.fromKey("custom: padded "))
    }

    @Test fun `every valid combination keeps its key and old names are still read`() {
        for (desktop in listOf(true, false)) for (b in UaBrowser.entries) for (s in UaSystem.entries.filter { it.supports(b) }) {
            val c = UaChoice.Preset(desktop, b, s)
            assertEquals(c, UaChoice.fromKey(c.key))
        }
        assertEquals(UaChoice.Chrome, UaChoice.fromKey("chrome"))
        assertEquals(UaChoice.Custom("A/1", desktop = false), UaChoice.fromKey(UaChoice.Custom("A/1", desktop = false).key))
        assertNull(UaChoice.fromKey("ua:desktop:safari:windows"))
        assertNull(UaChoice.fromKey("ua:wide:chrome:windows"))
    }

    @Test fun `a custom user agent must be one clean line`() {
        assertTrue(UaChoice.isValidUserAgent("Mozilla/5.0 (X11; Linux x86_64) Gecko/20100101 Firefox/130.0"))
        assertFalse(UaChoice.isValidUserAgent(""))
        assertFalse(UaChoice.isValidUserAgent("   "))
        assertFalse(UaChoice.isValidUserAgent("two\nlines"))
        assertFalse(UaChoice.isValidUserAgent("tab\there"))
        assertFalse(UaChoice.isValidUserAgent(" leading space"))
        assertFalse(UaChoice.isValidUserAgent("x".repeat(513)))
        assertTrue(UaChoice.isValidUserAgent("x".repeat(512)))
    }

    // ---- persistence

    @Test fun `restore from text gives the same rules`() {
        val rules = SiteUserAgents.EMPTY
            .set("bouyguestelecom.fr", UaChoice.Desktop)
            .set("a.example", UaChoice.Custom("Agent \\ with backslash"))
            .set("b.example", UaChoice.Edge)
        val back = SiteUserAgents.parse(rules.serialize())
        assertNotNull(back)
        assertEquals(rules.entries(), back!!.entries())
        assertEquals(rules.serialize(), back.serialize())
    }

    @Test fun `parse refuses damaged text`() {
        val good = SiteUserAgents.EMPTY.set("a.example", UaChoice.Chrome).serialize()
        for (bad in listOf(
            "",
            "garbage",
            good.replace("useragents 1", "useragents 2"),
            good.replace("a.example", "www.a.example"),
            good.replace("\tua:", "\tfirefox:"),
            good.substringBefore("\tua:") + "\n",
            good.replace("a.example\t", "a.example\tchrome\textra\t"),
            "epicormick-useragents 1\na.example\tcustom:bad\\q\n",
        )) assertNull("should refuse: $bad", SiteUserAgents.parse(bad))
    }
}
