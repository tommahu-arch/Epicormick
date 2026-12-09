/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.time.temporal.IsoFields
import java.util.Locale

/**
 * The HTML formats of date and time inputs, to and from what the pickers use: a day (as a [LocalDate]) and a time
 * of day. Values that cannot be read give null, so the picker opens on today.
 */
object PromptValues {
    fun day(kind: DateKind, value: String): LocalDate? = try {
        when (kind) {
            DateKind.DATE -> LocalDate.parse(value)
            DateKind.MONTH -> LocalDate.parse("$value-01")
            DateKind.WEEK -> {
                val (year, week) = value.split("-W").takeIf { it.size == 2 } ?: return null
                LocalDate.of(year.toInt(), 6, 1)
                    .with(IsoFields.WEEK_BASED_YEAR, year.toLong())
                    .with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week.toLong())
                    .with(java.time.DayOfWeek.MONDAY)
            }
            DateKind.DATE_TIME -> LocalDate.parse(value.substringBefore('T'))
        }
    } catch (_: DateTimeParseException) {
        null
    } catch (_: NumberFormatException) {
        null
    } catch (_: java.time.DateTimeException) {
        null
    }

    fun time(value: String): LocalTime? = try {
        LocalTime.parse(if ('T' in value) value.substringAfter('T') else value)
    } catch (_: DateTimeParseException) {
        null
    }

    /** The value for [day] in [kind]; for [DateKind.DATE_TIME] with [at]. */
    fun format(kind: DateKind, day: LocalDate, at: LocalTime? = null): String = when (kind) {
        DateKind.DATE -> day.toString()
        DateKind.MONTH -> "%04d-%02d".format(Locale.ROOT, day.year, day.monthValue)
        DateKind.WEEK -> "%04d-W%02d".format(
            Locale.ROOT, day.get(IsoFields.WEEK_BASED_YEAR), day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
        )
        DateKind.DATE_TIME -> day.toString() + "T" + formatTime(at ?: LocalTime.MIDNIGHT)
    }

    fun formatTime(time: LocalTime): String = "%02d:%02d".format(Locale.ROOT, time.hour, time.minute)

    /** Whether [day] may be picked between [min] and [max] (values of [kind]; empty means no limit). */
    fun allowed(kind: DateKind, day: LocalDate, min: String, max: String): Boolean {
        val from = min.takeIf { it.isNotEmpty() }?.let { day(kind, it) }
        val to = max.takeIf { it.isNotEmpty() }?.let { day(kind, it) }?.let { end(kind, it) }
        return (from == null || !day.isBefore(from)) && (to == null || !day.isAfter(to))
    }

    /** The last day a value starting on [first] covers (a whole month or week). */
    private fun end(kind: DateKind, first: LocalDate): LocalDate = when (kind) {
        DateKind.MONTH -> first.withDayOfMonth(first.lengthOfMonth())
        DateKind.WEEK -> first.plusDays(6)
        else -> first
    }

    enum class DateKind { DATE, MONTH, WEEK, DATE_TIME }
}
