/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageMediaTest {
    @Test fun `data addresses are decoded, base64 or plain`() {
        val png = parseDataUrl("data:image/PNG;base64,iVBORw0K")!!
        assertEquals("image/png", png.mimeType)
        assertArrayEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A), png.bytes)
        val svg = parseDataUrl("data:image/svg+xml,%3Csvg%3E%3C/svg%3E")!!
        assertEquals("image/svg+xml", svg.mimeType)
        assertEquals("<svg></svg>", String(svg.bytes))
        assertEquals("text/plain", parseDataUrl("data:,hi")!!.mimeType)
        assertNull(parseDataUrl("https://example.org/a.png"))
        assertNull(parseDataUrl("data:image/png;base64"))
        assertNull(parseDataUrl("data:image/png;base64,***"))
    }

    @Test fun `a picture's extension comes from its type, else its address`() {
        assertEquals("jpg", imageExtension("image/jpeg; charset=binary", "https://example.org/x"))
        assertEquals("webp", imageExtension(null, "https://example.org/a/photo.WEBP?w=600#top"))
        assertEquals("svg", imageExtension("image/svg+xml", ""))
        assertEquals("img", imageExtension("application/octet-stream", "https://example.org/image"))
        assertEquals("img", imageExtension(null, "https://example.org/file.verylong"))
    }
}
