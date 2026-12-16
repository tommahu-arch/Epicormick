/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.engine.MediaPlayback
import org.epicormick.browser.engine.MediaTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTest {
    @Test
    fun theControlsFollowTheTabThatPlays() {
        val tracker = MediaTracker<String>()
        tracker.activated("radio")
        tracker.played("radio")
        tracker.activated("video")
        assertEquals("radio", tracker.current)
        tracker.played("video")
        assertEquals("video", tracker.current)
        tracker.paused("video")
        assertEquals("radio", tracker.current)
        tracker.removed("radio")
        assertEquals("video", tracker.current)
        tracker.removed("video")
        assertNull(tracker.current)
    }

    @Test
    fun aPrivateTabGivesNothingAway() {
        val playback = MediaPlayback(true, "Secret", "Someone", "https://example.org/a", private = true)
        assertEquals("Media playing" to "", mediaLines(playback))
    }

    @Test
    fun otherwiseTheTitleAndWhoOrWhere() {
        val playback = MediaPlayback(true, "Journal", "", "https://www.radiofrance.fr/x", private = false)
        assertEquals("Journal" to "radiofrance.fr", mediaLines(playback))
    }
}
