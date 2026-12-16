/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** The QR code of [text], one cell per module, with the white margin readers expect; null if it is too long. */
fun qrMatrix(text: String): BitMatrix? =
    if (text.isEmpty()) {
        null
    } else {
        try {
            val hints = mutableMapOf<EncodeHintType, Any>(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 4,
            )
            // Only when needed: the plain code is the one every reader understands.
            if (text.any { it.code > 127 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        } catch (e: WriterException) {
            null
        }
    }

/**
 * The QR button: three corner squares and two blocks, few and large enough to read at 24 dp. Our own drawing, on the
 * 48-unit grid of the line icons beside it.
 */
@Composable
fun QrGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = size.width / 48f
        fun square(x: Float, y: Float, side: Float, style: DrawStyle) =
            drawRect(color, Offset(x * unit, y * unit), Size(side * unit, side * unit), style = style)
        val line = Stroke(width = 3.2f * unit, join = StrokeJoin.Round)
        for ((x, y) in listOf(6f to 6f, 28f to 6f, 6f to 28f)) {
            square(x, y, 14f, line)
            square(x + 5f, y + 5f, 4f, Fill)
        }
        square(28f, 28f, 6f, Fill)
        square(36f, 36f, 6f, Fill)
    }
}

/** The page's address as a QR code, for another device to scan. Always black on white, whatever the theme. */
@Composable
fun QrDialog(url: String, onDismiss: () -> Unit) {
    val matrix = remember(url) { qrMatrix(url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (matrix == null) {
                    Text("This address is too long for a QR code.")
                } else {
                    Canvas(
                        Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(Color.White)
                            .semantics { contentDescription = "QR code of the address" },
                    ) {
                        val cell = size.width / matrix.width
                        for (y in 0 until matrix.height) {
                            for (x in 0 until matrix.width) {
                                // A hair over one cell, so that no seams show between neighbours.
                                if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                            }
                        }
                    }
                }
                Text(
                    url,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
    )
}
