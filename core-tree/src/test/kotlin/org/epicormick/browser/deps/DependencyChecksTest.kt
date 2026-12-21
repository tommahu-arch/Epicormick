/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.deps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DependencyChecksTest {
    private val now = 1_800_000_000_000L
    private fun dep(version: String, pin: String? = null, name: String = "lib") =
        Dependency("org.example", name, version, direct = true, pin = pin)

    private fun result(
        d: Dependency,
        latest: String? = null,
        published: Long? = null,
        moved: String? = null,
        vulns: List<Vulnerability> = emptyList(),
    ) = DependencyResult(d, latest, published, moved, vulns, null)

    // Versions

    @Test fun numbersCompareAsNumbers() {
        assertTrue(VersionComparator.compare("1.10", "1.9") > 0)
        assertTrue(VersionComparator.compare("2.0.0", "2") == 0)
        assertTrue(VersionComparator.compare("v1.2", "1.2") == 0)
    }

    @Test fun aReleaseBeatsItsCandidates() {
        assertTrue(VersionComparator.compare("1.0", "1.0-rc1") > 0)
        assertTrue(VersionComparator.compare("1.0-rc1", "1.0-beta2") > 0)
        assertTrue(VersionComparator.compare("1.0-alpha1", "1.0-SNAPSHOT") > 0)
        assertTrue(VersionComparator.compare("1.0.1", "1.0") > 0)
    }

    @Test fun preReleasesAndCommitsAreRecognised() {
        assertTrue(VersionComparator.isPreRelease("2.0.0-beta01"))
        assertFalse(VersionComparator.isPreRelease("2.0.0"))
        assertTrue(VersionComparator.isCommit("0123456789abcdef0123456789abcdef01234567"))
        assertFalse(VersionComparator.isCommit("1.2.3"))
    }

    // Maven metadata

    private val metadata = """
        <metadata><versioning><versions>
        <version>1.9</version><version>1.10</version><version>2.0-beta1</version><version>1.8</version>
        </versions><lastUpdated>20261214154921</lastUpdated></versioning></metadata>"""

    @Test fun theNewestStableVersionWins() {
        assertEquals("1.10", DependencyLookup.latest(metadata, "1.8"))
    }

    @Test fun aPreReleaseBuildFollowsPreReleases() {
        assertEquals("2.0-beta1", DependencyLookup.latest(metadata, "1.9-beta1"))
    }

    @Test fun aFlavourStaysInItsOwnLine() {
        val guava = "<version>33.3.1-android</version><version>33.4.0-jre</version><version>33.4.0-android</version>"
        assertEquals("33.4.0-android", DependencyLookup.latest(guava, "33.3.1-android"))
    }

    @Test fun lastUpdatedIsUtc() {
        assertEquals(java.time.Instant.parse("2026-12-14T15:49:21Z").toEpochMilli(), DependencyLookup.lastUpdated(metadata))
        assertNull(DependencyLookup.lastUpdated("<metadata/>"))
    }

    @Test fun aRelocationNamesTheNewCoordinate() {
        val pom = "<project><distributionManagement><relocation><groupId>new.group</groupId></relocation></distributionManagement></project>"
        assertEquals("new.group:lib", DependencyLookup.relocation(pom, "old.group", "lib"))
        assertNull(DependencyLookup.relocation("<project/>", "old.group", "lib"))
    }

    // OSV

    @Test fun theQueryHoldsOnlyNamesAndVersions() {
        val q = DependencyLookup.osvQuery(listOf(dep("1.0"), dep("2.0", name = "other")))
        assertEquals(
            "{\"queries\":[{\"package\":{\"name\":\"org.example:lib\",\"ecosystem\":\"Maven\"},\"version\":\"1.0\"}," +
                "{\"package\":{\"name\":\"org.example:other\",\"ecosystem\":\"Maven\"},\"version\":\"2.0\"}]}",
            q,
        )
    }

    @Test fun idsComeBackInQueryOrder() {
        val answer = """{"results":[{},{"vulns":[{"id":"GHSA-1"},{"id":"CVE-2"}]}]}"""
        assertEquals(listOf(emptyList(), listOf("GHSA-1", "CVE-2")), DependencyLookup.osvIds(answer, 2))
        assertEquals(listOf(emptyList<String>()), DependencyLookup.osvIds("""{"results":[]}""", 1))
    }

    private val record = """{"id":"GHSA-1","summary":"Bad thing","database_specific":{"severity":"HIGH"},
        "affected":[{"package":{"name":"org.example:lib"},"ranges":[{"events":[{"introduced":"0"},{"fixed":"1.5"},{"fixed":"0.9"}]}]},
        {"package":{"name":"org.other:x"},"ranges":[{"events":[{"fixed":"9.9"}]}]}]}"""

    @Test fun aRecordGivesSummarySeverityAndTheFixThatWouldHelp() {
        val v = DependencyLookup.osvVulnerability("GHSA-1", record, dep("1.0"))!!
        assertEquals("Bad thing", v.summary)
        assertEquals("HIGH", v.severity)
        assertEquals("1.5", v.fixedIn)
    }

    @Test fun aWithdrawnRecordIsDroppedAndAMissingOneStillCounts() {
        assertNull(DependencyLookup.osvVulnerability("X", """{"withdrawn":"2026-01-01T00:00:00Z"}""", dep("1.0")))
        assertEquals("X", DependencyLookup.osvVulnerability("X", null, dep("1.0"))!!.id)
    }

    // Status

    @Test fun anOlderVersionNeedsAnUpdate() {
        val r = result(dep("1.0"), latest = "1.1")
        assertEquals(DependencyStatus.Update, r.status(now))
        assertTrue(r.needsAttention(now))
    }

    @Test fun aPinTurnsTheUpdateIntoADecision() {
        val r = result(dep("1.0", pin = "1.1 breaks the build"), latest = "1.1")
        assertEquals(DependencyStatus.HeldBack, r.status(now))
        assertFalse(r.needsAttention(now))
    }

    @Test fun theNewestVersionIsUpToDate() {
        assertEquals(DependencyStatus.UpToDate, result(dep("1.1"), latest = "1.1").status(now))
        assertEquals(DependencyStatus.UpToDate, result(dep("1.2"), latest = "1.1").status(now))
    }

    @Test fun aVulnerabilityOutranksEverything() {
        val r = result(dep("1.0"), latest = "1.0", moved = "a:b", vulns = listOf(Vulnerability("V", "", null, null)))
        assertEquals(DependencyStatus.Vulnerable, r.status(now))
        assertTrue(r.needsAttention(now))
    }

    @Test fun aMoveOrThreeQuietYearsMeansObsolete() {
        assertEquals(DependencyStatus.Obsolete, result(dep("1.0"), latest = "1.0", moved = "a:b").status(now))
        val old = now - DependencyResult.STALE_MS - 1
        assertEquals(DependencyStatus.Obsolete, result(dep("1.0"), latest = "1.0", published = old).status(now))
        assertEquals(DependencyStatus.UpToDate, result(dep("1.0"), latest = "1.0", published = now - 1000).status(now))
    }

    @Test fun aQuietLibraryWithAReasonIsFinalNotObsolete() {
        val old = now - DependencyResult.STALE_MS - 1
        val d = Dependency("g", "n", "1.0", direct = true, finalReason = "complete")
        assertEquals(DependencyStatus.Final, result(d, latest = "1.0", published = old).status(now))
        assertEquals(DependencyStatus.Obsolete, result(d, latest = "1.0", moved = "a:b", published = old).status(now))
        assertFalse(result(d, latest = "1.0", published = old).needsAttention(now))
    }

    @Test fun nothingFoundOrACommitBuildIsUnknown() {
        assertEquals(DependencyStatus.Unknown, result(dep("1.0")).status(now))
        val commit = "0123456789abcdef0123456789abcdef01234567"
        assertEquals(DependencyStatus.Unknown, result(dep(commit), latest = "2.0").status(now))
        assertEquals(DependencyStatus.HeldBack, result(dep(commit, pin = "built from a commit"), latest = "2.0").status(now))
    }

    // Files

    @Test fun theBuildsListIsRead() {
        val text = """[{"group":"g","name":"n","version":"1","direct":true,"note":"why","final":"done"},
            {"group":"g","name":"m","version":"2","direct":false,"pin":"held"},{"group":"x"}]"""
        val list = DependencyFiles.parseList(text)
        assertEquals(2, list.size)
        assertEquals("why", list[0].note)
        assertEquals("done", list[0].finalReason)
        assertTrue(list[0].direct)
        assertEquals("held", list[1].pin)
        assertFalse(list[1].direct)
    }

    @Test fun aSavedCheckRoundTripsAndDropsWhatNoLongerMatches() {
        val a = dep("1.0", name = "a")
        val b = dep("2.0", name = "b")
        val saved = DependencyFiles.Saved(
            1234L,
            listOf(
                result(a, latest = "1.1", published = 99L, vulns = listOf(Vulnerability("V\"1", "line\nbreak", "HIGH", "1.1"))),
                result(b, latest = "2.0", moved = "c:d"),
            ),
        )
        val back = DependencyFiles.parseSaved(DependencyFiles.serialize(saved), listOf(a, b))!!
        assertEquals(1234L, back.checkedAt)
        assertFalse(back.vulnerabilitiesUnknown)
        val unknown = DependencyFiles.Saved(1L, emptyList(), vulnerabilitiesUnknown = true)
        assertTrue(DependencyFiles.parseSaved(DependencyFiles.serialize(unknown), emptyList())!!.vulnerabilitiesUnknown)
        assertEquals("1.1", back.results[0].latest)
        assertEquals(99L, back.results[0].lastPublished)
        assertEquals("V\"1", back.results[0].vulnerabilities[0].id)
        assertEquals("line\nbreak", back.results[0].vulnerabilities[0].summary)
        assertEquals("c:d", back.results[1].movedTo)
        // The build moved on: a changed version and a removed library lose their old answers.
        val newer = DependencyFiles.parseSaved(DependencyFiles.serialize(saved), listOf(dep("1.1", name = "a")))!!
        assertTrue(newer.results.isEmpty())
    }

    @Test fun anUnreadableSavedCheckIsNothing() {
        assertNull(DependencyFiles.parseSaved("not json", emptyList()))
        assertNull(DependencyFiles.parseSaved("""{"format":9,"results":[]}""", emptyList()))
    }
}
