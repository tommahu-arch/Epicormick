/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.nio.file.Files
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.epicormick.browser.bookmarks.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryBookmarks(var saved: BookmarkTree? = null, var saves: Int = 0) : BookmarkStorage {
    override fun load() = saved
    override fun save(tree: BookmarkTree) { saved = tree; saves++ }
}

class BookmarkManagerTest {
    private var n = 0
    private val storage = MemoryBookmarks()

    // A huge delay: only flush() writes, so the tests do not depend on timing.
    private fun manager(storage: BookmarkStorage = this.storage) = BookmarkManager(
        storage, CoroutineScope(Dispatchers.Unconfined), saveDelayMs = 1_000_000, newId = { "id${n++}" },
    )

    @Test fun `starts with Root only`() {
        assertEquals(listOf(ROOT_ID), manager().tree.value.ribbon().map { it.id })
    }

    @Test fun `adds folders and bookmarks and returns their ids`() {
        val m = manager()
        val f = m.addFolder(null, "Press")
        val b = m.addBookmark(f, "Paper", "https://paper.example/")
        assertEquals(listOf(ROOT_ID, f), m.tree.value.ribbon().map { it.id })
        assertEquals("https://paper.example/", (m.tree.value[b] as Item.Bookmark).url)
    }

    @Test fun `blank titles get a fallback`() {
        val m = manager()
        val f = m.addFolder(null, "  ")
        val b = m.addBookmark(f, "", "https://x.example/")
        assertEquals("Folder", m.tree.value[f]!!.title)
        assertEquals("https://x.example/", m.tree.value[b]!!.title)
    }

    @Test fun `refused changes leave the tree alone`() {
        val m = manager()
        val before = m.tree.value
        m.remove(ROOT_ID)
        m.rename(ROOT_ID, "Home")
        m.move(ROOT_ID, null, 0)
        assertTrue(before === m.tree.value)
    }

    @Test fun `edit changes a bookmark's name and address`() {
        val m = manager()
        val b = m.addBookmark(ROOT_ID, "Paper", "https://paper.example/")
        m.edit(b, " News ", "news.example/today")
        assertEquals("News", m.tree.value[b]!!.title)
        assertEquals("https://news.example/today", (m.tree.value[b] as Item.Bookmark).url)
    }

    @Test fun `edit keeps what it cannot use`() {
        val m = manager()
        val b = m.addBookmark(ROOT_ID, "Local", "file:///sdcard/a.html")
        // An address the bookmark already has stays valid, whatever its kind.
        m.edit(b, "Renamed", "file:///sdcard/a.html")
        assertEquals("Renamed", m.tree.value[b]!!.title)
        m.edit(b, "  ", "not an address")
        assertEquals("Renamed", m.tree.value[b]!!.title)
        assertEquals("file:///sdcard/a.html", (m.tree.value[b] as Item.Bookmark).url)
        val before = m.tree.value
        m.edit(ROOT_ID, "Home", "https://x.example/")
        assertTrue(before === m.tree.value)
    }

    @Test fun `rename ignores a blank title`() {
        val m = manager()
        val f = m.addFolder(null, "Press")
        m.rename(f, "  ")
        assertEquals("Press", m.tree.value[f]!!.title)
        m.rename(f, " News ")
        assertEquals("News", m.tree.value[f]!!.title)
    }

    @Test fun `remove takes the contents along`() {
        val m = manager()
        val f = m.addFolder(null, "Press")
        val b = m.addBookmark(f, "Paper", "https://paper.example/")
        m.remove(f)
        assertTrue(f !in m.tree.value && b !in m.tree.value)
    }

    @Test fun `nothing is written until flush, then it survives a restart`() {
        val m = manager()
        val f = m.addFolder(null, "Press")
        assertEquals(0, storage.saves)
        m.flush()
        assertEquals(1, storage.saves)
        assertEquals("Press", manager().tree.value[f]!!.title)
    }

    @Test fun `file storage round trips and ignores damage`() {
        val dir = Files.createTempDirectory("bm").toFile()
        val file = dir.resolve("bookmarks.txt")
        val direct = Executor { it.run() }
        val s = FileBookmarkStorage(file, direct)
        assertNull(s.load())
        val tree = BookmarkTree.INITIAL.addBookmark("b", ROOT_ID, "T", "https://t.example/")
        s.save(tree)
        assertEquals(tree.serialize(), s.load()!!.serialize())
        file.writeText("garbage")
        assertNull(s.load())
        assertNotNull(manager(s).tree.value[ROOT_ID]) // falls back to a fresh speed dial
        dir.deleteRecursively()
    }
}
