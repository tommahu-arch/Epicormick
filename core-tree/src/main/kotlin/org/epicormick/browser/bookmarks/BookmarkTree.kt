/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.bookmarks

import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/** One entry of the speed dial: a [Folder] or a [Bookmark]. [order] is its place among its siblings. */
sealed class Item {
    abstract val id: String
    abstract val parentId: String?
    abstract val order: Int
    abstract val title: String

    /** [icon] is a key the UI understands (a built-in icon name or a stored file); null = generic folder. */
    data class Folder(
        override val id: String,
        override val parentId: String?,
        override val order: Int,
        override val title: String,
        val icon: String? = null,
    ) : Item()

    data class Bookmark(
        override val id: String,
        override val parentId: String?,
        override val order: Int,
        override val title: String,
        val url: String,
    ) : Item()

    internal fun placed(parent: String?, order: Int): Item = when (this) {
        is Folder -> copy(parentId = parent, order = order)
        is Bookmark -> copy(parentId = parent, order = order)
    }
}

/**
 * The speed dial: folders and bookmarks. Immutable; every change returns a new tree.
 * Pure Kotlin on purpose: no Android, no Gecko.
 *
 * Rules:
 * - Top-level folders (parent null) are the ribbon. [ROOT_ID] is always the first of them: it holds the
 *   bookmarks that are in no other folder. It cannot be renamed, moved or removed.
 * - Every bookmark lives in a folder. Folders nest to any depth.
 * - A move that would put a folder under itself or one of its descendants is refused.
 * - Removing a folder removes everything inside it; [removalCount] says how many items that is.
 *
 * Operations that the rules refuse (unknown id, the Bookmarks folder, a cycle...) return null.
 */
class BookmarkTree private constructor(private val byId: Map<String, Item>) {

    val size: Int get() = byId.size
    val ids: Set<String> get() = byId.keys

    operator fun contains(id: String): Boolean = id in byId
    operator fun get(id: String): Item? = byId[id]

    /** Items directly in [parentId] (null = the ribbon), in order. */
    fun children(parentId: String?): List<Item> =
        byId.values.filter { it.parentId == parentId }.sortedBy { it.order }

    /** The ribbon: Bookmarks first, then the other top-level folders. */
    fun ribbon(): List<Item.Folder> = children(null).filterIsInstance<Item.Folder>()

    /** Ancestors of [id], nearest first. For the ".." entry: the first one is where it leads. */
    fun ancestors(id: String): List<String> {
        val result = ArrayList<String>()
        var current = byId[id]?.parentId
        while (current != null) {
            result += current
            current = byId[current]?.parentId
        }
        return result
    }

    /** Everything under [id], depth first, [id] excluded. */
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

    /** The top-level (ribbon) folder that holds [id], or [id] itself if it is one. Null if unknown. */
    fun ribbonFolderOf(id: String): String? =
        if (id !in byId) null else (listOf(id) + ancestors(id)).last()

    fun findByUrl(url: String): Item.Bookmark? =
        byId.values.filterIsInstance<Item.Bookmark>().filter { it.url == url }.minByOrNull { it.order }

    /**
     * Folders and bookmarks anywhere in the tree that contain every word of [query], ignoring case: in the title,
     * or for a bookmark in its address. Title matches come first; otherwise tree order. Blank query: nothing.
     */
    fun search(query: String): List<Item> {
        val words = query.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        fun String.hasAll() = words.all { contains(it, ignoreCase = true) }
        fun inOrder(parent: String?): List<Item> = children(parent).flatMap { listOf(it) + inOrder(it.id) }
        val found = inOrder(null).filter {
            when (it) {
                is Item.Folder -> it.title.hasAll()
                is Item.Bookmark -> "${it.title} ${it.url}".hasAll()
            }
        }
        return found.sortedBy { if (it.title.hasAll()) 0 else 1 }
    }

    /**
     * Up to [limit] bookmarks the user may be typing the address of, ranked like the history's suggestions: an
     * address that starts with [typed] first, then a host with a part that starts with it, then bookmarks whose
     * title or address contain every typed word. The scheme and a leading "www." are ignored. Tree order breaks ties.
     */
    fun suggest(typed: String, limit: Int = 6): List<Item.Bookmark> {
        val query = bareAddress(typed.trim())
        if (query.isEmpty()) return emptyList()
        val words = query.split(Regex("\\s+"))
        fun inOrder(parent: String?): List<Item> = children(parent).flatMap { listOf(it) + inOrder(it.id) }
        return inOrder(null).filterIsInstance<Item.Bookmark>().mapNotNull { b ->
            val address = bareAddress(b.url)
            val rank = when {
                address.startsWith(query, ignoreCase = true) -> 0
                hostPartStarts(address, query) -> 1
                words.all { b.url.contains(it, ignoreCase = true) || b.title.contains(it, ignoreCase = true) } -> 2
                else -> return@mapNotNull null
            }
            rank to b
        }.sortedBy { it.first }.take(limit).map { it.second }
    }

    private fun bareAddress(address: String): String {
        var s = address
        for (prefix in listOf("https://", "http://", "www.")) {
            if (s.startsWith(prefix, ignoreCase = true)) s = s.substring(prefix.length)
        }
        return s
    }

    private fun hostPartStarts(address: String, query: String): Boolean {
        val end = address.indexOf('/').let { if (it < 0) address.length else it }
        return (1 until end).any { address[it - 1] == '.' && address.startsWith(query, it, ignoreCase = true) }
    }

    /** Adds a folder as the last child of [parentId] (null = a new ribbon folder). */
    fun addFolder(id: String, parentId: String?, title: String, icon: String? = null): BookmarkTree {
        requireNewId(id)
        requireFolderOrTop(parentId)
        return add(Item.Folder(id, parentId, children(parentId).size, title, icon))
    }

    /** Adds a bookmark as the last child of the folder [parentId]. */
    fun addBookmark(id: String, parentId: String, title: String, url: String): BookmarkTree {
        requireNewId(id)
        requireFolderOrTop(parentId)
        return add(Item.Bookmark(id, parentId, children(parentId).size, title, url))
    }

    fun rename(id: String, title: String): BookmarkTree? {
        if (id == ROOT_ID) return null
        val item = byId[id] ?: return null
        return replace(
            when (item) {
                is Item.Folder -> item.copy(title = title)
                is Item.Bookmark -> item.copy(title = title)
            },
        )
    }

    /** Sets a folder's icon (null = generic). Refused for bookmarks. */
    fun setIcon(id: String, icon: String?): BookmarkTree? {
        val folder = byId[id] as? Item.Folder ?: return null
        return replace(folder.copy(icon = icon))
    }

    fun setUrl(id: String, url: String): BookmarkTree? {
        val bookmark = byId[id] as? Item.Bookmark ?: return null
        return replace(bookmark.copy(url = url))
    }

    /**
     * Moves [id] (with what is inside it) under [newParentId] (null = the ribbon, folders only) at [index]
     * in that parent's list, counted after [id] has been taken out of it, so reordering works as expected.
     * On the ribbon the index never goes before the Bookmarks folder.
     */
    fun move(id: String, newParentId: String?, index: Int): BookmarkTree? {
        val item = byId[id] ?: return null
        if (id == ROOT_ID) return null
        if (newParentId == null) {
            if (item !is Item.Folder) return null
        } else {
            if (byId[newParentId] !is Item.Folder) return null
            if (newParentId == id || newParentId in descendants(id)) return null
        }
        val lists = HashMap<String?, MutableList<String>>()
        for (item in byId.values.sortedBy { it.order }) lists.getOrPut(item.parentId) { ArrayList() } += item.id
        lists.getValue(item.parentId).remove(id)
        val target = lists.getOrPut(newParentId) { ArrayList() }
        target.add(index.coerceIn(if (newParentId == null) 1 else 0, target.size), id)
        return renumbered(lists)
    }

    /** How many items [remove] would delete: [id] and everything inside it. 0 for the Bookmarks folder or an unknown id. */
    fun removalCount(id: String): Int = if (id == ROOT_ID || id !in byId) 0 else 1 + descendants(id).size

    /** Removes [id] and everything inside it. */
    fun remove(id: String): BookmarkTree? {
        if (id == ROOT_ID || id !in byId) return null
        val gone = descendants(id).toSet() + id
        val lists = HashMap<String?, MutableList<String>>()
        for (item in byId.values.sortedBy { it.order }) {
            if (item.id !in gone) lists.getOrPut(item.parentId) { ArrayList() } += item.id
        }
        return renumbered(lists)
    }

    /** A text form for saving to disk. Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        fun walk(parent: String?) {
            for (item in children(parent)) {
                val (kind, extra) = when (item) {
                    is Item.Folder -> "F" to item.icon.orEmpty()
                    is Item.Bookmark -> "B" to item.url
                }
                append(kind).append('\t').append(item.id).append('\t').append(item.parentId.orEmpty()).append('\t')
                    .append(escapeField(item.title)).append('\t').append(escapeField(extra)).append('\n')
                walk(item.id)
            }
        }
        walk(null)
    }

    override fun toString(): String = "BookmarkTree(${byId.keys.joinToString()})"

    private fun requireNewId(id: String) {
        require(isValidId(id)) { "Invalid id: '$id'" }
        require(id !in byId) { "Duplicate id: $id" }
    }

    private fun requireFolderOrTop(parentId: String?) =
        require(parentId == null || byId[parentId] is Item.Folder) { "Not a folder: $parentId" }

    private fun add(item: Item) = BookmarkTree(byId + (item.id to item))
    private fun replace(item: Item) = BookmarkTree(byId + (item.id to item))

    private fun renumbered(lists: Map<String?, List<String>>): BookmarkTree {
        val result = LinkedHashMap<String, Item>()
        for ((parent, list) in lists) list.forEachIndexed { i, id -> result[id] = byId.getValue(id).placed(parent, i) }
        return BookmarkTree(result)
    }

    companion object {
        const val ROOT_ID = "root"
        /** The name of the folder [ROOT_ID]. It cannot be renamed, so a saved file's name for it is not read. */
        const val ROOT_TITLE = "Bookmarks"
        private const val HEADER = "epicormick-bookmarks 1"
        private val ID = Regex("[A-Za-z0-9_-]+")

        fun isValidId(id: String): Boolean = ID.matches(id)

        /** A new speed dial: just the Bookmarks folder. */
        val INITIAL = BookmarkTree(mapOf(ROOT_ID to Item.Folder(ROOT_ID, null, 0, ROOT_TITLE)))

        /** Reads what [serialize] wrote. Returns null if the text is damaged or breaks a rule. */
        fun parse(text: String): BookmarkTree? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != HEADER) return null
            val parsed = LinkedHashMap<String, Item>()
            for ((n, line) in lines.drop(1).withIndex()) {
                val f = line.split('\t')
                if (f.size != 5) return null
                val id = f[1]
                if (!isValidId(id) || id in parsed) return null
                val parent = f[2].ifEmpty { null }
                val title = unescapeField(f[3]) ?: return null
                val extra = unescapeField(f[4]) ?: return null
                // File order is sibling order (serialize writes siblings in order); renumbered below.
                parsed[id] = when (f[0]) {
                    "F" -> Item.Folder(id, parent, n, title, extra.ifEmpty { null })
                    "B" -> if (parent == null || extra.isEmpty()) return null else Item.Bookmark(id, parent, n, title, extra)
                    else -> return null
                }
            }
            // Files written before 0.0.3 call this folder "Root".
            val root = (parsed[ROOT_ID] as? Item.Folder)?.copy(title = ROOT_TITLE) ?: return null
            parsed[ROOT_ID] = root
            if (root.parentId != null) return null
            if (parsed.values.any { it.parentId != null && parsed[it.parentId] !is Item.Folder }) return null

            // Rebuild from the top: a cycle (unreachable from the ribbon) shows up as a size mismatch.
            val result = LinkedHashMap<String, Item>()
            fun place(parent: String?) {
                var kids = parsed.values.filter { it.parentId == parent }.sortedBy { it.order }
                if (parent == null) kids = listOf(root) + kids.filter { it.id != ROOT_ID } // it stays first
                kids.forEachIndexed { i, item ->
                    if (item.id in result) return
                    result[item.id] = item.placed(parent, i)
                    place(item.id)
                }
            }
            place(null)
            return if (result.size == parsed.size) BookmarkTree(result) else null
        }
    }
}
