/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FaviconLinksTest {
    private val base = URL("https://www.example.com/")
    private fun pick(html: String) = pickIconLink(html, base, "www.example.com")?.toString()

    @Test fun `the Verge style head picks a mid size png`() {
        val html = """
            <link rel="shortcut icon" href="/static-assets/icons/favicon.ico" data-next-head=""/>
            <link rel="apple-touch-icon" sizes="180x180" href="/static-assets/icons/apple-touch-icon.png"/>
            <link rel="icon" type="image/png" sizes="32x32" href="/static-assets/icons/favicon-32x32.png"/>
            <link rel="icon" type="image/png" sizes="96x96" href="/static-assets/icons/favicon-96x96.png"/>
            <link rel="icon" type="image/png" sizes="16x16" href="/static-assets/icons/favicon-16x16.png"/>
        """
        assertEquals("https://www.example.com/static-assets/icons/favicon-32x32.png", pick(html))
    }

    @Test fun `real icons beat touch icons`() {
        assertEquals(
            "https://www.example.com/a.png",
            pick("""<link rel="apple-touch-icon" sizes="64x64" href="/t.png"><link rel="icon" href="/a.png">"""),
        )
    }

    @Test fun `touch icon is the fallback`() {
        assertEquals("https://www.example.com/t.png", pick("""<link rel="apple-touch-icon" href="/t.png">"""))
    }

    @Test fun `svg is skipped`() {
        assertEquals(
            "https://www.example.com/f.png",
            pick("""<link rel="icon" type="image/svg+xml" href="/f.svg"><link rel="icon" href="/f.png">"""),
        )
        assertNull(pick("""<link rel="icon" href="/only.svg">"""))
    }

    @Test fun `other hosts and plain http are refused`() {
        assertNull(pick("""<link rel="icon" href="https://cdn.other.example/f.png">"""))
        assertNull(pick("""<link rel="icon" href="http://www.example.com/f.png">"""))
        assertNull(pick("""<link rel="icon" href="//cdn.other.example/f.png">"""))
    }

    @Test fun `relative, single quoted and unquoted attributes work`() {
        assertEquals("https://www.example.com/img/f.png", pick("<LINK REL='ICON' HREF=img/f.png>"))
        assertEquals("https://www.example.com/a.png?x=1&y=2", pick("""<link rel="icon" href="/a.png?x=1&amp;y=2">"""))
    }

    @Test fun `bigger than 128 is chosen only when nothing smaller exists, smaller only as last resort`() {
        assertEquals("https://www.example.com/b.png", pick("""<link rel="icon" sizes="512x512" href="/b.png"><link rel="icon" sizes="16x16" href="/s.png">"""))
        assertEquals("https://www.example.com/s.png", pick("""<link rel="icon" sizes="16x16" href="/s.png"><link rel="icon" sizes="8x8" href="/t.png">"""))
    }

    @Test fun `no icon links gives null`() {
        assertNull(pick("<html><head><title>x</title></head></html>"))
        assertNull(pick("""<link rel="stylesheet" href="/a.css">"""))
    }
}
