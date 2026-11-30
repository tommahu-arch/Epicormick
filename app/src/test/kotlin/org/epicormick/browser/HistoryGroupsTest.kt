/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.epicormick.browser.history.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryGroupsTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()
    private fun entry(name: String, time: Long) = HistoryEntry("https://$name.example/", name, time, 1)

    private val now = at(2026, 11, 29, 15)

    @Test fun `groups by local day and names today and yesterday`() {
        val entries = listOf(
            entry("a", at(2026, 11, 29, 14)),
            entry("b", at(2026, 11, 29, 0, 5)),
            entry("c", at(2026, 11, 28, 23, 50)),
            entry("d", at(2026, 11, 20, 9)),
        )
        val days = groupByDay(entries, now, zone, Locale.ENGLISH)
        assertEquals(listOf("Today", "Yesterday"), days.take(2).map { it.label })
        assertEquals(listOf(2, 1, 1), days.map { it.entries.size })
        assertEquals("Friday, November 20, 2026", days[2].label)
    }

    @Test fun `empty gives no days`() = assertEquals(0, groupByDay(emptyList(), now, zone).size)

    @Test fun `start of today is local midnight`() {
        assertEquals(at(2026, 11, 29, 0), startOfToday(now, zone))
    }
}
