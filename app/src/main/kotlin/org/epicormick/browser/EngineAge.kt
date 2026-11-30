/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How old the engine is, and whether that is too old to trust. */
data class EngineStatus(val built: LocalDate, val ageDays: Long, val outdated: Boolean)

/**
 * Firefox ships a new release about every four weeks, and only the newest one gets security fixes. An engine
 * older than [OUTDATED_AFTER_DAYS] days has very probably been replaced by a newer release (with fixes for
 * flaws that are public by then), so the About page warns. This is worked out from the build stamp alone, with
 * no network request; it cannot know about a release made after this build of the app.
 */
const val OUTDATED_AFTER_DAYS = 42L

/** The build date in a build stamp ("20261118180411" -> 2026-11-18), or null if it is not one. */
fun buildDate(buildId: String): LocalDate? {
    if (buildId.length < 8 || !buildId.take(8).all { it.isDigit() }) return null
    return try {
        LocalDate.of(buildId.substring(0, 4).toInt(), buildId.substring(4, 6).toInt(), buildId.substring(6, 8).toInt())
    } catch (_: java.time.DateTimeException) {
        null
    }
}

fun engineStatus(buildId: String, today: LocalDate): EngineStatus? {
    val built = buildDate(buildId) ?: return null
    val age = ChronoUnit.DAYS.between(built, today).coerceAtLeast(0)
    return EngineStatus(built, age, outdated = age > OUTDATED_AFTER_DAYS)
}
