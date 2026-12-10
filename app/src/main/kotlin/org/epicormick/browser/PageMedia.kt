/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.Base64

/** A data: address taken apart: its media type (lower case) and its bytes. */
class DataUrl(val mimeType: String, val bytes: ByteArray)

/** Reads "data:[type][;base64],payload"; null if [url] is not a data: address, cannot be decoded or is empty. */
fun parseDataUrl(url: String): DataUrl? {
    if (!url.startsWith("data:", ignoreCase = true)) return null
    val comma = url.indexOf(',')
    if (comma < 0) return null
    val meta = url.substring(5, comma).split(';')
    val mime = meta.first().trim().lowercase().ifEmpty { "text/plain" }
    val payload = url.substring(comma + 1)
    val bytes = try {
        if (meta.drop(1).any { it.trim().equals("base64", ignoreCase = true) }) {
            Base64.getMimeDecoder().decode(java.net.URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8"))
        } else {
            java.net.URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8").toByteArray()
        }
    } catch (_: IllegalArgumentException) {
        return null
    }
    // The decoder skips characters it does not know, so nonsense comes out empty.
    return if (bytes.isEmpty()) null else DataUrl(mime, bytes)
}

/** A file extension for a picture: from its media type, else from its address, else "img". */
fun imageExtension(mimeType: String?, url: String): String {
    when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "image/png" -> return "png"
        "image/jpeg", "image/jpg" -> return "jpg"
        "image/gif" -> return "gif"
        "image/webp" -> return "webp"
        "image/svg+xml" -> return "svg"
        "image/avif" -> return "avif"
        "image/bmp" -> return "bmp"
    }
    val last = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
    val ext = last.substringAfterLast('.', "").lowercase()
    return ext.takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) } ?: "img"
}

/** The largest picture fetched for copying or sharing. */
private const val MAX_SHARED_BYTES = 30L * 1024 * 1024

/**
 * Gets the picture at [src] into the app's cache (fetched through the engine with the page's cookies, or decoded
 * from a data: address), then gives [onReady] a content address other apps may read and its media type. Only
 * the newest such file is kept. Failures are shown as a toast.
 */
fun fetchSharedImage(
    context: Context,
    downloader: Downloader,
    src: String,
    private: Boolean,
    referrer: String?,
    onReady: (android.net.Uri, String) -> Unit,
) {
    val dir = File(context.cacheDir, "shared")
    dir.listFiles()?.forEach { it.delete() }
    dir.mkdirs()
    fun ready(file: File, mime: String?) {
        val type = mime?.takeIf { it.startsWith("image/") } ?: "image/*"
        val uri = FileProvider.getUriForFile(context, context.packageName + ".shared", file)
        onReady(uri, type)
    }
    val data = parseDataUrl(src)
    if (data != null) {
        try {
            val file = File(dir, "image." + imageExtension(data.mimeType, ""))
            file.writeBytes(data.bytes)
            ready(file, data.mimeType)
        } catch (_: IOException) {
            Toast.makeText(context, "Could not keep the picture", Toast.LENGTH_SHORT).show()
        }
        return
    }
    val temp = File(dir, "download")
    downloader.fetchToFile(src, private, referrer, temp, MAX_SHARED_BYTES) { result ->
        result.onSuccess { mime ->
            val file = File(dir, "image." + imageExtension(mime, src))
            if (temp.renameTo(file)) ready(file, mime) else ready(temp, mime)
        }.onFailure { error ->
            Toast.makeText(context, "Could not get the picture (${error.message ?: "error"})", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Puts the picture itself on the clipboard (apps that accept pictures can paste it). */
fun copyImage(context: Context, uri: android.net.Uri) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "picture", uri))
    // Android 13 and later show their own confirmation.
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Picture copied", Toast.LENGTH_SHORT).show()
}

/** Offers the picture itself to other apps. */
fun shareImage(context: Context, uri: android.net.Uri, mimeType: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("", uri)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
