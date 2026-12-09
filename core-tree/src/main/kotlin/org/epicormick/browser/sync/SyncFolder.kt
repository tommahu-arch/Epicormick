/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import java.io.IOException
import org.epicormick.browser.bookmarks.BookmarkTree

/**
 * Where sync keeps its files: the `Epicormick` folder of a cloud account or of the device. Paths are relative
 * to it, with `/` between folders. Every call may block, and throws [IOException] when the place is out of reach.
 */
interface SyncProvider {
    /** The names of the files in [folder]; empty if there is no such folder. */
    fun list(folder: String): List<String>

    /** The file's content, or null if there is no such file. */
    fun read(path: String): ByteArray?

    /** Writes the file, making the folders it needs. */
    fun write(path: String, content: ByteArray)

    fun delete(path: String)
}

/** What the other devices (and this one, earlier) have stored. */
class Pulled(
    /** All the readable bookmark files together. */
    val remote: SyncState,
    /** This device's own file as it stands, or null. */
    val own: SyncState?,
    /** Files that could not be decrypted or understood. */
    val unreadable: Int,
    /** Files written by a newer version of the app. */
    val newer: Int,
    internal val ownIsNewer: Boolean,
)

/**
 * The files of the cloud layout: `Bookmarks/<device id>` and `Devices/<device id>`, each written by its own
 * device only. One sync of the bookmarks is [pull], then [combine] with the local tree, then [push].
 */
class SyncFolder(
    private val provider: SyncProvider,
    private val dataKey: ByteArray,
    private val deviceId: String,
) {
    fun pull(): Pulled {
        // Without the key file this is not (or no longer) the folder that was set up: write nothing into it.
        provider.read(KEY_FILE) ?: throw IOException("The folder does not hold the sync data")
        var remote = SyncState.EMPTY
        var own: SyncState? = null
        var unreadable = 0
        var newer = 0
        var ownIsNewer = false
        for (name in provider.list(BOOKMARKS).sorted()) {
            val path = "$BOOKMARKS/$name"
            val bytes = provider.read(path) ?: continue
            val plain = SyncCrypto.open(dataKey, path, bytes)
            when (val parsed = plain?.let { SyncState.parse(String(it, Charsets.UTF_8)) }) {
                is SyncState.Parsed.Ok -> {
                    remote = remote.merge(parsed.state)
                    if (name == deviceId) own = parsed.state
                }
                SyncState.Parsed.Newer -> {
                    newer++
                    if (name == deviceId) ownIsNewer = true
                }
                else -> unreadable++
            }
        }
        return Pulled(remote, own, unreadable, newer, ownIsNewer)
    }

    /** Writes this device's file, if it has something new to say. */
    fun push(state: SyncState, pulled: Pulled) {
        if (pulled.ownIsNewer || pulled.own == state) return
        val path = "$BOOKMARKS/$deviceId"
        provider.write(path, SyncCrypto.seal(dataKey, path, state.serialize().toByteArray(Charsets.UTF_8)))
    }

    /**
     * Brings this device's backup up to date with [current], writing only if something changed. With [keep],
     * [current] is also saved as a snapshot. Does nothing to a file written by a newer version of the app;
     * returns whether the backup now holds what was asked.
     */
    fun backUp(name: String, tablet: Boolean, current: Snapshot, keep: Boolean): Boolean {
        val path = "$DEVICES/$deviceId"
        val text = provider.read(path)?.let { SyncCrypto.open(dataKey, path, it) }?.toString(Charsets.UTF_8)
        if (text != null && DeviceBackup.isNewer(text)) return false
        val old = text?.let(DeviceBackup::parse)
        var new = old?.copy(name = name, tablet = tablet)?.following(current)
            ?: DeviceBackup(name, tablet, current.copy(note = ""))
        if (keep) new = new.keeping(current)
        if (new != old) {
            provider.write(path, SyncCrypto.seal(dataKey, path, new.serialize().toByteArray(Charsets.UTF_8)))
        }
        return true
    }

    /** Every device's backup that can be read, this one's included, by device id. */
    fun backups(): Map<String, DeviceBackup> {
        provider.read(KEY_FILE) ?: throw IOException("The folder does not hold the sync data")
        return provider.list(DEVICES).mapNotNull { id ->
            val path = "$DEVICES/$id"
            val plain = provider.read(path)?.let { SyncCrypto.open(dataKey, path, it) } ?: return@mapNotNull null
            DeviceBackup.parse(String(plain, Charsets.UTF_8))?.let { id to it }
        }.toMap()
    }

    companion object {
        /** The data key, locked with the password (see [SyncCrypto.keyFile]). */
        const val KEY_FILE = "key"
        const val BOOKMARKS = "Bookmarks"
        const val DEVICES = "Devices"

        /**
         * The state after a sync: what [local] recorded before, brought up to date with the [tree] on screen, then
         * merged with [remote]. A [local] state that is empty means a first sync.
         */
        fun combine(local: SyncState, tree: BookmarkTree, remote: SyncState, now: Long): SyncState {
            var state = local.record(tree, now)
            if (local == SyncState.EMPTY) state = state.joinedWith(remote)
            return state.merge(remote)
        }
    }
}
