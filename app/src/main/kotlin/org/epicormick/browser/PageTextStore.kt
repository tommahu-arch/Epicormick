/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.epicormick.browser.text.PageTexts

/**
 * The text of each classic tab's page, for the tab tree's search, kept in app storage ([file]) so it survives
 * a restart. Only open tabs keep theirs ([retain]); private tabs never send any. While [enabled] says no,
 * nothing is kept and the file is deleted ([setEnabled]).
 *
 * The file can be large, so it is read and written off the main thread. Changes made before it is read are
 * replayed on what was read. Call from the main thread.
 */
class PageTextStore(
    private val file: File?,
    private val scope: CoroutineScope,
    enabled: Boolean,
    /** One thread: a save, a later save and a delete must reach the file in order. */
    private val io: CoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
    private val saveDelayMs: Long = 3_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _texts = MutableStateFlow(PageTexts.EMPTY)
    val texts: StateFlow<PageTexts> = _texts.asStateFlow()
    private var enabled = enabled
    private var loaded = false
    private val beforeLoad = ArrayList<(PageTexts) -> PageTexts>()
    private var saveJob: Job? = null

    init {
        if (enabled) load() else { loaded = true; deleteFile() }
    }

    /** The page of [tabId] reported its text. */
    fun put(tabId: String, url: String, text: String) {
        if (!enabled) return
        val now = clock()
        change { it.put(tabId, url, text, now) }
    }

    /** Keeps only the tabs in [tabIds]: the others were closed. */
    fun retain(tabIds: Set<String>) = change { it.retain(tabIds) }

    /** Forgets the text captured at or after [sinceMs] (0: all of it). */
    fun clearSince(sinceMs: Long) = change { it.clearSince(sinceMs) }

    /** Off: everything kept is forgotten and the file deleted. On: pages are kept again as they report. */
    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (!on) {
            saveJob?.cancel()
            beforeLoad.clear()
            loaded = true
            _texts.value = PageTexts.EMPTY
            deleteFile()
        }
    }

    /** Saves at once. Call when the app goes to the background. */
    fun flush() {
        if (saveJob?.isActive != true) return
        saveJob?.cancel()
        save(_texts.value)
    }

    private fun change(op: (PageTexts) -> PageTexts) {
        if (!loaded) beforeLoad += op
        val old = _texts.value
        val new = op(old)
        if (new == old) return
        _texts.value = new
        if (!loaded) return // saved once the file is read
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(saveDelayMs)
            save(_texts.value)
        }
    }

    private fun load() {
        scope.launch {
            val read = withContext(io) {
                try {
                    if (file != null && file.exists()) PageTexts.parse(file.readText()) else null
                } catch (_: IOException) {
                    null
                }
            }
            if (loaded) return@launch // turned off meanwhile
            loaded = true
            val merged = beforeLoad.fold(read ?: PageTexts.EMPTY) { texts, op -> op(texts) }
            beforeLoad.clear()
            if (merged != _texts.value) _texts.value = merged
            if (merged != read) save(merged)
        }
    }

    private fun save(texts: PageTexts) {
        val file = file ?: return
        scope.launch(io) {
            try {
                // Written off the main thread: the text can be several megabytes.
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(texts.serialize())
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }

    private fun deleteFile() {
        val file = file ?: return
        scope.launch(io) { file.delete() }
    }
}

/** The app's [PageTextStore], for the tab tree. */
val LocalPageTexts = androidx.compose.runtime.staticCompositionLocalOf<PageTextStore?> { null }
