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
import androidx.compose.ui.graphics.drawscope.rotate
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

// The tab tree's long-press menu. A branch is drawn as a small parent node with an elbow to a child.

private fun androidx.compose.ui.graphics.drawscope.DrawScope.node(color: androidx.compose.ui.graphics.Color, x: Float, y: Float, side: Float, filled: Boolean) {
    val w = size.width
    val sw = 1.8.dp.toPx()
    if (filled) drawRoundRect(color, Offset(w * x, w * y), Size(w * side, w * side), CornerRadius(w * 0.05f))
    else drawRoundRect(color, Offset(w * x, w * y), Size(w * side, w * side), CornerRadius(w * 0.05f), style = Stroke(sw))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.line(color: androidx.compose.ui.graphics.Color, x1: Float, y1: Float, x2: Float, y2: Float) {
    val w = size.width
    drawLine(color, Offset(w * x1, w * y1), Offset(w * x2, w * y2), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.cross(color: androidx.compose.ui.graphics.Color, cx: Float, cy: Float, r: Float) {
    line(color, cx - r, cy - r, cx + r, cy + r)
    line(color, cx - r, cy + r, cx + r, cy - r)
}

/** A parent node with an elbow down to a plus: a new child tab. */
@Composable
fun NewChildIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        node(color, 0.12f, 0.12f, 0.26f, filled = false)
        line(color, 0.25f, 0.38f, 0.25f, 0.72f)
        line(color, 0.25f, 0.72f, 0.5f, 0.72f)
        line(color, 0.72f, 0.56f, 0.72f, 0.88f)
        line(color, 0.56f, 0.72f, 0.88f, 0.72f)
    }
}

/** A tab with a cross: close this tab. */
@Composable
fun CloseTabIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        drawRoundRect(color, Offset(w * 0.12f, w * 0.22f), Size(w * 0.76f, w * 0.56f), CornerRadius(w * 0.1f), style = Stroke(1.8.dp.toPx()))
        cross(color, 0.5f, 0.5f, 0.12f)
    }
}

/** A parent node with an elbow to a cross: close the branch. */
@Composable
fun CloseBranchIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        node(color, 0.12f, 0.12f, 0.26f, filled = false)
        line(color, 0.25f, 0.38f, 0.25f, 0.72f)
        line(color, 0.25f, 0.72f, 0.5f, 0.72f)
        cross(color, 0.72f, 0.72f, 0.13f)
    }
}

/** A stem with one kept (filled) branch and one crossed out: close all other branches. */
@Composable
fun CloseOtherBranchesIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        line(color, 0.18f, 0.14f, 0.18f, 0.74f)
        line(color, 0.18f, 0.3f, 0.4f, 0.3f)
        node(color, 0.44f, 0.17f, 0.26f, filled = true)
        line(color, 0.18f, 0.74f, 0.4f, 0.74f)
        cross(color, 0.62f, 0.74f, 0.13f)
    }
}

/** One kept (filled) tab above a crossed-out one: close all other tabs. */
@Composable
fun CloseOtherTabsIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        drawRoundRect(color, Offset(w * 0.14f, w * 0.12f), Size(w * 0.72f, w * 0.3f), CornerRadius(w * 0.08f))
        drawRoundRect(color, Offset(w * 0.14f, w * 0.56f), Size(w * 0.72f, w * 0.32f), CornerRadius(w * 0.08f), style = Stroke(1.8.dp.toPx()))
        cross(color, 0.5f, 0.72f, 0.08f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.padlock(color: androidx.compose.ui.graphics.Color, left: Float, right: Float, open: Boolean) {
    val w = size.width
    val sw = 1.8.dp.toPx()
    val bodyTop = 0.46f
    drawRoundRect(color, Offset(w * left, w * bodyTop), Size(w * (right - left), w * 0.4f), CornerRadius(w * 0.06f))
    val shackleW = (right - left) * 0.62f
    val cx = (left + right) / 2 + if (open) (right - left) * 0.3f else 0f
    val top = if (open) 0.1f else 0.16f
    drawArc(
        color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
        topLeft = Offset(w * (cx - shackleW / 2), w * top), size = Size(w * shackleW, w * shackleW), style = Stroke(sw),
    )
    val legTop = top + shackleW / 2
    line(color, cx + shackleW / 2, legTop, cx + shackleW / 2, bodyTop)
    // An open shackle has its left leg out of the body.
    line(color, cx - shackleW / 2, legTop, cx - shackleW / 2, if (open) legTop + 0.06f else bodyTop)
}

/** A padlock, closed or [open]: lock or unlock the tab. */
@Composable
fun LockIcon(open: Boolean, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) { padlock(color, 0.24f, 0.76f, open) }
}

/** A stem with two branches beside a padlock: lock or unlock the whole branch. */
@Composable
fun LockBranchIcon(open: Boolean, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        line(color, 0.12f, 0.16f, 0.12f, 0.78f)
        line(color, 0.12f, 0.4f, 0.3f, 0.4f)
        line(color, 0.12f, 0.78f, 0.3f, 0.78f)
        padlock(color, 0.42f, 0.88f, open)
    }
}

/** An open book: reader view. */
@Composable
fun ReaderIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        // Two pages meeting at the spine, a little lower in the middle.
        val left = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, w * 0.28f)
            quadraticTo(w * 0.32f, w * 0.18f, w * 0.1f, w * 0.22f)
            lineTo(w * 0.1f, w * 0.78f)
            quadraticTo(w * 0.32f, w * 0.74f, w * 0.5f, w * 0.84f)
            close()
        }
        val right = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, w * 0.28f)
            quadraticTo(w * 0.68f, w * 0.18f, w * 0.9f, w * 0.22f)
            lineTo(w * 0.9f, w * 0.78f)
            quadraticTo(w * 0.68f, w * 0.74f, w * 0.5f, w * 0.84f)
            close()
        }
        drawPath(left, color, style = stroke)
        drawPath(right, color, style = stroke)
    }
}

/** Two chain links: copy the page's address (two stacked pages, [CopyIcon], are for duplicating a tab). */
@Composable
fun LinkIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.8.dp.toPx())
        val linkHeight = h * 0.3f
        rotate(-45f, center) {
            drawRoundRect(color, Offset(w * 0.06f, (h - linkHeight) / 2), Size(w * 0.5f, linkHeight), CornerRadius(linkHeight / 2), stroke)
            drawRoundRect(color, Offset(w * 0.44f, (h - linkHeight) / 2), Size(w * 0.5f, linkHeight), CornerRadius(linkHeight / 2), stroke)
        }
    }
}

/** Two footprints, one ahead of the other: "Cover your tracks". */
@Composable
fun FootprintsIcon(modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(1.6.dp.toPx())
        // Each print: a sole (outlined oval) and a filled heel below it.
        fun print(x: Float, y: Float) {
            drawOval(color, Offset(w * x, h * y), Size(w * 0.26f, h * 0.34f), style = stroke)
            drawOval(color, Offset(w * (x + 0.04f), h * (y + 0.4f)), Size(w * 0.18f, h * 0.16f))
        }
        print(0.12f, 0.3f)
        print(0.58f, 0.06f)
    }
}

/** Two panes with arrows pointing at each other's place: swap the panes of a split view. */
@Composable
fun SwapPanesIcon(landscape: Boolean, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        rotate(if (landscape) 0f else 90f, center) {
            // Left-to-right arrow above, right-to-left below.
            line(color, 0.18f, 0.36f, 0.82f, 0.36f)
            line(color, 0.66f, 0.22f, 0.82f, 0.36f)
            line(color, 0.66f, 0.5f, 0.82f, 0.36f)
            line(color, 0.82f, 0.64f, 0.18f, 0.64f)
            line(color, 0.34f, 0.5f, 0.18f, 0.64f)
            line(color, 0.34f, 0.78f, 0.18f, 0.64f)
        }
    }
}

/** A frame divided in two equal halves: give both panes the same size. */
@Composable
fun EqualSplitIcon(landscape: Boolean, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(MenuIconSize)) {
        val w = size.width
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(w * 0.12f, w * 0.2f), Size(w * 0.76f, w * 0.6f), CornerRadius(w * 0.06f), stroke)
        if (landscape) line(color, 0.5f, 0.2f, 0.5f, 0.8f) else line(color, 0.12f, 0.5f, 0.88f, 0.5f)
    }
}
