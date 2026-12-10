/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputResolverTest {
    private val ddg = SearchEngine.DuckDuckGo

    @Test fun blankLoadsNothing() {
        assertNull(resolveInput("   ", ddg))
    }

    @Test fun fullUrlIsKept() {
        assertEquals("https://example.org/a?b=c", resolveInput(" https://example.org/a?b=c ", ddg))
    }

    @Test fun bareHostGetsHttps() {
        assertEquals("https://example.org", resolveInput("example.org", ddg))
        assertEquals("https://example.org/path?x=1", resolveInput("example.org/path?x=1", ddg))
        assertEquals("https://localhost:8080", resolveInput("localhost:8080", ddg))
        assertEquals("https://192.168.1.1", resolveInput("192.168.1.1", ddg))
    }

    @Test fun wordsAreSearched() {
        assertEquals("https://duckduckgo.com/?q=epicormic+shoots", resolveInput("epicormic shoots", ddg))
        assertEquals("https://duckduckgo.com/?q=tree", resolveInput("tree", ddg))
    }

    @Test fun sentenceWithDotIsSearched() {
        assertEquals(
            "https://www.google.com/search?q=what+is+kotlin.+really",
            resolveInput("what is kotlin. really", SearchEngine.Google),
        )
    }

    @Test fun `shared text opens its first link, else is searched`() {
        val ddg = SearchEngine.DuckDuckGo
        assertEquals("https://example.org/a?b=1", sharedTarget("https://example.org/a?b=1", ddg))
        assertEquals("https://example.org/page", sharedTarget("Read this: https://example.org/page", ddg))
        assertEquals("https://example.org/page", sharedTarget("A title\nhttps://example.org/page\nshared from an app", ddg))
        assertEquals("http://example.org/x", sharedTarget("(see http://example.org/x).", ddg))
        assertEquals("https://example.org/one", sharedTarget("https://example.org/one https://example.org/two", ddg))
        assertEquals("https://duckduckgo.com/?q=tree+style+tabs", sharedTarget("  tree style   tabs ", ddg))
        assertEquals("https://duckduckgo.com/?q=https%3A%2F%2F", sharedTarget("https://", ddg))
        assertEquals(null, sharedTarget("   ", ddg))
        assertEquals(null, sharedTarget(null, ddg))
    }
}
