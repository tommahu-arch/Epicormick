/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import org.epicormick.browser.history.HistoryEntry

/** The entries of one calendar day, under a heading such as "Today". */
data class HistoryDay(val date: LocalDate, val label: String, val entries: List<HistoryEntry>)

/** Splits [entries] (newest first) into days in [zone]. Today and yesterday are named; older days get a date. */
fun groupByDay(entries: List<HistoryEntry>, nowMs: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): List<HistoryDay> {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    return entries
        .groupBy { Instant.ofEpochMilli(it.lastVisit).atZone(zone).toLocalDate() }
        .map { (date, list) ->
            val label = when (date) {
                today -> "Today"
                today.minusDays(1) -> "Yesterday"
                else -> date.format(format)
            }
            HistoryDay(date, label, list)
        }
        .sortedByDescending { it.date }
}

/** The start of today in [zone], for "clear today". */
fun startOfToday(nowMs: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
