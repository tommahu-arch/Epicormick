/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException

/** The little JSON the cloud providers need: objects are maps, arrays are lists. */
internal object Json {
    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value(0)
        reader.space()
        if (reader.at < text.length) bad()
        return value
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }

    private fun bad(): Nothing = throw IOException("Unexpected answer from the server")

    private class Reader(val text: String) {
        var at = 0

        fun space() {
            while (at < text.length && text[at].isWhitespace()) at++
        }

        private fun peek(): Char {
            space()
            return if (at < text.length) text[at] else bad()
        }

        private fun take(c: Char): Boolean = (peek() == c).also { if (it) at++ }

        fun value(depth: Int): Any? {
            if (depth > 32) bad()
            return when (peek()) {
                '{' -> {
                    at++
                    val map = LinkedHashMap<String, Any?>()
                    if (take('}')) return map
                    do {
                        val key = string()
                        if (!take(':')) bad()
                        map[key] = value(depth + 1)
                    } while (take(','))
                    if (!take('}')) bad()
                    map
                }
                '[' -> {
                    at++
                    val list = ArrayList<Any?>()
                    if (take(']')) return list
                    do list += value(depth + 1) while (take(','))
                    if (!take(']')) bad()
                    list
                }
                '"' -> string()
                else -> {
                    val start = at
                    while (at < text.length && (text[at].isLetterOrDigit() || text[at] in "+-.")) at++
                    when (val word = text.substring(start, at)) {
                        "true" -> true
                        "false" -> false
                        "null" -> null
                        else -> word.toDoubleOrNull() ?: bad()
                    }
                }
            }
        }

        private fun string(): String {
            if (!take('"')) bad()
            val out = StringBuilder()
            while (true) {
                val c = text.getOrNull(at++) ?: bad()
                if (c == '"') return out.toString()
                if (c != '\\') { out.append(c); continue }
                when (val e = text.getOrNull(at++) ?: bad()) {
                    '"', '\\', '/' -> out.append(e)
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> out.append('\r')
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000c')
                    'u' -> {
                        if (at + 4 > text.length) bad()
                        out.append((text.substring(at, at + 4).toIntOrNull(16) ?: bad()).toChar())
                        at += 4
                    }
                    else -> bad()
                }
            }
        }
    }
}
