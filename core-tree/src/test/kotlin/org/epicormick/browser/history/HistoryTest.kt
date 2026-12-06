/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    @Test
    fun suggestionsPutAddressMatchesFirstThenHostPartsThenText() {
        val now = 1_000_000_000_000L
        val h = History.EMPTY
            .record("https://example.org/page", "About git", now)
            .record("https://docs.gitlab.com/ee", "Docs", now)
            .record("https://www.github.com/", "GitHub", now)
            .record("https://other.net/", "Nothing", now)
        assertEquals(
            listOf("https://www.github.com/", "https://docs.gitlab.com/ee", "https://example.org/page"),
            h.suggest("GIT", now).map { it.url },
        )
        assertEquals(listOf("https://www.github.com/"), h.suggest("https://www.gith", now).map { it.url })
    }

    @Test
    fun suggestionsPreferPagesVisitedOftenAndRecently() {
        val day = 24L * 60 * 60 * 1000
        val now = 1000 * day
        var h = History.EMPTY.record("https://a.com/old", "", now - 200 * day)
        repeat(3) { h = h.record("https://a.com/old", "", now - 200 * day) }
        h = h.record("https://a.com/new", "", now - day)
        repeat(2) { h = h.record("https://a.com/often", "", now - day) }
        assertEquals(
            listOf("https://a.com/often", "https://a.com/new", "https://a.com/old"),
            h.suggest("a.com", now).map { it.url },
        )
        assertEquals(1, h.suggest("a.com", now, limit = 1).size)
    }

    @Test
    fun nothingIsSuggestedForBlankOrUnknownText() {
        val h = History.EMPTY.record("https://a.com/", "A", 1)
        assertEquals(emptyList<HistoryEntry>(), h.suggest("  ", 2))
        assertEquals(emptyList<HistoryEntry>(), h.suggest("https://", 2))
        assertEquals(emptyList<HistoryEntry>(), h.suggest("zzz", 2))
    }

    private fun sample() = History.EMPTY
        .record("https://a.example/", "Alpha", 100)
        .record("https://b.example/news", "Beta news", 200)
        .record("https://c.example/", "Gamma", 300)

    private fun urls(list: List<HistoryEntry>) = list.map { it.url.removePrefix("https://") }

    @Test fun `newest visit comes first`() {
        assertEquals(listOf("c.example/", "b.example/news", "a.example/"), urls(sample().entries()))
    }

    @Test fun `a repeat visit moves the entry up and counts`() {
        val h = sample().record("https://a.example/", "Alpha", 400)
        assertEquals("a.example/", urls(h.entries()).first())
        assertEquals(2, h["https://a.example/"]!!.visits)
        assertEquals(3, h.size)
    }

    @Test fun `a blank title keeps the known one`() {
        val h = sample().record("https://a.example/", "", 400)
        assertEquals("Alpha", h["https://a.example/"]!!.title)
        assertEquals("New", sample().record("https://a.example/", "New", 400)["https://a.example/"]!!.title)
    }

    @Test fun `only http and https pages are recorded`() {
        var h = History.EMPTY
        for (u in listOf("about:blank", "moz-extension://x/dashboard.html", "file:///a", "javascript:alert(1)", "", "ftp://x/")) {
            h = h.record(u, "t", 1)
        }
        assertEquals(0, h.size)
        assertEquals(2, h.record("http://x.example/", "", 1).record("HTTPS://Y.example/", "", 1).size)
    }

    @Test fun `very long addresses are not recorded`() {
        assertEquals(0, History.EMPTY.record("https://x.example/" + "a".repeat(3000), "t", 1).size)
    }

    @Test fun `updateTitle changes known pages only`() {
        val h = sample().updateTitle("https://a.example/", "Alpha 2")
        assertEquals("Alpha 2", h["https://a.example/"]!!.title)
        assertEquals(100, h["https://a.example/"]!!.lastVisit) // not a new visit
        assertSame(h, h.updateTitle("https://a.example/", "Alpha 2"))
        assertSame(h, h.updateTitle("https://a.example/", " "))
        assertSame(h, h.updateTitle("https://nope.example/", "x"))
    }

    @Test fun `search matches every word in title or address, ignoring case`() {
        val h = sample()
        assertEquals(listOf("b.example/news"), urls(h.search("NEWS beta")))
        assertEquals(listOf("b.example/news"), urls(h.search("b.example")))
        assertEquals(emptyList<String>(), urls(h.search("beta alpha")))
        assertEquals(3, h.search("  ").size)
    }

    @Test fun `remove one`() {
        val h = sample().remove("https://b.example/news")
        assertEquals(listOf("c.example/", "a.example/"), urls(h.entries()))
        assertSame(h, h.remove("https://nope.example/"))
    }

    @Test fun `clear since keeps older entries`() {
        val h = sample()
        assertEquals(2, h.countSince(200))
        assertEquals(listOf("a.example/"), urls(h.clearSince(200).entries()))
        assertEquals(0, h.clearSince(0).size)
        assertEquals(3, h.clearSince(1000).size)
    }

    @Test fun `clear removes everything`() = assertEquals(0, sample().clear().size)

    @Test fun `the oldest entries go when the cap is exceeded`() {
        var h = History.EMPTY
        for (i in 0 until History.MAX_ENTRIES) h = h.record("https://x.example/$i", "", i.toLong() + 1)
        assertEquals(History.MAX_ENTRIES, h.size)
        h = h.record("https://new.example/", "", 10_000_000L)
        assertEquals(History.MAX_ENTRIES, h.size)
        assertTrue("https://x.example/0" !in h)
        assertTrue("https://new.example/" in h)
    }

    // ---- persistence

    @Test fun `restore from text gives the same history`() {
        val h = sample().record("https://a.example/", "Tab\tand\nline \\ end", 500)
        val back = History.parse(h.serialize())
        assertNotNull(back)
        assertEquals(h.entries(), back!!.entries())
        assertEquals(h.serialize(), back.serialize())
    }

    @Test fun `parse refuses damaged text`() {
        val good = sample().serialize()
        for (bad in listOf(
            "",
            "garbage",
            good.replace("epicormick-history 1", "epicormick-history 2"),
            good.replace("\t100\t1", "\tx\t1"), // not a number
            good.replace("\t100\t1", "\t100"), // missing field
            good.replace("\t300\t1", "\t300\t0"), // visits below 1
            good.replace("https://a.example/", "ftp://a.example/"), // not recordable
            good.replace("Gamma", "bad\\q"), // bad escape
        )) assertNull("should refuse: $bad", History.parse(bad))
    }

    @Test fun `a duplicate address keeps the newer entry`() {
        val text = "epicormick-history 1\nhttps://a.example/\told\t100\t1\nhttps://a.example/\tnew\t200\t2\n"
        val h = History.parse(text)!!
        assertEquals(1, h.size)
        assertEquals("new", h["https://a.example/"]!!.title)
    }
}
