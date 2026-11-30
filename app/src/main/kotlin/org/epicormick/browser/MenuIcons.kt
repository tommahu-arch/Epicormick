/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

// The icon set has no symbols for these menu entries, so they are drawn here, in the current content colour,
// at the size of the stock icons (24 dp, 1.6 dp lines).

private val MenuIconSize = 24.dp

/** A clock face: history. */
@Composable
fun HistoryIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
        val c = center
        drawCircle(color, radius = size.minDimension * 0.42f, center = c, style = stroke)
        drawLine(color, c, Offset(c.x, c.y - size.height * 0.24f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(color, c, Offset(c.x + size.width * 0.18f, c.y + size.height * 0.1f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

/** An arrow into a tray: downloads. */
@Composable
fun DownloadIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        drawLine(color, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.3f, h * 0.44f), Offset(w * 0.5f, h * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.7f, h * 0.44f), Offset(w * 0.5f, h * 0.64f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.18f, h * 0.84f), Offset(w * 0.82f, h * 0.84f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

/** A block with a knob: extensions (a puzzle piece, simplified). */
@Composable
fun ExtensionsIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(w * 0.16f, h * 0.3f), Size(w * 0.68f, h * 0.56f), CornerRadius(w * 0.08f), stroke)
        drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.5f, h * 0.22f), style = stroke)
    }
}

/** A screen on a stand: the user agent (which device the site is shown). */
@Composable
fun UserAgentIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(color, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.5f), CornerRadius(w * 0.06f), stroke)
        drawLine(color, Offset(w * 0.5f, h * 0.68f), Offset(w * 0.5f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, h * 0.84f), Offset(w * 0.68f, h * 0.84f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

/** A curved arrow going back: recently closed tabs (restore). */
@Composable
fun RestoreIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round)
        drawArc(color, startAngle = 150f, sweepAngle = 290f, useCenter = false, topLeft = Offset(w * 0.2f, h * 0.2f), size = Size(w * 0.62f, h * 0.62f), style = stroke)
        // the arrow head, at the start of the arc (left side), pointing up
        drawLine(color, Offset(w * 0.17f, h * 0.2f), Offset(w * 0.24f, h * 0.44f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.24f, h * 0.44f), Offset(w * 0.46f, h * 0.36f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

/** Two overlapping sheets: copy. */
@Composable
fun CopyIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(w * 0.34f, h * 0.14f), Size(w * 0.5f, h * 0.6f), CornerRadius(w * 0.06f), stroke)
        drawRoundRect(color, Offset(w * 0.16f, h * 0.3f), Size(w * 0.5f, h * 0.6f), CornerRadius(w * 0.06f), stroke)
    }
}

/** Google Translate style: a filled tile with an "A" over an outlined tile with a CJK glyph. */
@Composable
fun TranslateIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Box(modifier.size(MenuIconSize)) {
        Box(
            Modifier.offset(1.dp, 2.dp).size(14.dp).background(color, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("\u6587", color = androidx.compose.material3.MaterialTheme.colorScheme.surface, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
        }
        Box(
            Modifier.offset(10.dp, 9.dp).size(13.dp).background(androidx.compose.material3.MaterialTheme.colorScheme.surface, RoundedCornerShape(2.dp)).border(1.5.dp, color, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("A", color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
        }
    }
}

/** A frame with a long page behind it: full-page screenshot. */
@Composable
fun ScreenshotIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        val len = w * 0.22f
        val l = w * 0.2f; val r = w * 0.8f; val t = h * 0.2f; val b = h * 0.8f
        for ((x, y, dx, dy) in listOf(listOf(l, t, 1f, 1f), listOf(r, t, -1f, 1f), listOf(l, b, 1f, -1f), listOf(r, b, -1f, -1f))) {
            drawLine(color, Offset(x, y), Offset(x + dx * len, y), strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + dy * len), strokeWidth = sw, cap = StrokeCap.Round)
        }
        drawCircle(color, radius = w * 0.1f, center = center)
    }
}

/** A page with a folded corner and a down arrow: save as PDF. */
@Composable
fun PdfIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.22f, h * 0.1f); lineTo(w * 0.62f, h * 0.1f); lineTo(w * 0.8f, h * 0.28f)
            lineTo(w * 0.8f, h * 0.9f); lineTo(w * 0.22f, h * 0.9f); close()
        }
        drawPath(path, color, style = Stroke(sw))
        drawLine(color, Offset(w * 0.5f, h * 0.36f), Offset(w * 0.5f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, h * 0.56f), Offset(w * 0.5f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.62f, h * 0.56f), Offset(w * 0.5f, h * 0.68f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

/** A printer: print. */
@Composable
fun PrintIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(w * 0.1f, h * 0.36f), Size(w * 0.8f, h * 0.38f), CornerRadius(w * 0.08f), style = stroke)
        drawRect(color, Offset(w * 0.28f, h * 0.12f), Size(w * 0.44f, h * 0.24f), style = stroke)
        drawRect(color, Offset(w * 0.28f, h * 0.6f), Size(w * 0.44f, h * 0.28f), style = stroke)
    }
}

/** A window cut in two: split view. */
@Composable
fun SplitIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(w * 0.12f, h * 0.18f), Size(w * 0.76f, h * 0.64f), CornerRadius(w * 0.08f), style = stroke)
        drawLine(color, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.5f, h * 0.82f), strokeWidth = stroke.width)
    }
}
