/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineAgeTest {
    @Test fun `the build date is the first eight digits`() {
        assertEquals(LocalDate.of(2026, 11, 18), buildDate("20261118180411"))
        assertEquals(LocalDate.of(2026, 11, 18), buildDate("20261118"))
        assertNull(buildDate(""))
        assertNull(buildDate("2026"))
        assertNull(buildDate("abcdefgh123456"))
        assertNull(buildDate("20261399000000")) // no such month
    }

    @Test fun `a fresh engine is fine`() {
        val s = engineStatus("20261118180411", LocalDate.of(2026, 11, 30))!!
        assertEquals(12, s.ageDays)
        assertFalse(s.outdated)
    }

    @Test fun `the warning starts after six weeks`() {
        val built = "20261118180411"
        assertFalse(engineStatus(built, LocalDate.of(2026, 11, 18).plusDays(OUTDATED_AFTER_DAYS))!!.outdated)
        assertTrue(engineStatus(built, LocalDate.of(2026, 11, 18).plusDays(OUTDATED_AFTER_DAYS + 1))!!.outdated)
    }

    @Test fun `a clock set before the build date gives age zero`() {
        assertEquals(0, engineStatus("20261118180411", LocalDate.of(2026, 1, 1))!!.ageDays)
    }

    @Test fun `no usable stamp gives no status`() = assertNull(engineStatus("unknown", LocalDate.of(2026, 11, 30)))
}
