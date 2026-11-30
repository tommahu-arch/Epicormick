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
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    /** The media type without parameters, lower case, or null. */
    val mimeType: String? get() = header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Size in bytes, or -1 if the server did not say. */
    val contentLength: Long get() = header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1

    val contentDisposition: String? get() = header("Content-Disposition")

    fun close() {
        try { stream.close() } catch (_: java.io.IOException) {}
    }
}
