/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.epicormick.browser.history.History

/** Where the history is kept between runs. */
interface HistoryStorage {
    /** The saved history, or null if there is none or it cannot be read. */
    fun load(): History?
    fun save(history: History)
}

/** One private file in app storage, written to a temporary file and renamed so a crash keeps the old one. */
class FileHistoryStorage(
    private val file: File,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : HistoryStorage {
    override fun load(): History? =
        try {
            if (file.exists()) History.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    override fun save(history: History) {
        val text = history.serialize() // on the caller's thread, so the background write sees a fixed snapshot
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }
}

/** Holds the history for the UI and saves it a little after every change. Local only: nothing is sent anywhere. */
class HistoryManager(
    private val storage: HistoryStorage,
    private val scope: CoroutineScope,
    private val saveDelayMs: Long = 2_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _history = MutableStateFlow(storage.load() ?: History.EMPTY)
    val history: StateFlow<History> = _history.asStateFlow()
    private var saveJob: Job? = null

    fun visit(url: String, title: String) = change { it.record(url, title, clock()) }
    fun titled(url: String, title: String) = change { it.updateTitle(url, title) }
    fun remove(url: String) = change { it.remove(url) }
    fun clearSince(sinceMs: Long) = change { it.clearSince(sinceMs) }
    fun clearAll() = change { it.clear() }

    /** Saves immediately. Call when the app goes to the background. */
    fun flush() {
        saveJob?.cancel()
        storage.save(_history.value)
    }

    private fun change(op: (History) -> History) {
        val old = _history.value
        val new = op(old)
        if (new === old) return
        _history.value = new
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(saveDelayMs)
            storage.save(_history.value)
        }
    }
}
