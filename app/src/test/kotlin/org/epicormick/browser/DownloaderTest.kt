/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.epicormick.browser.downloads.DownloadLog
import org.epicormick.browser.downloads.DownloadStatus
import org.epicormick.browser.engine.BrowserEngine
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.DownloadRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemorySink : DownloadSink {
    class Created(val name: String, val mime: String, val folder: String?) {
        val bytes = ByteArrayOutputStream()
        var committed = false
        var aborted = false
    }

    val files = ArrayList<Created>()
    val deleted = ArrayList<String>()
    var failCreate: IOException? = null

    override fun create(name: String, mimeType: String, folder: String?): SinkFile {
        failCreate?.let { throw it }
        val c = Created(name, mimeType, folder).also { files += it }
        return object : SinkFile {
            override val output: OutputStream get() = c.bytes
            override val name: String = name
            override fun commit(): String { c.committed = true; return "content://files/${files.indexOf(c)}" }
            override fun abort() { c.aborted = true }
        }
    }

    override fun delete(uri: String): Boolean { deleted += uri; return true }
}

private class MemoryPartials : PartialStore {
    val files = HashMap<String, ByteArrayOutputStream>()
    override fun open(id: String, append: Boolean): OutputStream {
        if (!append || id !in files) files[id] = ByteArrayOutputStream()
        return files.getValue(id)
    }
    override fun input(id: String): InputStream = ByteArrayInputStream(files.getValue(id).toByteArray())
    override fun length(id: String): Long = files[id]?.size()?.toLong() ?: 0L
    override fun delete(id: String) { files.remove(id) }
    override fun ids(): Set<String> = files.keys.toSet()
}

private class MemoryDownloads(var saved: DownloadLog? = null) : DownloadStorage {
    override fun load() = saved
    // Through the text form, as the real storage does (it leaves private downloads out).
    override fun save(log: DownloadLog) { saved = DownloadLog.parse(log.serialize()) }
}

private class FetchEngine : BrowserEngine {
    val fetched = ArrayList<Triple<String, Boolean, String?>>()
    val fetchHeaders = ArrayList<Map<String, String>>()
    var next: Result<DownloadRequest> = Result.failure(IOException("HTTP 404"))
    val queue = ArrayDeque<Result<DownloadRequest>>()
    override fun createTab(initialUri: String?, private: Boolean, userAgent: org.epicormick.browser.engine.UserAgentSpec, popup: Boolean): BrowserTab = throw UnsupportedOperationException()
    override fun fetch(url: String, private: Boolean, referrer: String?, headers: Map<String, String>, onResult: (Result<DownloadRequest>) -> Unit) {
        fetched += Triple(url, private, referrer)
        fetchHeaders += headers
        // One answer per fetch, then back to a failure: a retry must not get the same stream twice.
        val answer = queue.removeFirstOrNull() ?: next
        next = Result.failure(IOException("HTTP 404"))
        onResult(answer)
    }
}

class DownloaderTest {
    private val engine = FetchEngine()
    private val sink = MemorySink()
    private val storage = MemoryDownloads()
    private val partials = MemoryPartials()
    private var counter = 0
    private var now = 1_000L
    private val settings = SettingsStore(object : SettingsBacking {
        val map = HashMap<String, Any>()
        override fun getString(key: String) = map[key] as String?
        override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        override fun put(key: String, value: Boolean) { map[key] = value }
    })

    private fun downloader(storage: DownloadStorage = this.storage) = Downloader(
        engine = engine, settings = settings, sink = sink, storage = storage, partials = partials,
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined,
        clock = { now += 10; now }, newId = { "d${++counter}" },
        extensionFor = { if (it == "application/pdf") "pdf" else null },
    )

    private fun request(
        url: String = "https://x.example/files/a.bin",
        body: ByteArray = ByteArray(1000) { it.toByte() },
        headers: Map<String, String> = mapOf("Content-Type" to "application/octet-stream", "Content-Length" to body.size.toString()),
        private: Boolean = false,
        stream: InputStream = ByteArrayInputStream(body),
    ) = DownloadRequest(url, headers, stream, private)

    @Test fun `a stream that ends before the promised length fails and removes the file`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request(
            body = ByteArray(400),
            headers = mapOf("Content-Type" to "application/octet-stream", "Content-Length" to "1000"),
        ))
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Failed, r.status)
        assertTrue(r.error!!.contains("400 of 1000"))
        assertEquals(0, sink.files.size)
    }

    @Test fun `an encoded body is not compared with the length`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request(
            body = ByteArray(400),
            headers = mapOf("Content-Type" to "text/plain", "Content-Length" to "100", "Content-Encoding" to "gzip"),
        ))
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
    }

    @Test fun `cancel all stops every running download`() {
        // A fetch that never answers leaves its entry running.
        val silent = object : BrowserEngine by engine {
            override fun fetch(url: String, private: Boolean, referrer: String?, headers: Map<String, String>, onResult: (Result<DownloadRequest>) -> Unit) {}
        }
        val d = Downloader(
            engine = silent, settings = settings, sink = sink, storage = storage, partials = partials,
            scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined,
            clock = { now += 10; now }, newId = { "d${++counter}" },
        )
        d.saveLink("https://x.example/a", false)
        d.saveLink("https://x.example/b", false)
        assertEquals(2, d.log.value.running().size)
        d.cancelAll()
        assertEquals(0, d.log.value.running().size)
        assertTrue(d.log.value.records.all { it.status == DownloadStatus.Cancelled })
    }

    @Test fun `a download is written to the sink and recorded as done`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        val body = ByteArray(200_000) { (it % 251).toByte() }
        d.offer(request(body = body))
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals("a.bin", r.fileName)
        assertEquals(200_000, r.total)
        assertNotNull(r.uri)
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
        assertTrue(sink.files.single().committed)
    }

    @Test fun `the name comes from the response, the folder from the settings`() {
        settings.setAskBeforeDownload(false)
        settings.setDownloadFolder("content://tree/books")
        val d = downloader()
        d.offer(request(url = "https://x.example/dl?id=1", headers = mapOf("Content-Type" to "application/pdf", "Content-Disposition" to "attachment; filename=\"Report\"")))
        val f = sink.files.single()
        assertEquals("Report.pdf", f.name)
        assertEquals("application/pdf", f.mime)
        assertEquals("content://tree/books", f.folder)
    }

    @Test fun `with the question on, nothing starts until the user confirms`() {
        val d = downloader()
        d.offer(request())
        assertNotNull(d.pending.value)
        assertEquals("a.bin", d.pending.value!!.fileName)
        assertEquals(0, d.log.value.size)
        d.confirm()
        assertNull(d.pending.value)
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
    }

    @Test fun `declining closes the stream and records nothing`() {
        var closed = false
        val stream = object : ByteArrayInputStream(ByteArray(10)) { override fun close() { closed = true } }
        val d = downloader()
        d.offer(request(stream = stream))
        d.decline()
        assertTrue(closed)
        assertEquals(0, d.log.value.size)
        assertEquals(0, sink.files.size)
    }

    @Test fun `several offers are asked one after the other`() {
        val d = downloader()
        d.offer(request(url = "https://x.example/one.bin"))
        d.offer(request(url = "https://x.example/two.bin"))
        assertEquals("one.bin", d.pending.value!!.fileName)
        d.decline()
        assertEquals("two.bin", d.pending.value!!.fileName)
        d.confirm()
        assertNull(d.pending.value)
        assertEquals(listOf("two.bin"), d.log.value.records.map { it.fileName })
    }

    @Test fun `a read error fails the download and removes the partial file`() {
        settings.setAskBeforeDownload(false)
        var first = true
        val broken = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (first) { first = false; b[off] = 1; return 1 }
                throw IOException("connection reset")
            }
        }
        val d = downloader()
        d.offer(request(stream = broken))
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Failed, r.status)
        assertEquals("connection reset", r.error)
        // Nothing reaches the download folder until the file is whole; no validator, so nothing is kept to resume.
        assertEquals(0, sink.files.size)
        assertEquals(0, partials.ids().size)
    }

    @Test fun `a sink that cannot create the file fails the download with its message`() {
        settings.setAskBeforeDownload(false)
        sink.failCreate = IOException("The chosen folder is no longer accessible.")
        val d = downloader()
        d.offer(request())
        assertEquals("The chosen folder is no longer accessible.", d.log.value.records.single().error)
    }

    @Test fun `cancelling stops the copy, deletes the partial file and marks it cancelled`() {
        settings.setAskBeforeDownload(false)
        lateinit var d: Downloader
        var reads = 0
        val stream = object : InputStream() {
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reads++
                if (reads == 1) { d.cancel("d1"); return 5 }
                return 5
            }
        }
        d = downloader()
        d.offer(request(stream = stream))
        assertEquals(DownloadStatus.Cancelled, d.log.value["d1"]!!.status)
        assertEquals(0, sink.files.size)
        assertEquals(0, partials.ids().size)
        assertEquals(1, reads)
    }

    // ---- resume

    private val body = ByteArray(1000) { (it % 251).toByte() }
    private val etag = "\"v1\""

    private fun headers1000(extra: Map<String, String> = mapOf("ETag" to etag)) =
        mapOf("Content-Type" to "application/octet-stream", "Content-Length" to "1000") + extra

    /** A download that gets 400 of 1000 bytes and then loses the connection. */
    private fun cutOff(d: Downloader, extra: Map<String, String> = mapOf("ETag" to etag), private: Boolean = false) {
        var sent = 0
        val stream = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent >= 400) throw IOException("connection reset")
                System.arraycopy(body, sent, b, off, 400)
                sent = 400
                return 400
            }
        }
        settings.setAskBeforeDownload(false)
        d.offer(request(headers = headers1000(extra), stream = stream, private = private))
    }

    private fun part(from: Int, status: Int = 206, startsAt: Int = from, extra: Map<String, String> = mapOf("ETag" to etag)) = DownloadRequest(
        "https://x.example/files/a.bin",
        mapOf("Content-Type" to "application/octet-stream", "Content-Length" to "${1000 - from}", "Content-Range" to "bytes $startsAt-999/1000") + extra,
        ByteArrayInputStream(body.copyOfRange(from, 1000)),
        false,
        status,
    )

    @Test fun `a connection lost half way keeps the bytes and resumes from there`() {
        val d = downloader()
        cutOff(d)
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Failed, r.status)
        assertEquals(etag, r.validator)
        assertEquals(400L, partials.length("d1"))
        assertEquals(0, sink.files.size)
        assertTrue(d.canResume("d1"))

        engine.next = Result.success(part(400))
        d.resume("d1")
        // The cut went on by itself first (and found nothing), then the button.
        assertEquals(listOf(mapOf("Range" to "bytes=400-", "If-Range" to etag)), engine.fetchHeaders.drop(1))
        assertEquals(mapOf("Range" to "bytes=400-", "If-Range" to etag), engine.fetchHeaders.first())
        val done = d.log.value.records.single()
        assertEquals(DownloadStatus.Done, done.status)
        assertEquals("d1", done.id)
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
        assertTrue(sink.files.single().committed)
        assertEquals(0, partials.ids().size)
    }

    // A download whose hash is typed after it has begun: the stream gives it just before the first bytes.
    private fun downloadWithHashTyped(d: Downloader, expected: org.epicormick.browser.downloads.ExpectedChecksum?) {
        val stream = object : InputStream() {
            var pos = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos == 0) d.expectChecksum("d1", expected)
                if (pos >= 1000) return -1
                val n = minOf(len, 1000 - pos)
                System.arraycopy(body, pos, b, off, n)
                pos += n
                return n
            }
        }
        settings.setAskBeforeDownload(false)
        d.offer(request(headers = headers1000(), stream = stream))
    }

    private fun sha256Of(bytes: ByteArray) = org.epicormick.browser.downloads.Checksums.hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))

    @Test fun `a hash typed while downloading is checked when the file is whole`() {
        val d = downloader()
        downloadWithHashTyped(d, org.epicormick.browser.downloads.ExpectedChecksum(org.epicormick.browser.downloads.HashKind.Sha256, sha256Of(body)))
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals(org.epicormick.browser.downloads.ChecksumVerdict.Matches, r.verdict)
    }

    @Test fun `a wrong hash is reported but the file is kept`() {
        val d = downloader()
        downloadWithHashTyped(d, org.epicormick.browser.downloads.ExpectedChecksum(org.epicormick.browser.downloads.HashKind.Sha256, "0".repeat(64)))
        val r = d.log.value.records.single()
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals(org.epicormick.browser.downloads.ChecksumVerdict.Differs, r.verdict)
        assertEquals(1, sink.files.size)
    }

    @Test fun `no hash typed leaves no verdict`() {
        val d = downloader()
        downloadWithHashTyped(d, null)
        assertNull(d.log.value.records.single().verdict)
    }

    @Test fun `a connection cut half way goes on by itself`() {
        val d = downloader()
        engine.next = Result.success(part(400))
        cutOff(d)
        assertEquals(mapOf("Range" to "bytes=400-", "If-Range" to etag), engine.fetchHeaders.single())
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
        assertEquals(0, partials.ids().size)
    }

    @Test fun `going on by itself gives up after tries that bring nothing`() {
        val d = downloader()
        // Every answer is a stream that dies at once.
        val dead = { DownloadRequest("https://x.example/files/a.bin", mapOf("Content-Range" to "bytes 400-999/1000", "ETag" to etag), object : InputStream() {
            override fun read(): Int = throw IOException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("reset")
        }, false, 206) }
        repeat(3) { engine.queue += Result.success(dead()) }
        cutOff(d)
        assertEquals(DownloadStatus.Failed, d.log.value.records.single().status)
        assertEquals(400L, partials.length("d1"))
        assertTrue(d.canResume("d1"))
    }

    @Test fun `a server that sends the whole file again starts over`() {
        val d = downloader()
        cutOff(d)
        engine.next = Result.success(DownloadRequest("https://x.example/files/a.bin", headers1000(), ByteArrayInputStream(body), false, 200))
        d.resume("d1")
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
    }

    @Test fun `a part from the wrong place fails and the kept bytes are dropped`() {
        val d = downloader()
        cutOff(d)
        engine.next = Result.success(part(400, startsAt = 300))
        d.resume("d1")
        assertEquals(DownloadStatus.Failed, d.log.value.records.single().status)
        assertEquals(0, partials.ids().size)
        assertEquals(0, sink.files.size)
    }

    @Test fun `a resume that is cut again keeps the longer partial`() {
        val d = downloader()
        cutOff(d)
        val half = object : InputStream() {
            var sent = false
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) throw IOException("connection reset")
                sent = true
                System.arraycopy(body, 400, b, off, 200)
                return 200
            }
        }
        engine.next = Result.success(DownloadRequest("https://x.example/files/a.bin", mapOf("Content-Range" to "bytes 400-999/1000", "ETag" to etag), half, false, 206))
        d.resume("d1")
        assertEquals(DownloadStatus.Failed, d.log.value.records.single().status)
        assertEquals(600L, partials.length("d1"))
        engine.next = Result.success(part(600))
        d.resume("d1")
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
    }

    @Test fun `without a validator nothing is kept and resume starts again`() {
        val d = downloader()
        cutOff(d, extra = emptyMap())
        assertEquals(0, partials.ids().size)
        assertTrue(!d.canResume("d1"))
        engine.next = Result.success(DownloadRequest("https://x.example/files/a.bin", headers1000(emptyMap()), ByteArrayInputStream(body), false, 200))
        d.resume("d1")
        // Retry makes a new entry and asks without a range.
        assertEquals(emptyMap<String, String>(), engine.fetchHeaders.single())
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
    }

    @Test fun `a weak etag is no validator`() {
        assertNull(request(headers = mapOf("ETag" to "W/\"x\"")).validator)
        assertEquals("Mon, 01 Jan 2026 00:00:00 GMT", request(headers = mapOf("ETag" to "W/\"x\"", "Last-Modified" to "Mon, 01 Jan 2026 00:00:00 GMT")).validator)
        assertNull(request(headers = mapOf("ETag" to "\"x\"", "Content-Encoding" to "gzip")).validator)
    }

    @Test fun `private downloads keep nothing to resume`() {
        val d = downloader()
        cutOff(d, private = true)
        assertEquals(DownloadStatus.Failed, d.log.value.records.single().status)
        assertEquals(0, partials.ids().size)
        assertTrue(!d.canResume("d1"))
    }

    @Test fun `a file that arrived whole but could not be saved resumes without the network`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        sink.failCreate = IOException("disk full")
        d.offer(request(body = body, headers = headers1000()))
        assertEquals(DownloadStatus.Failed, d.log.value.records.single().status)
        assertEquals(1000L, partials.length("d1"))
        sink.failCreate = null
        d.resume("d1")
        assertEquals(0, engine.fetched.size)
        assertEquals(DownloadStatus.Done, d.log.value.records.single().status)
        assertArrayEquals(body, sink.files.single().bytes.toByteArray())
    }

    @Test fun `a range the server refuses starts a new download`() {
        val d = downloader()
        cutOff(d)
        d.flush()
        // The first request (the range) is refused; the restart is answered.
        var calls = 0
        val answering = object : BrowserEngine by engine {
            override fun fetch(url: String, private: Boolean, referrer: String?, headers: Map<String, String>, onResult: (Result<DownloadRequest>) -> Unit) {
                calls++
                if (calls == 1) onResult(Result.failure(IOException("HTTP 416")))
                else onResult(Result.success(request(body = body, headers = headers1000())))
            }
        }
        val again = Downloader(
            engine = answering, settings = settings, sink = sink, storage = storage, partials = partials,
            scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined,
            clock = { now += 10; now }, newId = { "d${++counter}" },
        )
        again.resume("d1")
        assertEquals(2, calls)
        val r = again.log.value.records.single()
        assertEquals("d2", r.id)
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals(0, partials.ids().size)
    }

    @Test fun `partial files without a resumable entry are swept when the downloader starts`() {
        partials.open("ghost", false).write(1)
        partials.open("d9", false).write(1)
        val d = downloader()
        assertEquals(0, partials.ids().size)
        assertEquals(0, d.log.value.size)
    }

    @Test fun `removing an entry deletes its kept bytes`() {
        val d = downloader()
        cutOff(d)
        assertEquals(1, partials.ids().size)
        d.remove("d1")
        assertEquals(0, partials.ids().size)
    }

    @Test fun `a restart after the app was killed still resumes`() {
        val d = downloader()
        cutOff(d)
        d.flush()
        val again = downloader(storage = storage)
        assertTrue(again.canResume("d1"))
        engine.next = Result.success(part(400))
        again.resume("d1")
        assertEquals(DownloadStatus.Done, again.log.value.records.single().status)
    }

    // ---- save link as, retry, remove

    @Test fun `save link fetches through the engine and saves without asking`() {
        engine.next = Result.success(request(url = "https://x.example/doc.pdf", headers = mapOf("Content-Type" to "application/pdf")))
        val d = downloader()
        val id = d.saveLink("https://x.example/doc.pdf", private = true, referrer = "https://x.example/")
        assertEquals(Triple("https://x.example/doc.pdf", true, "https://x.example/"), engine.fetched.single())
        val r = d.log.value[id!!]!!
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals("doc.pdf", r.fileName)
        assertTrue(r.isPrivate)
    }

    @Test fun `a link that cannot be fetched shows as failed`() {
        val d = downloader()
        val id = d.saveLink("https://x.example/missing.bin", private = false)
        assertEquals("HTTP 404", d.log.value[id!!]!!.error)
        assertEquals(DownloadStatus.Failed, d.log.value[id]!!.status)
    }

    @Test fun `only web links can be saved`() {
        val d = downloader()
        assertNull(d.saveLink("javascript:alert(1)", false))
        assertNull(d.saveLink("file:///etc/passwd", false))
        assertEquals(0, engine.fetched.size)
    }

    @Test fun `retry replaces a failed entry with a new try`() {
        val d = downloader()
        val id = d.saveLink("https://x.example/a.bin", false)!!
        engine.next = Result.success(request(url = "https://x.example/a.bin"))
        d.retry(id)
        assertNull(d.log.value[id])
        val now = d.log.value.records.single()
        assertEquals(DownloadStatus.Done, now.status)
        d.retry(now.id) // a finished download is not retried
        assertEquals(1, d.log.value.size)
        assertEquals(2, engine.fetched.size)
    }

    @Test fun `removing an entry keeps the file, deleting removes the file too`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request(url = "https://x.example/a.bin"))
        d.offer(request(url = "https://x.example/b.bin"))
        val (b, a) = d.log.value.records.map { it.id }
        d.remove(a)
        assertEquals(emptyList<String>(), sink.deleted)
        val uriB = d.log.value[b]!!.uri!!
        d.deleteFile(b)
        assertEquals(listOf(uriB), sink.deleted)
        assertEquals(0, d.log.value.size)
    }

    @Test fun `clear finished empties the list of ended downloads`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request())
        d.clearFinished()
        assertEquals(0, d.log.value.size)
    }

    @Test fun `private downloads are forgotten, classic ones stay`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request(url = "https://x.example/a.bin"))
        d.offer(request(url = "https://x.example/p.bin", private = true))
        d.forgetPrivate()
        assertEquals(listOf("a.bin"), d.log.value.records.map { it.fileName })
    }

    @Test fun `the list is saved and comes back without private downloads`() {
        settings.setAskBeforeDownload(false)
        val d = downloader()
        d.offer(request(url = "https://x.example/a.bin"))
        d.offer(request(url = "https://x.example/p.bin", private = true))
        d.flush()
        val again = downloader(storage = storage)
        assertEquals(listOf("a.bin"), again.log.value.records.map { it.fileName })
    }
}
