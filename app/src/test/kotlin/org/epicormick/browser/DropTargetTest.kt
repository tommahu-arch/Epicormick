/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.tree.TabTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DropTargetTest {
    //  a ── b ── d
    //  │    └─── e
    //  └─ c
    //  f
    private val tree = TabTree.EMPTY.add("a", null).add("b", "a").add("c", "a").add("d", "b").add("e", "b").add("f", null)
    private val rows = tree.visibleRows()   // a b d e c f: rows 0..5, 10px tall, 10px per level

    private fun shape(t: TabTree, parent: String? = null): String =
        t.children(parent).joinToString(",") { n ->
            val kids = shape(t, n.id)
            if (kids.isEmpty()) n.id else "${n.id}($kids)"
        }

    /** Drops [id] at ([y], [dx]) and returns the resulting tree shape, or null if refused. */
    private fun drop(id: String, y: Float, dx: Float = 0f): String? {
        val d = resolveDrop(tree, rows, id, y, dx, 10f, 10f) ?: return null
        return shape(tree.move(id, d.placement.parentId, d.placement.index)!!)
    }

    @Test fun theMiddleOfARowMakesTheTabItsLastChildAndTheChildrenComeAlong() {
        assertEquals("a(c),f(b(d,e))", drop("b", 55f))
        assertEquals("b", resolveDrop(tree, rows, "f", 15f, 0f, 10f, 10f)!!.highlightId)
    }

    @Test fun sidewaysMovementPicksTheLevelInAGapBetweenLevels() {
        // the gap between e (level 2) and c (level 1): level 1 = after b, 2 = after e, 3 = first child of e
        assertEquals("a(b(d,e),f,c)", drop("f", 40f, 0f))
        assertEquals("a(b(d,e,f),c)", drop("f", 40f, 20f))
        assertEquals("a(b(d,e(f)),c)", drop("f", 40f, 30f))
    }

    @Test fun droppingInTheGapBelowTheLastOfABranchCanLeaveTheBranchOrStayInIt() {
        // gap between c (level 1) and f (level 0), moving b: level 1 puts b after c, level 0 after a
        assertEquals("a(c,b(d,e)),f", drop("b", 50f, 0f))
        assertEquals("a(c),b(d,e),f", drop("b", 50f, -10f))
    }

    @Test fun anIntermediateLevelCanBeChosen() {
        // move f into the gap between d and e (both level 2): level 2 = between them, level 3 = first child of d
        assertEquals("a(b(d,f,e),c)", drop("f", 30f, 20f))
        assertEquals("a(b(d(f),e),c)", drop("f", 30f, 30f))
    }

    @Test fun slidingLeftWithoutMovingUpOrDownRaisesATabOutOfItsBranch() {
        // c is the last child of a; sliding it one level left, staying on its own row, makes it a root after a
        assertEquals("a(b(d,e)),c,f", drop("c", 45f, -10f))
        // sliding right goes into b, after e; further right makes it the first child of e
        assertEquals("a(b(d,e,c)),f", drop("c", 45f, 10f))
        assertEquals("a(b(d,e(c))),f", drop("c", 45f, 20f))
    }

    @Test fun theTopOfTheListIsTheTopLevel() {
        assertEquals("f,a(b(d,e),c)", drop("f", -5f))
    }

    @Test fun droppingIntoItsOwnBranchOrOnItselfIsRefused() {
        assertNull(drop("b", 25f))        // middle of d, a descendant of b
        assertNull(drop("b", 15f))        // middle of b itself
        assertEquals("a(b(d,e),c),f", drop("a", 40f, 10f))   // a stays where it is: it cannot go under e
    }
}
