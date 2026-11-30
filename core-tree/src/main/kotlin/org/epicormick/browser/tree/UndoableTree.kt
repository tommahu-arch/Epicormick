/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

/**
 * Holds the current [TabTree] and, after a bulk close, the tree as it was before it.
 * Undo is available until the next change of any kind, which keeps it unambiguous.
 */
class UndoableTree(initial: TabTree = TabTree.EMPTY) {
    var tree: TabTree = initial
        private set

    /** The tree before the last bulk close, or null if undo is not available. */
    var undoSnapshot: TabTree? = null
        private set

    val canUndo: Boolean get() = undoSnapshot != null

    /** A change that cannot be undone. It also ends any pending undo. */
    fun set(newTree: TabTree) {
        tree = newTree
        undoSnapshot = null
    }

    /**
     * Replaces the current tree without ending a pending undo. For changes that belong to the same
     * action, such as the fresh tab opened when a bulk close empties the tree.
     */
    fun replaceKeepingUndo(newTree: TabTree) {
        tree = newTree
    }

    /** A bulk close: [result] becomes current and the old tree can be restored with [undo]. */
    fun setUndoable(result: CloseResult) {
        if (result.closed.isEmpty()) return
        undoSnapshot = tree
        tree = result.tree
    }

    /** Restores the tree from before the last bulk close. Returns false if there is nothing to undo. */
    fun undo(): Boolean {
        val snapshot = undoSnapshot ?: return false
        tree = snapshot
        undoSnapshot = null
        return true
    }
}
