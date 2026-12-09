/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PCloudProviderTest {

    /** Enough of pCloud's API: listfolder, createfolderifnotexists, uploadfile (PUT), getfilelink, deletes. */
    private class FakePCloud : Http {
        class Item(val id: Long, val name: String, val parent: Long, val folder: Boolean, var content: ByteArray)

        val items = ArrayList<Item>()
        val hosts = ArrayList<String>()
        var error = 0
        private var next = 1L

        private fun add(name: String, parent: Long, folder: Boolean, content: ByteArray = ByteArray(0)) =
            Item(next++, name, parent, folder, content).also { items += it }

        private fun meta(item: Item) =
            """{"name":${Json.quote(item.name)},"isfolder":${item.folder},"${if (item.folder) "folderid" else "fileid"}":${item.id}}"""

        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
            val uri = URI(url)
            hosts += uri.host
            fun ok(text: String) = HttpAnswer(200, """{"result":0$text}""".toByteArray())
            if (uri.host.startsWith("c")) {
                assertNull("no token to the download server", headers["Authorization"])
                return HttpAnswer(200, items.first { it.id == uri.path.removePrefix("/dl/").toLong() }.content)
            }
            assertEquals("Bearer t0k", headers["Authorization"])
            if (error != 0) return HttpAnswer(200, """{"result":$error,"error":"no"}""".toByteArray())
            val q = uri.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            return when (uri.path) {
                "/listfolder" -> {
                    val id = q.getValue("folderid").toLong()
                    if (id != 0L && items.none { it.id == id && it.folder }) return HttpAnswer(200, """{"result":2005}""".toByteArray())
                    ok(""","metadata":{"contents":[${items.filter { it.parent == id }.joinToString(",") { meta(it) }}]}""")
                }
                "/createfolderifnotexists" -> {
                    val parent = q.getValue("folderid").toLong()
                    val item = items.firstOrNull { it.parent == parent && it.name == q["name"] && it.folder } ?: add(q.getValue("name"), parent, true)
                    ok(""","metadata":${meta(item)}""")
                }
                "/uploadfile" -> {
                    assertEquals("PUT", method)
                    val parent = q.getValue("folderid").toLong()
                    val existing = items.firstOrNull { it.parent == parent && it.name == q["filename"] && !it.folder }
                    if (existing != null) existing.content = body!! else add(q.getValue("filename"), parent, false, body!!)
                    ok("")
                }
                "/getfilelink" -> ok(""","hosts":["c63.pcloud.com","c1.pcloud.com"],"path":"/dl/${q["fileid"]}"""")
                "/deletefile" -> ok("").also { items.removeAll { it.id == q.getValue("fileid").toLong() } }
                else -> error("unexpected ${uri.path}")
            }
        }
    }

    private val cloud = FakePCloud()
    private fun provider() = PCloudProvider(cloud) { PCloudAccess("eapi.pcloud.com", "t0k") }

    @Test fun `files are written, listed, read, replaced and deleted`() {
        assertNull(provider().read("key"))
        assertEquals(emptyList<String>(), provider().list("Bookmarks"))
        assertEquals(0, cloud.items.size) // looking creates nothing

        val bytes = ByteArray(256) { it.toByte() }
        provider().write("key", bytes)
        for (name in listOf("a", "b c", "d")) provider().write("Bookmarks/$name", name.toByteArray())
        assertArrayEquals(bytes, provider().read("key"))
        assertEquals(listOf("a", "b c", "d"), provider().list("Bookmarks"))
        provider().write("Bookmarks/a", "changed".toByteArray())
        assertArrayEquals("changed".toByteArray(), provider().read("Bookmarks/a"))
        assertEquals(6, cloud.items.size) // Epicormick, Bookmarks, four files
        provider().delete("Bookmarks/b c")
        assertEquals(listOf("a", "d"), provider().list("Bookmarks"))
        assertNull(provider().read("key/x"))
        // The token went to the account's API host only.
        assertEquals(setOf("eapi.pcloud.com", "c63.pcloud.com"), cloud.hosts.toSet())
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
        cloud.error = 1000
        assertThrows(IOException::class.java) { provider().read("key") }
        cloud.error = 5000
        assertThrows(IOException::class.java) { provider().write("key", byteArrayOf(1)) }
        cloud.error = 0
        assertThrows(IOException::class.java) { PCloudProvider(cloud) { PCloudAccess("evil.example", "t0k") }.read("key") }
        assertTrue(cloud.hosts.none { it == "evil.example" })
    }

    @Test fun `a sync folder works over it`() {
        val key = SyncCrypto.newDataKey()
        provider().write(SyncFolder.KEY_FILE, byteArrayOf(1))
        SyncFolder(provider(), key, "one").backUp("Phone", false, Snapshot(1, mapOf("a" to "b"), ""), keep = true)
        assertEquals("Phone", SyncFolder(provider(), key, "two").backups().getValue("one").name)
    }

    @Test fun `the sign-in answer`() {
        val r = PCloudAuth.REDIRECT
        assertTrue(PCloudAuth.isRedirect("$r#access_token=x"))
        assertFalse(PCloudAuth.isRedirect("${r}x"))
        assertFalse(PCloudAuth.isRedirect("https://my.pcloud.com/oauth2/authorize?redirect_uri=$r"))

        val good = PCloudAuth.answer("$r#access_token=AbC-1&token_type=bearer&uid=5&state=s1&locationid=2&hostname=eapi.pcloud.com", "s1")
        assertEquals(PCloudAccess("eapi.pcloud.com", "AbC-1"), (good as PCloudAuth.Answer.Granted).access)
        // Wrong state, unknown host, no token, refused.
        for (uri in listOf(
            "$r#access_token=a&state=other&hostname=api.pcloud.com",
            "$r#access_token=a&state=s1&hostname=api.evil.com",
            "$r#state=s1&hostname=api.pcloud.com",
            "$r?error=access_denied&state=s1",
            "$r#error=access_denied&state=s1",
        )) {
            assertTrue(uri, PCloudAuth.answer(uri, "s1") is PCloudAuth.Answer.Refused)
        }
        assertTrue(PCloudAuth.authorizeUrl("s1").startsWith("https://my.pcloud.com/oauth2/authorize?client_id="))
    }

    @Test fun `stored access`() {
        val access = PCloudAccess("api.pcloud.com", "tok")
        assertEquals(access, PCloudAccess.parse(access.serialize()))
        assertNull(PCloudAccess.parse("evil.com\ntok"))
        assertNull(PCloudAccess.parse("api.pcloud.com\nto k"))
        assertNull(PCloudAccess.parse("garbage"))
    }
}
