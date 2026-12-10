// Backup of the bookmark star before the Arcticons one (2026-12-10). From BrowserScreen.kt. Not compiled.

/** A five-point star, filled or just its outline. Drawn here so "empty" and "full" are unmistakable. */
@Composable
private fun StarGlyph(filled: Boolean, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val c = center
        val outer = size.minDimension / 2f
        val inner = outer * 0.42f
        val path = androidx.compose.ui.graphics.Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val angle = Math.toRadians(-90.0 + i * 36.0)
            val x = c.x + (r * Math.cos(angle)).toFloat()
            val y = c.y + (r * Math.sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        if (filled) {
            drawPath(path, color)
        } else {
            drawPath(
                path,
                color,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx(),
                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}
