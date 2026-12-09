/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.BookmarkTree.Companion.ROOT_ID
import org.epicormick.browser.bookmarks.Item
import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/**
 * One bookmark or folder as sync sees it. [extra] is a folder's icon or a bookmark's address. A [deleted] record
 * keeps only the id and the time, so the item does not come back and its title and address do not linger.
 */
data class SyncItem(
    val id: String,
    val folder: Boolean,
    val parentId: String?,
    val title: String,
    val extra: String,
    val changed: Long,
    val deleted: Boolean = false,
)

/** The order inside one folder, and when the user last rearranged it (0 = never). */
data class SyncOrder(val ids: List<String>, val changed: Long)

/**
 * The bookmarks of one device with what is needed to merge them with another's. Immutable.
 *
 * Rules:
 * - [record] compares the tree with this state and stamps what differs. Only a real rearrangement stamps a
 *   folder's order: adding or removing something does not, so it cannot undo a rearrangement made elsewhere.
 * - [merge]: for each item the latest change wins, a deletion included. Merging is the same in both directions.
 * - Nothing live is lost: an item whose folder is gone, or folders moved into each other, go to Bookmarks.
 */
class SyncState private constructor(
    val items: Map<String, SyncItem>,
    /** Keyed by folder id; [TOP] is the ribbon. */
    val orders: Map<String, SyncOrder>,
) {
    /** This state brought up to date with [tree], changes stamped [now] (milliseconds). */
    fun record(tree: BookmarkTree, now: Long): SyncState {
        // A new stamp is always later than the one it replaces, even if this device's clock is behind.
        fun stamp(old: Long) = maxOf(now, old + 1)

        val newItems = HashMap(items)
        for (id in tree.ids) {
            val item = tree[id] ?: continue
            val extra = when (item) {
                is Item.Folder -> item.icon.orEmpty()
                is Item.Bookmark -> item.url
            }
            val old = items[id]
            val seen = SyncItem(id, item is Item.Folder, item.parentId, item.title, extra, old?.changed ?: 0)
            if (seen == old) continue
            // The Bookmarks folder exists everywhere from the start: a device's first sight of it is no change.
            newItems[id] = seen.copy(changed = if (old != null) stamp(old.changed) else if (id == ROOT_ID) 0 else now)
        }
        for (old in items.values) {
            if (!old.deleted && old.id !in tree) newItems[old.id] = tombstone(old.id, old.folder, stamp(old.changed))
        }

        val newOrders = HashMap<String, SyncOrder>()
        val folders = listOf(TOP) + tree.ids.filter { tree[it] is Item.Folder }
        for (key in folders) {
            val ids = tree.children(key.ifEmpty { null }).map { it.id }
            val old = orders[key]
            newOrders[key] = if (old == null) {
                SyncOrder(ids, 0)
            } else {
                val before = old.ids.toSet()
                val after = ids.toSet()
                val rearranged = old.ids.filter { it in after } != ids.filter { it in before }
                SyncOrder(ids, if (rearranged) stamp(old.changed) else old.changed)
            }
        }
        return SyncState(newItems, newOrders)
    }

    /** Both sides' changes. */
    fun merge(other: SyncState): SyncState {
        val mergedItems = HashMap(items)
        for ((id, theirs) in other.items) {
            val mine = mergedItems[id]
            mergedItems[id] = if (mine == null) theirs else later(mine, theirs)
        }
        val mergedOrders = HashMap(orders)
        for ((key, theirs) in other.orders) {
            val mine = mergedOrders[key]
            mergedOrders[key] = if (mine == null) theirs else mergeOrder(mine, theirs)
        }
        return normalized(mergedItems, mergedOrders)
    }

    /**
     * For a device's first sync, before [merge]: where this state and [remote] each made their own copy of the
     * same thing (a folder with the same name, or a bookmark with the same address, in the same folder), this
     * one takes the remote's, so it does not appear twice.
     */
    fun joinedWith(remote: SyncState): SyncState {
        val renamed = HashMap<String, String>() // my id -> the remote's
        val taken = HashSet<String>()
        fun match(key: String) {
            val parent = key.ifEmpty { null }
            val parentThere = parent?.let { renamed[it] ?: it }
            for (id in orders[key]?.ids.orEmpty()) {
                val mine = items[id] ?: continue
                if (mine.deleted) continue
                if (id !in remote.items) {
                    val theirs = remote.items.values.filter {
                        !it.deleted && it.id !in items && it.id !in taken &&
                            it.folder == mine.folder && it.parentId == parentThere &&
                            if (mine.folder) it.title == mine.title else it.extra == mine.extra
                    }.minByOrNull { it.id }
                    if (theirs != null) {
                        renamed[id] = theirs.id
                        taken += theirs.id
                    }
                }
                if (mine.folder) match(id)
            }
        }
        match(TOP)

        fun there(id: String) = renamed[id] ?: id
        val newItems = HashMap<String, SyncItem>()
        for (item in items.values) {
            if (item.id in renamed) continue // the remote's record stands for it
            newItems[item.id] = item.copy(parentId = item.parentId?.let(::there))
        }
        for (id in renamed.values) newItems[id] = remote.items.getValue(id)
        val newOrders = orders.entries.associate { (key, order) ->
            there(key) to order.copy(ids = order.ids.map(::there))
        }
        return SyncState(newItems, newOrders)
    }

    /** The bookmarks this state describes. */
    fun toTree(): BookmarkTree {
        val state = normalized(items, orders)
        var tree = BookmarkTree.INITIAL
        state.items.getValue(ROOT_ID).extra.ifEmpty { null }?.let { tree = tree.setIcon(ROOT_ID, it) ?: tree }
        fun fill(key: String) {
            for (id in state.orders[key]?.ids.orEmpty()) {
                val item = state.items.getValue(id)
                if (id != ROOT_ID) {
                    tree = if (item.folder) {
                        tree.addFolder(id, item.parentId, item.title, item.extra.ifEmpty { null })
                    } else {
                        tree.addBookmark(id, item.parentId!!, item.title, item.extra)
                    }
                }
                if (item.folder) fill(id)
            }
        }
        fill(TOP)
        return tree
    }

    /** A text form. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append(' ').append(VERSION).append('\n')
        for (i in items.values.sortedBy { it.id }) {
            append("I\t").append(i.id).append('\t').append(if (i.folder) "F" else "B").append('\t')
                .append(if (i.deleted) "1" else "0").append('\t').append(i.changed).append('\t')
                .append(i.parentId.orEmpty()).append('\t').append(escapeField(i.title)).append('\t')
                .append(escapeField(i.extra)).append('\n')
        }
        for ((key, order) in orders.entries.sortedBy { it.key }) {
            append("O\t").append(key).append('\t').append(order.changed).append('\t')
                .append(order.ids.joinToString(",")).append('\n')
        }
    }

    override fun equals(other: Any?): Boolean = other is SyncState && items == other.items && orders == other.orders
    override fun hashCode(): Int = 31 * items.hashCode() + orders.hashCode()
    override fun toString(): String = serialize()

    /** What [parse] found. */
    sealed class Parsed {
        data class Ok(val state: SyncState) : Parsed()
        /** Written by a newer version of the app: leave it alone. */
        data object Newer : Parsed()
        data object Damaged : Parsed()
    }

    companion object {
        /** The key of the ribbon's order. */
        const val TOP = ""
        const val VERSION = 1
        private const val HEADER = "epicormick-sync"

        /** A device that has recorded nothing yet. */
        val EMPTY = SyncState(emptyMap(), emptyMap())

        fun parse(text: String): Parsed {
            val lines = text.lines().filter { it.isNotEmpty() }
            val header = lines.firstOrNull()?.split(' ') ?: return Parsed.Damaged
            if (header.size != 2 || header[0] != HEADER) return Parsed.Damaged
            val version = header[1].toIntOrNull() ?: return Parsed.Damaged
            if (version > VERSION) return Parsed.Newer
            if (version != VERSION) return Parsed.Damaged

            val items = HashMap<String, SyncItem>()
            val orders = HashMap<String, SyncOrder>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                when {
                    f[0] == "I" && f.size == 8 -> {
                        val id = f[1].takeIf(BookmarkTree::isValidId) ?: return Parsed.Damaged
                        val folder = when (f[2]) { "F" -> true; "B" -> false; else -> return Parsed.Damaged }
                        val deleted = when (f[3]) { "1" -> true; "0" -> false; else -> return Parsed.Damaged }
                        val changed = f[4].toLongOrNull() ?: return Parsed.Damaged
                        val parent = f[5].ifEmpty { null }
                        if (parent != null && !BookmarkTree.isValidId(parent)) return Parsed.Damaged
                        val title = unescapeField(f[6]) ?: return Parsed.Damaged
                        val extra = unescapeField(f[7]) ?: return Parsed.Damaged
                        if (!folder && !deleted && extra.isEmpty()) return Parsed.Damaged
                        items[id] = SyncItem(id, folder, parent, title, extra, changed, deleted)
                    }
                    f[0] == "O" && f.size == 4 -> {
                        val changed = f[2].toLongOrNull() ?: return Parsed.Damaged
                        val ids = if (f[3].isEmpty()) emptyList() else f[3].split(',')
                        if (!ids.all(BookmarkTree::isValidId)) return Parsed.Damaged
                        orders[f[1]] = SyncOrder(ids, changed)
                    }
                    else -> return Parsed.Damaged
                }
            }
            return Parsed.Ok(SyncState(items, orders))
        }

        private fun tombstone(id: String, folder: Boolean, changed: Long) =
            SyncItem(id, folder, null, "", "", changed, deleted = true)

        /** The later of two records of one item. A tie is settled the same way whichever side asks. */
        private fun later(a: SyncItem, b: SyncItem): SyncItem {
            val order = compareValuesBy(a, b, { it.changed }, { !it.deleted }, { it.parentId.orEmpty() }, { it.title }, { it.extra })
            return if (order >= 0) a else b
        }

        /** The later arrangement, with what only the other side lists put after the same neighbour as there. */
        private fun mergeOrder(a: SyncOrder, b: SyncOrder): SyncOrder {
            val order = compareValuesBy(a, b, { it.changed }, { it.ids.size }, { it.ids.joinToString(",") })
            val (winner, other) = if (order >= 0) a to b else b to a
            val ids = winner.ids.toMutableList()
            val present = ids.toHashSet()
            var after = -1
            for (id in other.ids) {
                if (id in present) {
                    after = ids.indexOf(id)
                } else {
                    ids.add(++after, id)
                    present += id
                }
            }
            return SyncOrder(ids, winner.changed)
        }

        /** Repairs what two sets of changes can break, and makes the orders list exactly the live items. */
        private fun normalized(items: Map<String, SyncItem>, orders: Map<String, SyncOrder>): SyncState {
            val all = HashMap(items)
            val root = all[ROOT_ID]?.takeIf { !it.deleted }
            all[ROOT_ID] = SyncItem(ROOT_ID, true, null, BookmarkTree.ROOT_TITLE, root?.extra.orEmpty(), root?.changed ?: 0)
            val live = all.values.filter { !it.deleted }.map { it.id }.sorted()

            for (id in live) {
                val item = all.getValue(id)
                if (id == ROOT_ID) continue
                val parent = item.parentId?.let { all[it] }
                val lost = if (item.parentId == null) !item.folder else parent == null || parent.deleted || !parent.folder
                if (lost) all[id] = item.copy(parentId = ROOT_ID)
            }
            // Folders moved into each other: the one moved longest ago comes out, into Bookmarks.
            for (id in live) {
                val path = ArrayList<String>()
                var current: String? = id
                while (current != null && current !in path) {
                    path += current
                    current = all.getValue(current).parentId
                }
                if (current == null) continue
                val cycle = path.subList(path.indexOf(current), path.size)
                val out = cycle.map(all::getValue).minWith(compareBy({ it.changed }, { it.id }))
                all[out.id] = out.copy(parentId = ROOT_ID)
            }

            val children = live.map(all::getValue).groupBy { it.parentId ?: TOP }
            val newOrders = HashMap<String, SyncOrder>()
            for (key in listOf(TOP) + live.filter { all.getValue(it).folder }) {
                val here = children[key].orEmpty()
                val ids = here.mapTo(HashSet()) { it.id }
                val listed = orders[key]?.ids.orEmpty().filter { it in ids }.distinct()
                val known = listed.toHashSet()
                val rest = here.filter { it.id !in known }.sortedWith(compareBy({ it.changed }, { it.id })).map { it.id }
                var result = listed + rest
                if (key == TOP) result = listOf(ROOT_ID) + (result - ROOT_ID)
                newOrders[key] = SyncOrder(result, orders[key]?.changed ?: 0)
            }
            return SyncState(all, newOrders)
        }
    }
}
