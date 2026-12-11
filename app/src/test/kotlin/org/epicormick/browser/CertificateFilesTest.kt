/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.engine.certificatePem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificateFilesTest {
    @Test fun `PEM is Base64 in lines of 64 between the markers`() {
        assertEquals("-----BEGIN CERTIFICATE-----\nAQID\n-----END CERTIFICATE-----\n", certificatePem(byteArrayOf(1, 2, 3)))
        val lines = certificatePem(ByteArray(100) { it.toByte() }).trimEnd().lines()
        assertEquals("-----BEGIN CERTIFICATE-----", lines.first())
        assertEquals("-----END CERTIFICATE-----", lines.last())
        val body = lines.drop(1).dropLast(1)
        assertEquals(listOf(64, 64, 8), body.map { it.length }) // 100 bytes = 136 characters
        assertTrue(body.dropLast(1).all { it.length == 64 })
        assertEquals((0 until 100).map { it.toByte() }, java.util.Base64.getDecoder().decode(body.joinToString("")).toList())
    }

    @Test fun `file names come from the site`() {
        assertEquals("example.org.pem", certificateFileName("example.org", chain = false))
        assertEquals("example.org-chain.pem", certificateFileName("example.org", chain = true))
        assertEquals("certificate.pem", certificateFileName("", chain = false))
    }
}
