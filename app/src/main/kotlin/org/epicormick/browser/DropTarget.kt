/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import kotlin.math.roundToInt
import org.epicormick.browser.tree.TabRow
import org.epicormick.browser.tree.TabTree

/** A drop as the tree understands it: under [parentId] (null = top level) at [index]. */
data class Placement(val parentId: String?, val index: Int)

/**
 * Where a drag would land. [highlightId] is set when the tab becomes the last child of a row
 * (the middle of the row); otherwise the drop is into the gap above row number [gap], drawn as a line
 * indented to [depth].
 */
data class Drop(val placement: Placement, val highlightId: String?, val gap: Int, val depth: Int)

/**
 * Works out where dropping [dragId] would land.
 *
 * [y] is the vertical position of the dragged tab in the list (rows are [rowHeight] tall) and [dx] how far
 * it was moved sideways ([indent] per level).
 * - The middle of a row makes the tab the last child of that row's tab, unless the tab was also moved
 *   sideways, which means "choose a level" instead.
 * - Near a row boundary the tab goes into that gap. Which level it takes is chosen by [dx]: from the
 *   level of the row below the gap (or the top level) up to a first child of the row above it.
 * Returns null where the tree would refuse the move (into its own branch).
 */
fun resolveDrop(
    tree: TabTree,
    rows: List<TabRow>,
    dragId: String,
    y: Float,
    dx: Float,
    rowHeight: Float,
    indent: Float,
): Drop? {
    if (rows.isEmpty() || rowHeight <= 0f || indent <= 0f) return null
    val start = rows.indexOfFirst { it.node.id == dragId }
    if (start < 0) return null
    val startDepth = rows[start].depth
    // The dragged tab's own rows (it and its visible descendants) are not part of the picture.
    val end = start + tree.descendants(dragId).count { id -> rows.any { it.node.id == id } }
    val i = Math.floor((y / rowHeight).toDouble()).toInt().coerceIn(0, rows.lastIndex)
    val fraction = y / rowHeight - i
    val inside = y >= 0f && y < rows.size * rowHeight

    val drop = if (inside && fraction in 0.25f..0.75f && kotlin.math.abs(dx) < indent / 2) {
        val target = rows[i]
        if (target.node.id == dragId) return null
        Drop(Placement(target.node.id, Int.MAX_VALUE), target.node.id, i, target.depth + 1)
    } else {
        val gap = if (y < 0f) 0 else if (!inside) rows.size else if (fraction < 0.5f) i else i + 1
        // Every gap around the dragged rows is the same place once they are taken out.
        val above = if (gap in start..end + 1) rows.getOrNull(start - 1) else rows.getOrNull(gap - 1)
        val below = if (gap in start..end + 1) rows.getOrNull(end + 1) else rows.getOrNull(gap)
        gapDrop(tree, above, below, dragId, gap, startDepth + (dx / indent).roundToInt())
    }
    return drop.takeIf { tree.move(dragId, it.placement.parentId, it.placement.index) != null }
}

private fun gapDrop(tree: TabTree, prev: TabRow?, next: TabRow?, dragId: String, gap: Int, wanted: Int): Drop {
    if (prev == null) return Drop(Placement(null, 0), null, gap, 0)
    val minDepth = next?.depth ?: 0
    val depth = wanted.coerceIn(minDepth, prev.depth + 1)
    if (depth == prev.depth + 1) return Drop(Placement(prev.node.id, 0), null, gap, depth)

    // Sit right after the row (prev or one of its ancestors) that is at this depth.
    val path = listOf(prev.node.id) + tree.ancestors(prev.node.id)
    val after = path[prev.depth - depth]
    val parent = tree[after]!!.parentId
    val siblings = tree.children(parent).map { it.id }
    val before = siblings.take(siblings.indexOf(after)).count { it != dragId }
    return Drop(Placement(parent, before + if (after != dragId) 1 else 0), null, gap, depth)
}
