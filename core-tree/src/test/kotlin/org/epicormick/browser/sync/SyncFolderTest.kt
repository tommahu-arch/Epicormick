/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SyncFolderTest {

    private class Memory : SyncProvider {
        val files = HashMap<String, ByteArray>()
        var writes = 0
        override fun list(folder: String) = files.keys.filter { it.startsWith("$folder/") }.map { it.substringAfter('/') }
        override fun read(path: String) = files[path]
        override fun write(path: String, content: ByteArray) { writes++; files[path] = content }
        override fun delete(path: String) { files.remove(path) }
    }

    private val key = SyncCrypto.newDataKey()
    private val cloud = Memory().apply { files[SyncFolder.KEY_FILE] = byteArrayOf(1) }
    private val tree = BookmarkTree.INITIAL.addBookmark("a", ROOT_ID, "A", "https://a.example/")

    private fun sync(device: String, local: SyncState, tree: BookmarkTree, now: Long = 10): SyncState {
        val folder = SyncFolder(cloud, key, device)
        val pulled = folder.pull()
        return SyncFolder.combine(local, tree, pulled.remote, now).also { folder.push(it, pulled) }
    }

    @Test fun `each device writes its own file, encrypted, and reads the others`() {
        sync("one", SyncState.EMPTY, tree)
        val two = sync("two", SyncState.EMPTY, BookmarkTree.INITIAL)
        assertEquals(tree.serialize(), two.toTree().serialize())
        assertEquals(setOf("key", "Bookmarks/one", "Bookmarks/two"), cloud.files.keys)
        assertEquals(false, "a.example" in String(cloud.files.getValue("Bookmarks/one"), Charsets.ISO_8859_1))
    }

    @Test fun `nothing new means nothing written`() {
        val state = sync("one", SyncState.EMPTY, tree)
        val writes = cloud.writes
        sync("one", state, state.toTree(), now = 99)
        assertEquals(writes, cloud.writes)
    }

    @Test fun `a folder without the key file is left alone`() {
        cloud.files.clear()
        assertThrows(IOException::class.java) { SyncFolder(cloud, key, "one").pull() }
        assertEquals(0, cloud.writes)
    }

    @Test fun `unreadable files are counted and skipped, and a newer own file is not overwritten`() {
        cloud.files["Bookmarks/junk"] = byteArrayOf(1, 2, 3)
        cloud.files["Bookmarks/one"] = SyncCrypto.seal(key, "Bookmarks/one", "epicormick-sync 9\n".toByteArray())
        val folder = SyncFolder(cloud, key, "one")
        val pulled = folder.pull()
        assertEquals(1, pulled.unreadable)
        assertEquals(1, pulled.newer)
        folder.push(SyncFolder.combine(SyncState.EMPTY, tree, pulled.remote, 10), pulled)
        assertEquals(0, cloud.writes)
    }

    private fun config(value: String, at: Long, note: String = "") =
        Snapshot(at, mapOf("a" to value), "epicormick-useragents 1\nx.example\tdesktop\n", note)

    private fun mine() = SyncFolder(cloud, key, "one").backups().getValue("one")
    private fun backUp(value: String, at: Long, keep: Boolean = false, note: String = "") =
        SyncFolder(cloud, key, "one").backUp("Phone", false, config(value, at, note), keep)

    @Test fun `the latest follows every change without making snapshots`() {
        backUp("tab\there", 5)
        val writes = cloud.writes
        backUp("tab\there", 9)
        assertEquals(writes, cloud.writes)
        assertEquals(5, mine().latest.savedAt)
        backUp("other", 12)
        assertEquals(config("other", 12), mine().latest)
        assertEquals(emptyList<Snapshot>(), mine().saved)
    }

    @Test fun `Sync now does not double a snapshot, a restore point is always added, and thirty are kept`() {
        backUp("x", 1, keep = true)
        backUp("x", 2, keep = true)
        assertEquals(listOf(1L), mine().saved.map { it.savedAt })
        backUp("x", 3, keep = true, note = "Before restore")
        assertEquals(listOf(config("x", 3, "Before restore"), config("x", 1)), mine().saved)
        for (i in 4..40L) backUp("v$i", i, keep = true)
        assertEquals((40L downTo 11L).toList(), mine().saved.map { it.savedAt })
    }

    @Test fun `a newer backup is not overwritten`() {
        val newer = SyncCrypto.seal(key, "Devices/one", "epicormick-device 3\n".toByteArray())
        cloud.files["Devices/one"] = newer
        assertEquals(false, backUp("x", 5, keep = true))
        assertEquals(0, cloud.writes)
    }
}
