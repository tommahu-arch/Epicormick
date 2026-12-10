/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class TabLabelTest {
    @Test fun titleWins() {
        assertEquals("Example", tabLabel(TabInfo("https://example.org/", "  Example ")))
    }

    @Test fun hostWhenThereIsNoTitle() {
        assertEquals("example.org", tabLabel(TabInfo("https://www.example.org/path", "")))
    }

    @Test fun blankTabsShowTheBookmarks() {
        assertEquals("Bookmarks", tabLabel(TabInfo("about:blank", "")))
        assertEquals("Bookmarks", tabLabel(TabInfo("", "")))
        assertEquals("Bookmarks", tabLabel(null))
    }

    @Test fun homeDropsTheTitleOfThePageBefore() {
        // Home loads about:blank, which reports no title of its own.
        assertEquals("Bookmarks", tabLabel(TabInfo("about:blank", "After a week with the Samsung Galaxy Buds")))
    }

    @Test fun anUnparsableUrlIsShownAsIs() {
        assertEquals("not a url", tabLabel(TabInfo("not a url", "")))
    }
}
