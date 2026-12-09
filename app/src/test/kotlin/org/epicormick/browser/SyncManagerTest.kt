/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.epicormick.browser.sync.Argon2Cost
import org.epicormick.browser.sync.Snapshot
import org.epicormick.browser.sync.SyncProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SyncManagerTest {

    private class Memory : SyncProvider {
        val files = HashMap<String, ByteArray>()
        var offline = false
        private fun check() { if (offline) throw IOException("offline") }
        override fun list(folder: String): List<String> { check(); return files.keys.filter { it.startsWith("$folder/") }.map { it.substringAfter('/') } }
        override fun read(path: String): ByteArray? { check(); return files[path] }
        override fun write(path: String, content: ByteArray) { check(); files[path] = content }
        override fun delete(path: String) { files.remove(path) }
    }

    private class Vault : SyncVault {
        override var folder: String? = null
        override var dataKey: ByteArray? = null
        override var deviceId: String? = null
        override var lastSync = 0L
        override var state: String? = null
    }

    private class Disk(var saved: BookmarkTree? = null) : BookmarkStorage {
        override fun load() = saved
        override fun save(tree: BookmarkTree) { saved = tree }
    }

    private val cloud = Memory()
    private var clock = 100L

    private class Config(private val name: String) : BackupSource {
        var mine = DeviceConfig(name, tablet = false, mapOf("engine" to name), "")
        override fun current() = mine
        override fun restore(snapshot: Snapshot, tablet: Boolean, own: Boolean) {
            mine = mine.copy(settings = snapshot.settings, userAgents = snapshot.userAgents)
        }
        override val changes = emptyFlow<Unit>()
    }

    private inner class Device(name: String, val disk: Disk = Disk(), val vault: Vault = Vault()) {
        val config = Config(name)
        private var next = 0
        val bookmarks = BookmarkManager(disk, CoroutineScope(Dispatchers.Unconfined), 0) { "$name${next++}" }
        val sync = SyncManager(
            bookmarks, vault, { cloud }, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined,
            now = { clock++ }, cost = Argon2Cost(memoryKiB = 64, iterations = 1), backups = config,
        )
        val titles get() = bookmarks.tree.value.children(ROOT_ID).map { it.title }
        fun add(title: String) = bookmarks.addBookmark(ROOT_ID, title, "https://$title.example/")
        suspend fun enable(password: String = "a long password") = sync.enable("folder", password.toCharArray())
    }

    @Test fun `off by default, and nothing is written`() = runBlocking {
        val a = Device("a")
        a.add("one")
        a.sync.syncNow()
        assertNull(a.sync.status.value.folder)
        assertEquals(0, cloud.files.size)
    }

    @Test fun `two devices share additions and deletions`() = runBlocking {
        val a = Device("a")
        val one = a.add("one")
        assertNull(a.enable())
        val b = Device("b")
        b.add("two")
        assertEquals(FolderContent.Existing, b.sync.inspect("folder"))
        assertNull(b.enable())
        a.sync.syncNow()
        assertEquals(setOf("one", "two"), a.titles.toSet())
        assertEquals(a.titles, b.titles)

        a.bookmarks.remove(one)
        a.sync.syncNow()
        b.sync.syncNow()
        assertEquals(listOf("two"), b.titles)
    }

    @Test fun `a wrong password changes nothing`() = runBlocking {
        Device("a").enable()
        val b = Device("b")
        assertEquals("Wrong password", b.enable("not the password"))
        assertNull(b.vault.folder)
        assertNull(b.vault.dataKey)
    }

    @Test fun `changes made out of reach arrive later`() = runBlocking {
        val a = Device("a")
        a.enable()
        val b = Device("b")
        b.enable()
        cloud.offline = true
        a.add("one")
        a.sync.syncNow()
        assertNotNull(a.sync.status.value.problem)
        cloud.offline = false
        a.sync.syncNow()
        assertNull(a.sync.status.value.problem)
        b.sync.syncNow()
        assertEquals(listOf("one"), b.titles)
    }

    @Test fun `bookmarks lost on one device are not deleted on the others`() = runBlocking {
        val a = Device("a")
        a.add("one")
        a.enable()
        val b = Device("b")
        b.enable()
        // a restarts and its bookmark file cannot be read.
        val again = Device("a", Disk(saved = null), a.vault)
        again.sync.syncNow()
        b.sync.syncNow()
        assertEquals(listOf("one"), b.titles)
        assertEquals(listOf("one"), again.titles)
    }

    @Test fun `turning sync off forgets the key and leaves the files`() = runBlocking {
        val a = Device("a")
        a.enable()
        val files = cloud.files.size
        a.sync.disable()
        assertNull(a.vault.dataKey)
        assertNull(a.vault.state)
        assertEquals(files, cloud.files.size)
    }

    @Test fun `a restore saves the present settings first, so one can go back`() = runBlocking {
        val a = Device("a")
        a.enable()
        val b = Device("b")
        b.enable()
        val (own, other) = b.sync.devices()!!
        assertEquals(listOf(true, false), listOf(own.own, other.own))
        assertEquals(emptyList<Snapshot>(), own.backup.saved) // automatic syncs make no snapshot
        assertEquals("b", b.config.mine.settings["engine"]) // nothing is applied unasked

        assertNull(b.sync.restore(other, other.backup.latest))
        assertEquals("a", b.config.mine.settings["engine"])
        val point = b.sync.devices()!!.first().backup.saved.single()
        assertEquals("Before restore from a", point.note)

        assertNull(b.sync.restore(b.sync.devices()!!.first(), point))
        assertEquals("b", b.config.mine.settings["engine"])
    }

    @Test fun `sync now keeps a snapshot, and no restore happens without a restore point`() = runBlocking {
        val a = Device("a")
        a.enable()
        a.sync.syncNow(keepSnapshot = true)
        val device = a.sync.devices()!!.single()
        assertEquals(1, device.backup.saved.size)
        a.config.mine = a.config.mine.copy(settings = mapOf("engine" to "changed"))
        cloud.offline = true
        assertNotNull(a.sync.restore(device, device.backup.saved.single()))
        assertEquals("changed", a.config.mine.settings["engine"])
    }

    @Test fun `changing the password keeps the others syncing and asks new devices for the new one`() = runBlocking {
        val a = Device("a")
        a.enable()
        val b = Device("b")
        b.enable()
        assertEquals("The current password is wrong", a.sync.changePassword("nope".toCharArray(), "another password".toCharArray()))
        assertNull(a.sync.changePassword("a long password".toCharArray(), "another password".toCharArray()))

        a.add("one")
        a.sync.syncNow()
        b.sync.syncNow()
        assertNull(b.sync.status.value.problem)
        assertEquals(listOf("one"), b.titles)

        val c = Device("c")
        assertEquals("Wrong password", c.enable("a long password"))
        assertNull(c.enable("another password"))
        assertEquals(listOf("one"), c.titles)
    }

    @Test fun `an unreachable folder leaves the password alone`() = runBlocking {
        val a = Device("a")
        a.enable()
        val before = cloud.files.getValue("key")
        cloud.offline = true
        assertNotNull(a.sync.changePassword("a long password".toCharArray(), "another password".toCharArray()))
        cloud.offline = false
        assertEquals(true, before.contentEquals(cloud.files.getValue("key")))
    }
}
