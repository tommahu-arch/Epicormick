/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.caverock.androidsvg.RenderOptions
import com.caverock.androidsvg.SVG
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.epicormick.browser.bookmarks.FolderIcon

/** PNG and SVG pictures the user imports (folder icons, the speed dial backdrop): reading, storing, drawing. */
object Pictures {
    /**
     * Copies the picture at [uri] into [dir] under its SHA-256 and kind ([FolderIcon.pictureName]), if it is a
     * picture Android decodes or an SVG, and at most [maxBytes]. Returns the stored file name, or a message.
     */
    suspend fun import(context: Context, uri: Uri, dir: File, maxBytes: Int): Result<String> = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { readAtMost(it, maxBytes) }
                ?: return@withContext Result.failure(IOException("The file could not be read, or is larger than ${maxBytes / (1024 * 1024)} MB."))
            // Only what can be drawn is kept: a picture Android decodes, else an SVG.
            val svg = when {
                decode(bytes, 64) != null -> false
                runCatching { renderSvg(bytes, 64, 64) }.getOrNull() != null -> true
                else -> return@withContext Result.failure(IOException("Not a PNG or SVG picture that can be shown."))
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val name = FolderIcon.pictureName(hash, svg) ?: return@withContext Result.failure(IOException("Could not name the picture."))
            dir.mkdirs()
            val file = File(dir, name)
            if (!file.exists()) {
                val tmp = File(dir, "$name.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) { tmp.delete(); throw IOException("Could not save the picture.") }
            }
            Result.success(name)
        } catch (e: IOException) {
            Result.failure(e)
        } catch (_: SecurityException) {
            Result.failure(IOException("The file could not be read."))
        }
    }

    /** A stored picture drawn with its longer side at most [maxSide] pixels, or null. Call off the main thread. */
    fun load(dir: File, picture: FolderIcon.Picture, maxSide: Int): Bitmap? {
        val file = File(dir, picture.fileName)
        if (!file.isFile) return null
        val bytes = file.readBytes()
        return runCatching {
            if (picture.isSvg) {
                val aspect = svgAspect(bytes) ?: 1f
                if (aspect >= 1f) renderSvg(bytes, maxSide, (maxSide / aspect).toInt()) else renderSvg(bytes, (maxSide * aspect).toInt(), maxSide)
            } else {
                decode(bytes, maxSide)
            }
        }.getOrNull()
    }

    /** Decodes, scaled down while decoding so the longer side is about [maxSide] (never below it unless the picture is). */
    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Draws an SVG into a [width] x [height] bitmap, its proportions kept and centred. */
    fun renderSvg(bytes: ByteArray, width: Int, height: Int): Bitmap? {
        val svg = parseSvg(bytes)
        val bitmap = createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
        svg.renderToCanvas(Canvas(bitmap), RenderOptions().viewPort(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()))
        return bitmap
    }

    /** The picture scaled to fit a [px] square, centred, its proportions kept. */
    fun fitSquare(source: Bitmap, px: Int): Bitmap {
        val scale = px.toFloat() / maxOf(source.width, source.height)
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        val out = createBitmap(px, px)
        Canvas(out).drawBitmap(source.scale(w, h), ((px - w) / 2).toFloat(), ((px - h) / 2).toFloat(), null)
        return out
    }

    private fun parseSvg(bytes: ByteArray): SVG {
        val svg = SVG.getFromInputStream(bytes.inputStream())
        // Without a viewBox an SVG cannot be scaled: give it one from its own size.
        if (svg.documentViewBox == null && svg.documentWidth > 0 && svg.documentHeight > 0) {
            svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
        }
        return svg
    }

    /** Width over height of an SVG, or null if it does not say. */
    private fun svgAspect(bytes: ByteArray): Float? {
        val box = parseSvg(bytes).documentViewBox ?: return null
        return if (box.width() > 0 && box.height() > 0) box.width() / box.height() else null
    }

    /** The whole stream, or null if it is longer than [max] bytes. */
    private fun readAtMost(input: InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) return null
            out.write(buffer, 0, n)
        }
    }
}
