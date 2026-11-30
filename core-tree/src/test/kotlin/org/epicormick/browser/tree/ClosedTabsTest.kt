/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosedTabsTest {
    private fun tree(vararg spec: String): TabTree {
        var t = TabTree.EMPTY
        for (s in spec) {
            val (id, parent) = s.split(':')
            t = t.add(id, parent.takeIf { it != "-" })
        }
        return t
    }

    private fun shape(t: TabTree, parent: String? = null): String =
        t.children(parent).joinToString(",") { n ->
            val kids = shape(t, n.id)
            if (kids.isEmpty()) n.id else "${n.id}($kids)"
        }

    private val info = { id: String -> "https://$id.example/" to "Tab $id" }

    //   a ── b ── d
    //   │    └─── e
    //   └─ c
    //   f
    private fun sample() = tree("a:-", "b:a", "c:a", "d:b", "e:b", "f:-")

    private var counter = 0
    private val newId = { "n${++counter}" }

    @Test fun `snapshot of one tab remembers where it was`() {
        val e = ClosedTabs.snapshot(sample(), setOf("c"), info, "x1", 5)!!
        assertEquals(1, e.nodes.size)
        assertEquals(ClosedNode(-1, "a", 1, "https://c.example/", "Tab c"), e.nodes.single())
        assertEquals(5, e.closedAt)
    }

    @Test fun `snapshot of a branch keeps its shape`() {
        val e = ClosedTabs.snapshot(sample(), setOf("b", "d", "e"), info, "x1", 5)!!
        assertEquals(listOf(-1, 0, 0), e.nodes.map { it.parentRef })
        assertEquals("a", e.nodes[0].anchorParentId)
        assertEquals(null, e.nodes[1].anchorParentId)
    }

    @Test fun `snapshot is nothing for blank tabs or nothing closed`() {
        assertNull(ClosedTabs.snapshot(sample(), emptySet(), info, "x", 1))
        assertNull(ClosedTabs.snapshot(sample(), setOf("c"), { "about:blank" to "" }, "x", 1))
        assertNull(ClosedTabs.snapshot(sample(), setOf("c"), { "" to "" }, "x", 1))
    }

    @Test fun `a blank tab inside a worthwhile group is kept`() {
        val e = ClosedTabs.snapshot(sample(), setOf("b", "d"), { if (it == "d") "about:blank" to "" else info(it) }, "x", 1)!!
        assertEquals(2, e.nodes.size)
    }

    @Test fun `restoring a tab puts it back under its parent at its old place`() {
        val before = sample()
        val e = ClosedTabs.snapshot(before, setOf("b", "d", "e"), info, "x", 1)!!
        val closedTree = before.closeBranch("b").tree
        assertEquals("a(c),f", shape(closedTree))
        val r = ClosedTabs.restore(closedTree, e, newId)
        assertEquals("a(n1(n2,n3),c),f", shape(r.tree)) // b was a's first child
        assertEquals(listOf("n1", "n2", "n3"), r.ids)
    }

    @Test fun `restoring when the parent is gone goes to the top level`() {
        val before = sample()
        val e = ClosedTabs.snapshot(before, setOf("c"), info, "x", 1)!!
        val without = before.closeBranch("a").tree // a and everything below is gone
        val r = ClosedTabs.restore(without, e, newId)
        assertEquals("f,n1", shape(r.tree))
    }

    @Test fun `an old place beyond the end is clamped`() {
        val before = tree("a:-", "b:-", "c:-")
        val e = ClosedTabs.snapshot(before, setOf("c"), info, "x", 1)!!
        val r = ClosedTabs.restore(tree("a:-"), e, newId)
        assertEquals("a,n1", shape(r.tree))
    }

    @Test fun `restoring unfolds a collapsed parent`() {
        val before = sample()
        val e = ClosedTabs.snapshot(before, setOf("c"), info, "x", 1)!!
        val folded = before.closeTab("c").tree.setCollapsed("a", true)
        assertTrue(ClosedTabs.restore(folded, e, newId).tree["a"]!!.collapsed.not())
    }

    @Test fun `close others gives several roots that come back in order`() {
        val before = sample()
        val closed = before.closeOthers("b")
        val e = ClosedTabs.snapshot(before, closed.closed, info, "x", 1)!!
        val r = ClosedTabs.restore(closed.tree, e, newId)
        assertEquals("b(d,e)", shape(closed.tree))
        assertEquals("n1(n2),n3,b(d,e)", shape(r.tree)) // a(c) and f come back around b, at their old places
        assertEquals(before.size, r.tree.size)
    }

    @Test fun `push keeps newest first and caps the list`() {
        var list = emptyList<ClosedEntry>()
        for (i in 1..ClosedTabs.MAX + 5) list = ClosedTabs.push(list, ClosedEntry("e$i", i.toLong(), listOf(ClosedNode(-1, null, 0, "https://x/", ""))))
        assertEquals(ClosedTabs.MAX, list.size)
        assertEquals("e${ClosedTabs.MAX + 5}", list.first().id)
        assertEquals("e6", list.last().id)
    }

    // ---- persistence

    private fun sampleList() = listOf(
        ClosedEntry("e2", 20, listOf(ClosedNode(-1, "a", 2, "https://t\tab.example/", "Ti\ntle \\ x"))),
        ClosedEntry("e1", 10, listOf(ClosedNode(-1, null, 0, "https://b.example/", "B"), ClosedNode(0, null, 0, "https://d.example/", "D"))),
    )

    @Test fun `restore from text gives the same list`() {
        val back = ClosedTabs.parse(ClosedTabs.serialize(sampleList()))
        assertNotNull(back)
        assertEquals(sampleList(), back)
    }

    @Test fun `parse refuses damaged text`() {
        val good = ClosedTabs.serialize(sampleList())
        for (bad in listOf(
            "",
            "garbage",
            good.replace("closed 1", "closed 2"),
            good.replace("E\te2\t20", "E\te2"), // wrong field count
            good.replace("E\te1\t10", "E\te2\t10"), // duplicate id
            "epicormick-closed 1\nN\t-1\t\t0\thttps://x/\t\n", // node before any entry
            "epicormick-closed 1\nE\te1\t1\n", // entry without nodes
            "epicormick-closed 1\nE\te1\t1\nN\t0\t\t0\thttps://x/\t\n", // parent is itself
            "epicormick-closed 1\nE\te1\t1\nN\t-1\t\t-1\thttps://x/\t\n", // negative index
            good.replace("Ti\\ntle", "Ti\\qtle"), // bad escape
        )) assertNull("should refuse: $bad", ClosedTabs.parse(bad))
    }
}
