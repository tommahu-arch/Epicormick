/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class HttpAnswer(val code: Int, val body: ByteArray)

/** One HTTPS request. Replaced in tests. */
fun interface Http {
    fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer
}

/** [Http] over the platform's own client. */
class UrlHttp : Http {
    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            val out = java.io.ByteArrayOutputStream()
            stream?.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("The answer is too large")
                }
            }
            return HttpAnswer(code, out.toByteArray())
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val MAX_BYTES = 32 * 1024 * 1024
    }
}

/**
 * The `Epicormick` folder of a Google Drive, through the Drive API (v3). With the `drive.file` permission the
 * app sees only what it created itself. [token] gives an access token.
 *
 * Drive allows several files of one name (two devices creating a folder at once), so the oldest is always the
 * one used. What was listed is remembered until a change: make a new provider for each sync.
 */
class DriveProvider(private val http: Http, private val token: () -> String) : SyncProvider {
    private class Entry(val id: String, val name: String, val folder: Boolean)

    private val listed = HashMap<String, List<Entry>>()
    private val accessToken by lazy { token() }

    override fun list(folder: String): List<String> {
        val entry = find(folder)?.takeIf { it.folder } ?: return emptyList()
        return children(entry.id).filter { !it.folder }.map { it.name }.distinct()
    }

    override fun read(path: String): ByteArray? {
        val entry = find(path)?.takeIf { !it.folder } ?: return null
        return send("GET", "$FILES/${entry.id}?alt=media").body
    }

    override fun write(path: String, content: ByteArray) {
        val names = path.split('/')
        var parent = root() ?: createFolder(TOP, ROOT)
        for (name in names.dropLast(1)) {
            val id = parent.id
            parent = children(id).firstOrNull { it.folder && it.name == name } ?: createFolder(id, name)
        }
        val existing = children(parent.id).firstOrNull { !it.folder && it.name == names.last() }
        if (existing != null) {
            send(
                "POST", "$UPLOAD/${existing.id}?uploadType=media",
                mapOf("X-HTTP-Method-Override" to "PATCH", "Content-Type" to BINARY), content,
            )
        } else {
            val boundary = "epicormick-" + UUID.randomUUID()
            val metadata = """{"name":${Json.quote(names.last())},"parents":[${Json.quote(parent.id)}]}"""
            val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
                "--$boundary\r\nContent-Type: $BINARY\r\n\r\n"
            val body = head.toByteArray() + content + "\r\n--$boundary--".toByteArray()
            send("POST", "$UPLOAD?uploadType=multipart", mapOf("Content-Type" to "multipart/related; boundary=$boundary"), body)
            listed.remove(parent.id)
        }
    }

    override fun delete(path: String) {
        val entry = find(path) ?: return
        send("DELETE", "$FILES/${entry.id}")
        listed.clear()
    }

    private fun root(): Entry? = children(TOP).firstOrNull { it.folder && it.name == ROOT }

    private fun find(path: String): Entry? {
        var entry = root() ?: return null
        for (name in path.split('/')) entry = children(entry.id).firstOrNull { it.name == name } ?: return null
        return entry
    }

    private fun createFolder(parent: String, name: String): Entry {
        val metadata = """{"name":${Json.quote(name)},"mimeType":"$FOLDER","parents":[${Json.quote(parent)}]}"""
        val answer = send("POST", "$FILES?fields=id", mapOf("Content-Type" to "application/json"), metadata.toByteArray())
        val id = (json(answer)["id"] as? String)?.takeIf(::isId) ?: throw IOException("Unexpected answer from Google Drive")
        listed.remove(parent)
        return Entry(id, name, true)
    }

    private fun children(parent: String): List<Entry> = listed.getOrPut(parent) {
        val entries = ArrayList<Entry>()
        var page: String? = null
        do {
            // At the top only the one folder is of interest.
            val named = if (parent == TOP) " and name = '$ROOT'" else ""
            val url = "$FILES?q=" + encode("'$parent' in parents and trashed = false$named") +
                "&orderBy=createdTime&pageSize=1000&spaces=drive&fields=" + encode("nextPageToken,files(id,name,mimeType)") +
                (page?.let { "&pageToken=" + encode(it) } ?: "")
            val answer = json(send("GET", url))
            for (file in answer["files"] as? List<*> ?: throw IOException("Unexpected answer from Google Drive")) {
                val map = file as? Map<*, *> ?: continue
                val id = (map["id"] as? String)?.takeIf(::isId) ?: continue
                val name = map["name"] as? String ?: continue
                entries += Entry(id, name, map["mimeType"] == FOLDER)
            }
            page = answer["nextPageToken"] as? String
        } while (page != null)
        entries
    }

    private fun send(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): HttpAnswer {
        val answer = http.send(method, url, headers + ("Authorization" to "Bearer $accessToken"), body)
        if (answer.code in 200..299) return answer
        throw IOException(
            when (answer.code) {
                401, 403 -> "Google Drive refused access (${answer.code}). Turn sync off and on to sign in again."
                else -> "Google Drive answered with error ${answer.code}"
            },
        )
    }

    private fun json(answer: HttpAnswer): Map<*, *> =
        Json.parse(String(answer.body, Charsets.UTF_8)) as? Map<*, *> ?: throw IOException("Unexpected answer from Google Drive")

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Ids go into addresses and queries: accept nothing that could change their meaning. */
    private fun isId(id: String) = id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private companion object {
        const val TOP = "root"
        const val ROOT = "Epicormick"
        const val FILES = "https://www.googleapis.com/drive/v3/files"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        const val FOLDER = "application/vnd.google-apps.folder"
        const val BINARY = "application/octet-stream"
    }
}
