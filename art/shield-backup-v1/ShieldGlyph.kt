// Backup of the address bar shield before the Arcticons shield (2026-12-10).
// Taken from app/src/main/kotlin/org/epicormick/browser/BrowserScreen.kt, lines 1507-1566. Not compiled.

/**
 * A shield drawn as a line icon, the same stroke as the eye beside it: uBlock Origin's button.
 * Drawn here, no icon library needed.
 */
@Composable
private fun ShieldGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, count: String = "") {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, h * 0.08f)
            lineTo(w * 0.86f, h * 0.22f)
            lineTo(w * 0.86f, h * 0.5f)
            cubicTo(w * 0.86f, h * 0.72f, w * 0.68f, h * 0.86f, w * 0.5f, h * 0.93f)
            cubicTo(w * 0.32f, h * 0.86f, w * 0.14f, h * 0.72f, w * 0.14f, h * 0.5f)
            lineTo(w * 0.14f, h * 0.22f)
            close()
        }
        drawPath(
            path,
            color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = w * 0.08f,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
        // The count of blocked requests, inside the shield. Sized in dp, not sp, so a large system
        // font cannot push it over the outline; shrunk until it fits the inner width.
        if (count.isNotEmpty()) {
            val room = w * 0.56f
            var px = h * 0.40f
            var layout = measurer.measure(count, shieldCountStyle(color, px.toSp()))
            while (layout.size.width > room && px > h * 0.2f) {
                px *= 0.9f
                layout = measurer.measure(count, shieldCountStyle(color, px.toSp()))
            }
            drawText(
                layout,
                topLeft = androidx.compose.ui.geometry.Offset(
                    (w - layout.size.width) / 2f,
                    h * 0.49f - layout.size.height / 2f,
                ),
            )
        }
    }
}

private fun shieldCountStyle(color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.TextUnit) =
    androidx.compose.ui.text.TextStyle(
        color = color,
        fontSize = size,
        lineHeight = size,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
        ),
    )
