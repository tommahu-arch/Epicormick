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
}
