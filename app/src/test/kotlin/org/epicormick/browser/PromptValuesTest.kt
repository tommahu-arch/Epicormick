/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.LocalDate
import java.time.LocalTime
import org.epicormick.browser.PromptValues.DateKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptValuesTest {
    private val day = LocalDate.of(2026, 12, 9)

    @Test fun `values are read and written in the html formats`() {
        assertEquals(day, PromptValues.day(DateKind.DATE, "2026-12-09"))
        assertEquals("2026-12-09", PromptValues.format(DateKind.DATE, day))
        assertEquals(LocalDate.of(2026, 12, 1), PromptValues.day(DateKind.MONTH, "2026-12"))
        assertEquals("2026-12", PromptValues.format(DateKind.MONTH, day))
        assertEquals("2026-12-09T14:05", PromptValues.format(DateKind.DATE_TIME, day, LocalTime.of(14, 5)))
        assertEquals(day, PromptValues.day(DateKind.DATE_TIME, "2026-12-09T14:05"))
        assertEquals(LocalTime.of(14, 5), PromptValues.time("2026-12-09T14:05"))
        assertEquals(LocalTime.of(9, 30, 15), PromptValues.time("09:30:15"))
    }

    @Test fun `weeks follow iso numbering`() {
        assertEquals("2026-W50", PromptValues.format(DateKind.WEEK, day))
        assertEquals(LocalDate.of(2026, 12, 7), PromptValues.day(DateKind.WEEK, "2026-W50")) // its Monday
        // 1 January 2027 is a Friday: it belongs to the last week of 2026.
        assertEquals("2026-W53", PromptValues.format(DateKind.WEEK, LocalDate.of(2027, 1, 1)))
        assertEquals(LocalDate.of(2026, 12, 28), PromptValues.day(DateKind.WEEK, "2026-W53"))
        assertEquals(LocalDate.of(2025, 12, 29), PromptValues.day(DateKind.WEEK, "2026-W01"))
    }

    @Test fun `bad values give null`() {
        for (bad in listOf("", "2026-13-01", "tomorrow", "2026-W", "x-Wy")) {
            assertNull(bad, PromptValues.day(DateKind.DATE, bad))
            assertNull(bad, PromptValues.day(DateKind.WEEK, bad))
        }
        assertNull(PromptValues.time("25:00"))
    }

    @Test fun `limits cover the whole month or week`() {
        assertTrue(PromptValues.allowed(DateKind.DATE, day, "", ""))
        assertTrue(PromptValues.allowed(DateKind.DATE, day, "2026-12-09", "2026-12-09"))
        assertFalse(PromptValues.allowed(DateKind.DATE, day, "2026-12-10", ""))
        assertFalse(PromptValues.allowed(DateKind.DATE, day, "", "2026-12-08"))
        assertTrue(PromptValues.allowed(DateKind.MONTH, LocalDate.of(2026, 12, 31), "", "2026-12"))
        assertFalse(PromptValues.allowed(DateKind.MONTH, LocalDate.of(2027, 1, 1), "", "2026-12"))
        assertTrue(PromptValues.allowed(DateKind.WEEK, LocalDate.of(2026, 12, 13), "", "2026-W50")) // its Sunday
        assertFalse(PromptValues.allowed(DateKind.WEEK, LocalDate.of(2026, 12, 14), "", "2026-W50"))
        assertTrue(PromptValues.allowed(DateKind.DATE, day, "garbage", "")) // an unreadable limit is no limit
    }
}
