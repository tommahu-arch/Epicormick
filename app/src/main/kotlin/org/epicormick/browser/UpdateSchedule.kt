/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

/** When the extension update check is due: at most once a day. */
object UpdateSchedule {
    const val INTERVAL_MS = 24L * 60 * 60 * 1000

    /** [lastCheckMs] is 0 when never checked. A clock set back before the last check counts as due. */
    fun isDue(lastCheckMs: Long, nowMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= INTERVAL_MS
}
