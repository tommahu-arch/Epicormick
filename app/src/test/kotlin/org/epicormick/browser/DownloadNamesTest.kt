/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNamesTest {
    private val ext = { mime: String -> mapOf("application/pdf" to "pdf", "image/png" to "png")[mime] }
    private fun name(url: String, cd: String? = null, mime: String? = null) = fileNameFor(url, cd, mime, ext)

    @Test fun `the server's filename wins`() {
        assertEquals("report.pdf", name("https://x.example/dl?id=7", """attachment; filename="report.pdf""""))
        assertEquals("report.pdf", name("https://x.example/a.bin", "attachment; filename=report.pdf; size=3"))
    }

    @Test fun `the extended filename is decoded`() {
        assertEquals("été 1+1.pdf", name("https://x.example/a", "attachment; filename*=UTF-8''%C3%A9t%C3%A9%201+1.pdf"))
        assertEquals("été.pdf", name("https://x.example/a", """attachment; filename="ete.pdf"; filename*=UTF-8''%C3%A9t%C3%A9.pdf"""))
    }

    @Test fun `the address is the fallback and is decoded`() {
        assertEquals("my file.zip", name("https://x.example/files/my%20file.zip?x=1#top"))
        assertEquals("last", name("https://x.example/a/last/"))
    }

    @Test fun `nothing usable gives download`() {
        assertEquals("download", name("https://x.example/"))
        assertEquals("download", name("not a url"))
        assertEquals("download", name("https://x.example/..", "attachment"))
    }

    @Test fun `an extension is added from the type only when missing`() {
        assertEquals("report.pdf", name("https://x.example/report", mime = "application/pdf"))
        assertEquals("photo.jpg", name("https://x.example/photo.jpg", mime = "image/png"))
        assertEquals("blob", name("https://x.example/blob", mime = "application/octet-stream"))
        assertEquals("blob", name("https://x.example/blob", mime = "text/unknown"))
    }

    @Test fun `unsafe characters are replaced and paths cannot escape`() {
        assertEquals("c.txt", name("https://x.example/a", """attachment; filename="a/b\c.txt""""))
        assertEquals("a_b.txt", name("https://x.example/a", """attachment; filename="a:b.txt""""))
        assertEquals("passwd", name("https://x.example/a", """attachment; filename="../../etc/passwd""""))
        assertTrue(!name("https://x.example/a", "attachment; filename=\"x\u0000y.txt\"").contains('\u0000'))
    }

    @Test fun `leading and trailing dots and spaces go, a hidden file name stays usable`() {
        assertEquals("a.txt", sanitizeFileName("  ..a.txt.. "))
        assertEquals("", sanitizeFileName("..."))
    }

    @Test fun `a long name is cut but keeps its extension`() {
        val long = "x".repeat(300) + ".tar.gz"
        val n = sanitizeFileName(long)
        assertEquals(120, n.length)
        assertTrue(n.endsWith(".gz"))
        assertEquals(120, sanitizeFileName("y".repeat(300)).length)
    }
}
