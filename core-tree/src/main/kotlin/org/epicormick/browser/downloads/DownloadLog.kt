/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.downloads

import org.epicormick.browser.text.escapeField
import org.epicormick.browser.text.unescapeField

enum class DownloadStatus { Running, Done, Failed, Cancelled }

/**
 * One download. [total] is -1 while the size is unknown. [uri] is where the file ended up (a content address),
 * null until it exists. Downloads from private tabs ([isPrivate]) are never saved to disk.
 */
data class DownloadRecord(
    val id: String,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val total: Long,
    val done: Long,
    val status: DownloadStatus,
    val startedAt: Long,
    val finishedAt: Long = 0,
    val uri: String? = null,
    val isPrivate: Boolean = false,
    val error: String? = null,
    /** An ETag or Last-Modified the server gave: what a later resume is tied to. Null = the download cannot be resumed. */
    val validator: String? = null,
    /** A hash the user gave while the file was coming; checked when it is whole. */
    val expected: ExpectedChecksum? = null,
    /** The result of that check, once the file is whole: null until then (or when no hash was given). */
    val verdict: ChecksumVerdict? = null,
)

/** Whether the finished file's hash was the one the user gave. */
enum class ChecksumVerdict { Matches, Differs }

/**
 * The list of downloads, newest first. Immutable; every change returns a new log. Pure Kotlin on purpose.
 * Only a download that is [DownloadStatus.Running] can progress, finish, fail or be cancelled.
 */
class DownloadLog private constructor(val records: List<DownloadRecord>) {

    val size: Int get() = records.size
    operator fun get(id: String): DownloadRecord? = records.firstOrNull { it.id == id }
    fun running(): List<DownloadRecord> = records.filter { it.status == DownloadStatus.Running }

    /** The downloads of classic ([isPrivate] false) or of private tabs. */
    fun visible(isPrivate: Boolean): List<DownloadRecord> = records.filter { it.isPrivate == isPrivate }

    fun add(record: DownloadRecord): DownloadLog {
        require(isValidId(record.id)) { "Invalid download id: '${record.id}'" }
        require(get(record.id) == null) { "Duplicate download id: ${record.id}" }
        // Over the cap, the oldest finished ones go; running downloads stay.
        var list = listOf(record) + records
        var extra = list.size - MAX_RECORDS
        if (extra > 0) {
            list = list.filterIndexedReversed { r -> if (extra > 0 && r.status != DownloadStatus.Running) { extra--; false } else true }
        }
        return DownloadLog(list)
    }

    fun progress(id: String, done: Long, total: Long): DownloadLog =
        updateRunning(id) { it.copy(done = done, total = if (total >= 0) total else it.total) }

    /** Once the response is known: the real name, type and size of a running download. */
    fun describe(id: String, fileName: String, mimeType: String, total: Long, validator: String? = null): DownloadLog =
        updateRunning(id) {
            it.copy(fileName = fileName, mimeType = mimeType, total = if (total >= 0) total else it.total, validator = validator)
        }

    /** A failed or cancelled download goes on from [done] bytes: running again, same entry. */
    fun resume(id: String, done: Long): DownloadLog {
        val old = get(id) ?: return this
        if (old.status != DownloadStatus.Failed && old.status != DownloadStatus.Cancelled) return this
        val new = old.copy(status = DownloadStatus.Running, done = done, error = null, finishedAt = 0)
        return DownloadLog(records.map { if (it.id == id) new else it })
    }

    fun finish(id: String, nowMs: Long, fileName: String, uri: String, verdict: ChecksumVerdict? = null): DownloadLog =
        updateRunning(id) {
            it.copy(status = DownloadStatus.Done, finishedAt = nowMs, fileName = fileName, uri = uri, total = it.done, error = null, verdict = verdict)
        }

    /**
     * Sets (or with null, removes) the hash to check once the file is whole. Not for a finished download: that one
     * is checked from the list's "Verify checksum" instead.
     */
    fun expect(id: String, expected: ExpectedChecksum?): DownloadLog {
        val old = get(id) ?: return this
        if (old.status == DownloadStatus.Done) return this
        return DownloadLog(records.map { if (it.id == id) it.copy(expected = expected) else it })
    }

    fun fail(id: String, nowMs: Long, error: String): DownloadLog =
        updateRunning(id) { it.copy(status = DownloadStatus.Failed, finishedAt = nowMs, error = error) }

    fun cancel(id: String, nowMs: Long): DownloadLog =
        updateRunning(id) { it.copy(status = DownloadStatus.Cancelled, finishedAt = nowMs) }

    /** Takes one entry off the list. The file, if any, is not touched. */
    fun remove(id: String): DownloadLog = if (get(id) == null) this else DownloadLog(records.filterNot { it.id == id })

    /** Takes every download that is not running off the list. */
    fun clearFinished(): DownloadLog = DownloadLog(records.filter { it.status == DownloadStatus.Running })

    /** Forgets the downloads started at or after [sinceMs] that are not running (the files stay). */
    fun clearFinishedSince(sinceMs: Long): DownloadLog =
        DownloadLog(records.filter { it.status == DownloadStatus.Running || it.startedAt < sinceMs })

    /** Forgets the downloads of private tabs. */
    fun forgetPrivate(): DownloadLog = DownloadLog(records.filterNot { it.isPrivate })

    /** A text form for saving to disk (private downloads are left out). Read it back with [parse]. */
    fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for (r in records.filterNot { it.isPrivate }) {
            append(r.id).append('\t').append(escapeField(r.fileName)).append('\t').append(escapeField(r.url)).append('\t')
                .append(escapeField(r.mimeType)).append('\t').append(r.total).append('\t').append(r.done).append('\t')
                .append(r.status.name).append('\t').append(r.startedAt).append('\t').append(r.finishedAt).append('\t')
                .append(escapeField(r.uri.orEmpty())).append('\t').append(escapeField(r.error.orEmpty())).append('\t')
                .append(escapeField(r.validator.orEmpty())).append('\t')
                .append(r.expected?.serialize().orEmpty()).append('\t')
                .append(r.verdict?.name.orEmpty()).append('\n')
        }
    }

    override fun toString(): String = "DownloadLog($size)"

    private inline fun updateRunning(id: String, change: (DownloadRecord) -> DownloadRecord): DownloadLog {
        val old = get(id) ?: return this
        if (old.status != DownloadStatus.Running) return this
        val new = change(old)
        return DownloadLog(records.map { if (it.id == id) new else it })
    }

    /** Walks from the oldest end so the cap drops old entries, keeping the order. */
    private inline fun List<DownloadRecord>.filterIndexedReversed(keep: (DownloadRecord) -> Boolean): List<DownloadRecord> =
        asReversed().filter(keep).asReversed()

    companion object {
        const val MAX_RECORDS = 200
        private const val HEADER = "epicormick-downloads 3"
        private const val HEADER_V2 = "epicormick-downloads 2"
        private const val HEADER_V1 = "epicormick-downloads 1"
        private val ID = Regex("[A-Za-z0-9_-]+")

        val EMPTY = DownloadLog(emptyList())

        fun isValidId(id: String): Boolean = ID.matches(id)

        /**
         * Reads what [serialize] wrote. A download that was running when the app stopped did not finish: it
         * comes back as failed ("Interrupted"). Returns null if the text is damaged.
         */
        fun parse(text: String): DownloadLog? {
            val lines = text.lines().filter { it.isNotEmpty() }
            val version = when (lines.firstOrNull()) { HEADER -> 3; HEADER_V2 -> 2; HEADER_V1 -> 1; else -> return null }
            val result = ArrayList<DownloadRecord>()
            val seen = HashSet<String>()
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f.size != when (version) { 3 -> 14; 2 -> 12; else -> 11 }) return null
                val id = f[0]
                if (!isValidId(id) || !seen.add(id)) return null
                val status = DownloadStatus.entries.firstOrNull { it.name == f[6] } ?: return null
                val record = DownloadRecord(
                    id = id,
                    fileName = unescapeField(f[1]) ?: return null,
                    url = unescapeField(f[2]) ?: return null,
                    mimeType = unescapeField(f[3]) ?: return null,
                    total = f[4].toLongOrNull() ?: return null,
                    done = f[5].toLongOrNull()?.takeIf { it >= 0 } ?: return null,
                    status = status,
                    startedAt = f[7].toLongOrNull() ?: return null,
                    finishedAt = f[8].toLongOrNull() ?: return null,
                    uri = (unescapeField(f[9]) ?: return null).ifEmpty { null },
                    error = (unescapeField(f[10]) ?: return null).ifEmpty { null },
                    validator = if (version >= 2) (unescapeField(f[11]) ?: return null).ifEmpty { null } else null,
                    expected = if (version == 3) f[12].takeIf { it.isNotEmpty() }?.let { ExpectedChecksum.parse(it) ?: return null } else null,
                    verdict = if (version == 3) f[13].takeIf { it.isNotEmpty() }?.let { v -> ChecksumVerdict.entries.firstOrNull { it.name == v } ?: return null } else null,
                )
                result += if (status == DownloadStatus.Running) {
                    record.copy(status = DownloadStatus.Failed, error = "Interrupted", finishedAt = record.startedAt)
                } else record
            }
            return DownloadLog(result.take(MAX_RECORDS))
        }
    }
}
