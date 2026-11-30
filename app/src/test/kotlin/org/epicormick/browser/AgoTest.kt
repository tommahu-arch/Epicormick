/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class AgoTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_000_000_000_000L

    @Test fun `ranges`() {
        assertEquals("just now", agoLabel(now, now - 30_000))
        assertEquals("1 min ago", agoLabel(now, now - minute))
        assertEquals("59 min ago", agoLabel(now, now - 59 * minute))
        assertEquals("1 h ago", agoLabel(now, now - hour))
        assertEquals("23 h ago", agoLabel(now, now - 23 * hour - 59 * minute))
        assertEquals("yesterday", agoLabel(now, now - 24 * hour))
        assertEquals("2 days ago", agoLabel(now, now - 48 * hour))
        assertEquals("10 days ago", agoLabel(now, now - 240 * hour))
    }

    @Test fun `the future counts as now`() = assertEquals("just now", agoLabel(now, now + hour))
}
