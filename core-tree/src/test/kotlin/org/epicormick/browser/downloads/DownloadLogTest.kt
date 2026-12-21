/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DownloadLogTest {
    private fun rec(id: String, status: DownloadStatus = DownloadStatus.Running, priv: Boolean = false, at: Long = 1) =
        DownloadRecord(id, "$id.bin", "https://x.example/$id", "application/octet-stream", -1, 0, status, at, isPrivate = priv)

    private fun ids(log: DownloadLog) = log.records.map { it.id }

    @Test fun `clearing since a time keeps older and running downloads`() {
        val log = DownloadLog.EMPTY
            .add(rec("old", DownloadStatus.Done, at = 100))
            .add(rec("new", DownloadStatus.Done, at = 300))
            .add(rec("failed", DownloadStatus.Failed, at = 200))
            .add(rec("running", at = 400))
        assertEquals(listOf("running", "old"), ids(log.clearFinishedSince(200)))
        assertEquals(listOf("running"), ids(log.clearFinishedSince(0)))
    }

    @Test fun `newest first`() {
        val log = DownloadLog.EMPTY.add(rec("a")).add(rec("b"))
        assertEquals(listOf("b", "a"), ids(log))
    }

    @Test fun `ids must be valid and new`() {
        val log = DownloadLog.EMPTY.add(rec("a"))
        for (bad in listOf<() -> Unit>({ log.add(rec("a")) }, { log.add(rec("a b")) }, { log.add(rec("")) })) {
            try { bad(); fail("expected IllegalArgumentException") } catch (_: IllegalArgumentException) {}
        }
    }

    @Test fun `progress updates a running download, the size can become known`() {
        val log = DownloadLog.EMPTY.add(rec("a")).progress("a", 50, -1).progress("a", 80, 1000)
        assertEquals(80, log["a"]!!.done)
        assertEquals(1000, log["a"]!!.total)
        assertEquals(1000, log.progress("a", 90, -1)["a"]!!.total) // an unknown size does not erase the known one
    }

    @Test fun `describe sets the real name, type and size of a running download`() {
        val log = DownloadLog.EMPTY.add(rec("a")).describe("a", "report.pdf", "application/pdf", 2048)
        val r = log["a"]!!
        assertEquals("report.pdf", r.fileName)
        assertEquals("application/pdf", r.mimeType)
        assertEquals(2048, r.total)
        assertEquals(2048, log.describe("a", "x", "y", -1)["a"]!!.total)
        val done = log.finish("a", 1, "report.pdf", "u")
        assertSame(done, done.describe("a", "other", "z", 1))
    }

    @Test fun `finish records the final name and place and the real size`() {
        val log = DownloadLog.EMPTY.add(rec("a")).progress("a", 70, -1).finish("a", 9, "a (1).bin", "content://x/1")
        val r = log["a"]!!
        assertEquals(DownloadStatus.Done, r.status)
        assertEquals("a (1).bin", r.fileName)
        assertEquals("content://x/1", r.uri)
        assertEquals(70, r.total)
        assertEquals(9, r.finishedAt)
    }

    @Test fun `fail and cancel only touch running downloads`() {
        val log = DownloadLog.EMPTY.add(rec("a")).add(rec("b"))
        val failed = log.fail("a", 5, "no network")
        assertEquals("no network", failed["a"]!!.error)
        assertEquals(DownloadStatus.Failed, failed["a"]!!.status)
        assertEquals(DownloadStatus.Cancelled, log.cancel("b", 5)["b"]!!.status)
        assertSame(failed, failed.cancel("a", 6)) // already over
        assertSame(failed, failed.finish("a", 6, "x", "u"))
        assertSame(failed, failed.progress("a", 5, 5))
        assertSame(log, log.fail("nope", 1, "x"))
    }

    @Test fun `remove and clear finished`() {
        val log = DownloadLog.EMPTY.add(rec("a")).add(rec("b")).add(rec("c")).cancel("b", 1).finish("c", 1, "c", "u")
        assertEquals(listOf("c", "a"), ids(log.remove("b")))
        assertSame(log, log.remove("nope"))
        assertEquals(listOf("a"), ids(log.clearFinished())) // the running one stays
    }

    @Test fun `private downloads are separate and can be forgotten`() {
        val log = DownloadLog.EMPTY.add(rec("a")).add(rec("p", priv = true))
        assertEquals(listOf("p"), log.visible(true).map { it.id })
        assertEquals(listOf("a"), log.visible(false).map { it.id })
        assertEquals(listOf("a"), ids(log.forgetPrivate()))
    }

    @Test fun `the cap drops the oldest finished ones but never a running one`() {
        var log = DownloadLog.EMPTY.add(rec("running"))
        for (i in 1..DownloadLog.MAX_RECORDS + 10) {
            log = log.add(rec("d$i")).finish("d$i", 1, "d$i", "u")
        }
        assertEquals(DownloadLog.MAX_RECORDS, log.size)
        assertNotNull(log["running"])
        assertNotNull(log["d${DownloadLog.MAX_RECORDS + 10}"])
        assertNull(log["d1"])
    }

    // ---- persistence

    @Test fun `restore from text gives the same log, without private downloads`() {
        val log = DownloadLog.EMPTY
            .add(rec("a")).finish("a", 8, "Tab\tname \\ x.pdf", "content://media/1")
            .add(rec("b")).fail("b", 9, "bad\nnews")
            .add(rec("p", priv = true))
        val back = DownloadLog.parse(log.serialize())!!
        assertEquals(listOf("b", "a"), ids(back))
        assertEquals(log["a"], back["a"])
        assertEquals("bad\nnews", back["b"]!!.error)
    }

    @Test fun `a download that was running comes back as interrupted`() {
        val back = DownloadLog.parse(DownloadLog.EMPTY.add(rec("a", at = 7)).serialize())!!
        assertEquals(DownloadStatus.Failed, back["a"]!!.status)
        assertEquals("Interrupted", back["a"]!!.error)
        assertTrue(back.running().isEmpty())
    }

    @Test fun `parse refuses damaged text`() {
        val good = DownloadLog.EMPTY.add(rec("a")).finish("a", 8, "a", "u").serialize()
        for (bad in listOf(
            "",
            "garbage",
            good.replace("downloads 3", "downloads 4"),
            good.replace("\tDone\t", "\tWeird\t"),
            good.replace("a\ta\t", "a b\ta\t"), // bad id
            good.trimEnd() + "\n" + good.lines()[1] + "\n", // duplicate id
            good.replace("\t8\t", "\tx\t"), // not a number
            good.replace("https://x.example/a", "a\\q"), // bad escape
        )) assertNull("should refuse: $bad", DownloadLog.parse(bad))
    }

    @Test fun `a failed download resumes in the same entry from the kept bytes`() {
        val log = DownloadLog.EMPTY.add(rec("a")).describe("a", "a.bin", "x/y", 1000, "\"v1\"").progress("a", 100, -1).fail("a", 5, "reset")
        val resumed = log.resume("a", 400)
        val r = resumed["a"]!!
        assertEquals(DownloadStatus.Running, r.status)
        assertEquals(400, r.done)
        assertNull(r.error)
        assertEquals("\"v1\"", r.validator)
        // A running or finished one is left alone.
        assertSame(resumed, resumed.resume("a", 1))
    }

    @Test fun `the validator survives saving and an older list still reads`() {
        val log = DownloadLog.EMPTY.add(rec("a")).describe("a", "a.bin", "x/y", 10, "Mon, 01 Jan 2026 00:00:00 GMT").fail("a", 5, "reset")
        assertEquals("Mon, 01 Jan 2026 00:00:00 GMT", DownloadLog.parse(log.serialize())!!["a"]!!.validator)
        val v1 = "epicormick-downloads 1\na\ta.bin\thttps://x.example/a\tx/y\t10\t5\tDone\t1\t2\t\t\n"
        val parsed = DownloadLog.parse(v1)!!["a"]!!
        assertEquals(DownloadStatus.Done, parsed.status)
        assertNull(parsed.validator)
    }

    private val hash = "a".repeat(64)

    @Test fun `a hash given while downloading is kept and checked at the end`() {
        val want = ExpectedChecksum(HashKind.Sha256, hash)
        val log = DownloadLog.EMPTY.add(rec("a")).expect("a", want)
        assertEquals(want, log["a"]!!.expected)
        val done = log.finish("a", 5, "a.bin", "content://x", ChecksumVerdict.Matches)
        assertEquals(ChecksumVerdict.Matches, done["a"]!!.verdict)
        assertEquals(want, done["a"]!!.expected)
        assertNull(log.expect("a", null)["a"]!!.expected)
    }

    @Test fun `a hash cannot be set on a finished download`() {
        val log = DownloadLog.EMPTY.add(rec("a")).finish("a", 5, "a.bin", "content://x")
        assertNull(log.expect("a", ExpectedChecksum(HashKind.Sha256, hash))["a"]!!.expected)
    }

    @Test fun `the hash and its result survive saving`() {
        val want = ExpectedChecksum(HashKind.Sha256, hash)
        val log = DownloadLog.EMPTY.add(rec("a")).add(rec("b")).expect("a", want).finish("b", 5, "b.bin", "content://y", ChecksumVerdict.Differs)
        val back = DownloadLog.parse(log.serialize())!!
        assertEquals(want, back["a"]!!.expected)
        assertNull(back["a"]!!.verdict)
        assertEquals(ChecksumVerdict.Differs, back["b"]!!.verdict)
    }

    @Test fun `a damaged hash makes the list unreadable`() {
        val line = "epicormick-downloads 3\na\ta.bin\thttps://x.example/a\tx/y\t10\t5\tDone\t1\t2\t\t\t\tSHA256:nothex\t\n"
        assertNull(DownloadLog.parse(line))
    }

    @Test fun `format 2 lists still read`() {
        val v2 = "epicormick-downloads 2\na\ta.bin\thttps://x.example/a\tx/y\t10\t5\tDone\t1\t2\t\t\t\"abc\"\n"
        assertEquals("\"abc\"", DownloadLog.parse(v2)!!["a"]!!.validator)
    }
}
