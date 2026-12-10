/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.epicormick.browser.bookmarks.FolderIcon

/** What is drawn behind the speed dial. */
sealed class Backdrop {
    /** The default: a faint tree, drawn like the app icon. */
    data object Tree : Backdrop()
    data object Plain : Backdrop()
    /** A picture the user imported, stored in the backdrop folder. */
    data class Picture(val picture: FolderIcon.Picture) : Backdrop()
}

/**
 * The speed dial backdrop: the tree, nothing, or an imported PNG or SVG picture (kept in [dir], only the one in
 * use). Saved on this device only: neither synced nor in the settings backup.
 */
class DialBackdrop(private val context: Context, private val dir: File, private val backing: SettingsBacking) {
    private val _backdrop = MutableStateFlow(parse(backing.getString(KEY)))
    val backdrop: StateFlow<Backdrop> = _backdrop.asStateFlow()

    fun set(backdrop: Backdrop) {
        backing.put(KEY, when (backdrop) {
            Backdrop.Tree -> null
            Backdrop.Plain -> PLAIN
            is Backdrop.Picture -> backdrop.picture.key
        })
        _backdrop.value = backdrop
        // Only the picture in use is kept.
        val keep = (backdrop as? Backdrop.Picture)?.picture?.fileName
        dir.listFiles()?.filter { it.name != keep }?.forEach { it.delete() }
    }

    /** Imports a PNG or SVG picture (5 MB at most) and shows it. Returns a message if it cannot. */
    suspend fun import(uri: Uri): Result<Unit> =
        Pictures.import(context, uri, dir, MAX_BYTES).map { set(Backdrop.Picture(FolderIcon.Picture(it))) }

    /** The picture drawn with its longer side at most [maxSide] pixels. Call off the main thread. */
    fun load(picture: FolderIcon.Picture, maxSide: Int) = Pictures.load(dir, picture, maxSide)

    private fun parse(value: String?): Backdrop = when (value) {
        null -> Backdrop.Tree
        PLAIN -> Backdrop.Plain
        else -> (FolderIcon.parse(value) as? FolderIcon.Picture)?.let(Backdrop::Picture) ?: Backdrop.Tree
    }

    private companion object {
        const val KEY = "dial_backdrop"
        const val PLAIN = "plain"
        const val MAX_BYTES = 5 * 1024 * 1024
    }
}

val LocalDialBackdrop = staticCompositionLocalOf<DialBackdrop?> { null }

/** Draws the chosen backdrop over [background]. A picture is cropped to fill and darkened so the tiles stay readable. */
@Composable
fun DialBackdropView(background: Color, modifier: Modifier = Modifier) {
    val store = LocalDialBackdrop.current
    val backdrop = store?.backdrop?.collectAsStateWithLifecycle()?.value ?: Backdrop.Tree
    Box(modifier.background(background)) {
        when (backdrop) {
            Backdrop.Plain -> {}
            Backdrop.Tree -> BackdropTree(dark = background.luminance() < 0.5f, modifier = Modifier.fillMaxSize())
            is Backdrop.Picture -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val side = with(LocalDensity.current) { maxOf(maxWidth, maxHeight).toPx() }.toInt().coerceIn(256, 2048)
                val image by produceState<ImageBitmap?>(null, backdrop, side) {
                    value = withContext(Dispatchers.IO) { store?.load(backdrop.picture, side)?.asImageBitmap() }
                }
                image?.let {
                    Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(background.copy(alpha = 0.55f)))
                }
            }
        }
    }
}

/**
 * The app icon's tree of circuit traces (art/make_icon.py, same coordinates), without its outline and frame, very
 * faint, standing at the bottom of the area. As in the icon, the epicormic shoot is the palest green.
 */
@Composable
private fun BackdropTree(dark: Boolean, modifier: Modifier = Modifier) {
    // Pale greens fade more on a light background: a little more of them there.
    Canvas(modifier.graphicsLayer { alpha = if (dark) 0.09f else 0.2f }) {
        // The icon's tree spans about x 190..860, y 170..910 of 1024: fit that to the area, feet on the bottom.
        val scale = minOf(size.width / 760f, size.height * 0.8f / 760f)
        val left = (size.width - 1024f * scale) / 2
        val top = size.height - 930f * scale
        fun p(x: Float, y: Float) = Offset(left + x * scale, top + y * scale)
        for (t in TREE) {
            val color = t.color
            trace(t.points.map { (x, y) -> p(x, y) }, t.width * scale, color)
            if (t.node > 0) {
                val end = p(t.points.last().first, t.points.last().second)
                val r = t.node * scale
                // A ring: the icon's node with its hole.
                drawCircle(color, radius = r * 0.73f, center = end, style = Stroke(width = r * 0.54f))
            }
        }
        for ((x, w, c) in PADS) {
            val tl = p(x - w / 2, 838f)
            drawRoundRect(c, tl, Size(w * scale, 68f * scale), CornerRadius(12f * scale))
        }
    }
}

private fun DrawScope.trace(points: List<Offset>, width: Float, color: Color) {
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (pt in points.drop(1)) lineTo(pt.x, pt.y)
    }
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private class Trace(val color: Color, val width: Float, val points: List<Pair<Float, Float>>, val node: Float)

private val DEEP = Color(0xFF68988C)
private val MID = Color(0xFF7CAB9C)
private val LEAF = Color(0xFF9CC8B0)
private val NEW = Color(0xFFD6ECC4)

// The icon's traces, already lifted by 20 like the icon. Back to front.
private val TREE = listOf(
    Trace(DEEP, 56f, listOf(366f to 860f, 366f to 620f, 220f to 474f, 220f to 414f), 62f),
    Trace(DEEP, 46f, listOf(300f to 554f, 300f to 316f, 254f to 270f), 58f),
    Trace(MID, 56f, listOf(658f to 860f, 658f to 640f, 820f to 478f, 820f to 450f), 62f),
    Trace(MID, 46f, listOf(724f to 574f, 724f to 316f, 770f to 270f), 58f),
    Trace(LEAF, 66f, listOf(512f to 860f, 512f to 400f, 584f to 328f, 584f to 192f), 72f),
    Trace(LEAF, 50f, listOf(512f to 480f, 416f to 384f, 416f to 220f), 60f),
    // The epicormic shoot, low on the old wood.
    Trace(NEW, 46f, listOf(366f to 746f, 260f to 640f, 232f to 640f), 58f),
)
private val PADS = listOf(Triple(366f, 76f, DEEP), Triple(512f, 86f, LEAF), Triple(658f, 76f, MID))
