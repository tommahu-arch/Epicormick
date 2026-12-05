/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartPageTest {
    @Test fun `bookmarks is the default`() = assertEquals("about:blank", startPageUrl(AppSettings()))

    @Test fun `the search engine page follows the standard engine`() {
        val s = AppSettings(startPage = StartPage.SearchEnginePage)
        assertEquals("https://www.google.com", startPageUrl(s))
        assertEquals("https://duckduckgo.com", startPageUrl(s.copy(searchEngine = SearchEngine.DuckDuckGo)))
    }

    @Test fun `a custom address may omit the scheme`() {
        val s = AppSettings(startPage = StartPage.Custom, customStartPage = " example.org/start ")
        assertEquals("https://example.org/start", startPageUrl(s))
        assertEquals("http://nas.local:8080", startPageUrl(s.copy(customStartPage = "http://nas.local:8080")))
    }

    @Test fun `an unusable custom address shows the bookmarks`() {
        for (raw in listOf("", "two words", "word", "file:///sdcard/x", "javascript:alert(1)")) {
            assertNull(raw, pageAddress(raw))
            assertEquals("about:blank", startPageUrl(AppSettings(startPage = StartPage.Custom, customStartPage = raw)))
        }
    }

    @Test fun `selected text is always searched`() {
        assertEquals("https://duckduckgo.com/?q=example.org", searchUrl("example.org", SearchEngine.DuckDuckGo))
        assertEquals("https://www.google.com/search?q=two+words", searchUrl("  two\n\t words ", SearchEngine.Google))
        assertNull(searchUrl(" \n ", SearchEngine.Google))
        assertEquals(SearchEngine.Google.queryUrl.length + MAX_SEARCH_CHARS, searchUrl("a".repeat(5000), SearchEngine.Google)!!.length)
    }
}
