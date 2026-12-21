/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.downloads.DownloadRecord
import org.epicormick.browser.downloads.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadLinesTest {
    private fun record(name: String, total: Long, done: Long, private: Boolean = false) =
        DownloadRecord("i-$name", name, "https://x.example/$name", "application/octet-stream", total, done, DownloadStatus.Running, 0, isPrivate = private)

    @Test fun `one download shows its name and percent`() {
        val l = downloadLines(listOf(record("cachyos.iso", 2000, 500)))
        assertEquals("cachyos.iso", l.title)
        assertEquals(25, l.percent)
    }

    @Test fun `an unknown size gives no percent`() {
        assertNull(downloadLines(listOf(record("a", -1, 500))).percent)
    }

    @Test fun `several downloads are counted and summed`() {
        val l = downloadLines(listOf(record("a", 100, 50), record("b", 100, 100)))
        assertEquals("Downloading 2 files", l.title)
        assertEquals(75, l.percent)
    }

    @Test fun `a private download gives away no name`() {
        val l = downloadLines(listOf(record("secret.pdf", 100, 10, private = true)))
        assertEquals("Downloading", l.title)
        assertFalse(l.text.contains("secret"))
    }
}

class TransferTextTest {
    @Test fun `speed is unknown until a second has passed, then averaged`() {
        val m = SpeedMeter()
        org.junit.Assert.assertNull(m.update(0, 0))
        org.junit.Assert.assertNull(m.update(500, 5_000_000))
        assertEquals(10_000_000L, m.update(1_000, 10_000_000))
        // A slower second pulls the average down by a part, not all the way.
        val next = m.update(2_000, 15_000_000)!!
        org.junit.Assert.assertTrue("$next", next in 6_000_000L..9_000_000L)
    }

    @Test fun `a count that goes back starts the meter again`() {
        val m = SpeedMeter()
        m.update(0, 0); m.update(1_000, 1_000_000)
        org.junit.Assert.assertNull(m.update(2_000, 0))
    }

    @Test fun `time left reads in the largest sensible unit`() {
        org.junit.Assert.assertNull(formatTimeLeft(1_000, null))
        org.junit.Assert.assertNull(formatTimeLeft(1_000, 0))
        assertEquals("under a minute left", formatTimeLeft(500, 100))
        assertEquals("25 min left", formatTimeLeft(1_500 * 1000L, 1000))
        assertEquals("1 h 5 min left", formatTimeLeft(3_900 * 1000L, 1000))
        assertEquals("12.3 MB/s", formatSpeed(12_300_000))
    }

    @Test fun `the notification shows speed and time left when known`() {
        val r = DownloadRecord("a", "a.iso", "https://x.example/a", "x/y", 2_000_000_000, 500_000_000, DownloadStatus.Running, 1)
        val l = downloadLines(listOf(r), 10_000_000)
        assertEquals("500 MB of 2.0 GB · 10.0 MB/s · 3 min left", l.text)
    }
}
