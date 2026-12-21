/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.epicormick.browser.downloads.ChecksumVerdict
import org.epicormick.browser.downloads.Checksums
import org.epicormick.browser.downloads.DownloadLog
import org.epicormick.browser.downloads.DownloadRecord
import org.epicormick.browser.downloads.DownloadStatus
import org.epicormick.browser.downloads.ExpectedChecksum
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.DownloadRequest

/** A file being created for a download. Write to [output], then [commit] (returns its address) or [abort]. */
interface SinkFile {
    val output: OutputStream

    /** The name the file really got (the folder may have changed it, to avoid a clash). */
    val name: String
    fun commit(): String
    fun abort()
}

/** Where downloaded files go. The app saves to the Downloads folder or a folder the user picked. */
interface DownloadSink {
    /** Creates a file in [folder] (null = the Downloads folder). Throws [IOException] if it cannot. */
    fun create(name: String, mimeType: String, folder: String?): SinkFile

    /** Deletes a file made earlier. False if it could not be (already gone, or no access). */
    fun delete(uri: String): Boolean
}

/** Where the list of downloads is kept between runs. */
interface DownloadStorage {
    fun load(): DownloadLog?
    fun save(log: DownloadLog)
}

/** One private file in app storage, written to a temporary file and renamed so a crash keeps the old one. */
class FileDownloadStorage(
    private val file: File,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : DownloadStorage {
    override fun load(): DownloadLog? =
        try {
            if (file.exists()) DownloadLog.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    override fun save(log: DownloadLog) {
        val text = log.serialize()
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }
}

/**
 * Where a download is written while it runs, and kept if it stops so it can be resumed. Always the app's own
 * private storage: never a folder the user picked, and never anything sync or backup reads.
 */
interface PartialStore {
    /** Opens the partial file of download [id], appending to what is there or starting empty. */
    fun open(id: String, append: Boolean): OutputStream
    fun input(id: String): java.io.InputStream

    /** Bytes kept for [id], 0 if none. */
    fun length(id: String): Long
    fun delete(id: String)

    /** The ids that have a partial file. */
    fun ids(): Set<String>
}

/** Partial files in one folder of app storage (`files/partial`), one file per download id. */
class FilePartialStore(private val dir: File) : PartialStore {
    private fun file(id: String): File {
        require(DownloadLog.isValidId(id)) { "Invalid download id" }
        return File(dir, "$id.part")
    }

    override fun open(id: String, append: Boolean): OutputStream {
        dir.mkdirs()
        return java.io.FileOutputStream(file(id), append)
    }

    override fun input(id: String): java.io.InputStream = file(id).inputStream()
    override fun length(id: String): Long = file(id).let { if (it.isFile) it.length() else 0L }
    override fun delete(id: String) { file(id).delete() }
    override fun ids(): Set<String> =
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".part") }?.map { it.name.removeSuffix(".part") }?.toSet().orEmpty()
}

/** A download the page started, waiting for the user's yes or no. */
class PendingDownload(val request: DownloadRequest, val fileName: String)

/**
 * Runs downloads and keeps their list. A file the page offers is saved after a question (if the setting asks),
 * a link the user chose to save is saved at once. Downloads run while the app is alive; one that was cut off
 * shows as failed and can be retried. Call the public functions from the main thread.
 */
class Downloader(
    private val engine: BrowserEngine,
    private val settings: SettingsStore,
    private val sink: DownloadSink,
    private val storage: DownloadStorage,
    private val partials: PartialStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val extensionFor: (String) -> String? = { null },
    private val saveDelayMs: Long = 2_000,
) {
    private val _log = MutableStateFlow(storage.load() ?: DownloadLog.EMPTY)
    val log: StateFlow<DownloadLog> = _log.asStateFlow()

    private val queue = ArrayDeque<PendingDownload>()
    private val _pending = MutableStateFlow<PendingDownload?>(null)

    /** The page-started download waiting for an answer (answer with [confirm] or [decline]). */
    val pending: StateFlow<PendingDownload?> = _pending.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    @Volatile private var saveJob: Job? = null

    init {
        // Partial files left by entries that are gone (or by private downloads, which are not saved).
        sweepPartials()
    }

    /** A file the page offers. Asks first if the setting says so. */
    fun offer(request: DownloadRequest) {
        val name = fileNameFor(request.url, request.contentDisposition, request.mimeType, extensionFor)
        if (settings.settings.value.askBeforeDownload) {
            queue += PendingDownload(request, name)
            _pending.value = queue.first()
        } else {
            start(request)
        }
    }

    fun confirm() {
        val item = queue.removeFirstOrNull() ?: return
        _pending.value = queue.firstOrNull()
        start(item.request)
    }

    fun decline() {
        val item = queue.removeFirstOrNull() ?: return
        _pending.value = queue.firstOrNull()
        item.request.close()
    }

    /** "Save link as": fetches [url] and saves it, with no question. Returns the download's id. */
    fun saveLink(url: String, private: Boolean, referrer: String? = null): String? {
        if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) return null
        val id = begin(fileNameFor(url, null, null, extensionFor), url, "application/octet-stream", -1, private)
        engine.fetch(url, private, referrer) { result ->
            result.onSuccess { request ->
                if (_log.value[id]?.status == DownloadStatus.Running) run(id, request, viaFetch = true) else request.close()
            }.onFailure { error ->
                note("fetch failed", error)
                update { it.fail(id, clock(), describe(error)) }
            }
        }
        return id
    }

    /**
     * Fetches [url] (http or https) into [dest] for the app's own use (copying or sharing a picture), not as a
     * download: nothing is listed. [onDone] gets the media type the server gave, or the failure, on the caller's
     * scope. Stops with a failure past [maxBytes].
     */
    fun fetchToFile(url: String, private: Boolean, referrer: String?, dest: File, maxBytes: Long, onDone: (Result<String?>) -> Unit) {
        if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) {
            onDone(Result.failure(IOException("not a web address")))
            return
        }
        engine.fetch(url, private, referrer) { result ->
            scope.launch {
                val outcome = result.mapCatching { request ->
                    try {
                        kotlinx.coroutines.withContext(io) {
                            if (request.contentLength > maxBytes) throw IOException("too large")
                            dest.outputStream().use { out ->
                                val buffer = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val n = request.stream.read(buffer)
                                    if (n < 0) break
                                    total += n
                                    if (total > maxBytes) throw IOException("too large")
                                    out.write(buffer, 0, n)
                                }
                            }
                        }
                        request.mimeType
                    } catch (e: IOException) {
                        dest.delete()
                        throw e
                    } finally {
                        request.close()
                    }
                }
                onDone(outcome)
            }
        }
    }

    /**
     * Saves a file the app made itself (a certificate, for one) like a download: in the download folder, listed
     * in Downloads. Returns the download's id.
     */
    fun saveGenerated(name: String, mimeType: String, bytes: ByteArray, private: Boolean): String {
        val headers = mapOf(
            "Content-Type" to mimeType,
            "Content-Length" to bytes.size.toString(),
            "Content-Disposition" to "attachment; filename=\"" + name.replace("\"", "") + "\"",
        )
        // No address: such a file cannot be fetched again, so a retry does nothing.
        val request = DownloadRequest("", headers, java.io.ByteArrayInputStream(bytes), private)
        val id = begin(name, "", mimeType, bytes.size.toLong(), private)
        run(id, request)
        return id
    }

    /** Tries a failed or cancelled download again, as a new entry. */
    fun retry(id: String) {
        val old = _log.value[id] ?: return
        if (old.status != DownloadStatus.Failed && old.status != DownloadStatus.Cancelled) return
        partials.delete(id)
        update { it.remove(id) }
        saveLink(old.url, old.isPrivate)
    }

    /** True if [id] failed or was cancelled and its bytes so far are kept, so [resume] can go on from there. */
    fun canResume(id: String): Boolean {
        val r = _log.value[id] ?: return false
        if (r.status != DownloadStatus.Failed && r.status != DownloadStatus.Cancelled) return false
        return !r.isPrivate && r.url.isNotEmpty() && r.validator != null && partials.length(id) > 0
    }

    /**
     * Goes on with a failed or cancelled download from the bytes already kept, in the same entry. The request
     * carries `If-Range`, so a file that changed on the server starts again from the beginning instead of being
     * stitched together from two versions. Falls back to [retry] when nothing can be resumed.
     */
    fun resume(id: String) {
        if (!canResume(id)) return retry(id)
        val old = _log.value[id] ?: return
        val have = partials.length(id)
        update { it.resume(id, have) }
        if (old.total > 0 && have == old.total) {
            // Everything arrived; only saving the file failed. No network needed.
            launchJob(id, null) { save(id, old.fileName, old.mimeType) }
            return
        }
        val headers = mapOf("Range" to "bytes=$have-", "If-Range" to old.validator!!)
        engine.fetch(old.url, false, null, headers) { result ->
            result.onSuccess { request ->
                if (_log.value[id]?.status == DownloadStatus.Running) run(id, request, have, viaFetch = true) else request.close()
            }.onFailure { error ->
                if (error.message == "HTTP 416") {
                    // The kept bytes no longer fit the file: start over in a new entry.
                    partials.delete(id)
                    update { it.remove(id) }
                    saveLink(old.url, false)
                } else {
                    update { it.fail(id, clock(), describe(error)) }
                }
            }
        }
    }

    /**
     * The hash the user typed for a file still coming (null removes it). It is checked while the finished file is
     * copied to its folder, so no extra pass over a big file is needed; the list then says whether it matched.
     */
    fun expectChecksum(id: String, expected: ExpectedChecksum?) {
        update { it.expect(id, expected) }
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        update { it.cancel(id, clock()) }
    }

    /** Cancels every download that is still running (the notification's button). */
    fun cancelAll() = _log.value.running().forEach { cancel(it.id) }

    /** Takes the entry off the list (cancelling it if it is still running). The file stays. */
    fun remove(id: String) {
        cancel(id)
        update { it.remove(id) }
        partials.delete(id)
    }

    /** Deletes the file as well as the entry. */
    fun deleteFile(id: String) {
        val uri = _log.value[id]?.uri
        if (uri != null) scope.launch(io) { sink.delete(uri) }
        remove(id)
    }

    fun clearFinished() {
        update { it.clearFinished() }
        sweepPartials()
    }

    /** Forgets the downloads started at or after [sinceMs] that are not running; the files stay. */
    fun clearFinishedSince(sinceMs: Long) {
        update { it.clearFinishedSince(sinceMs) }
        sweepPartials()
    }

    /** Private tabs are gone: stop and forget their downloads. The files they made stay where they are. */
    fun forgetPrivate() {
        _log.value.records.filter { it.isPrivate && it.status == DownloadStatus.Running }.forEach { cancel(it.id) }
        update { it.forgetPrivate() }
        sweepPartials()
    }

    /** Saves the list now. Call when the app goes to the background. */
    fun flush() {
        saveJob?.cancel()
        storage.save(_log.value)
    }

    // ---- running a download

    private fun start(request: DownloadRequest) {
        val name = fileNameFor(request.url, request.contentDisposition, request.mimeType, extensionFor)
        val id = begin(name, request.url, request.mimeType ?: "application/octet-stream", request.contentLength, request.isPrivate)
        run(id, request)
    }

    private fun begin(name: String, url: String, mime: String, total: Long, private: Boolean): String {
        val id = newId()
        update { it.add(DownloadRecord(id, name, url, mime, total, 0, DownloadStatus.Running, clock(), isPrivate = private)) }
        return id
    }

    /** Starts [body] as the job of download [id]; whatever ends it, [request] is closed and the entry says why. */
    private fun launchJob(id: String, request: DownloadRequest?, body: suspend CoroutineScope.() -> Unit) {
        // Lazy: the job must be in [jobs] before its first line runs, or an early cancel would miss it.
        val job = scope.launch(io, start = CoroutineStart.LAZY) {
            try {
                body()
            } catch (e: CancellationException) {
                request?.close()
                keepOrDropPartial(id)
                throw e
            } catch (e: Exception) {
                note("download failed after ${_log.value[id]?.done} bytes", e)
                request?.close()
                keepOrDropPartial(id)
                update { it.fail(id, clock(), describe(e)) }
            } finally {
                // Only our own entry: a retry may already have registered its job under the same id.
                jobs.remove(id, coroutineContext[Job])
            }
        }
        jobs[id] = job
        job.start()
    }

    /**
     * Writes the response to the partial file, then saves it. [resumeFrom] is the number of bytes already kept; the
     * server's answer says whether it went on from there (206) or sent the whole file again (200).
     */
    private fun run(id: String, request: DownloadRequest, resumeFrom: Long = 0, viaFetch: Boolean = false, stalls: Int = 0): Unit = launchJob(id, request) {
        val old = _log.value[id]
        val resuming = resumeFrom > 0 && request.statusCode == 206
        if (resuming && request.rangeStart != resumeFrom) {
            partials.delete(id)
            throw IOException("The server went on from the wrong place")
        }
        val name = if (resuming && old != null) old.fileName else fileNameFor(request.url, request.contentDisposition, request.mimeType, extensionFor)
        val mime = request.mimeType ?: (if (resuming) old?.mimeType else null) ?: "application/octet-stream"
        val validator = if (request.isEncoded) null else request.validator ?: (if (resuming) old?.validator else null)
        val total = request.totalLength
        update { it.describe(id, name, mime, total, validator) }
        var done = if (resuming) resumeFrom else 0L
        update { it.progress(id, done, -1) }
        var lastReport = clock()
        val buffer = ByteArray(BUFFER)
        try {
            request.stream.use { input ->
                partials.open(id, append = resuming).use { out ->
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val now = clock()
                        if (now - lastReport >= REPORT_MS) {
                            lastReport = now
                            update { it.progress(id, done, -1) }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            // The connection dropped (GeckoView reports "Unknown error", seen on an HTTP/2 mirror after a few
            // hundred KB). Go on by itself from the bytes kept, with a ranged fetch; give up after three tries
            // in a row that bring nothing new. A stream that dies before the first byte gets a fetch too, as the
            // stream the page's own load handed over can fail where a fetch of the same address works.
            val have = partials.length(id)
            val progressed = done > resumeFrom
            val nextStalls = if (progressed) 0 else stalls + 1
            val usable = request.url.isNotEmpty() && nextStalls <= 3 && (have == 0L || (!request.isPrivate && validator != null))
            if (!usable) {
                note("no retry: done=$done kept=$have stalls=$stalls", e)
                throw e
            }
            note("stream failed at $done bytes, going on from $have", e)
            val headers = if (have > 0) mapOf("Range" to "bytes=$have-", "If-Range" to validator!!) else emptyMap()
            request.close()
            // The engine wants the main thread (this job runs on the IO dispatcher).
            scope.launch {
                engine.fetch(request.url, request.isPrivate, null, headers) { result ->
                    result.onSuccess { fetched ->
                        if (_log.value[id]?.status == DownloadStatus.Running) run(id, fetched, have, true, nextStalls) else fetched.close()
                    }.onFailure { error ->
                        keepOrDropPartial(id)
                        update { it.fail(id, clock(), describe(error)) }
                    }
                }
            }
            return@launchJob
        }
        update { it.progress(id, done, -1) }
        // A connection that ends early reads as a normal end of stream: compare with what the server promised.
        // Skipped when the body was encoded (the length counts the encoded bytes, the stream is decoded).
        if (total >= 0 && !request.isEncoded && done < total) {
            throw IOException("Incomplete: got $done of $total bytes")
        }
        save(id, name, mime)
    }

    /**
     * Copies the finished partial file to the download folder and lists it as done. If the user gave a hash
     * meanwhile, the bytes are hashed on the way and the entry records whether it matched.
     */
    private fun CoroutineScope.save(id: String, name: String, mime: String) {
        val want = _log.value[id]?.expected
        val digest = want?.let { java.security.MessageDigest.getInstance(it.kind.algorithm) }
        val created = sink.create(name, mime, settings.settings.value.downloadFolder)
        try {
            val buffer = ByteArray(BUFFER)
            partials.input(id).use { input ->
                created.output.use { out ->
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest?.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            val uri = created.commit()
            partials.delete(id)
            val verdict = if (want != null && digest != null) {
                if (Checksums.hex(digest.digest()) == want.hex) ChecksumVerdict.Matches else ChecksumVerdict.Differs
            } else null
            update { it.finish(id, clock(), created.name, uri, verdict) }
        } catch (e: Throwable) {
            created.abort()
            throw e
        }
    }

    /** A stopped download keeps its bytes only if it can be resumed (a validator, not private); else they go. */
    private fun keepOrDropPartial(id: String) {
        val r = _log.value[id]
        if (r == null || r.isPrivate || r.url.isEmpty() || r.validator == null || partials.length(id) <= 0) partials.delete(id)
    }

    /** Deletes partial files that no entry can resume. */
    private fun sweepPartials() {
        val log = _log.value
        for (id in partials.ids()) {
            val r = log[id]
            val keep = r != null && !r.isPrivate && r.validator != null && r.status != DownloadStatus.Done
            if (!keep) partials.delete(id)
        }
    }

    // Unit tests have no Android log.
    private fun note(message: String, error: Throwable) {
        try { android.util.Log.w("EpicormickDL", message, error) } catch (_: Throwable) {}
    }

    private fun describe(error: Throwable): String = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName

    private fun update(op: (DownloadLog) -> DownloadLog) {
        _log.update(op)
        if (saveJob?.isActive != true) {
            saveJob = scope.launch {
                delay(saveDelayMs)
                storage.save(_log.value)
            }
        }
    }

    private companion object {
        const val BUFFER = 64 * 1024
        const val REPORT_MS = 250L
    }
}
