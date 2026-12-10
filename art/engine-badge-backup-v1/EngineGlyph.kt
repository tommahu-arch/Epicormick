// Backup of the search engine badge before the Arcticons icons (2026-12-10): the engine's favicon, fetched
// at run time, or a coloured disc with its initial. From BrowserScreen.kt. Not compiled.

/**
 * The engine's own icon, fetched from its site like any favicon: the logo is not ours to ship. Until it is there
 * (or offline), a round badge with the engine's initial.
 */
@Composable
private fun EngineGlyph(engine: SearchEngine, favicons: FaviconStore) {
    // The same request for every user of an engine, so it is fine from a private tab too.
    LaunchedEffect(engine) { favicons.request(engine.homeUrl) }
    favicons.iconFor(engine.homeUrl)?.let { icon ->
        Image(bitmap = icon, contentDescription = engine.label, modifier = Modifier.size(24.dp))
        return
    }
    val color = when (engine) {
        SearchEngine.Google -> Color(0xFF668BA6)
        SearchEngine.DuckDuckGo -> Color(0xFFAC5E5E)
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(24.dp).background(color, CircleShape)) {
        Text(engine.label.first().toString(), color = Color(0xFFE9F1F2), style = MaterialTheme.typography.labelLarge)
    }
}
