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
import org.epicormick.browser.downloads.DownloadLog
import org.epicormick.browser.downloads.DownloadRecord
import org.epicormick.browser.downloads.DownloadStatus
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
                if (_log.value[id]?.status == DownloadStatus.Running) run(id, request) else request.close()
            }.onFailure { error ->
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
        update { it.remove(id) }
        saveLink(old.url, old.isPrivate)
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
    }

    /** Deletes the file as well as the entry. */
    fun deleteFile(id: String) {
        val uri = _log.value[id]?.uri
        if (uri != null) scope.launch(io) { sink.delete(uri) }
        remove(id)
    }

    fun clearFinished() = update { it.clearFinished() }

    /** Forgets the downloads started at or after [sinceMs] that are not running; the files stay. */
    fun clearFinishedSince(sinceMs: Long) = update { it.clearFinishedSince(sinceMs) }

    /** Private tabs are gone: stop and forget their downloads. The files they made stay where they are. */
    fun forgetPrivate() {
        _log.value.records.filter { it.isPrivate && it.status == DownloadStatus.Running }.forEach { cancel(it.id) }
        update { it.forgetPrivate() }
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

    private fun run(id: String, request: DownloadRequest) {
        // Lazy: the job must be in [jobs] before its first line runs, or an early cancel would miss it.
        val job = scope.launch(io, start = CoroutineStart.LAZY) {
            var file: SinkFile? = null
            try {
                val name = fileNameFor(request.url, request.contentDisposition, request.mimeType, extensionFor)
                val mime = request.mimeType ?: "application/octet-stream"
                update { it.describe(id, name, mime, request.contentLength) }
                val created = sink.create(name, mime, settings.settings.value.downloadFolder)
                file = created
                var done = 0L
                var lastReport = clock()
                val buffer = ByteArray(BUFFER)
                request.stream.use { input ->
                    created.output.use { out ->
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
                update { it.progress(id, done, -1) }
                // A connection that ends early reads as a normal end of stream: compare with what the server promised.
                // Skipped when the body was encoded (the length counts the encoded bytes, the stream is decoded).
                val promised = request.contentLength
                val encoded = request.header("Content-Encoding")?.trim()?.lowercase().let { it != null && it != "identity" && it != "" }
                if (promised >= 0 && !encoded && done < promised) {
                    throw IOException("Incomplete: got $done of $promised bytes")
                }
                val uri = created.commit()
                update { it.finish(id, clock(), created.name, uri) }
            } catch (e: CancellationException) {
                file?.abort()
                request.close()
                throw e
            } catch (e: Exception) {
                file?.abort()
                request.close()
                update { it.fail(id, clock(), describe(e)) }
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
        job.start()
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
