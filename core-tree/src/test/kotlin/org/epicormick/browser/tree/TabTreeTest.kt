/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TabTreeTest {

    /** Builds a tree from "child:parent" pairs, parent "-" meaning top level, in the order given. */
    private fun tree(vararg spec: String): TabTree {
        var t = TabTree.EMPTY
        for (s in spec) {
            val (id, parent) = s.split(':')
            t = t.add(id, parent.takeIf { it != "-" })
        }
        return t
    }

    /** Shape as nested text: a(b(d,e),c). */
    private fun shape(t: TabTree, parent: String? = null): String =
        t.children(parent).joinToString(",") { n ->
            val kids = shape(t, n.id)
            if (kids.isEmpty()) n.id else "${n.id}($kids)"
        }

    //   a ── b ── d
    //   │    └─── e
    //   └─ c
    //   f
    private fun sample() = tree("a:-", "b:a", "c:a", "d:b", "e:b", "f:-")

    // ---- adding

    @Test fun addKeepsSiblingOrder() {
        assertEquals("a(b,c,d),e", shape(tree("a:-", "b:a", "c:a", "d:a", "e:-")))
    }

    @Test fun addRejectsDuplicateUnknownParentAndBadIds() {
        val t = tree("a:-")
        for (bad in listOf({ t.add("a", null) }, { t.add("b", "nope") }, { t.add("b c", null) }, { t.add("", null) })) {
            try {
                bad()
                fail("expected IllegalArgumentException")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test fun openedFromIsKeptSeparateFromPosition() {
        val t = tree("a:-", "b:-").add("c", "a", openedFrom = "b")
        assertEquals("a", t["c"]!!.parentId)
        assertEquals("b", t["c"]!!.openedFrom)
    }

    // ---- close tab

    @Test fun closeTabKeepsChildrenAndMovesThemUpInPlace() {
        // b sits between x and y; its children d, e take its place
        val t = tree("a:-", "x:a", "b:a", "y:a", "d:b", "e:b")
        val r = t.closeTab("b")
        assertEquals(setOf("b"), r.closed)
        assertEquals("a(x,d,e,y)", shape(r.tree))
    }

    @Test fun closeTabOnTopLevelPromotesChildrenToTopLevel() {
        val r = sample().closeTab("a")
        assertEquals("b(d,e),c,f", shape(r.tree))
    }

    @Test fun closeTabLeaf() {
        assertEquals("a(b(d),c),f", shape(sample().closeTab("e").tree))
    }

    @Test fun closeTabRefusesLockedTab() {
        val t = sample().setLocked("b", true)
        val r = t.closeTab("b")
        assertTrue(r.closed.isEmpty())
        assertSame(t, r.tree)
    }

    @Test fun closeTabUnknownIdDoesNothing() {
        val t = sample()
        assertTrue(t.closeTab("zzz").closed.isEmpty())
    }

    @Test fun closeTabClearsOpenedFromThatPointsToIt() {
        val t = tree("a:-", "b:-").add("c", "b", openedFrom = "a")
        assertNull(t.closeTab("a").tree["c"]!!.openedFrom)
    }

    @Test fun siblingOrderStaysContiguousAfterClose() {
        val r = tree("a:-", "b:a", "c:a", "d:a").closeTab("b")
        assertEquals(listOf(0, 1), r.tree.children("a").map { it.order })
    }

    // ---- close branch (at depth)

    @Test fun closeBranchAtDepthClosesSubtreeOnly() {
        val r = sample().closeBranch("b")
        assertEquals(setOf("b", "d", "e"), r.closed)
        assertEquals("a(c),f", shape(r.tree))
    }

    @Test fun closeBranchAtTopLevel() {
        val r = sample().closeBranch("a")
        assertEquals(setOf("a", "b", "c", "d", "e"), r.closed)
        assertEquals("f", shape(r.tree))
    }

    @Test fun closeBranchKeepsLockedDescendantAtNearestRemainingAncestor() {
        // d is locked; b and e close; d moves up to a, taking b's place between x and c
        val t = tree("a:-", "x:a", "b:a", "c:a", "d:b", "e:b").setLocked("d", true)
        val r = t.closeBranch("b")
        assertEquals(setOf("b", "e"), r.closed)
        assertEquals("a(x,d,c)", shape(r.tree))
    }

    @Test fun closeBranchLockedDeepDescendantMovesToNearestSurvivingAncestor() {
        // a ─ b ─ c ─ d(locked). Closing b's branch: b and c close, d goes to a.
        val t = tree("a:-", "b:a", "c:b", "d:c").setLocked("d", true)
        val r = t.closeBranch("b")
        assertEquals("a(d)", shape(r.tree))
    }

    @Test fun closeBranchWithLockedMiddleKeepsItsLockedChain() {
        // b locked, d locked below it, e unlocked below b: b and d stay, e closes
        val t = sample().setLocked("b", true).setLocked("d", true)
        val r = t.closeBranch("b")
        assertEquals(setOf("e"), r.closed)
        assertEquals("a(b(d),c),f", shape(r.tree))
    }

    @Test fun closeBranchOfLockedRootKeepsItButClosesUnlockedBelow() {
        val t = sample().setLocked("a", true)
        val r = t.closeBranch("a")
        assertEquals(setOf("b", "c", "d", "e"), r.closed)
        assertEquals("a,f", shape(r.tree))
    }

    @Test fun closeBranchUnknownIdDoesNothing() {
        assertTrue(sample().closeBranch("zzz").closed.isEmpty())
    }

    // ---- close others

    @Test fun closeOthersMakesTheTabAndItsChildrenATopLevelBranch() {
        // keep b: its subtree becomes a top-level branch; a (its parent), c and f close
        val r = sample().closeOthers("b")
        assertEquals(setOf("a", "c", "f"), r.closed)
        assertEquals("b(d,e)", shape(r.tree))
    }

    @Test fun closeOthersFromLeaf() {
        val r = sample().closeOthers("d")
        assertEquals(setOf("a", "b", "c", "e", "f"), r.closed)
        assertEquals("d", shape(r.tree))
    }

    @Test fun closeOthersKeepsLockedTabsAtNearestRemainingAncestor() {
        // lock e (under b) and f (top level); keep c. a, b, d close; e has no ancestor left, so it
        // goes to the top level; c comes first.
        val t = sample().setLocked("e", true).setLocked("f", true)
        val r = t.closeOthers("c")
        assertEquals(setOf("a", "b", "d"), r.closed)
        assertEquals("c,e,f", shape(r.tree))
    }

    @Test fun closeOthersKeepsALockedAncestorButTheTabStillGoesToTheTopLevel() {
        val t = sample().setLocked("a", true)
        val r = t.closeOthers("d")
        assertEquals(setOf("b", "c", "e", "f"), r.closed)
        assertEquals("d,a", shape(r.tree))
    }

    // ---- close all other tabs

    @Test fun closeAllOtherTabsLeavesOnlyTheTabEvenIfItHasChildren() {
        val r = sample().closeAllOtherTabs("b")
        assertEquals(setOf("a", "c", "d", "e", "f"), r.closed)
        assertEquals("b", shape(r.tree))
    }

    @Test fun closeAllOtherTabsKeepsLockedTabsAndMovesThemToTheNearestRemainingAncestor() {
        // lock d (under b) and f (top level); keep b: a, c, e close; b is now top level (its parent a closed)
        val t = sample().setLocked("d", true).setLocked("f", true)
        val r = t.closeAllOtherTabs("b")
        assertEquals(setOf("a", "c", "e"), r.closed)
        assertEquals("b(d),f", shape(r.tree))
    }

    @Test fun closeAllOtherTabsKeepsALockedAncestorAndTheTabStaysUnderIt() {
        val t = sample().setLocked("a", true)
        val r = t.closeAllOtherTabs("d")
        assertEquals(setOf("b", "c", "e", "f"), r.closed)
        assertEquals("a(d)", shape(r.tree))
    }

    @Test fun closeAllOtherTabsWithNothingToCloseDoesNothing() {
        val only = tree("a:-")
        assertTrue(only.closeAllOtherTabs("a").closed.isEmpty())
        assertTrue(sample().closeAllOtherTabs("zzz").closed.isEmpty())
        val allLocked = sample().setBranchLocked("a", true).setLocked("f", true)
        assertTrue(allLocked.closeAllOtherTabs("a").closed.isEmpty())
    }

    @Test fun closeOthersUnknownIdDoesNothing() {
        assertTrue(sample().closeOthers("zzz").closed.isEmpty())
    }

    // ---- locking

    @Test fun lockAppliesToOneNodeOnly() {
        val t = sample().setLocked("b", true)
        assertTrue(t["b"]!!.locked)
        assertFalse(t["d"]!!.locked)
        assertFalse(t["a"]!!.locked)
    }

    @Test fun lockBranchLocksTheWholeSubtreeAndUnlockReverses() {
        val locked = sample().setBranchLocked("b", true)
        assertEquals(setOf("b", "d", "e"), locked.ids.filter { locked[it]!!.locked }.toSet())
        val open = locked.setBranchLocked("b", false)
        assertTrue(open.ids.none { open[it]!!.locked })
    }

    @Test fun bulkCloseNeverClosesLockedTabs() {
        val t = sample().setBranchLocked("a", true)   // a, b, c, d, e locked; f is not
        assertTrue(t.closeBranch("a").closed.isEmpty())
        assertTrue(t.closeTab("b").closed.isEmpty())
        // closing everything else keeps all the locked tabs where they are
        val r = t.closeOthers("f")
        assertTrue(r.closed.isEmpty())
        assertEquals(shape(t), shape(r.tree))
    }

    // ---- fold and visible rows

    @Test fun collapsedNodeHidesItsDescendants() {
        val t = sample().setCollapsed("a", true)
        val rows = t.visibleRows()
        assertEquals(listOf("a", "f"), rows.map { it.node.id })
        assertTrue(rows.first { it.node.id == "a" }.hasChildren)
        assertFalse(rows.first { it.node.id == "f" }.hasChildren)
    }

    @Test fun visibleRowsCarryDepth() {
        assertEquals(
            listOf("a" to 0, "b" to 1, "d" to 2, "e" to 2, "c" to 1, "f" to 0),
            sample().visibleRows().map { it.node.id to it.depth },
        )
    }

    // ---- move

    @Test fun moveMakesNodeLastChildOfTarget() {
        val t = sample().move("f", "c", 0)!!
        assertEquals("a(b(d,e),c(f))", shape(t))
    }

    @Test fun moveReordersWithinSameParent() {
        // take e out of b and put it first: index counts after removal
        val t = sample().move("e", "b", 0)!!
        assertEquals("a(b(e,d),c),f", shape(t))
        val last = sample().move("d", "b", 99)!!
        assertEquals("a(b(e,d),c),f", shape(last))
    }

    @Test fun moveToTopLevelAtPosition() {
        val t = sample().move("d", null, 1)!!
        assertEquals("a(b(e),c),d,f", shape(t))
    }

    @Test fun moveKeepsOrdersContiguousInBothParents() {
        val t = sample().move("d", "c", 0)!!
        assertEquals(listOf(0), t.children("b").map { it.order })
        assertEquals(listOf(0), t.children("c").map { it.order })
    }

    @Test fun moveCarriesTheSubtreeAlong() {
        assertEquals("a(c),f(b(d,e))", shape(sample().move("b", "f", 0)!!))
    }

    @Test fun moveCannotPutNodeUnderItself() {
        assertNull(sample().move("b", "b", 0))
    }

    @Test fun moveCannotPutNodeUnderItsDescendant() {
        assertNull(sample().move("a", "d", 0))
        assertNull(sample().move("a", "e", 0))
    }

    @Test fun moveRejectsUnknownIds() {
        assertNull(sample().move("zzz", null, 0))
        assertNull(sample().move("a", "zzz", 0))
    }

    @Test fun moveDoesNotChangeOpenedFrom() {
        val t = tree("a:-", "b:-").add("c", "a", openedFrom = "b").move("c", "b", 0)!!
        assertEquals("b", t["c"]!!.parentId)
        assertEquals("b", t["c"]!!.openedFrom)
    }

    @Test fun moveAllowsLockedNodes() {
        val t = sample().setLocked("d", true).move("d", "c", 0)!!
        assertTrue(t["d"]!!.locked)
    }

    // ---- restore from disk

    @Test fun serializeThenParseGivesTheSameTree() {
        val t = sample().setLocked("b", true).setCollapsed("a", true).add("g", "c", openedFrom = "f")
        val back = TabTree.parse(t.serialize())
        assertNotNull(back)
        assertEquals(t.serialize(), back!!.serialize())
        assertEquals(shape(t), shape(back))
        assertTrue(back["b"]!!.locked)
        assertTrue(back["a"]!!.collapsed)
        assertEquals("f", back["g"]!!.openedFrom)
    }

    @Test fun restoreFromAFileOnDisk() {
        val file = Files.createTempFile("epicormick-tree", ".txt")
        try {
            val t = sample().setLocked("e", true)
            Files.writeString(file, t.serialize())
            val back = TabTree.parse(Files.readString(file))
            assertEquals(shape(t), shape(back!!))
            assertTrue(back["e"]!!.locked)
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test fun emptyTreeRoundTrips() {
        val back = TabTree.parse(TabTree.EMPTY.serialize())
        assertNotNull(back)
        assertEquals(0, back!!.size)
    }

    @Test fun parseRejectsDamagedData() {
        val header = "epicormick-tree 1\n"
        val bad = listOf(
            "",
            "garbage",
            "epicormick-tree 2\na\t\t0\t0\t0\t\n",
            header + "a\t\t0\t0\n",                                   // too few fields
            header + "a\t\tx\t0\t0\t\n",                              // order not a number
            header + "a\t\t0\t2\t0\t\n",                              // flag not 0/1
            header + "a\t\t0\t0\t0\t\na\t\t1\t0\t0\t\n",              // duplicate id
            header + "a\tnope\t0\t0\t0\t\n",                          // unknown parent
            header + "a\tb\t0\t0\t0\t\nb\ta\t0\t0\t0\t\n",            // cycle
            header + "a b\t\t0\t0\t0\t\n",                            // invalid id
        )
        for (text in bad) assertNull("should be rejected: $text", TabTree.parse(text))
    }

    @Test fun parseRenumbersOrderGapsAndDropsDanglingOpenedFrom() {
        val text = "epicormick-tree 1\n" +
            "a\t\t5\t0\t0\t\n" +
            "b\ta\t9\t0\t0\tghost\n" +
            "c\ta\t2\t0\t0\t\n"
        val t = TabTree.parse(text)!!
        assertEquals("a(c,b)", shape(t))
        assertEquals(listOf(0, 1), t.children("a").map { it.order })
        assertNull(t["b"]!!.openedFrom)
    }

    @Test fun treeAfterClosesStillRestores() {
        val t = sample().setLocked("d", true).closeBranch("b").tree
        assertEquals(shape(t), shape(TabTree.parse(t.serialize())!!))
    }

    // ---- undo

    @Test fun undoRestoresTheTreeBeforeABulkClose() {
        val u = UndoableTree(sample())
        val before = u.tree
        u.setUndoable(u.tree.closeBranch("b"))
        assertEquals("a(c),f", shape(u.tree))
        assertTrue(u.canUndo)
        assertTrue(u.undo())
        assertSame(before, u.tree)
        assertFalse(u.canUndo)
    }

    @Test fun undoWorksForCloseOthersToo() {
        val u = UndoableTree(sample())
        u.setUndoable(u.tree.closeOthers("d"))
        assertTrue(u.undo())
        assertEquals(shape(sample()), shape(u.tree))
    }

    @Test fun anyOtherChangeEndsUndo() {
        val u = UndoableTree(sample())
        u.setUndoable(u.tree.closeBranch("b"))
        u.set(u.tree.add("g", null))
        assertFalse(u.canUndo)
        assertFalse(u.undo())
    }

    @Test fun aCloseThatClosedNothingIsNotUndoable() {
        val u = UndoableTree(sample().setBranchLocked("a", true))
        u.setUndoable(u.tree.closeBranch("a"))   // everything in it is locked
        assertFalse(u.canUndo)
    }

    @Test fun replaceKeepingUndoLeavesUndoAvailable() {
        val u = UndoableTree(tree("a:-"))
        val before = u.tree
        u.setUndoable(u.tree.closeBranch("a"))
        u.replaceKeepingUndo(u.tree.add("fresh", null))
        assertTrue(u.canUndo)
        assertSame(before, u.undoSnapshot)
        assertTrue(u.undo())
        assertSame(before, u.tree)
    }

    @Test fun neighbourWalksChildrenThenTheNextBranchAndWraps() {
        val tree = TabTree.EMPTY.add("a", null).add("b", null).add("a1", "a").add("a2", "a").setCollapsed("a", true)
        val forward = generateSequence("a") { tree.neighbour(it, forward = true) }.take(5).toList()
        assertEquals(listOf("a", "a1", "a2", "b", "a"), forward)
        assertEquals("b", tree.neighbour("a", forward = false))
        assertEquals("a2", tree.neighbour("b", forward = false))
    }

    @Test fun neighbourSkipsATabAndNeedsAnotherOne() {
        val tree = TabTree.EMPTY.add("a", null).add("b", null).add("c", null)
        assertEquals("c", tree.neighbour("a", forward = true, skip = "b"))
        assertNull(TabTree.EMPTY.add("a", null).neighbour("a", forward = true))
        assertNull(TabTree.EMPTY.add("a", null).add("b", null).neighbour("a", forward = true, skip = "b"))
        assertNull(tree.neighbour("unknown", forward = true))
    }
}
