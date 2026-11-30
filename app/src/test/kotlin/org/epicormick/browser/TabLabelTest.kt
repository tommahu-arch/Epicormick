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

    @Test fun blankTabsAreNewTabs() {
        assertEquals("New tab", tabLabel(TabInfo("about:blank", "")))
        assertEquals("New tab", tabLabel(TabInfo("", "")))
        assertEquals("New tab", tabLabel(null))
    }

    @Test fun anUnparsableUrlIsShownAsIs() {
        assertEquals("not a url", tabLabel(TabInfo("not a url", "")))
    }
}
