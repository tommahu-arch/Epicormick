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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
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
    /** The default: a faint circuit tree. */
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
            Backdrop.Tree -> BackdropTree(dark = background.luminance() < 0.5f, background = background, modifier = Modifier.fillMaxSize())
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
 * A grown tree (art/backdrop_tree.py, space colonization, fixed seed; data in [BackdropTreeData]): a trunk rising
 * from the bottom into an elliptic crown, thin traces, a ring at some twig ends, a pale epicormic shoot low on the
 * trunk. Stretched to fill the whole area; widths and rings follow the smaller scale so they stay thin.
 */
@Composable
private fun BackdropTree(dark: Boolean, background: Color, modifier: Modifier = Modifier) {
    // Thin lines fade more on a light background: a little more of them there.
    Canvas(modifier.graphicsLayer { alpha = if (dark) 0.26f else 0.38f }) {
        val t = BackdropTreeData
        val sx = size.width / t.WIDTH
        val sy = size.height / t.HEIGHT
        val k = minOf(sx, sy) * 0.5f
        val minWidth = 1.2f
        for (i in 0 until t.count) {
            val p = t.parent(i)
            if (p < 0) continue
            drawLine(
                TREE_COLORS[t.flags(i) and 3],
                Offset(t.x(p) * sx, t.y(p) * sy),
                Offset(t.x(i) * sx, t.y(i) * sy),
                strokeWidth = maxOf(minWidth, t.width(i) / 10f * k),
                cap = StrokeCap.Round,
            )
        }
        // Rings over the line ends, filled with the background so the line stops at the ring.
        val r = 6f * k * 2
        val ring = Stroke(width = maxOf(minWidth, 1.6f * k * 2))
        for (i in 0 until t.count) {
            if (t.flags(i) and 4 == 0) continue
            val c = Offset(t.x(i) * sx, t.y(i) * sy)
            drawCircle(background, radius = r, center = c)
            drawCircle(TREE_COLORS[t.flags(i) and 3], radius = r, center = c, style = ring)
        }
    }
}

// Light at the centre, deeper outside; the last one is the shoot. The icon's greens.
private val TREE_COLORS = listOf(Color(0xFF9CC8B0), Color(0xFF7CAB9C), Color(0xFF68988C), Color(0xFFD6ECC4))
