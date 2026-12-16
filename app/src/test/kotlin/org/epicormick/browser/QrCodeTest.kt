/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeTest {
    /** Draws the matrix at 4 pixels a module and reads it back as a camera would. */
    private fun read(text: String): String {
        val matrix = qrMatrix(text)!!
        val side = matrix.width * 4
        val pixels = IntArray(side * side) { if (matrix.get(it % side / 4, it / side / 4)) 0 else 0xFFFFFF }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }

    @Test
    fun theAddressReadsBack() {
        val url = "https://www.radiofrance.fr/franceculture/grille-programmes?a=1&b=2#live"
        assertEquals(url, read(url))
        assertEquals("https://example.org/été", read("https://example.org/été"))
    }

    @Test
    fun nothingToShowForAnEmptyOrOverlongAddress() {
        assertNull(qrMatrix(""))
        assertNull(qrMatrix("https://example.org/" + "a".repeat(5000)))
    }
}
