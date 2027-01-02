/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

/** One line of the visible tree: [node] at [depth], [hasChildren] tells whether it can be folded. */
data class TabRow(val node: TabNode, val depth: Int, val hasChildren: Boolean)

/** The outcome of a close operation: the new [tree] and the ids that were actually [closed]. */
data class CloseResult(val tree: TabTree, val closed: Set<String>)

/**
 * The tab tree. Immutable: every operation returns a new tree, so undo is keeping the old one.
 * Pure Kotlin on purpose: no Android, no Gecko.
 *
 * Rules (CLAUDE.md, "Tab tree"):
 * - Closing one tab keeps its children, which take its place one level up, in the same order.
 * - A locked tab is never closed by [closeTab], [closeBranch] or [closeOthers]. A locked tab whose
 *   ancestors are closed moves to its nearest remaining ancestor (or to the top level).
 * - Locking applies to one node; [setBranchLocked] is the separate branch action.
 * - A move that would put a node under itself or one of its descendants is refused.
 */
class TabTree private constructor(private val byId: Map<String, TabNode>) {

    val size: Int get() = byId.size
    val ids: Set<String> get() = byId.keys

    operator fun contains(id: String): Boolean = id in byId
    operator fun get(id: String): TabNode? = byId[id]

    /** Children of [parentId] (null = top level), in sibling order. */
    fun children(parentId: String?): List<TabNode> =
        byId.values.filter { it.parentId == parentId }.sortedBy { it.order }

    fun roots(): List<TabNode> = children(null)

    /** Ancestors of [id], nearest first. Empty for a top-level or unknown node. */
    fun ancestors(id: String): List<String> {
        val result = ArrayList<String>()
        var current = byId[id]?.parentId
        while (current != null) {
            result += current
            current = byId[current]?.parentId
        }
        return result
    }

    /** Descendants of [id] in depth-first order, [id] itself excluded. */
    fun descendants(id: String): List<String> {
        val result = ArrayList<String>()
        fun walk(parent: String) {
            for (child in children(parent)) {
                result += child.id
                walk(child.id)
            }
        }
        if (id in byId) walk(id)
        return result
    }

    /** Every node, depth-first, ignoring folds. */
    fun preorder(): List<TabNode> {
        val result = ArrayList<TabNode>()
        fun walk(parent: String?) {
            for (child in children(parent)) {
                result += child
                walk(child.id)
            }
        }
        walk(null)
        return result
    }

    /**
     * The tab after [id] (before it if not [forward]) in [preorder]: a tab's children come before its next sibling,
     * folded or not, and the ends wrap around. [skip] is passed over. Null if there is no other tab to go to.
     */
    fun neighbour(id: String, forward: Boolean, skip: String? = null): String? {
        val order = preorder().map { it.id }.filter { it == id || it != skip }
        val i = order.indexOf(id)
        if (i < 0 || order.size < 2) return null
        return order[(i + if (forward) 1 else order.size - 1) % order.size]
    }

    /** What the tree view shows: depth-first, skipping everything under a collapsed node. */
    fun visibleRows(): List<TabRow> {
        val result = ArrayList<TabRow>()
        fun walk(parent: String?, depth: Int) {
            for (child in children(parent)) {
                val kids = children(child.id)
                result += TabRow(child, depth, kids.isNotEmpty())
                if (!child.collapsed) walk(child.id, depth + 1)
            }
        }
        walk(null, 0)
        return result
    }

    /** Adds [id] as the last child of [parentId] (null = top level). */
    fun add(id: String, parentId: String?, openedFrom: String? = null): TabTree {
        require(isValidId(id)) { "Invalid tab id: '$id'" }
        require(id !in byId) { "Duplicate tab id: $id" }
        require(parentId == null || parentId in byId) { "Unknown parent: $parentId" }
        val node = TabNode(id, parentId, children(parentId).size, openedFrom = openedFrom?.takeIf { it in byId })
        return TabTree(byId + (id to node))
    }

    /** Closes only [id]; its children move up. A locked tab is not closed. */
    fun closeTab(id: String): CloseResult {
        val node = byId[id]
        if (node == null || node.locked) return CloseResult(this, emptySet())
        return remove(setOf(id))
    }

    /** Closes [id] and everything below it, except locked tabs, which stay (see class doc). */
    fun closeBranch(id: String): CloseResult {
        if (id !in byId) return CloseResult(this, emptySet())
        val branch = listOf(id) + descendants(id)
        return remove(branch.filterNot { byId.getValue(it).locked }.toSet())
    }

    /**
     * "Close all other branches": [keepId] and everything below it become a top-level branch (the
     * first one); every other tab closes, except locked ones, which stay (see class doc).
     * If nothing would close, the tree is left as it is.
     */
    fun closeOthers(keepId: String): CloseResult {
        if (keepId !in byId) return CloseResult(this, emptySet())
        val keep = descendants(keepId).toSet() + keepId
        val closed = byId.values.filter { it.id !in keep && !it.locked }.map { it.id }.toSet()
        if (closed.isEmpty()) return CloseResult(this, emptySet())
        val result = remove(closed)
        return CloseResult(result.tree.move(keepId, null, 0) ?: result.tree, closed)
    }

    /**
     * "Close all other tabs": every tab but [keepId] closes, children included, except locked ones, which stay
     * (see class doc). Unlike [closeOthers], [keepId] keeps its place in the tree.
     * If nothing would close, the tree is left as it is.
     */
    fun closeAllOtherTabs(keepId: String): CloseResult {
        if (keepId !in byId) return CloseResult(this, emptySet())
        val closed = byId.values.filter { it.id != keepId && !it.locked }.map { it.id }.toSet()
        if (closed.isEmpty()) return CloseResult(this, emptySet())
        return remove(closed)
    }

    fun setLocked(id: String, locked: Boolean): TabTree = update(id) { it.copy(locked = locked) }

    /** Locks or unlocks [id] and all its descendants. */
    fun setBranchLocked(id: String, locked: Boolean): TabTree {
        if (id !in byId) return this
        val branch = (listOf(id) + descendants(id)).toSet()
        return TabTree(byId.mapValues { (k, v) -> if (k in branch) v.copy(locked = locked) else v })
    }

    fun setCollapsed(id: String, collapsed: Boolean): TabTree = update(id) { it.copy(collapsed = collapsed) }

    /**
     * Moves [id] under [newParentId] (null = top level) at [index] in that parent's child list,
     * counted after [id] has been taken out of it (so reordering within a parent works as expected).
     * "Drop on a node" is index = child count; "drop between nodes" is the gap's index.
     * Returns null if the move is not allowed: unknown ids, or a move under itself or a descendant.
     */
    fun move(id: String, newParentId: String?, index: Int): TabTree? {
        if (id !in byId) return null
        if (newParentId != null) {
            if (newParentId !in byId) return null
            if (newParentId == id || newParentId in descendants(id)) return null
        }
        val lists = HashMap<String?, MutableList<String>>()
        for (node in byId.values.sortedBy { it.order }) {
            lists.getOrPut(node.parentId) { ArrayList() } += node.id
        }
        lists.getValue(byId.getValue(id).parentId).remove(id)
        val target = lists.getOrPut(newParentId) { ArrayList() }
        target.add(index.coerceIn(0, target.size), id)

        val result = LinkedHashMap<String, TabNode>()
        for ((parent, list) in lists) {
            list.forEachIndexed { i, nodeId ->
                result[nodeId] = byId.getValue(nodeId).copy(parentId = parent, order = i)
            }
        }
        return TabTree(result)
    }

    /**
     * Makes [id], with everything below it, the last top-level branch, no longer opened from any tab.
     * Returns null for an unknown id.
     */
    fun moveToNewBranch(id: String): TabTree? =
        move(id, null, Int.MAX_VALUE)?.update(id) { it.copy(openedFrom = null) }

    /** A text form for saving to disk. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (node in preorder()) {
            append(node.id).append('\t')
                .append(node.parentId.orEmpty()).append('\t')
                .append(node.order).append('\t')
                .append(if (node.collapsed) '1' else '0').append('\t')
                .append(if (node.locked) '1' else '0').append('\t')
                .append(node.openedFrom.orEmpty()).append('\n')
        }
    }

    override fun toString(): String = "TabTree(${preorder().joinToString { it.id }})"

    private inline fun update(id: String, change: (TabNode) -> TabNode): TabTree {
        val node = byId[id] ?: return this
        return TabTree(byId + (id to change(node)))
    }

    /**
     * Removes [removed]. A surviving node whose parent is removed moves to its nearest surviving
     * ancestor, taking the place of the removed node (so the order is kept).
     */
    private fun remove(removed: Set<String>): CloseResult {
        if (removed.isEmpty()) return CloseResult(this, emptySet())
        fun survivors(parent: String?): List<String> =
            children(parent).flatMap { if (it.id in removed) survivors(it.id) else listOf(it.id) }

        val result = LinkedHashMap<String, TabNode>()
        fun place(parent: String?) {
            survivors(parent).forEachIndexed { i, id ->
                val node = byId.getValue(id)
                result[id] = node.copy(
                    parentId = parent,
                    order = i,
                    openedFrom = node.openedFrom?.takeIf { it !in removed },
                )
                place(id)
            }
        }
        place(null)
        return CloseResult(TabTree(result), removed)
    }

    companion object {
        private const val HEADER = "epicormick-tree 1"
        private val ID = Regex("[A-Za-z0-9_-]+")

        val EMPTY = TabTree(emptyMap())

        fun isValidId(id: String): Boolean = ID.matches(id)

        /** Reads what [serialize] wrote. Returns null if the text is damaged or inconsistent. */
        fun parse(text: String): TabTree? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != HEADER) return null
            val parsed = LinkedHashMap<String, TabNode>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != 6) return null
                val id = f[0]
                if (!isValidId(id) || id in parsed) return null
                val order = f[2].toIntOrNull() ?: return null
                if (f[3] !in setOf("0", "1") || f[4] !in setOf("0", "1")) return null
                parsed[id] = TabNode(
                    id = id,
                    parentId = f[1].ifEmpty { null },
                    order = order,
                    collapsed = f[3] == "1",
                    locked = f[4] == "1",
                    openedFrom = f[5].ifEmpty { null },
                )
            }
            if (parsed.values.any { it.parentId != null && it.parentId !in parsed }) return null

            // Rebuild from the roots: this drops nothing if the data is a proper tree, and a cycle
            // (unreachable from any root) shows up as a size mismatch. Orders are renumbered.
            val result = LinkedHashMap<String, TabNode>()
            fun place(parent: String?) {
                parsed.values.filter { it.parentId == parent }.sortedBy { it.order }.forEachIndexed { i, node ->
                    if (node.id in result) return
                    result[node.id] = node.copy(order = i, openedFrom = node.openedFrom?.takeIf { it in parsed })
                    place(node.id)
                }
            }
            place(null)
            return if (result.size == parsed.size) TabTree(result) else null
        }
    }
}
