/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

/* The path data below is not MPL: it comes from Arcticons (https://github.com/Arcticons-team/Arcticons), by the
 * Arcticons team and contributors, under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). The source
 * SVGs are in art/arcticons. Changed for Epicormick: drawn with a thicker line; that adaptation is CC BY-SA 4.0 too. */

package org.epicormick.browser

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser

/** Arcticons line icons, as SVG path data on their 48 x 48 grid (circles written as two arcs). */
internal object Arcticons {
    /** icons/white/shield.svg */
    val shield = listOf(
        "M24,43.5c9.0432-3.1174,15.4885-10.3631,16.5-19.5889a79.36,79.36,0,0,0-.0714-12.0267,2.5414,2.5414,0,0,0" +
            "-2.4677-2.3663c-4.0911-.126-8.8455-.8077-12.52-4.4273a2.0516,2.0516,0,0,0-2.881,0C18.885,8.71,14.1306,9.3921," +
            "10.04,9.5181a2.5414,2.5414,0,0,0-2.4677,2.3663A79.36,79.36,0,0,0,7.5,23.9111C8.5115,33.1369,14.9568,40.3826,24,43.5Z",
    )

    /** icons/white/duckduckgo.svg */
    val duckDuckGo = listOf(
        circle(17.7f, 20.51f, 1.63f),
        circle(27.38f, 19.51f, 1.46f),
        "M24,2h0a22,22,0,0,0-7.5,42.65,253.51,253.51,0,0,1-5-24.88c0-5.63,1.5-8.66,7.72-9.62a17.81,17.81,0,0,0-6.6-.6" +
            "c.38-1.27,1.55-1.21,2.28-1.42.32-.22-1.93-.84-1.85-.8a4.56,4.56,0,0,1,2.89-.65c3.4.15,7.81,2.38,8.22,3.69," +
            "6.78.79,8.15,12.13,7.1,13,.69.34,4-1,6.58-1.9C40,20.76,43.1,22.56,39.4,24c0,0-7.15,3.48-10.63,2.74" +
            "a1.39,1.39,0,0,0-1.95,1.06c.84,2.74,4.28,2.13,6.31,1.89L37.06,29c6.22-1.31-1.55,6.62-12.71,1.2" +
            "a17.38,17.38,0,0,0,1.57,7.93c.67-.06,1.22,0,1.28.19a2.49,2.49,0,0,1,.13.49c1.1-.8,4-2.86,4.75-2.69" +
            ".92.22,1.1,6.86.31,7.08-.59.21-3.3-.74-4.73-1.29l.3.65h0c.45.93.89,1.87,1.3,2.81A22,22,0,0,0,24,2Z",
        "M25.92,38.11a4.17,4.17,0,0,0-2.32.72c-1.76-.84-5.28-2.46-5.32-1.45-.13,1.32,0,6.81.7,7.21.53.3,3.52-1.32,5-2.16" +
            "H24A5.67,5.67,0,0,0,27.29,42a.41.41,0,0,0,.17-.22l.2.07",
        "M27.66,41.89c1.43.55,4.14,1.5,4.73,1.29.79-.22.61-6.86-.31-7.08-.75-.17-3.65,1.89-4.75,2.69a2.49,2.49,0,0,0" +
            "-.13-.49c-.06-.19-.61-.25-1.28-.19",
    )

    /** icons/white/google.svg */
    val google = listOf(
        "m38.6591,40.3009c4.0655-3.7527,6.4109-9.2645,6.4109-15.8123,0-1.5245-.1368-2.9905-.3909-4.3977h-20.2491v8.3264" +
            "h11.5709c-.5082,2.6777-2.0327,4.945-4.3195,6.4695",
        "m5.2364,33.6555c3.5377,7.0168,10.7891,11.8445,19.1936,11.8445,5.805,0,10.6718-1.9155,14.2291-5.1991l-6.9777-5.4141" +
            "c-1.9155,1.29-4.3586,2.0718-7.2514,2.0718-5.59,0-10.3395-3.7723-12.04-8.8541",
        "m5.2364,14.3641c-1.4659,2.8927-2.3064,6.1568-2.3064,9.6359s.8405,6.7432,2.3064,9.6359l5.5705-4.3391s1.5832-1.2118," +
            "1.5832-1.2118c-.43-1.29-.6841-2.6582-.6841-4.085s.2541-2.795.6841-4.085",
        "m24.43,11.0609c3.1664,0,5.9809,1.0945,8.2286,3.2055l6.1568-6.1568c-3.7332-3.4791-8.5805-5.6095-14.3855-5.6095" +
            "-8.4045,0-15.6559,4.8277-19.1936,11.8641l7.1536,5.5509c1.7005-5.0818,6.45-8.8541,12.04-8.8541Z",
    )

    /** icons/white/share.svg */
    val share = listOf(
        "m30,15l-12.1,6.07m0,5.86l12.18,6.11m12.42,2.89c0,3.6175-2.9325,6.55-6.55,6.55s-6.55-2.9325-6.55-6.55,2.9325-6.55," +
            "6.55-6.55,6.55,2.9325,6.55,6.55Zm-.1-23.86c0,3.6175-2.9325,6.55-6.55,6.55s-6.55-2.9325-6.55-6.55,2.9325-6.55," +
            "6.55-6.55c3.6175,0,6.55,2.9325,6.55,6.55Zm-23.8,11.93c0,3.6175-2.9325,6.55-6.55,6.55s-6.55-2.9325-6.55-6.55" +
            "c0-3.6175,2.9325-6.55,6.55-6.55s6.55,2.9325,6.55,6.55Z",
    )

    /** icons/white/nextcloudbookmarks.svg: a star in a circle. */
    val bookmark = listOf(
        "M24,2.5A21.5,21.5,0,1,0,45.5,24,21.51,21.51,0,0,0,24,2.5Zm0,11.18,3.59,6.54,7.18,1.51-5,5.51.82,7.46L24,31.56" +
            "l-6.68,3.1.87-7.45-5-5.54,7.2-1.46L24,13.68Z",
    )

    /** The star of [bookmark] alone (its second subpath, started at its absolute point), filled once saved. */
    val bookmarkStar = listOf(
        "M24,13.68,27.59,20.22l7.18,1.51-5,5.51.82,7.46L24,31.56l-6.68,3.1.87-7.45-5-5.54,7.2-1.46L24,13.68Z",
    )

    /** icons/white/ourhome.svg: a house with a chimney. */
    val home = listOf(
        "M42.63,21.85,26,7.64a3,3,0,0,0-3.9,0L5.37,21.85a2.43,2.43,0,0,0-.29,3.44A2.39,2.39,0,0,0,7,26.16H9.09V39.45" +
            "a1.63,1.63,0,0,0,1.63,1.63h7.35a1.63,1.63,0,0,0,1.63-1.63V31.27a1,1,0,0,1,1-1h6.64a1,1,0,0,1,1,1v8.18" +
            "a1.63,1.63,0,0,0,1.63,1.63h7.35a1.63,1.63,0,0,0,1.63-1.63V26.16H41a2.44,2.44,0,0,0,1.59-4.31Z",
        "M32.45,13.18V7.92a.4.4,0,0,1,.39-.39h5.68a.4.4,0,0,1,.39.39h0V18.67",
    )

    /** icons/white/phantom_black_icon.svg: a ghost with two round eyes. */
    val ghost = listOf(
        "m39.8571,21.3571v21.1429c-4.9451-5.039-10.9121-5.039-15.8571,0-4.9451-5.039-10.9121-5.039-15.8571,0v-21.1429" +
            "C9.4584.2143,38.5298.2143,39.8571,21.3571Z",
        "m17.3987,17.3987c2.1848,0,3.9584,1.7737,3.9584,3.9584s-1.7737,3.9702-3.9584,3.9702c-2.1965,0-3.9702-1.7854" +
            "-3.9702-3.9702s1.7736-3.9584,3.9702-3.9584Z",
        "m30.613,17.3987c2.1848,0,3.9584,1.7737,3.9584,3.9584s-1.7737,3.9702-3.9584,3.9702c-2.1965,0-3.9702-1.7854" +
            "-3.9702-3.9702s1.7737-3.9584,3.9702-3.9584Z",
    )

    /** icons/white/urlsanitizer.svg: two open chain links. */
    val link = listOf(
        "M23.0551,14.2115l6.942-6.9421c2.6788-2.6788,7.5386-2.1623,10.2172.5164s3.1951,7.5384.5163,10.2172" +
            "L30.4481,28.2856c-2.6788,2.6788-7.5386,2.1623-10.2172-.5163",
        "M24.9449,33.7885l-6.942,6.9421c-2.6788,2.6788-7.5386,2.1623-10.2172-.5164S4.5906,32.6758,7.2694,29.997" +
            "L17.5519,19.7144c2.6788-2.6788,7.5386-2.1623,10.2172.5163",
    )

    /** icons/white/books.svg: an open book over a second cover. */
    val reader = listOf(
        "M36.804,34.298c1.321-.362,2.408-1.224,2.408-3.332V10.154c0-1.66-1.08-2.765-3.667-2.158l-11.792,2.763-11.79-2.763" +
            "c-2.579-.648-3.668.498-3.668,2.158v20.812c0,2.108,1.087,2.97,2.408,3.332l13.05,3.574,13.051-3.574Z" +
            "M39.211,11.639l1.677-.214c1.095-.14,2.612.933,2.612,2.038v21.81c0,1.662-.963,2.166-2.975,2.471l-16.525,2.444" +
            "-16.525-2.444c-2.012-.305-2.975-.809-2.975-2.471V13.463c0-1.105,1.517-2.179,2.612-2.038l1.185.151",
    )

    /** icons/white/lock.svg: a closed padlock (a secure page). */
    val lock = listOf(
        "M10.1709,19.2607H37.8291A1.8993,1.8993,0,0,1,39.7284,21.16V41.6007A1.8993,1.8993,0,0,1,37.8291,43.5H10.1709" +
            "a1.8994,1.8994,0,0,1-1.8994-1.8994V21.16A1.8993,1.8993,0,0,1,10.1709,19.2607Z",
        "M13.59,19.2607v-4.36a10.4013,10.4013,0,0,1,20.8025,0v4.36",
        circle(23.991f, 31.3803f, 4.0339f),
    )

    /** icons/white/unlock.svg: an open padlock (a page that is not secure). */
    val unlock = listOf(
        "M11.5105,20.6087h24.979c.9473,0,1.7153.768,1.7153,1.7153v18.4607c0,.9473-.768,1.7153-1.7153,1.7153H11.5105" +
            "c-.9474,0-1.7154-.768-1.7154-1.7154v-18.4606c0-.9473.768-1.7153,1.7153-1.7153h0Z",
        "M14.5984,14.8648c.016-5.188,4.2347-9.3807,9.4227-9.3647,5.1654.0159,9.3488,4.1993,9.3647,9.3647v5.7439",
        circle(23.9919f, 31.5543f, 3.6431f),
    )

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r},${cy}a$r,$r,0,1,0,${2 * r},0a$r,$r,0,1,0,${-2 * r},0Z"
}

/** Parses an icon's path data once. */
@Composable
internal fun rememberArcticon(paths: List<String>): List<Path> =
    remember(paths) { paths.map { PathParser().parsePathString(it).toPath() } }

/** Strokes [icon] over the whole draw area; [line] is in grid units (48 = the full width). */
internal fun DrawScope.drawArcticon(icon: List<Path>, color: Color, line: Float) {
    val stroke = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    scale(size.width / 48f, size.height / 48f, pivot = Offset.Zero) {
        icon.forEach { drawPath(it, color, style = stroke) }
    }
}

/** Fills [icon] over the whole draw area. */
internal fun DrawScope.fillArcticon(icon: List<Path>, color: Color) {
    scale(size.width / 48f, size.height / 48f, pivot = Offset.Zero) {
        icon.forEach { drawPath(it, color) }
    }
}

/** An Arcticons icon on its own, drawn with a [line] in grid units. */
@Composable
internal fun ArcticonGlyph(paths: List<String>, color: Color, modifier: Modifier = Modifier, line: Float = 3.8f) {
    val icon = rememberArcticon(paths)
    Canvas(modifier) { drawArcticon(icon, color, line) }
}
