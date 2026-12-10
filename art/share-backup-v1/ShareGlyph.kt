// Backup of the share icon before the Arcticons one (2026-12-10). From BrowserScreen.kt. Not compiled.

/** The share symbol: three dots joined by two lines. Drawn here, no icon library needed. */
@Composable
private fun ShareGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val top = androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.2f)
        val mid = androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.5f)
        val bottom = androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.8f)
        val stroke = 1.6.dp.toPx()
        drawLine(color, mid, top, strokeWidth = stroke)
        drawLine(color, mid, bottom, strokeWidth = stroke)
        for (p in listOf(top, mid, bottom)) drawCircle(color, radius = w * 0.13f, center = p)
    }
}
