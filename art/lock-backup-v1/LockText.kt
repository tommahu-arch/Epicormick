// Backup of the address bar lock before the Arcticons one (2026-12-11): an emoji, 🔒 or ⚠, with the blocked count.
// From BrowserScreen.kt. Not compiled.

            // The lock (or a warning when the page is not secure): tap for the connection, tracking and certificate.
            if (siteInfo && !typing) {
                Text(
                    text = (if (secure) "🔒" else "⚠") + if (blockedCount > 0) " $blockedCount" else "",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clickable(onClick = onSiteInfo).padding(horizontal = 6.dp, vertical = 8.dp),
                )
            }
