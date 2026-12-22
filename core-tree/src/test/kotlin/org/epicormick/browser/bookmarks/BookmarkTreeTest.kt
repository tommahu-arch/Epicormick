/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.bookmarks

import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BookmarkTreeTest {

    /** Shape as text: folders as name[...], bookmarks as their id; the ribbon is the top level. */
    private fun shape(t: BookmarkTree, parent: String? = null): String =
        t.children(parent).joinToString(",") { i ->
            if (i is Item.Folder) "${i.id}[${shape(t, i.id)}]" else i.id
        }

    //  root[b1,b2]   press[p1, eu[e1]]   tech[]
    private fun sample() = BookmarkTree.INITIAL
        .addBookmark("b1", ROOT_ID, "One", "https://one.example/")
        .addBookmark("b2", ROOT_ID, "Two", "https://two.example/")
        .addFolder("press", null, "Press", "news")
        .addBookmark("p1", "press", "Paper", "https://paper.example/")
        .addFolder("eu", "press", "EU")
        .addBookmark("e1", "eu", "Brussels", "https://eu.example/")
        .addFolder("tech", null, "Tech")

    @Test fun `typing suggests bookmarks by address, host part, then words`() {
        val t = BookmarkTree.INITIAL
            .addBookmark("a", ROOT_ID, "Weather", "https://www.paper.example/today")
            .addBookmark("b", ROOT_ID, "Mail", "https://mail.paper.example/")
            .addBookmark("c", ROOT_ID, "The paper news", "https://other.example/")
        assertEquals(listOf("a", "b", "c"), t.suggest("paper").map { it.id })
        assertEquals(listOf("a", "b", "c"), t.suggest("https://www.paper").map { it.id })
        assertEquals(listOf("a"), t.suggest("www.paper.example/to").map { it.id })
        assertEquals(listOf("c"), t.suggest("paper news").map { it.id })
        assertEquals(emptyList<String>(), t.suggest("  "))
        assertEquals(emptyList<String>(), t.suggest("nothing"))
        assertEquals(1, t.suggest("paper", limit = 1).size)
    }

    @Test fun `a new speed dial has only Root`() {
        assertEquals("root[]", shape(BookmarkTree.INITIAL))
        assertEquals("Bookmarks", (BookmarkTree.INITIAL[ROOT_ID] as Item.Folder).title)
    }

    @Test fun `a saved folder called Root is read as Bookmarks`() {
        val old = BookmarkTree.INITIAL.serialize().replace("\tBookmarks\t", "\tRoot\t")
        assertEquals("Bookmarks", BookmarkTree.parse(old)!![ROOT_ID]!!.title)
    }

    @Test fun `ribbon lists top level folders with Root first`() {
        assertEquals(listOf("root", "press", "tech"), sample().ribbon().map { it.id })
    }

    @Test fun `folders nest and bookmarks sit in order`() {
        assertEquals("root[b1,b2],press[p1,eu[e1]],tech[]", shape(sample()))
    }

    @Test fun `ancestors lead back up for the dot dot entry`() {
        assertEquals(listOf("eu", "press"), sample().ancestors("e1"))
        assertEquals(emptyList<String>(), sample().ancestors("press"))
        assertEquals("press", sample().ribbonFolderOf("e1"))
        assertEquals("press", sample().ribbonFolderOf("press"))
        assertNull(sample().ribbonFolderOf("nope"))
    }

    @Test fun `ids must be valid and new, parents must be folders`() {
        val t = sample()
        for (bad in listOf<() -> Unit>(
            { t.addFolder("b1", null, "dup") },
            { t.addFolder("a b", null, "bad id") },
            { t.addBookmark("x", "nope", "t", "u") },
            { t.addBookmark("x", "b1", "t", "u") }, // a bookmark is not a folder
            { t.addFolder("x", "b1", "t") },
        )) {
            try { bad(); fail("expected IllegalArgumentException") } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `findByUrl finds a bookmark`() {
        assertEquals("p1", sample().findByUrl("https://paper.example/")?.id)
        assertNull(sample().findByUrl("https://nowhere.example/"))
    }

    // ---- rename, icon, url

    @Test fun `rename works but not on Root`() {
        assertEquals("Newspapers", sample().rename("press", "Newspapers")!![("press")]!!.title)
        assertNull(sample().rename(ROOT_ID, "Home"))
        assertNull(sample().rename("nope", "x"))
    }

    @Test fun `icon is for folders only`() {
        assertEquals("star", (sample().setIcon("tech", "star")!!["tech"] as Item.Folder).icon)
        assertNull((sample().setIcon("press", null)!!["press"] as Item.Folder).icon)
        assertNull(sample().setIcon("b1", "star"))
    }

    @Test fun `url is for bookmarks only`() {
        assertEquals("https://new.example/", (sample().setUrl("b1", "https://new.example/")!!["b1"] as Item.Bookmark).url)
        assertNull(sample().setUrl("press", "https://x/"))
    }

    // ---- move and reorder

    @Test fun `reorder within a folder`() {
        assertEquals("root[b2,b1]", shape(sample().move("b1", ROOT_ID, 1)!!).substringBefore(",press"))
        assertEquals("root[b2,b1]", shape(sample().move("b2", ROOT_ID, 0)!!).substringBefore(",press"))
    }

    @Test fun `reorder ribbon folders`() {
        assertEquals(listOf("root", "tech", "press"), sample().move("tech", null, 1)!!.ribbon().map { it.id })
    }

    @Test fun `nothing goes before Root on the ribbon`() {
        assertEquals(listOf("root", "tech", "press"), sample().move("tech", null, 0)!!.ribbon().map { it.id })
    }

    @Test fun `Root cannot be moved or removed`() {
        assertNull(sample().move(ROOT_ID, "press", 0))
        assertNull(sample().move(ROOT_ID, null, 1))
        assertNull(sample().remove(ROOT_ID))
        assertEquals(0, sample().removalCount(ROOT_ID))
    }

    @Test fun `a bookmark moves to another folder`() {
        assertEquals("root[b2],press[p1,eu[e1],b1],tech[]", shape(sample().move("b1", "press", 99)!!))
    }

    @Test fun `a folder moves with its contents`() {
        assertEquals("root[b1,b2,eu[e1]],press[p1],tech[]", shape(sample().move("eu", ROOT_ID, 99)!!))
    }

    @Test fun `a folder can become a ribbon folder and back`() {
        val up = sample().move("eu", null, 99)!!
        assertEquals("root[b1,b2],press[p1],tech[],eu[e1]", shape(up))
        assertEquals("root[b1,b2],press[p1,eu[e1]],tech[]", shape(up.move("eu", "press", 99)!!))
    }

    @Test fun `a bookmark cannot be on the ribbon`() {
        assertNull(sample().move("b1", null, 0))
    }

    @Test fun `a folder cannot move into itself or its own subfolder`() {
        assertNull(sample().move("press", "press", 0))
        assertNull(sample().move("press", "eu", 0))
    }

    @Test fun `moving to a bookmark or an unknown parent is refused`() {
        assertNull(sample().move("b1", "b2", 0))
        assertNull(sample().move("b1", "nope", 0))
        assertNull(sample().move("nope", ROOT_ID, 0))
    }

    @Test fun `move keeps sibling orders dense`() {
        val t = sample().move("b1", "press", 0)!!
        assertEquals(listOf(0, 1, 2), t.children("press").map { it.order })
        assertEquals(listOf(0), t.children(ROOT_ID).map { it.order })
    }

    // ---- remove

    @Test fun `removing a bookmark`() {
        assertEquals("root[b2],press[p1,eu[e1]],tech[]", shape(sample().remove("b1")!!))
    }

    @Test fun `removing a folder removes what is inside and counts it`() {
        assertEquals(4, sample().removalCount("press")) // press, p1, eu, e1
        assertEquals(1, sample().removalCount("b1"))
        assertEquals("root[b1,b2],tech[]", shape(sample().remove("press")!!))
        assertFalse("e1" in sample().remove("press")!!)
    }

    @Test fun `removal renumbers siblings`() {
        assertEquals(listOf(0, 1), sample().remove("press")!!.ribbon().map { it.order })
        assertEquals(listOf(0), sample().remove("b1")!!.children(ROOT_ID).map { it.order })
    }

    @Test fun `removing an unknown id is refused`() {
        assertNull(sample().remove("nope"))
    }

    // ---- persistence

    @Test fun `restore from text gives the same tree`() {
        val t = sample().move("b1", "press", 0)!!.rename("tech", "Tech\tand\nmore \\ stuff")!!
        val back = BookmarkTree.parse(t.serialize())
        assertNotNull(back)
        assertEquals(shape(t), shape(back!!))
        assertEquals("Tech\tand\nmore \\ stuff", back["tech"]!!.title)
        assertEquals("news", (back["press"] as Item.Folder).icon)
        assertEquals("https://eu.example/", (back["e1"] as Item.Bookmark).url)
        assertEquals(t.serialize(), back.serialize())
    }

    @Test fun `parse refuses damaged text`() {
        val good = sample().serialize()
        val bad = listOf(
            "",
            "garbage",
            good.replace("epicormick-bookmarks 1", "epicormick-bookmarks 2"),
            good.replace("F\troot\t\tBookmarks\t", "F\troot\t\tBookmarks"), // wrong field count
            good.replace("B\tp1\tpress", "B\tp1\tmissing"), // unknown parent
            good.replace("F\troot\t\t", "F\tx\t\t"), // no Root
            good + "F\tpress\t\tDup\t\n", // duplicate id
            good.replace("B\tb1\troot", "B\tb1\t"), // bookmark at top level
            good.replace("B\tb1\troot\tOne\thttps://one.example/", "B\tb1\tb2\tOne\thttps://one.example/"), // parent is a bookmark
            good.replace("Tech", "bad\\x"), // unknown escape
        )
        for (text in bad) assertNull("should refuse: $text", BookmarkTree.parse(text))
    }

    @Test fun `parse refuses a cycle`() {
        val text = "epicormick-bookmarks 1\nF\troot\t\tRoot\t\nF\ta\tb\tA\t\nF\tb\ta\tB\t\n"
        assertNull(BookmarkTree.parse(text))
    }

    @Test fun `parse keeps Root first even if the file does not`() {
        val text = "epicormick-bookmarks 1\nF\tpress\t\tPress\t\nF\troot\t\tRoot\t\n"
        assertEquals(listOf("root", "press"), BookmarkTree.parse(text)!!.ribbon().map { it.id })
    }

    @Test fun `a bookmark without a url is refused on parse`() {
        assertNull(BookmarkTree.parse("epicormick-bookmarks 1\nF\troot\t\tRoot\t\nB\tb\troot\tT\t\n"))
    }

    @Test fun `search looks in every folder, by title and address, title matches first`() {
        val tree = BookmarkTree.INITIAL
            .addFolder("f", null, "Linux")
            .addFolder("g", "f", "Distros")
            .addBookmark("a", "g", "Wiki", "https://wiki.archlinux.org/")
            .addBookmark("b", BookmarkTree.ROOT_ID, "Arch news", "https://example.org/")
        assertEquals(listOf("b", "a"), tree.search("ARCH").map { it.id })
        assertEquals(listOf("a"), tree.search("wiki linux").map { it.id })
        assertEquals(listOf("g"), tree.search("distro").map { it.id })
        assertEquals(emptyList<Item>(), tree.search("  "))
        assertEquals(emptyList<Item>(), tree.search("nothing"))
    }
}
