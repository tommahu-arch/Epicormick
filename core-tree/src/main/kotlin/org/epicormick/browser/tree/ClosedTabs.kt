/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.tree

import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/**
 * One tab of a closed group. Groups are stored in tree order, so a node's parent always comes before it.
 * [parentRef] is the index (in the group) of its parent when that was closed as well, else -1; then
 * [anchorParentId] is the tab it hung under (null = top level) and [anchorIndex] its place among the siblings.
 */
data class ClosedNode(
    val parentRef: Int,
    val anchorParentId: String?,
    val anchorIndex: Int,
    val url: String,
    val title: String,
)

/** Everything one close action closed (one tab, a branch, or all the other branches), with when. */
data class ClosedEntry(val id: String, val closedAt: Long, val nodes: List<ClosedNode>)

/** The result of [ClosedTabs.restore]: the new tree and the new ids, in the order of the entry's nodes. */
class Restored(val tree: TabTree, val ids: List<String>)

/**
 * The "recently closed tabs" list: pure rules, no Android. Only addresses and titles are kept.
 * Newest first, at most [MAX] entries.
 */
object ClosedTabs {
    const val MAX = 25
    private const val HEADER = "epicormick-closed 1"
    private val ID = Regex("[A-Za-z0-9_-]+")

    /**
     * Describes what a close action is about to remove: [closed] are ids in [tree] (the tree as it is before
     * the close). [infoOf] gives (address, title) of a tab. Returns null if there is nothing worth keeping
     * (nothing closed, or only blank tabs).
     */
    fun snapshot(
        tree: TabTree,
        closed: Set<String>,
        infoOf: (String) -> Pair<String, String>?,
        id: String,
        nowMs: Long,
    ): ClosedEntry? {
        val ordered = tree.preorder().map { it.id }.filter { it in closed }
        if (ordered.isEmpty()) return null
        val position = ordered.withIndex().associate { (i, tabId) -> tabId to i }
        val nodes = ordered.map { tabId ->
            val node = tree.get(tabId)!!
            val (url, title) = infoOf(tabId) ?: ("" to "")
            val parentRef = node.parentId?.let { position[it] } ?: -1
            ClosedNode(
                parentRef = parentRef,
                anchorParentId = if (parentRef >= 0) null else node.parentId,
                anchorIndex = if (parentRef >= 0) 0 else tree.children(node.parentId).indexOfFirst { it.id == tabId },
                url = url,
                title = title,
            )
        }
        if (nodes.all { it.url.isBlank() || it.url == "about:blank" }) return null
        return ClosedEntry(id, nowMs, nodes)
    }

    /**
     * Puts the entry's tabs back: each root goes under its old parent if that tab is still there (else at the
     * top level), at its old place among the siblings; the rest hang under their restored parents.
     * A collapsed parent is unfolded so the restored tabs are visible.
     */
    fun restore(tree: TabTree, entry: ClosedEntry, newId: () -> String): Restored {
        var result = tree
        val ids = ArrayList<String>()
        for (node in entry.nodes) {
            val id = newId()
            val parent = if (node.parentRef in ids.indices) ids[node.parentRef] else node.anchorParentId?.takeIf { it in result }
            if (parent != null) result = result.setCollapsed(parent, false)
            result = result.add(id, parent)
            if (node.parentRef !in ids.indices) result = result.move(id, parent, node.anchorIndex) ?: result
            ids += id
        }
        return Restored(result, ids)
    }

    /** Adds [entry] at the front, dropping the oldest beyond [MAX]. */
    fun push(list: List<ClosedEntry>, entry: ClosedEntry): List<ClosedEntry> = (listOf(entry) + list).take(MAX)

    fun serialize(list: List<ClosedEntry>): String = buildString {
        append(HEADER).append('\n')
        for (entry in list) {
            append("E\t").append(entry.id).append('\t').append(entry.closedAt).append('\n')
            for (n in entry.nodes) {
                append("N\t").append(n.parentRef).append('\t').append(n.anchorParentId.orEmpty()).append('\t')
                    .append(n.anchorIndex).append('\t').append(escapeField(n.url)).append('\t')
                    .append(escapeField(n.title)).append('\n')
            }
        }
    }

    /** Reads what [serialize] wrote. Returns null if the text is damaged. */
    fun parse(text: String): List<ClosedEntry>? {
        val lines = text.lines().filter { it.isNotEmpty() }
        if (lines.firstOrNull() != HEADER) return null
        val entries = ArrayList<Triple<String, Long, ArrayList<ClosedNode>>>()
        for (line in lines.drop(1)) {
            val f = line.split('\t')
            when (f[0]) {
                "E" -> {
                    if (f.size != 3 || !ID.matches(f[1])) return null
                    entries += Triple(f[1], f[2].toLongOrNull() ?: return null, ArrayList())
                }
                "N" -> {
                    if (f.size != 6 || entries.isEmpty()) return null
                    val nodes = entries.last().third
                    val parentRef = f[1].toIntOrNull() ?: return null
                    if (parentRef < -1 || parentRef >= nodes.size) return null // a parent comes first
                    val anchor = f[2].ifEmpty { null }
                    if (anchor != null && !ID.matches(anchor)) return null
                    if (parentRef >= 0 && anchor != null) return null
                    val index = f[3].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                    nodes += ClosedNode(parentRef, anchor, index, unescapeField(f[4]) ?: return null, unescapeField(f[5]) ?: return null)
                }
                else -> return null
            }
        }
        if (entries.any { it.third.isEmpty() } || entries.map { it.first }.toSet().size != entries.size) return null
        return entries.map { (id, at, nodes) -> ClosedEntry(id, at, nodes) }.take(MAX)
    }
}
