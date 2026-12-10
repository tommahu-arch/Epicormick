// Backup of the private tabs ghost before the Arcticons one (2026-12-10). From BrowserScreen.kt. Not compiled.

/** A ghost: the private tabs button. Drawn here, no icon library needed. */
@Composable
private fun GhostGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(
        modifier.graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen),
    ) {
        val w = size.width
        val h = size.height
        val body = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.14f, h * 0.45f)
            arcTo(androidx.compose.ui.geometry.Rect(w * 0.14f, h * 0.06f, w * 0.86f, h * 0.84f), 180f, 180f, false)
            lineTo(w * 0.86f, h * 0.94f)
            lineTo(w * 0.70f, h * 0.82f)
            lineTo(w * 0.50f, h * 0.94f)
            lineTo(w * 0.30f, h * 0.82f)
            lineTo(w * 0.14f, h * 0.94f)
            close()
        }
        drawPath(body, color)
        // Eyes cut out of the body.
        for (x in listOf(0.38f, 0.62f)) {
            drawCircle(
                androidx.compose.ui.graphics.Color.Transparent,
                radius = w * 0.07f,
                center = androidx.compose.ui.geometry.Offset(w * x, h * 0.40f),
                blendMode = androidx.compose.ui.graphics.BlendMode.Clear,
            )
        }
    }
}
