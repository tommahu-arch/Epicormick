/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.URI
import java.net.URLDecoder

private const val MAX_NAME = 120
private val UNSAFE = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")
private val EXTENDED = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE)
private val PLAIN = Regex("filename\\s*=\\s*(\"([^\"]*)\"|[^;]+)", RegexOption.IGNORE_CASE)

/**
 * The name to save a download under: the server's Content-Disposition filename if there is one, else the last
 * part of the address, made safe for a file system. A name with no extension gets one from the media type
 * ([extensionFor], e.g. "application/pdf" -> "pdf") unless the type is a generic binary.
 */
fun fileNameFor(url: String, contentDisposition: String?, mimeType: String?, extensionFor: (String) -> String? = { null }): String {
    // A server may send a path ("../x"): only the last part is a file name.
    val offered = contentDisposition?.let(::dispositionName)?.substringAfterLast('/')?.substringAfterLast('\\')
    var name = sanitizeFileName(offered?.takeIf { it.isNotBlank() } ?: nameFromUrl(url))
    if (name.isEmpty()) name = "download"
    val mime = mimeType?.lowercase()
    if ('.' !in name.trim('.') && mime != null && mime != "application/octet-stream" && mime != "binary/octet-stream") {
        extensionFor(mime)?.takeIf { it.isNotEmpty() }?.let { name = limit("$name.$it") }
    }
    return name
}

/** Characters a file system dislikes become "_", dots and spaces are trimmed from the ends, the length is capped. */
fun sanitizeFileName(raw: String): String {
    val cleaned = raw.replace(UNSAFE, "_").trim().trim('.').trim()
    return limit(cleaned)
}

private fun limit(name: String): String {
    if (name.length <= MAX_NAME) return name
    val dot = name.lastIndexOf('.')
    return if (dot in 1 until name.length && name.length - dot <= 12) {
        name.substring(0, MAX_NAME - (name.length - dot)) + name.substring(dot)
    } else {
        name.take(MAX_NAME)
    }
}

private fun dispositionName(header: String): String? {
    EXTENDED.find(header)?.let { m ->
        val charset = m.groupValues[1].ifEmpty { "UTF-8" }
        try {
            // filename*=UTF-8''%C3%A9t%C3%A9.pdf: percent-encoded, with no "+" meaning space
            return URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), charset)
        } catch (_: Exception) {
            // fall through to the plain form
        }
    }
    return PLAIN.find(header)?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[1] }.trim().trim('"') }
}

private fun nameFromUrl(url: String): String =
    try {
        URI(url).path.orEmpty().trimEnd('/').substringAfterLast('/')
    } catch (_: Exception) {
        ""
    }
