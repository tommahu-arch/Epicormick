/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Site icons. GeckoView has no favicon callback, so after a page has loaded we ask the same site for
 * `/favicon.ico` and, failing that, read the `<link rel="icon">` tags of its home page (https only, same
 * host only, no cookies, small, cached on disk per host). Sites with no usable icon get a letter.
 */
class FaviconStore(private val dir: File, private val scope: CoroutineScope) {
    private val icons = mutableStateMapOf<String, ImageBitmap>()
    private val tried = HashSet<String>()

    /** The icon for [url]'s site, or null. Reads Compose state, so the UI updates when it arrives. */
    fun iconFor(url: String): ImageBitmap? = faviconHost(url)?.let { icons[it] }

    /** Looks up (disk, then network) the icon of the site of [url], once per host per run. */
    fun request(url: String) {
        val host = faviconHost(url) ?: return
        if (!tried.add(host)) return
        scope.launch(Dispatchers.IO) {
            val file = File(dir, host)
            var bitmap = file.takeIf { it.isFile }?.readBytes()?.let(::decode)
            if (bitmap == null) {
                file.delete() // an undecodable leftover
                val bytes = findIcon(host)
                bitmap = bytes?.let(::decode)
                if (bitmap != null && bytes != null) {
                    dir.mkdirs()
                    file.writeBytes(bytes) // only what decodes is kept
                }
            }
            if (bitmap != null) withContext(Dispatchers.Main) { icons[host] = bitmap }
        }
    }

    /** Forgets every icon, on disk too: the cache lists the sites visited. */
    fun clear() {
        icons.clear()
        tried.clear()
        scope.launch(Dispatchers.IO) { dir.listFiles()?.forEach { it.delete() } }
    }

    private fun decode(bytes: ByteArray): ImageBitmap? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

    /**
     * `/favicon.ico` first; if the site has none there (or it redirects away), the best icon its home page
     * declares in a `<link>` tag. Everything stays on the same https host.
     */
    private fun findIcon(host: String): ByteArray? {
        val base = URL("https://$host/")
        fetch(URL(base, "/favicon.ico"), host)?.takeIf { decode(it) != null }?.let { return it }
        val html = fetch(base, host, truncate = true)?.toString(Charsets.UTF_8) ?: return null
        val link = pickIconLink(html.substringBefore("</head>", html), base, host) ?: return null
        return fetch(link, host)
    }

    /** GETs [start], following up to 3 redirects that stay on the same https [host]. */
    private fun fetch(start: URL, host: String, truncate: Boolean = false): ByteArray? {
        var url = start
        repeat(4) {
            try {
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", USER_AGENT)
                try {
                    val code = connection.responseCode
                    if (code in 301..308) {
                        val next = connection.getHeaderField("Location")?.let { URL(url, it) } ?: return null
                        if (next.protocol != "https" || next.host.lowercase() != host) return null
                        url = next
                    } else if (code == 200 && (truncate || connection.contentLength <= MAX_BYTES)) {
                        return connection.inputStream.use { readAtMost(it, truncate) }
                    } else {
                        return null
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (_: java.io.IOException) {
                return null
            }
        }
        return null
    }

    /** Reads the stream; null if it is empty or longer than [MAX_BYTES] (with [truncate], the first [MAX_BYTES]). */
    private fun readAtMost(input: java.io.InputStream, truncate: Boolean): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) return if (truncate) out.toByteArray() else null
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val MAX_BYTES = 256 * 1024
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Tablet) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"
    }
}

/** The host of an https page, safe to use as a file name; null for anything else. */
internal fun faviconHost(url: String): String? {
    val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
    if (uri.scheme != "https") return null
    val host = uri.host?.lowercase() ?: return null
    return host.takeIf { Regex("[a-z0-9.-]{1,253}").matches(it) && !it.startsWith(".") }
}
