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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.epicormick.browser.sync.Argon2Cost
import org.epicormick.browser.sync.DeviceBackup
import org.epicormick.browser.sync.Snapshot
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

/** What this device is and how it is set up now. */
data class DeviceConfig(val name: String, val tablet: Boolean, val settings: Map<String, String>, val userAgents: String)

/** This device's configuration, for the backup and the restore. */
interface BackupSource {
    fun current(): DeviceConfig
    /** Applies [snapshot], taken on a tablet or not, by [own] device or another. */
    fun restore(snapshot: Snapshot, tablet: Boolean, own: Boolean)
    /** Emits when [current] may have changed. */
    val changes: Flow<*>
}

/** A device found in the folder, with its snapshots. */
data class BackedUpDevice(val own: Boolean, val backup: DeviceBackup)

/** What a chosen folder holds, which decides whether a password is created or asked for. */
enum class FolderContent { New, Existing, Unreachable }

/**
 * Runs sync: set up, turn off, and sync at start and shortly after a change. Bookmarks are shared; each device's
 * configuration is backed up with snapshots, and restored only when asked. Call on the main thread.
 */
class SyncManager(
    private val bookmarks: BookmarkManager,
    private val vault: SyncVault,
    private val providerFor: (folder: String) -> SyncProvider,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val cost: Argon2Cost = Argon2Cost(),
    private val changeDelayMs: Long = 3_000,
    private val backups: BackupSource? = null,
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

    /** Syncs after every change of the bookmarks or the configuration. */
    fun watch() {
        scope.launch {
            merge(bookmarks.tree, backups?.changes ?: emptyFlow<Unit>()).collect {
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

    /** "Sync now": also saves a snapshot of this device's configuration. */
    fun syncByHand() {
        scope.launch { syncNow(keepSnapshot = true) }
    }

    /** Why the last [inspect] found the folder unreachable. */
    var unreachableBecause: String? = null
        private set

    suspend fun inspect(folder: String): FolderContent = withContext(io) {
        try {
            val provider = providerFor(folder)
            if (provider.read(SyncFolder.KEY_FILE) == null) FolderContent.New else FolderContent.Existing
        } catch (e: IOException) {
            unreachableBecause = e.message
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

    suspend fun syncNow(keepSnapshot: Boolean = false) = running.withLock {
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
            val mine = backups?.current()
            val time = now()
            withContext(io) {
                files.push(state, pulled)
                mine?.let { files.backUp(it.name, it.tablet, it.snapshot(time), keepSnapshot) }
            }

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

    /**
     * Locks the folder's key with [new] instead of [current]. The files are not re-encrypted, and devices already
     * set up carry on without being asked. Returns why it could not be done, or null.
     */
    suspend fun changePassword(current: CharArray, new: CharArray): String? =
        try {
            running.withLock {
                val folder = vault.folder
                val key = vault.dataKey
                if (folder == null || key == null) return@withLock "Sync is off"
                withContext(io) {
                    val provider = providerFor(folder)
                    val old = provider.read(SyncFolder.KEY_FILE) ?: return@withContext "The folder does not hold the sync data"
                    when (val unlocked = SyncCrypto.unlock(old, current)) {
                        is Unlocked.Ok ->
                            if (!unlocked.dataKey.contentEquals(key)) {
                                "The folder was set up again elsewhere. Turn sync off and on."
                            } else {
                                replaceKeyFile(provider, old, SyncCrypto.keyFile(key, new, cost))
                            }
                        Unlocked.WrongPassword -> "The current password is wrong"
                        Unlocked.Newer -> "A newer version of Epicormick set up this folder"
                        Unlocked.Damaged -> "The key file in this folder is damaged"
                    }
                }
            }
        } catch (_: IOException) {
            "Could not reach the folder. The password was not changed."
        } finally {
            current.fill('\u0000')
            new.fill('\u0000')
        }

    /** Writes the new key file and reads it back; puts the old one back if that did not work. */
    private fun replaceKeyFile(provider: SyncProvider, old: ByteArray, new: ByteArray): String? {
        try {
            provider.write(SyncFolder.KEY_FILE, new)
            if (provider.read(SyncFolder.KEY_FILE)?.contentEquals(new) == true) return null
        } catch (_: IOException) {
        }
        provider.write(SyncFolder.KEY_FILE, old)
        return "The folder did not take the new key file. The password was not changed."
    }

    /** The devices that have a backup, this one first; null if the folder cannot be read. */
    suspend fun devices(): List<BackedUpDevice>? {
        val files = folderFiles() ?: return null
        val own = vault.deviceId
        return try {
            withContext(io) {
                files.backups().map { (id, backup) -> BackedUpDevice(id == own, backup) }
                    .sortedWith(compareBy<BackedUpDevice> { !it.own }.thenByDescending { it.backup.latest.savedAt })
            }
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Applies a snapshot of [device] here, after saving the present configuration as a restore point. Without
     * that restore point nothing is changed. Returns why it could not be done, or null.
     */
    suspend fun restore(device: BackedUpDevice, snapshot: Snapshot): String? {
        val source = backups ?: return "Nothing to restore with"
        val problem = running.withLock {
            val files = folderFiles() ?: return@withLock "Sync is off"
            val mine = source.current()
            val note = if (device.own) "Before restore" else "Before restore from ${device.backup.name}"
            val point = mine.snapshot(now()).copy(note = note)
            try {
                if (!withContext(io) { files.backUp(mine.name, mine.tablet, point, keep = true) }) {
                    return@withLock "A newer version of Epicormick wrote this device's backup"
                }
            } catch (e: IOException) {
                return@withLock "Nothing was changed: the restore point could not be saved"
            }
            source.restore(snapshot, device.backup.tablet, device.own)
            null
        }
        if (problem == null) requestSync()
        return problem
    }

    private fun folderFiles(): SyncFolder? {
        val folder = vault.folder ?: return null
        val key = vault.dataKey ?: return null
        val device = vault.deviceId ?: return null
        return SyncFolder(providerFor(folder), key, device)
    }

    private fun DeviceConfig.snapshot(time: Long) = Snapshot(time, settings, userAgents)

    private fun storedState(): SyncState =
        (vault.state?.let(SyncState::parse) as? SyncState.Parsed.Ok)?.state ?: SyncState.EMPTY

    /** The bookmarks are saved before the state: a state ahead of them would read as deletions after a crash. */
    private fun keep(state: SyncState): Boolean {
        if (!bookmarks.saveNow()) return false
        vault.state = state.serialize()
        return true
    }
}
