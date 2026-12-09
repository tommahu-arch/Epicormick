/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/** How hard Argon2id works to turn the password into a key. Stored in the key file, so it can be raised later. */
data class Argon2Cost(val memoryKiB: Int = 64 * 1024, val iterations: Int = 3, val parallelism: Int = 1) {
    /** Bounds for what a key file may ask for: a damaged or planted one must not exhaust the device. */
    val acceptable: Boolean
        get() = parallelism in 1..4 && iterations in 1..10 && memoryKiB in 8 * parallelism..256 * 1024
}

/** What opening a key file gave. */
sealed class Unlocked {
    class Ok(val dataKey: ByteArray) : Unlocked()
    /** Also what an altered key file looks like: the two cannot be told apart. */
    data object WrongPassword : Unlocked()
    /** Written by a newer version of the app. */
    data object Newer : Unlocked()
    data object Damaged : Unlocked()
}

/**
 * Encryption of everything sync uploads. A random data key encrypts the files with AES-256-GCM; the key file
 * holds that key, itself encrypted with a key that Argon2id derives from the password.
 *
 * Key file: "EPXK", version, memory, iterations, parallelism, salt, nonce, wrapped data key.
 * Data file: "EPXF", version, nonce, ciphertext and tag. The file's name in the cloud layout is authenticated
 * with it, so one file cannot be passed off as another.
 */
object SyncCrypto {
    private const val VERSION: Byte = 1
    private const val KEY_BYTES = 32
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BYTES = 16
    private val KEY_MAGIC = "EPXK".toByteArray()
    private val FILE_MAGIC = "EPXF".toByteArray()
    private const val KEY_HEADER = 4 + 1 + 3 * 4 + SALT_BYTES
    private const val KEY_FILE = KEY_HEADER + NONCE_BYTES + KEY_BYTES + TAG_BYTES
    private const val FILE_HEADER = 4 + 1

    private val random = SecureRandom()

    fun newDataKey(): ByteArray = randomBytes(KEY_BYTES)

    /** The key file for [dataKey] under [password]. Also how the password is changed: the data key stays. */
    fun keyFile(dataKey: ByteArray, password: CharArray, cost: Argon2Cost = Argon2Cost()): ByteArray {
        require(dataKey.size == KEY_BYTES)
        require(password.isNotEmpty())
        require(cost.acceptable)
        val salt = randomBytes(SALT_BYTES)
        val header = ByteBuffer.allocate(KEY_HEADER).put(KEY_MAGIC).put(VERSION)
            .putInt(cost.memoryKiB).putInt(cost.iterations).putInt(cost.parallelism).put(salt).array()
        val wrapping = derive(password, salt, cost)
        try {
            return header + encrypt(wrapping, header, dataKey)
        } finally {
            wrapping.fill(0)
        }
    }

    fun unlock(keyFile: ByteArray, password: CharArray): Unlocked {
        if (keyFile.size < FILE_HEADER || !keyFile.copyOf(4).contentEquals(KEY_MAGIC)) return Unlocked.Damaged
        if (keyFile[4] > VERSION) return Unlocked.Newer
        if (keyFile[4] != VERSION || keyFile.size != KEY_FILE) return Unlocked.Damaged
        val buffer = ByteBuffer.wrap(keyFile, FILE_HEADER, KEY_HEADER - FILE_HEADER)
        val cost = Argon2Cost(buffer.int, buffer.int, buffer.int)
        if (!cost.acceptable) return Unlocked.Damaged
        val salt = ByteArray(SALT_BYTES).also { buffer.get(it) }
        if (password.isEmpty()) return Unlocked.WrongPassword
        val wrapping = derive(password, salt, cost)
        try {
            val dataKey = decrypt(wrapping, keyFile.copyOf(KEY_HEADER), keyFile.copyOfRange(KEY_HEADER, keyFile.size))
            return if (dataKey == null) Unlocked.WrongPassword else Unlocked.Ok(dataKey)
        } finally {
            wrapping.fill(0)
        }
    }

    /** Encrypts [content] as the file [name] (its path in the cloud layout, such as "Bookmarks/ab12"). */
    fun seal(dataKey: ByteArray, name: String, content: ByteArray): ByteArray {
        val header = FILE_MAGIC + VERSION
        return header + encrypt(dataKey, header + name.toByteArray(), content)
    }

    /** The content of the file [name], or null if it is not that file, was altered, or the key is another. */
    fun open(dataKey: ByteArray, name: String, sealed: ByteArray): ByteArray? {
        if (sealed.size < FILE_HEADER + NONCE_BYTES + TAG_BYTES) return null
        val header = sealed.copyOf(FILE_HEADER)
        if (!header.contentEquals(FILE_MAGIC + VERSION)) return null
        return decrypt(dataKey, header + name.toByteArray(), sealed.copyOfRange(FILE_HEADER, sealed.size))
    }

    /** Argon2id, version 1.3. */
    internal fun derive(password: CharArray, salt: ByteArray, cost: Argon2Cost): ByteArray {
        // The same password typed on two keyboards can arrive composed differently.
        val bytes = Normalizer.normalize(String(password), Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        try {
            val generator = Argon2BytesGenerator()
            generator.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withMemoryAsKB(cost.memoryKiB)
                    .withIterations(cost.iterations)
                    .withParallelism(cost.parallelism)
                    .withSalt(salt)
                    .build(),
            )
            return ByteArray(KEY_BYTES).also { generator.generateBytes(bytes, it) }
        } finally {
            bytes.fill(0)
        }
    }

    /** A fresh random nonce, then ciphertext and tag. */
    private fun encrypt(key: ByteArray, authenticated: ByteArray, content: ByteArray): ByteArray {
        val nonce = randomBytes(NONCE_BYTES)
        return nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, authenticated).doFinal(content)
    }

    private fun decrypt(key: ByteArray, authenticated: ByteArray, sealed: ByteArray): ByteArray? =
        try {
            cipher(Cipher.DECRYPT_MODE, key, sealed.copyOf(NONCE_BYTES), authenticated)
                .doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
        } catch (_: GeneralSecurityException) {
            null
        }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, authenticated: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, nonce))
            updateAAD(authenticated)
        }

    private fun randomBytes(n: Int) = ByteArray(n).also(random::nextBytes)
}
