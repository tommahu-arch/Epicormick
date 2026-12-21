/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.deps

import java.math.BigInteger

/** Compares Maven style versions: `1.10 > 1.9`, `1.0 > 1.0-rc1`, a leading `v` is ignored. */
object VersionComparator : Comparator<String> {
    private val TOKEN = Regex("\\d+|[A-Za-z]+")
    private val PRE_RELEASE = Regex("(?i)(alpha|beta|rc|snapshot|preview|dev|eap|pre|[-.]m\\d|[-.]cr\\d|[-.]b\\d)")
    private val COMMIT = Regex("[0-9a-f]{40}")

    fun isPreRelease(version: String): Boolean = PRE_RELEASE.containsMatchIn(version)

    /** A build of one commit (JitPack): there is nothing to compare with releases. */
    fun isCommit(version: String): Boolean = COMMIT.matches(version)

    /** Ranks qualifiers; anything unknown counts as a release. */
    private fun rank(qualifier: String): Int = when (qualifier.lowercase()) {
        "snapshot", "dev" -> -5
        "alpha", "a" -> -4
        "beta", "b" -> -3
        "m", "milestone", "preview", "eap", "pre" -> -2
        "rc", "cr" -> -1
        else -> 0
    }

    override fun compare(a: String, b: String): Int {
        val left = TOKEN.findAll(a.removePrefix("v").removePrefix("V")).map { it.value }.toList()
        val right = TOKEN.findAll(b.removePrefix("v").removePrefix("V")).map { it.value }.toList()
        for (i in 0 until maxOf(left.size, right.size)) {
            val result = compareTokens(left.getOrNull(i), right.getOrNull(i))
            if (result != 0) return result
        }
        return 0
    }

    private fun compareTokens(x: String?, y: String?): Int {
        val xn = x?.toBigIntegerOrNull()
        val yn = y?.toBigIntegerOrNull()
        return when {
            // A missing token is 0, or a plain release when compared with a qualifier.
            x == null && yn != null -> BigInteger.ZERO.compareTo(yn)
            y == null && xn != null -> xn.compareTo(BigInteger.ZERO)
            x == null -> 0.compareTo(rank(y!!))
            y == null -> rank(x).compareTo(0)
            xn != null && yn != null -> xn.compareTo(yn)
            xn != null -> 1
            yn != null -> -1
            else -> rank(x).compareTo(rank(y))
        }
    }
}
