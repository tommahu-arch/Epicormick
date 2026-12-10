// Backup of the reader view icon before the Arcticons one (2026-12-10). From MenuIcons.kt. Not compiled.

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
