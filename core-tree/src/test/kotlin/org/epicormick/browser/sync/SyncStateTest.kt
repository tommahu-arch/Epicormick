/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import kotlin.random.Random
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.epicormick.browser.bookmarks.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SyncStateTest {

    /** Folders as id[...], bookmarks as their id. */
    private fun shape(t: BookmarkTree, parent: String? = null): String =
        t.children(parent).joinToString(",") { i ->
            if (i is Item.Folder) "${i.id}[${shape(t, i.id)}]" else i.id
        }

    private fun BookmarkTree.bookmark(id: String, parent: String = ROOT_ID, title: String = id) =
        addBookmark(id, parent, title, "https://$id.example/")

    /** A device: its tree and what it has recorded. */
    private class Device(var tree: BookmarkTree = BookmarkTree.INITIAL, var state: SyncState = SyncState.EMPTY) {
        fun change(now: Long, op: BookmarkTree.() -> BookmarkTree?) {
            tree = tree.op() ?: tree
            state = state.record(tree, now)
        }

        fun pull(other: Device) {
            state = state.merge(other.state)
            tree = state.toTree()
        }
    }

    private fun sync(a: Device, b: Device) {
        a.pull(b)
        b.pull(a)
    }

    /** Two devices that both have root[a,b,c], f[x]. */
    private fun pair(): Pair<Device, Device> {
        val one = Device()
        one.change(10) { bookmark("a").bookmark("b").bookmark("c").addFolder("f", null, "F").bookmark("x", "f") }
        val two = Device()
        two.pull(one)
        return one to two
    }

    private fun assertSame(expected: String, a: Device, b: Device) {
        assertEquals(expected, shape(a.tree))
        assertEquals(expected, shape(b.tree))
        assertEquals(a.state, b.state)
    }

    @Test fun `a new device gets everything`() {
        val (a, b) = pair()
        assertEquals("root[a,b,c],f[x]", shape(b.tree))
        assertEquals(a.tree.serialize(), b.tree.serialize())
    }

    @Test fun `recording an unchanged tree changes nothing`() {
        val (a, b) = pair()
        assertEquals(a.state, a.state.record(a.tree, 99))
        assertEquals(b.state, b.state.record(b.tree, 99))
    }

    @Test fun `additions on both sides are kept`() {
        val (a, b) = pair()
        a.change(20) { bookmark("d") }
        b.change(21) { bookmark("e", "f") }
        sync(a, b)
        assertSame("root[a,b,c,d],f[x,e]", a, b)
    }

    @Test fun `a deletion is not undone by the other copy`() {
        val (a, b) = pair()
        a.change(20) { remove("b") }
        sync(b, a)
        assertSame("root[a,c],f[x]", a, b)
    }

    @Test fun `a deleted record keeps no title or address`() {
        val (a, _) = pair()
        a.change(20) { remove("b") }
        assertFalse("b.example" in a.state.serialize())
    }

    @Test fun `the latest rename wins`() {
        val (a, b) = pair()
        a.change(30) { rename("a", "later") }
        b.change(20) { rename("a", "earlier") }
        sync(a, b)
        assertEquals("later", a.tree["a"]!!.title)
        assertEquals("later", b.tree["a"]!!.title)
    }

    @Test fun `an edit after a deletion brings the item back, a deletion after an edit removes it`() {
        val (a, b) = pair()
        a.change(20) { remove("a") }
        b.change(30) { rename("a", "kept") }
        b.change(20) { rename("b", "gone") }
        a.change(30) { remove("b") }
        sync(a, b)
        assertSame("root[a,c],f[x]", a, b)
    }

    @Test fun `a change made with a slow clock still counts as later than what it replaced`() {
        val (a, b) = pair()
        b.change(1) { rename("a", "renamed") }
        sync(a, b)
        assertEquals("renamed", a.tree["a"]!!.title)
    }

    @Test fun `a rearrangement survives a later addition elsewhere`() {
        val (a, b) = pair()
        a.change(20) { move("c", ROOT_ID, 0) }
        b.change(30) { bookmark("d") }
        sync(a, b)
        assertEquals("c", shape(a.tree).substringAfter("root[").substringBefore(","))
        assertSame(shape(a.tree), a, b)
        assertEquals(setOf("a", "b", "c", "d"), a.tree.children(ROOT_ID).map { it.id }.toSet())
    }

    @Test fun `the latest rearrangement wins`() {
        val (a, b) = pair()
        a.change(20) { move("c", ROOT_ID, 0) }
        b.change(30) { move("a", ROOT_ID, 2) }
        sync(a, b)
        assertSame("root[b,c,a],f[x]", a, b)
    }

    @Test fun `what is added to a folder deleted elsewhere moves to Bookmarks`() {
        val (a, b) = pair()
        a.change(20) { remove("f") }
        b.change(30) { bookmark("y", "f") }
        sync(a, b)
        assertSame("root[a,b,c,y]", a, b)
    }

    @Test fun `folders moved into each other do not form a loop`() {
        val (a, b) = pair()
        a.change(15) { addFolder("g", null, "G") }
        sync(a, b)
        a.change(20) { move("f", "g", 0) }
        b.change(30) { move("g", "f", 0) }
        sync(a, b)
        // The older move is the one undone.
        assertSame("root[a,b,c,f[g[],x]]", a, b)
    }

    @Test fun `a first sync does not duplicate what both devices already had`() {
        val a = Device()
        a.change(10) { addFolder("f1", null, "News").bookmark("n", "f1").addBookmark("w1", ROOT_ID, "Wiki", "https://wiki.example/") }
        val b = Device()
        b.change(20) {
            addFolder("f2", null, "News").addBookmark("n2", "f2", "mine", "https://n.example/")
                .addBookmark("w2", ROOT_ID, "Wiki", "https://wiki.example/").bookmark("only")
        }
        b.state = b.state.joinedWith(a.state)
        sync(b, a)
        assertSame("root[w1,only],f1[n]", a, b)
        assertEquals("n", a.tree["n"]!!.title) // the shared copy's name
    }

    @Test fun `text round trip, with awkward characters`() {
        val (a, _) = pair()
        a.change(20) { rename("a", "tab\there \\ and\nline") }
        a.change(30) { remove("b") }
        assertEquals(SyncState.Parsed.Ok(a.state), SyncState.parse(a.state.serialize()))
    }

    @Test fun `damaged and newer files are told apart`() {
        assertEquals(SyncState.Parsed.Newer, SyncState.parse("epicormick-sync 2\nsomething new\n"))
        for (bad in listOf("", "hello", "epicormick-sync 1\nI\tshort", "epicormick-sync 1\nO\t\tx\ta")) {
            assertEquals(bad, SyncState.Parsed.Damaged, SyncState.parse(bad))
        }
    }

    @Test fun `random changes on three devices always end the same everywhere`() {
        repeat(300) { seed ->
            val random = Random(seed)
            val devices = List(3) { Device() }
            var next = 0
            var clock = 0L
            repeat(60) {
                val d = devices.random(random)
                val tree = d.tree
                val ids = tree.ids.sorted()
                val folders = ids.filter { tree[it] is Item.Folder }
                clock += random.nextInt(3)
                when (random.nextInt(6)) {
                    0 -> d.change(clock) { bookmark("b${next++}", folders.random(random)) }
                    1 -> d.change(clock) { addFolder("f${next++}", (folders + null).random(random), "F") }
                    2 -> d.change(clock) { remove(ids.random(random)) }
                    3 -> d.change(clock) { move(ids.random(random), folders.random(random), random.nextInt(4)) }
                    4 -> d.change(clock) { rename(ids.random(random), "t$clock") }
                    else -> d.pull(devices.random(random))
                }
            }
            // Two rounds: everyone reads everyone.
            repeat(2) { for (d in devices) for (other in devices) d.pull(other) }
            for (d in devices) {
                assertEquals("seed $seed", devices[0].tree.serialize(), d.tree.serialize())
                assertEquals("seed $seed", devices[0].state, d.state)
                assertEquals("seed $seed: nothing left to record", d.state, d.state.record(d.tree, clock + 100))
            }
        }
    }
}
