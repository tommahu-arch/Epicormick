/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.epicormick.browser.bookmarks.BookmarkTree
import org.epicormick.browser.bookmarks.Item

/** Where the speed dial is kept between runs. */
interface BookmarkStorage {
    /** The saved speed dial, or null if there is none or it cannot be read. */
    fun load(): BookmarkTree?
    fun save(tree: BookmarkTree)
    /** Saves before returning. False if it could not be written. */
    fun saveNow(tree: BookmarkTree): Boolean {
        save(tree)
        return true
    }
}

/** One private file in app storage, written to a temporary file and renamed so a crash keeps the old one. */
class FileBookmarkStorage(
    private val file: File,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : BookmarkStorage {
    override fun load(): BookmarkTree? =
        try {
            if (file.exists()) BookmarkTree.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    override fun save(tree: BookmarkTree) {
        val text = tree.serialize() // on the caller's thread, so the background write sees a fixed snapshot
        io.execute { write(text) } // if it fails, the next change tries again
    }

    override fun saveNow(tree: BookmarkTree): Boolean {
        val text = tree.serialize()
        // Through the same queue, so an older write cannot land after this one.
        val task = FutureTask { write(text) }
        io.execute(task)
        return task.get()
    }

    private fun write(text: String): Boolean =
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file).also { if (!it) tmp.delete() }
        } catch (_: IOException) {
            false
        }
}

/** Holds the speed dial for the UI and saves it shortly after every change. */
class BookmarkManager(
    private val storage: BookmarkStorage,
    private val scope: CoroutineScope,
    private val saveDelayMs: Long = 500,
    private val newId: () -> String = { UUID.randomUUID().toString().replace("-", "") },
) {
    private val loaded = storage.load()
    /** False when there were no saved bookmarks, or they could not be read. */
    val loadedFromDisk: Boolean = loaded != null
    private val _tree = MutableStateFlow(loaded ?: BookmarkTree.INITIAL)
    val tree: StateFlow<BookmarkTree> = _tree.asStateFlow()
    private var saveJob: Job? = null

    /** Adds a folder under [parentId] (null = a new ribbon folder) and returns its id. */
    fun addFolder(parentId: String?, title: String): String {
        val id = newId()
        change { it.addFolder(id, parentId, title.trim().ifEmpty { "Folder" }) }
        return id
    }

    /** Adds a bookmark to [parentId] and returns its id. */
    fun addBookmark(parentId: String, title: String, url: String): String {
        val id = newId()
        change { it.addBookmark(id, parentId, title.trim().ifEmpty { url }, url) }
        return id
    }

    fun rename(id: String, title: String) = change { it.rename(id, title.trim().ifEmpty { return@change null }) }

    /** A bookmark's name and address. A blank name or something that is not a page address leaves that part as it was. */
    fun edit(id: String, title: String, address: String) = change { tree ->
        val old = tree[id] as? Item.Bookmark ?: return@change null
        val url = bookmarkAddress(address, old.url) ?: old.url
        tree.rename(id, title.trim().ifEmpty { old.title })?.setUrl(id, url)
    }

    fun setIcon(id: String, icon: String?) = change { it.setIcon(id, icon) }
    fun move(id: String, newParentId: String?, index: Int) = change { it.move(id, newParentId, index) }

    /** Removes [id] and everything inside it. Ask the user first: there is no undo. */
    fun remove(id: String) = change { it.remove(id) }

    /** Puts a synced tree in place and saves it before returning. False if it could not be saved. */
    fun replace(tree: BookmarkTree): Boolean {
        if (tree.serialize() != _tree.value.serialize()) _tree.value = tree
        return saveNow()
    }

    /** Saves before returning. */
    fun saveNow(): Boolean {
        saveJob?.cancel()
        return storage.saveNow(_tree.value)
    }

    /** Saves immediately. Call when the app goes to the background. */
    fun flush() {
        saveJob?.cancel()
        storage.save(_tree.value)
    }

    /** Applies [op]; a null result means the rules refused it and nothing changes. */
    private fun change(op: (BookmarkTree) -> BookmarkTree?) {
        val new = op(_tree.value) ?: return
        _tree.value = new
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(saveDelayMs)
            storage.save(_tree.value)
        }
    }
}
