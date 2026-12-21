/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.epicormick.browser.deps.Dependency
import org.epicormick.browser.deps.DependencyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A fake internet: answers by URL, records what was asked. */
private class FakeHttp(private val answers: Map<String, String?>, private val failing: Set<String> = emptySet()) : DependencyHttp {
    val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    var posted: String? = null

    override fun get(url: String): String? {
        asked += url
        if (failing.any { url.startsWith(it) }) throw IOException("offline")
        return answers[url]
    }

    override fun post(url: String, json: String): String {
        posted = json
        if (failing.any { url.startsWith(it) }) throw IOException("offline")
        return answers[url] ?: """{"results":[]}"""
    }
}

class DependencyChecksTest {
    private val central = "https://repo1.maven.org/maven2"
    private val google = "https://dl.google.com/dl/android/maven2"
    private fun metadata(vararg v: String, updated: String = "20261201000000") =
        "<metadata><versioning><versions>" + v.joinToString("") { "<version>$it</version>" } +
            "</versions><lastUpdated>$updated</lastUpdated></versioning></metadata>"

    private val zxing = Dependency("com.google.zxing", "core", "3.5.4", direct = true)
    private val core = Dependency("androidx.core", "core", "1.0.0", direct = false)

    @Test fun findsNewerVersionsInTheRightRepository() = runBlocking {
        val http = FakeHttp(
            mapOf(
                "$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4", "3.6.0"),
                "$google/androidx/core/core/maven-metadata.xml" to metadata("1.0.0", "1.1.0-beta1", "1.0.1"),
            ),
        )
        val out = DependencyChecker(http, Dispatchers.Unconfined).check(listOf(zxing, core))
        assertEquals("3.6.0", out.results[0].latest)
        assertEquals("1.0.1", out.results[1].latest) // the beta is not offered
        assertTrue(http.asked.none { it.startsWith("https://repo1.maven.org/maven2/androidx") }) // Google first
        assertFalse(out.vulnerabilitiesUnknown)
    }

    @Test fun fallsBackToTheNextRepositoryOn404() = runBlocking {
        val http = FakeHttp(mapOf("$google/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4")))
        val out = DependencyChecker(http, Dispatchers.Unconfined).check(listOf(zxing))
        assertEquals("3.5.4", out.results[0].latest)
        assertNull(out.results[0].error)
    }

    @Test fun reportsWhatItCouldNotFind() = runBlocking {
        val out = DependencyChecker(FakeHttp(emptyMap()), Dispatchers.Unconfined).check(listOf(zxing))
        assertNull(out.results[0].latest)
        assertEquals("Not found in Google, Maven Central or JitPack", out.results[0].error)
    }

    @Test fun aVulnerabilityFromOsvIsAttached() = runBlocking {
        val http = FakeHttp(
            mapOf(
                "$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4"),
                "https://api.osv.dev/v1/querybatch" to """{"results":[{"vulns":[{"id":"GHSA-9"}]}]}""",
                "https://api.osv.dev/v1/vulns/GHSA-9" to
                    """{"id":"GHSA-9","summary":"Bad","affected":[{"package":{"name":"com.google.zxing:core"},"ranges":[{"events":[{"fixed":"3.6.0"}]}]}]}""",
            ),
        )
        val out = DependencyChecker(http, Dispatchers.Unconfined).check(listOf(zxing))
        val r = out.results[0]
        assertEquals("GHSA-9", r.vulnerabilities.single().id)
        assertEquals("3.6.0", r.vulnerabilities.single().fixedIn)
        assertEquals(DependencyStatus.Vulnerable, r.status(System.currentTimeMillis()))
        // Only the name and version went out.
        assertEquals("{\"queries\":[{\"package\":{\"name\":\"com.google.zxing:core\",\"ecosystem\":\"Maven\"},\"version\":\"3.5.4\"}]}", http.posted)
    }

    @Test fun anUnreachableOsvIsNotTakenForAllClear() = runBlocking {
        val http = FakeHttp(
            mapOf("$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4")),
            failing = setOf("https://api.osv.dev"),
        )
        val out = DependencyChecker(http, Dispatchers.Unconfined).check(listOf(zxing))
        assertTrue(out.vulnerabilitiesUnknown)
        assertEquals("3.5.4", out.results[0].latest)
    }

    @Test fun aMovedLibraryIsSeenOnDirectOnes() = runBlocking {
        val http = FakeHttp(
            mapOf(
                "$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4"),
                "$central/com/google/zxing/core/3.5.4/core-3.5.4.pom" to
                    "<project><relocation><groupId>io.new</groupId></relocation></project>",
            ),
        )
        assertEquals("io.new:core", DependencyChecker(http, Dispatchers.Unconfined).check(listOf(zxing)).results[0].movedTo)
    }

    // The state holder

    private val listJson = """[{"group":"com.google.zxing","name":"core","version":"3.5.4","direct":true}]"""

    private fun checks(http: DependencyHttp, file: File, now: () -> Long) =
        DependencyChecks({ listJson }, file, DependencyChecker(http, Dispatchers.Unconfined), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, now)

    @Test fun aCheckIsKeptAndNotRepeatedWithinADay() {
        val file = File.createTempFile("deps", ".json").apply { deleteOnExit() }
        val http = FakeHttp(mapOf("$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4", "3.6.0")))
        var clock = 1_000_000L
        val first = checks(http, file) { clock }
        first.check()
        assertEquals("3.6.0", first.state.value.results.single().latest)
        assertEquals(1_000_000L, first.state.value.checkedAt)
        assertTrue(first.needsAttention())
        val askedAfterFirst = http.asked.size

        // A new start reads the file, and does not ask again within a day.
        val second = checks(http, file) { clock + 1000 }
        assertEquals("3.6.0", second.state.value.results.single().latest)
        second.check()
        assertEquals(askedAfterFirst, http.asked.size)
        // After a day, or when forced, it asks again.
        clock += UpdateSchedule.INTERVAL_MS + 1
        checks(http, file) { clock }.check()
        assertTrue(http.asked.size > askedAfterFirst)
    }

    @Test fun aCheckMadeForAnOlderBuildIsDue() {
        val file = File.createTempFile("deps", ".json").apply { deleteOnExit() }
        val http = FakeHttp(mapOf("$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4", "3.6.0")))
        checks(http, file) { 1_000_000L }.check()
        val asked = http.asked.size
        // The same library at another version: the saved answer is about a different build.
        val updated = DependencyChecks(
            { """[{"group":"com.google.zxing","name":"core","version":"3.6.0","direct":true}]""" },
            file, DependencyChecker(http, Dispatchers.Unconfined), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, { 1_000_500L },
        )
        assertEquals(0L, updated.state.value.checkedAt)
        updated.check()
        assertTrue(http.asked.size > asked)
        assertEquals("3.6.0", updated.state.value.results.single().latest)
    }

    @Test fun anOfflineCheckKeepsWhatWasKnown() {
        val file = File.createTempFile("deps", ".json").apply { deleteOnExit() }
        val good = FakeHttp(mapOf("$central/com/google/zxing/core/maven-metadata.xml" to metadata("3.5.4")))
        checks(good, file) { 5_000L }.check()
        val offline = FakeHttp(emptyMap(), failing = setOf("https://"))
        val again = checks(offline, file) { 5_000L + UpdateSchedule.INTERVAL_MS + 1 }
        again.check(force = true)
        val state = again.state.value
        assertTrue(state.failed)
        assertEquals(5_000L, state.checkedAt)
        assertEquals("3.5.4", state.results.single().latest)
        assertFalse(state.checking)
    }
}
