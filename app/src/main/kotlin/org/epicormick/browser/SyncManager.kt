/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.epicormick.browser.sync.Argon2Cost
import org.epicormick.browser.sync.SyncCrypto
import org.epicormick.browser.sync.SyncFolder
import org.epicormick.browser.sync.SyncProvider
import org.epicormick.browser.sync.SyncState
import org.epicormick.browser.sync.Unlocked

/** What sync keeps on this device. [folder] null means sync is off. */
interface SyncVault {
    var folder: String?
    /** The data key, which the implementation keeps encrypted. Null if there is none or it cannot be read. */
    var dataKey: ByteArray?
    var deviceId: String?
    var lastSync: Long
    /** The serialized [SyncState]. */
    var state: String?
}

data class SyncStatus(
    val folder: String? = null,
    val working: Boolean = false,
    val lastSync: Long = 0,
    val problem: String? = null,
)

/** What a chosen folder holds, which decides whether a password is created or asked for. */
enum class FolderContent { New, Existing, Unreachable }

/** Runs bookmark sync: set up, turn off, and sync at start and shortly after a change. Call on the main thread. */
class SyncManager(
    private val bookmarks: BookmarkManager,
    private val vault: SyncVault,
    private val providerFor: (folder: String) -> SyncProvider,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val cost: Argon2Cost = Argon2Cost(),
    private val changeDelayMs: Long = 3_000,
) {
    private val _status = MutableStateFlow(SyncStatus(folder = vault.folder, lastSync = vault.lastSync))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    private val running = Mutex()
    private var pending: Job? = null

    init {
        // The bookmarks could not be read, so an empty list stands in for them. Compared with the old state that
        // would look like everything was deleted: forget the state, and the next sync only adds.
        if (!bookmarks.loadedFromDisk) vault.state = null
    }

    /** Syncs after every change of the bookmarks. */
    fun watch() {
        scope.launch {
            bookmarks.tree.collect {
                if (vault.folder == null) return@collect
                pending?.cancel()
                pending = scope.launch {
                    delay(changeDelayMs)
                    scope.launch { syncNow() } // not cancelled by the next change
                }
            }
        }
    }

    fun requestSync() {
        scope.launch { syncNow() }
    }

    suspend fun inspect(folder: String): FolderContent = withContext(io) {
        try {
            val provider = providerFor(folder)
            if (provider.read(SyncFolder.KEY_FILE) == null) FolderContent.New else FolderContent.Existing
        } catch (_: IOException) {
            FolderContent.Unreachable
        }
    }

    /**
     * Turns sync on for [folder]: opens its key file with [password], or makes one if there is none, then syncs.
     * Returns why it could not, or null.
     */
    suspend fun enable(folder: String, password: CharArray): String? {
        val key: ByteArray = try {
            withContext(io) {
                val provider = providerFor(folder)
                val file = provider.read(SyncFolder.KEY_FILE)
                if (file == null) {
                    val key = SyncCrypto.newDataKey()
                    provider.write(SyncFolder.KEY_FILE, SyncCrypto.keyFile(key, password, cost))
                    key
                } else {
                    when (val unlocked = SyncCrypto.unlock(file, password)) {
                        is Unlocked.Ok -> unlocked.dataKey
                        Unlocked.WrongPassword -> return@withContext null
                        Unlocked.Newer -> throw IOException("A newer version of Epicormick set up this folder")
                        Unlocked.Damaged -> throw IOException("The key file in this folder is damaged")
                    }
                }
            } ?: return "Wrong password"
        } catch (e: IOException) {
            return e.message ?: "Could not reach the folder"
        } finally {
            password.fill('\u0000')
        }
        running.withLock {
            vault.dataKey = key
            vault.deviceId = vault.deviceId ?: UUID.randomUUID().toString().replace("-", "")
            vault.state = null
            vault.lastSync = 0
            vault.folder = folder
        }
        _status.value = SyncStatus(folder = folder)
        syncNow()
        return null
    }

    /** Turns sync off. The files in the folder stay. */
    fun disable() {
        pending?.cancel()
        vault.folder = null
        vault.dataKey = null
        vault.state = null
        vault.lastSync = 0
        _status.value = SyncStatus()
    }

    suspend fun syncNow() = running.withLock {
        val folder = vault.folder ?: return@withLock
        val key = vault.dataKey
        val device = vault.deviceId
        if (key == null || device == null) {
            _status.update { it.copy(problem = "The stored key cannot be read. Turn sync off and on again.") }
            return@withLock
        }
        _status.update { it.copy(working = true) }
        val problem = try {
            // Stamp local changes now, so they have their time even if the folder is out of reach.
            val before = storedState()
            if (before != SyncState.EMPTY) keep(before.record(bookmarks.tree.value, now()))

            val files = SyncFolder(providerFor(folder), key, device)
            val pulled = withContext(io) { files.pull() }
            if (vault.folder != folder) return@withLock // turned off meanwhile

            // No suspension from here to keep(): the tree cannot change under our feet.
            val state = SyncFolder.combine(storedState(), bookmarks.tree.value, pulled.remote, now())
            if (!bookmarks.replace(state.toTree()) || !keep(state)) throw IOException("Could not save on this device")
            withContext(io) { files.push(state, pulled) }

            vault.lastSync = now()
            when {
                pulled.newer > 0 -> "Some files come from a newer version of Epicormick. Update this device."
                pulled.unreadable > 0 -> "Skipped ${pulled.unreadable} file(s) that this password cannot read."
                else -> null
            }
        } catch (e: IOException) {
            e.message ?: "Could not reach the folder"
        }
        if (vault.folder == folder) _status.value = SyncStatus(folder, working = false, lastSync = vault.lastSync, problem = problem)
    }

    private fun storedState(): SyncState =
        (vault.state?.let(SyncState::parse) as? SyncState.Parsed.Ok)?.state ?: SyncState.EMPTY

    /** The bookmarks are saved before the state: a state ahead of them would read as deletions after a crash. */
    private fun keep(state: SyncState): Boolean {
        if (!bookmarks.saveNow()) return false
        vault.state = state.serialize()
        return true
    }
}
