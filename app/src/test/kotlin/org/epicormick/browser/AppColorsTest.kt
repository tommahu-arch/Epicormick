/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColorsTest {
    @Test
    fun selectionIsTheAccentAtFortyPercentOverTheBar() {
        assertEquals(0xFF527164.toInt(), AppColors.selection(AppColors.DEFAULT_ACCENT, AppColors.DEFAULT_BAR))
    }

    @Test fun `hex colours are read with or without the hash, any case, and written back in one form`() {
        assertEquals(0xFF9CC8B0.toInt(), AppColors.parse("#9cc8b0"))
        assertEquals(0xFF9CC8B0.toInt(), AppColors.parse(" 9CC8B0 "))
        assertEquals("#9CC8B0", AppColors.format(0xFF9CC8B0.toInt()))
        for (odd in listOf(null, "", "#", "#FFF", "#12345G", "#1234567", "red")) assertNull(odd, AppColors.parse(odd))
    }

    @Test fun `text goes dark on light colours and light on dark ones`() {
        assertTrue(AppColors.wantsDarkContent(0xFFFFFFFF.toInt()))
        assertTrue(AppColors.wantsDarkContent(0xFFD6ECC4.toInt()))
        assertTrue(AppColors.wantsDarkContent(0xFFFFF176.toInt()))
        assertFalse(AppColors.wantsDarkContent(0xFF000000.toInt()))
        assertFalse(AppColors.wantsDarkContent(0xFF424F52.toInt()))
        assertFalse(AppColors.wantsDarkContent(0xFF3B2A4A.toInt()))
    }

    @Test fun `offered colours are opaque and distinct`() {
        for (list in listOf(AppColors.ACCENTS, AppColors.BARS)) {
            assertEquals(list.size, list.toSet().size)
            assertTrue(list.all { it ushr 24 == 0xFF })
        }
    }
}
