/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.downloads

import java.io.InputStream
import java.security.MessageDigest

/** The hashes sites publish next to a download, told apart by the length of their hex text. */
enum class HashKind(val label: String, val algorithm: String, val hexLength: Int) {
    Md5("MD5", "MD5", 32),
    Sha1("SHA-1", "SHA-1", 40),
    Sha256("SHA-256", "SHA-256", 64),
    Sha512("SHA-512", "SHA-512", 128),
    ;

    /** MD5 and SHA-1 only catch accidents (a cut or damaged file), not a file someone swapped. */
    val weak: Boolean get() = this == Md5 || this == Sha1
}

data class ExpectedChecksum(val kind: HashKind, val hex: String) {
    /** `SHA256:ab12…`, the form kept in the download list. Read back with [parse]. */
    fun serialize(): String = kind.name + ":" + hex

    companion object {
        fun parse(text: String): ExpectedChecksum? {
            val kind = HashKind.entries.firstOrNull { it.name == text.substringBefore(':') } ?: return null
            val hex = text.substringAfter(':', "")
            return if (hex.length == kind.hexLength && hex.all { it in '0'..'9' || it in 'a'..'f' }) ExpectedChecksum(kind, hex) else null
        }
    }
}

object Checksums {
    private val HEX = Regex("\\b[0-9a-fA-F]+\\b")

    /**
     * Finds the hash in what the user pasted: the bare hash, a `hash  file` line, a BSD line
     * (`SHA256 (file) = hash`), or a whole `SHA256SUMS` file, in which case the line naming [fileName] is used.
     * Null when there is no hash, or several and none names the file (paste the one line).
     */
    fun parseExpected(text: String, fileName: String): ExpectedChecksum? {
        val found = ArrayList<Pair<String, ExpectedChecksum>>() // line, hash
        for (line in text.lines()) {
            for (m in HEX.findAll(line)) {
                val kind = HashKind.entries.firstOrNull { it.hexLength == m.value.length } ?: continue
                found += line to ExpectedChecksum(kind, m.value.lowercase())
            }
        }
        if (found.isEmpty()) return null
        if (found.map { it.second.hex }.distinct().size == 1) return found.first().second
        val named = found.filter { fileName.isNotEmpty() && it.first.contains(fileName) }
        return if (named.map { it.second.hex }.distinct().size == 1) named.first().second else null
    }

    /**
     * The hash of [input] as lower case hex. [onProgress] gets the bytes read so far; it may throw to stop (a
     * cancelled coroutine does). Does not close [input].
     */
    fun compute(kind: HashKind, input: InputStream, onProgress: (Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance(kind.algorithm)
        val buffer = ByteArray(256 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
            total += n
            onProgress(total)
        }
        return hex(digest.digest())
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
