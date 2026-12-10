// Backup of the copy-address icon before the Arcticons one (2026-12-10). From MenuIcons.kt. Not compiled.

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
