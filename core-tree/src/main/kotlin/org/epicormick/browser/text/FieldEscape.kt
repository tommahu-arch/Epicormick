/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.text

/** Escapes backslash, tab, newline and carriage return, so a value fits in one tab-separated field. */
internal fun escapeField(s: String): String = buildString {
    for (c in s) when (c) {
        '\\' -> append("\\\\")
        '\t' -> append("\\t")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        else -> append(c)
    }
}

/** Reverses [escapeField]. Null if the text has an unknown or unfinished escape. */
internal fun unescapeField(s: String): String? = buildString {
    var i = 0
    while (i < s.length) {
        val c = s[i++]
        if (c != '\\') { append(c); continue }
        when (s.getOrNull(i++)) {
            '\\' -> append('\\')
            't' -> append('\t')
            'n' -> append('\n')
            'r' -> append('\r')
            else -> return null
        }
    }
}
