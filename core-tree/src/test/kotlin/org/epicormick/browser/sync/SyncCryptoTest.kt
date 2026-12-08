/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SyncCryptoTest {

    private val cheap = Argon2Cost(memoryKiB = 64, iterations = 1)
    private val password = "correct horse battery staple".toCharArray()

    private fun unlocked(file: ByteArray, with: CharArray = password) = (SyncCrypto.unlock(file, with) as Unlocked.Ok).dataKey

    @Test fun `Argon2id matches the reference implementation`() {
        // From the test suite of the Argon2 reference code (phc-winner-argon2): t=2, m=64 MiB, p=1.
        val key = SyncCrypto.derive("password".toCharArray(), "somesalt".toByteArray(), Argon2Cost(65536, 2, 1))
        assertEquals(
            "09316115d5cf24ed5a15a31a3ba326e5cf32edc24702987c02b6566f61913cf7",
            key.joinToString("") { "%02x".format(it) },
        )
    }

    @Test fun `the password opens the key file`() {
        val key = SyncCrypto.newDataKey()
        assertArrayEquals(key, unlocked(SyncCrypto.keyFile(key, password, cheap)))
    }

    @Test fun `the default cost works`() {
        val key = SyncCrypto.newDataKey()
        assertArrayEquals(key, unlocked(SyncCrypto.keyFile(key, password)))
    }

    @Test fun `a wrong password does not`() {
        val file = SyncCrypto.keyFile(SyncCrypto.newDataKey(), password, cheap)
        assertEquals(Unlocked.WrongPassword, SyncCrypto.unlock(file, "wrong".toCharArray()))
        assertEquals(Unlocked.WrongPassword, SyncCrypto.unlock(file, CharArray(0)))
    }

    @Test fun `the same password composed differently still opens`() {
        val key = SyncCrypto.newDataKey()
        val file = SyncCrypto.keyFile(key, "café".toCharArray(), cheap)
        assertArrayEquals(key, unlocked(file, "café".toCharArray()))
    }

    @Test fun `changing the password keeps the data key`() {
        val key = SyncCrypto.newDataKey()
        val sealed = SyncCrypto.seal(key, "Bookmarks/a", "hello".toByteArray())
        val changed = SyncCrypto.keyFile(unlocked(SyncCrypto.keyFile(key, password, cheap)), "new one".toCharArray(), cheap)
        val after = unlocked(changed, "new one".toCharArray())
        assertEquals("hello", String(SyncCrypto.open(after, "Bookmarks/a", sealed)!!))
    }

    @Test fun `a file opens only with its key, under its name, and unaltered`() {
        val key = SyncCrypto.newDataKey()
        val sealed = SyncCrypto.seal(key, "Bookmarks/a", "https://private.example/".toByteArray())
        assertFalse("private" in String(sealed, Charsets.ISO_8859_1))
        assertEquals("https://private.example/", String(SyncCrypto.open(key, "Bookmarks/a", sealed)!!))
        assertNull(SyncCrypto.open(SyncCrypto.newDataKey(), "Bookmarks/a", sealed))
        assertNull(SyncCrypto.open(key, "Bookmarks/b", sealed))
        for (i in sealed.indices) {
            val altered = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertNull("byte $i", SyncCrypto.open(key, "Bookmarks/a", altered))
        }
        assertNull(SyncCrypto.open(key, "Bookmarks/a", sealed.copyOf(10)))
    }

    @Test fun `sealing twice never gives the same bytes`() {
        val key = SyncCrypto.newDataKey()
        val one = SyncCrypto.seal(key, "n", byteArrayOf(1))
        val two = SyncCrypto.seal(key, "n", byteArrayOf(1))
        assertFalse(one.contentEquals(two))
    }

    @Test fun `bad key files are refused without doing the work they ask for`() {
        val file = SyncCrypto.keyFile(SyncCrypto.newDataKey(), password, cheap)
        assertEquals(Unlocked.Damaged, SyncCrypto.unlock(ByteArray(0), password))
        assertEquals(Unlocked.Damaged, SyncCrypto.unlock(file.copyOf(file.size - 1), password))
        assertEquals(Unlocked.Newer, SyncCrypto.unlock(file.copyOf().also { it[4] = 2 }, password))
        // Bytes 5..8 are the memory asked for: about 2 TiB here.
        assertEquals(Unlocked.Damaged, SyncCrypto.unlock(file.copyOf().also { it[5] = 0x7f }, password))
    }
}
