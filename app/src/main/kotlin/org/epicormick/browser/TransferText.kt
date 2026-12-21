/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

/**
 * Turns byte counts sampled over time into a speed that does not jump about: an exponential average over samples
 * at least a second apart. One meter per download (or per notification).
 */
class SpeedMeter {
    private var lastTime = -1L
    private var lastBytes = 0L
    private var rate = 0.0
    private var known = false

    /** Feed the bytes done so far at [nowMs]; returns bytes per second, or null before there is enough to say. */
    fun update(nowMs: Long, bytes: Long): Long? {
        if (lastTime < 0 || bytes < lastBytes || nowMs < lastTime) {
            // First sample, or the count went back (a restart): begin again.
            lastTime = nowMs
            lastBytes = bytes
            rate = 0.0
            known = false
            return null
        }
        val dt = nowMs - lastTime
        if (dt >= MIN_WINDOW_MS) {
            val instant = (bytes - lastBytes) * 1000.0 / dt
            rate = if (known) rate * 0.7 + instant * 0.3 else instant
            known = true
            lastTime = nowMs
            lastBytes = bytes
        }
        return if (known) rate.toLong() else null
    }

    private companion object {
        const val MIN_WINDOW_MS = 1000L
    }
}

/** "12.3 MB/s". */
fun formatSpeed(bytesPerSecond: Long): String = formatSize(bytesPerSecond) + "/s"

/** "25 min left", "1 h 5 min left", "under a minute left"; null when the speed or size is unknown or nothing moves. */
fun formatTimeLeft(remainingBytes: Long, bytesPerSecond: Long?): String? {
    if (bytesPerSecond == null || bytesPerSecond <= 0 || remainingBytes < 0) return null
    val seconds = (remainingBytes + bytesPerSecond - 1) / bytesPerSecond
    val minutes = (seconds + 59) / 60
    return when {
        seconds < 60 -> "under a minute left"
        minutes < 60 -> "$minutes min left"
        minutes < 24 * 60 -> "${minutes / 60} h ${minutes % 60} min left"
        else -> "${minutes / (24 * 60)} d ${(minutes % (24 * 60)) / 60} h left"
    }
}
