/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateScheduleTest {
    private val hour = 60L * 60 * 1000

    @Test fun `never checked is due`() = assertTrue(UpdateSchedule.isDue(0, 5 * hour))

    @Test fun `within a day is not due`() = assertFalse(UpdateSchedule.isDue(10 * hour, 33 * hour))

    @Test fun `after a day is due`() {
        assertTrue(UpdateSchedule.isDue(10 * hour, 34 * hour))
        assertTrue(UpdateSchedule.isDue(10 * hour, 100 * hour))
    }

    @Test fun `a clock set back is due`() = assertTrue(UpdateSchedule.isDue(50 * hour, 10 * hour))
}
