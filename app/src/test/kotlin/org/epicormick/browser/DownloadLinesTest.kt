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
