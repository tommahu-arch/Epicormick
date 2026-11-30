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
        assertNull(rules.choiceFor("https://other.example.com/")) // another subdomain is another site
        assertNull(rules.choiceFor("https://example.org/"))
        assertNull(rules.choiceFor("about:blank"))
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
            good.replace("\tchrome", "\tfirefox"),
            good.replace("\tchrome", ""),
            good.replace("a.example\t", "a.example\tchrome\textra\t"),
            "epicormick-useragents 1\na.example\tcustom:bad\\q\n",
        )) assertNull("should refuse: $bad", SiteUserAgents.parse(bad))
    }
}
