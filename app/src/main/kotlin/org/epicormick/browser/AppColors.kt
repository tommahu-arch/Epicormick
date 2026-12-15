/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import kotlin.math.pow

/** Light or dark: follow Android, or always one of them. */
enum class ThemeMode(val label: String) {
    System("Follow Android"),
    Light("Light"),
    Dark("Dark"),
}

/** Colours the user picks, kept as opaque ARGB ints; a null setting means "the app's default", below. */
object AppColors {
    val DEFAULT_ACCENT: Int = 0xFF6BA57E.toInt()
    val DEFAULT_BAR: Int = 0xFF424F52.toInt()
    val DEFAULT_PRIVATE_BAR: Int = 0xFF75484A.toInt()

    /** Offered for the accent: the greens of the app's icon, then a few clear hues. */
    val ACCENTS: List<Int> = listOf(
        0xFF9CC8B0, 0xFF68988C, 0xFFD6ECC4, 0xFF8AB4F8, 0xFF4DB6AC,
        0xFFFFB74D, 0xFFEF9A9A, 0xFFF48FB1, 0xFFFFF176, 0xFFB39DDB,
    ).map { it.toInt() }

    /** Offered for the address bar backgrounds: dark ones first, then a few light ones. */
    val BARS: List<Int> = listOf(
        0xFF424F52, 0xFF263238, 0xFF1F3A3D, 0xFF2E3B2F, 0xFF3B2A4A,
        0xFF4A2333, 0xFF5D4037, 0xFFD6ECC4, 0xFFE8DEF8, 0xFFFFD8E4,
    ).map { it.toInt() }

    /**
     * The colour selected text has in the address bar ([accent] at 40 % over [bar]), as one opaque colour, so that
     * web pages can use it whatever their own background is.
     */
    fun selection(accent: Int, bar: Int): Int {
        fun mix(shift: Int) = ((((accent shr shift) and 0xFF) * 2 + ((bar shr shift) and 0xFF) * 3 + 2) / 5) shl shift
        return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
    }

    /** "#RRGGBB" or "RRGGBB", any case, spaces around ignored; null if it is not one. */
    fun parse(text: String?): Int? {
        val hex = text?.trim()?.removePrefix("#") ?: return null
        if (hex.length != 6 || hex.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
        return (0xFF000000 or hex.toLong(16)).toInt()
    }

    /** "#RRGGBB", upper case. */
    fun format(color: Int): String = "#%06X".format(color and 0xFFFFFF)

    /** Relative luminance (WCAG), 0 = black, 1 = white. */
    fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((color shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** Whether black text reads better than white on [color]: the higher WCAG contrast wins. */
    fun wantsDarkContent(color: Int): Boolean {
        val l = luminance(color)
        return (l + 0.05) / 0.05 >= 1.05 / (l + 0.05)
    }
}
