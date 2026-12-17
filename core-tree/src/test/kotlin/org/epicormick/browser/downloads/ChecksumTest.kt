/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.downloads

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksumTest {
    private val sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val other = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    @Test fun `known hashes of abc`() {
        fun h(kind: HashKind) = Checksums.compute(kind, ByteArrayInputStream("abc".toByteArray()))
        assertEquals(sha256, h(HashKind.Sha256))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", h(HashKind.Md5))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", h(HashKind.Sha1))
        assertEquals(128, h(HashKind.Sha512).length)
    }

    @Test fun `progress counts the bytes read and may stop the work`() {
        val seen = ArrayList<Long>()
        Checksums.compute(HashKind.Sha256, ByteArrayInputStream(ByteArray(600_000)), { seen += it })
        assertEquals(600_000L, seen.last())
        try {
            Checksums.compute(HashKind.Sha256, ByteArrayInputStream(ByteArray(600_000)), { throw IllegalStateException("stop") })
            throw AssertionError("expected a stop")
        } catch (_: IllegalStateException) {}
    }

    @Test fun `a bare hash is found, in any case, with spaces around it`() {
        val e = Checksums.parseExpected("  ${sha256.uppercase()}\n", "x.iso")!!
        assertEquals(HashKind.Sha256, e.kind)
        assertEquals(sha256, e.hex)
    }

    @Test fun `the kind follows the length`() {
        assertEquals(HashKind.Md5, Checksums.parseExpected("900150983cd24fb0d6963f7d28e17f72", "x")!!.kind)
        assertEquals(HashKind.Sha1, Checksums.parseExpected("a9993e364706816aba3e25717850c26c9cd0d89d", "x")!!.kind)
        assertTrue(HashKind.Md5.weak && HashKind.Sha1.weak && !HashKind.Sha256.weak)
    }

    @Test fun `a sums line and a BSD line give the hash`() {
        assertEquals(sha256, Checksums.parseExpected("$sha256  cachyos.iso", "cachyos.iso")!!.hex)
        assertEquals(sha256, Checksums.parseExpected("$sha256 *cachyos.iso", "cachyos.iso")!!.hex)
        assertEquals(sha256, Checksums.parseExpected("SHA256 (cachyos.iso) = $sha256", "cachyos.iso")!!.hex)
        assertEquals(sha256, Checksums.parseExpected("sha256:$sha256", "cachyos.iso")!!.hex)
    }

    @Test fun `a whole sums file uses the line of the file`() {
        val text = "$other  other.iso\n$sha256  cachyos.iso\n"
        assertEquals(sha256, Checksums.parseExpected(text, "cachyos.iso")!!.hex)
    }

    @Test fun `several hashes and no file name match is refused`() {
        assertNull(Checksums.parseExpected("$other  a.iso\n$sha256  b.iso", "c.iso"))
    }

    @Test fun `text without a hash, or a hash of the wrong length, is refused`() {
        assertNull(Checksums.parseExpected("", "x"))
        assertNull(Checksums.parseExpected("hello world", "x"))
        assertNull(Checksums.parseExpected(sha256.dropLast(1), "x"))
        assertNull(Checksums.parseExpected(sha256 + "ab", "x"))
    }
}
