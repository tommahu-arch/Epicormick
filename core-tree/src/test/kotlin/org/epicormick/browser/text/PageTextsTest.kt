/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextsTest {
    private val article = "Epicormic shoots grow from dormant buds.\n\n  They appear after a fire,   or after pruning. " +
        "Foresters call them water sprouts when they grow on branches."

    @Test fun `text is tidied and capped`() {
        assertEquals("a b c", PageTexts.tidy("  a\n\n b\t\tc  "))
        assertEquals(PageTexts.MAX_CHARS, PageTexts.tidy("x ".repeat(PageTexts.MAX_CHARS)).length)
        val texts = PageTexts.EMPTY.put("t1", "https://a.example/", " one\ntwo ", 5)
        assertEquals(PageText("https://a.example/", "one two", 5), texts["t1"])
        // The same page again is no change; an empty page removes the entry.
        assertSame(texts, texts.put("t1", "https://a.example/", "one   two", 9))
        assertNull(texts.put("t1", "https://a.example/", "  \n", 9)["t1"])
    }

    @Test fun `search ignores case, keeps the tab order and counts matches`() {
        val texts = PageTexts.EMPTY
            .put("a", "https://a.example/", article, 1)
            .put("b", "https://b.example/", "Nothing about trees here.", 1)
            .put("c", "https://c.example/", "AFTER the storm", 1)
        val found = texts.search("after", order = listOf("c", "b", "a", "gone"))
        assertEquals(listOf("c", "a"), found.map { it.tabId })
        assertEquals(1, found[0].count)
        assertEquals(2, found[1].count)
        val m = found[1]
        assertEquals("after", m.snippet.substring(m.matchStart, m.matchStart + m.matchLength))
        // Tabs not in the order (another tab space) are left out; short queries find nothing.
        assertTrue(texts.search("after", order = listOf("b")).isEmpty())
        assertTrue(texts.search("a", order = listOf("a")).isEmpty())
    }

    @Test fun `a query spanning lines matches the tidied text`() {
        val texts = PageTexts.EMPTY.put("a", "https://a.example/", article, 1)
        assertEquals(1, texts.search("buds. They\n appear", listOf("a")).size)
    }

    @Test fun `snippets cut at word edges and mark what was left out`() {
        val texts = PageTexts.EMPTY.put("a", "https://a.example/", article, 1)
        val m = texts.search("fire", listOf("a"), snippetRadius = 15).single()
        assertTrue(m.snippet, m.snippet.startsWith("…"))
        assertTrue(m.snippet, m.snippet.endsWith("…"))
        assertEquals("fire", m.snippet.substring(m.matchStart, m.matchStart + m.matchLength))
        assertTrue(m.snippet, " " !in m.snippet.substring(1, 2))
        val whole = texts.search("Epicormic", listOf("a"), snippetRadius = 1000).single()
        assertEquals(PageTexts.tidy(article), whole.snippet)
        assertEquals(0, whole.matchStart)
    }

    @Test fun `regex characters are searched as text`() {
        val texts = PageTexts.EMPTY.put("a", "https://a.example/", "Price: (USD) 4.99 [sale]", 1)
        assertEquals(1, texts.search("(usd) 4.99", listOf("a")).size)
        assertTrue(texts.search("4.9.", listOf("a")).isEmpty())
    }

    @Test fun `closed tabs and recent captures can be dropped`() {
        val texts = PageTexts.EMPTY.put("a", "u", "old page", 100).put("b", "u", "new page", 300)
        assertEquals(setOf("a"), setOf("a", "b").filter { texts.retain(setOf("a"))[it] != null }.toSet())
        assertSame(texts, texts.retain(setOf("a", "b", "c")))
        val cleared = texts.clearSince(200)
        assertEquals("old page", cleared["a"]?.text)
        assertNull(cleared["b"])
        assertSame(texts, texts.clearSince(1000))
        assertEquals(0, texts.clearSince(0).size)
    }

    @Test fun `round trip, with tabs, newlines and backslashes in addresses`() {
        val texts = PageTexts.EMPTY
            .put("a", "https://a.example/?q=a\tb\\c", article, 7)
            .put("b", "https://b.example/", "second", 8)
        assertEquals(texts, PageTexts.parse(texts.serialize()))
        assertNull(PageTexts.parse("not this format\n"))
        val broken = PageTexts.parse("epicormick-page-texts 1\nonly\ttwo\na\tx\tu\ttext\nb\t5\tu\tkept\n")
        assertEquals(1, broken!!.size)
        assertEquals("kept", broken["b"]?.text)
    }
}
