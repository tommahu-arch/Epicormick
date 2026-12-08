/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.sync

import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

/** A device's configuration at one moment. */
data class Snapshot(
    /** In milliseconds. */
    val savedAt: Long,
    val settings: Map<String, String>,
    /** The remembered user agent rules in their own text form. */
    val userAgents: String,
    /** Why it was kept, when that is worth saying. */
    val note: String = "",
) {
    /** Whether [other] holds the same configuration, whenever and why it was taken. */
    fun sameAs(other: Snapshot) = settings == other.settings && userAgents == other.userAgents
}

/**
 * What one device keeps in `Devices/<device id>`: its [latest] configuration, followed automatically, and up to
 * [MAX_SAVED] [saved] snapshots (newest first), made by "Sync now" and before each restore.
 */
data class DeviceBackup(
    val name: String,
    val tablet: Boolean,
    val latest: Snapshot,
    val saved: List<Snapshot> = emptyList(),
) {
    /** With [snapshot] as the latest; the old one stays, time included, if nothing changed. */
    fun following(snapshot: Snapshot): DeviceBackup =
        if (latest.sameAs(snapshot)) this else copy(latest = snapshot.copy(note = ""))

    /**
     * With [snapshot] among the saved ones. One with a note (a restore point) is always added; one without is
     * not saved if it is the same as the newest. The oldest drops out beyond [MAX_SAVED].
     */
    fun keeping(snapshot: Snapshot): DeviceBackup {
        if (snapshot.note.isEmpty() && saved.firstOrNull()?.sameAs(snapshot) == true) return this
        return copy(saved = (listOf(snapshot) + saved).take(MAX_SAVED))
    }

    fun serialize(): String = buildString {
        append(HEADER).append(' ').append(VERSION).append('\n')
        append("N\t").append(escapeField(name)).append('\n')
        append("T\t").append(if (tablet) "tablet" else "phone").append('\n')
        fun snapshot(kind: String, s: Snapshot) {
            append(kind).append('\t').append(s.savedAt).append('\t').append(escapeField(s.note)).append('\t')
                .append(escapeField(s.userAgents)).append('\n')
            for ((key, value) in s.settings.entries.sortedBy { it.key }) {
                append("S\t").append(escapeField(key)).append('\t').append(escapeField(value)).append('\n')
            }
        }
        snapshot("L", latest)
        for (s in saved) snapshot("P", s)
    }

    companion object {
        const val MAX_SAVED = 30
        const val VERSION = 2
        private const val HEADER = "epicormick-device"

        /** Whether [text] was written by a newer version of the app: leave such a file alone. */
        fun isNewer(text: String): Boolean {
            val header = text.substringBefore('\n').split(' ')
            return header.size == 2 && header[0] == HEADER && (header[1].toIntOrNull() ?: 0) > VERSION
        }

        /** Reads what [serialize] wrote; null if it is damaged or of another version. */
        fun parse(text: String): DeviceBackup? {
            val lines = text.lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != "$HEADER $VERSION") return null
            var name: String? = null
            var tablet: Boolean? = null
            val snapshots = ArrayList<Pair<String, Snapshot>>()
            val settings = ArrayList<HashMap<String, String>>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                val values = f.drop(1).map { unescapeField(it) ?: return null }
                when {
                    f[0] == "N" && values.size == 1 -> name = values[0]
                    f[0] == "T" && values.size == 1 -> tablet = values[0] == "tablet"
                    (f[0] == "L" || f[0] == "P") && values.size == 3 -> {
                        val map = HashMap<String, String>()
                        settings += map
                        snapshots += f[0] to Snapshot(values[0].toLongOrNull() ?: return null, map, values[2], values[1])
                    }
                    f[0] == "S" && values.size == 2 -> (settings.lastOrNull() ?: return null)[values[0]] = values[1]
                    else -> return null
                }
            }
            val latest = snapshots.singleOrNull { it.first == "L" }?.second ?: return null
            val saved = snapshots.filter { it.first == "P" }.map { it.second }.take(MAX_SAVED)
            return DeviceBackup(name ?: return null, tablet ?: return null, latest, saved)
        }
    }
}
