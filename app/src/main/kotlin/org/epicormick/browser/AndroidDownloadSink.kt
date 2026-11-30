/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.IOException
import java.io.OutputStream

/**
 * Saves downloads either in the public Downloads folder (through MediaStore, so no storage permission is
 * needed) or in a folder the user picked with the system folder picker (through its document tree).
 */
class AndroidDownloadSink(context: Context) : DownloadSink {
    private val context = context.applicationContext
    private val resolver: ContentResolver get() = context.contentResolver

    override fun create(name: String, mimeType: String, folder: String?): SinkFile =
        if (folder == null) inDownloads(name, mimeType) else inFolder(Uri.parse(folder), name, mimeType)

    private fun inDownloads(name: String, mimeType: String): SinkFile {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1) // hidden from other apps until it is complete
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the file in Downloads")
        val out = resolver.openOutputStream(uri) ?: run {
            resolver.delete(uri, null, null)
            throw IOException("Could not open the file in Downloads")
        }
        return object : SinkFile {
            override val output: OutputStream = out
            override val name: String = displayName(uri) ?: name
            override fun commit(): String {
                out.close()
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                return uri.toString()
            }

            override fun abort() {
                try { out.close() } catch (_: IOException) {}
                resolver.delete(uri, null, null)
            }
        }
    }

    private fun inFolder(tree: Uri, name: String, mimeType: String): SinkFile {
        val uri = try {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(resolver, parent, mimeType, name)
        } catch (e: SecurityException) {
            throw IOException("The chosen folder is no longer accessible. Choose it again in Settings.")
        } catch (e: IllegalArgumentException) {
            throw IOException("The chosen folder is not valid. Choose it again in Settings.")
        } ?: throw IOException("Could not create the file in the chosen folder")
        val out = try {
            resolver.openOutputStream(uri)
        } catch (e: java.io.FileNotFoundException) {
            null
        } ?: run {
            deleteDocument(uri)
            throw IOException("Could not open the file in the chosen folder")
        }
        return object : SinkFile {
            override val output: OutputStream = out
            override val name: String = displayName(uri) ?: name
            override fun commit(): String {
                out.close()
                return uri.toString()
            }

            override fun abort() {
                try { out.close() } catch (_: IOException) {}
                deleteDocument(uri)
            }
        }
    }

    override fun delete(uri: String): Boolean {
        val parsed = Uri.parse(uri)
        return try {
            if (DocumentsContract.isDocumentUri(context, parsed)) deleteDocument(parsed) else resolver.delete(parsed, null, null) > 0
        } catch (_: SecurityException) {
            false
        }
    }

    private fun deleteDocument(uri: Uri): Boolean =
        try { DocumentsContract.deleteDocument(resolver, uri) } catch (_: Exception) { false }

    /** The name the provider really gave the file (it may have added "(1)" or an extension). */
    private fun displayName(uri: Uri): String? =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
}
