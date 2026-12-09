/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DriveProviderTest {

    /** Enough of the Drive API: listing by parent (two per page), creating, uploading, downloading, deleting. */
    private class FakeDrive : Http {
        class File(val id: String, val name: String, val parent: String, val folder: Boolean, var content: ByteArray)

        val files = ArrayList<File>()
        var refuse = 0
        private var next = 0

        private fun add(name: String, parent: String, folder: Boolean, content: ByteArray = ByteArray(0)) =
            File("id${next++}", name, parent, folder, content).also { files += it }

        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
            assertEquals("Bearer token", headers["Authorization"])
            if (refuse != 0) return HttpAnswer(refuse, ByteArray(0))
            val uri = URI(url)
            val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }
                .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            val upload = uri.path.startsWith("/upload/")
            val id = uri.path.substringAfter("/files").removePrefix("/")
            fun json(text: String) = HttpAnswer(200, text.toByteArray())
            return when {
                method == "GET" && id.isEmpty() -> {
                    val q = query.getValue("q")
                    val parent = q.substringAfter('\'').substringBefore('\'')
                    val named = q.substringAfter("name = '", "").substringBefore('\'')
                    val all = files.filter { it.parent == parent && (named.isEmpty() || it.name == named) }
                    val from = query["pageToken"]?.toInt() ?: 0
                    val page = all.drop(from).take(2).joinToString(",") {
                        val mime = if (it.folder) "application/vnd.google-apps.folder" else "application/octet-stream"
                        """{"id":"${it.id}","name":${Json.quote(it.name)},"mimeType":"$mime"}"""
                    }
                    val more = if (from + 2 < all.size) ""","nextPageToken":"${from + 2}"""" else ""
                    json("""{"files":[$page]$more}""")
                }
                method == "GET" -> HttpAnswer(200, files.first { it.id == id }.content)
                method == "DELETE" -> HttpAnswer(204, ByteArray(0)).also { files.removeAll { f -> f.id == id } }
                upload && query["uploadType"] == "media" -> {
                    assertEquals("PATCH", headers["X-HTTP-Method-Override"])
                    files.first { it.id == id }.content = body!!
                    json("{}")
                }
                else -> {
                    val text = String(body!!, Charsets.ISO_8859_1)
                    val metadata = if (upload) text.substringAfter("\r\n\r\n").substringBefore("\r\n--") else text
                    val map = Json.parse(metadata) as Map<*, *>
                    val content = if (!upload) ByteArray(0) else
                        text.substringAfter("octet-stream\r\n\r\n").substringBeforeLast("\r\n--").toByteArray(Charsets.ISO_8859_1)
                    val file = add(map["name"] as String, (map["parents"] as List<*>)[0] as String, !upload, content)
                    json("""{"id":"${file.id}"}""")
                }
            }
        }
    }

    private val drive = FakeDrive()
    private fun provider() = DriveProvider(drive) { "token" }

    @Test fun `files are written, listed, read, replaced and deleted`() {
        assertNull(provider().read("key"))
        assertEquals(emptyList<String>(), provider().list("Bookmarks"))
        assertEquals(0, drive.files.size) // looking creates nothing

        val bytes = ByteArray(256) { it.toByte() }
        provider().write("key", bytes)
        for (name in listOf("a", "b", "c")) provider().write("Bookmarks/$name", name.toByteArray())
        assertArrayEquals(bytes, provider().read("key"))
        assertEquals(listOf("a", "b", "c"), provider().list("Bookmarks"))
        provider().write("Bookmarks/a", "changed".toByteArray())
        assertArrayEquals("changed".toByteArray(), provider().read("Bookmarks/a"))
        // One Epicormick folder, one Bookmarks folder, four files.
        assertEquals(6, drive.files.size)
        provider().delete("Bookmarks/b")
        assertEquals(listOf("a", "c"), provider().list("Bookmarks"))
    }

    @Test fun `one provider sees what it has just written`() {
        val one = provider()
        assertNull(one.read("key"))
        one.write("key", byteArrayOf(1))
        assertArrayEquals(byteArrayOf(1), one.read("key"))
        one.write("Devices/x", byteArrayOf(2))
        assertEquals(listOf("x"), one.list("Devices"))
    }

    @Test fun `errors are reported as unreachable`() {
        drive.refuse = 401
        assertThrows(IOException::class.java) { provider().read("key") }
        drive.refuse = 500
        assertThrows(IOException::class.java) { provider().write("key", byteArrayOf(1)) }
    }

    @Test fun `a sync folder works over it`() {
        val key = SyncCrypto.newDataKey()
        provider().write(SyncFolder.KEY_FILE, byteArrayOf(1))
        val one = SyncFolder(provider(), key, "one")
        one.backUp("Phone", false, Snapshot(1, mapOf("a" to "b"), ""), keep = true)
        assertEquals("Phone", SyncFolder(provider(), key, "two").backups().getValue("one").name)
    }

    @Test fun `json strings and damage`() {
        assertEquals(mapOf("a" to listOf("é\n\"", true, null, 2.0)), Json.parse("""{ "a" : ["é\n\"", true, null, 2] }"""))
        for (bad in listOf("", "{", "{\"a\":}", "[1,]", "{} x", "\"unfinished")) {
            assertThrows(bad, IOException::class.java) { Json.parse(bad) }
        }
    }
}
