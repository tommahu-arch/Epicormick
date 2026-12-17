/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import java.io.InputStream

/**
 * A file the engine has started to fetch, as a stream. Read [stream] off the main thread and always end with
 * [close]. [isPrivate] is true when it came from a private tab.
 */
class DownloadRequest(
    val url: String,
    private val headers: Map<String, String>,
    val stream: InputStream,
    val isPrivate: Boolean,
    /** The HTTP status: 206 when the server answered a range request with the part asked for. */
    val statusCode: Int = 200,
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    /** The media type without parameters, lower case, or null. */
    val mimeType: String? get() = header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Size in bytes, or -1 if the server did not say. */
    val contentLength: Long get() = header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1

    val contentDisposition: String? get() = header("Content-Disposition")

    /** True when the body was encoded in transit (a length then counts the encoded bytes, not the stream's). */
    val isEncoded: Boolean get() = header("Content-Encoding")?.trim()?.lowercase().let { it != null && it != "" && it != "identity" }

    /** The first byte of this body in the whole file: 0 unless the server sent a part (206). -1 if it said nothing usable. */
    val rangeStart: Long get() = if (statusCode == 206) contentRange()?.first ?: -1 else 0

    /** Size of the whole file in bytes, even for a part (from Content-Range), or -1 if unknown. */
    val totalLength: Long get() = if (statusCode == 206) contentRange()?.second ?: -1 else contentLength

    /**
     * What a later range request can be tied to: a strong ETag, else Last-Modified. Null when there is none, or the
     * body is encoded (a range then counts encoded bytes).
     */
    val validator: String? get() {
        if (isEncoded) return null
        val etag = header("ETag")?.trim()
        if (!etag.isNullOrEmpty() && !etag.startsWith("W/")) return etag
        return header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() }
    }

    // "bytes 100-999/1000" gives (100, 1000); the total is -1 for "*".
    private fun contentRange(): Pair<Long, Long>? {
        val value = header("Content-Range")?.trim() ?: return null
        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE).matchEntire(value) ?: return null
        return m.groupValues[1].toLong() to (m.groupValues[3].toLongOrNull() ?: -1)
    }

    fun close() {
        try { stream.close() } catch (_: java.io.IOException) {}
    }
}
