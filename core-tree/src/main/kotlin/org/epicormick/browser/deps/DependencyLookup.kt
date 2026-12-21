/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.deps

import org.epicormick.browser.sync.Json

/** Reading what Maven repositories and OSV answer. Pure text in, values out. */
object DependencyLookup {
    private val VERSION = Regex("<version>([^<]+)</version>")
    private val LAST_UPDATED = Regex("<lastUpdated>(\\d{14})</lastUpdated>")

    /**
     * The newest version in a maven-metadata.xml. Pre-releases only count if [current] is one, and a `-android` or
     * `-jre` flavour (Guava) stays in its own line.
     */
    fun latest(metadata: String, current: String): String? {
        val preReleases = VersionComparator.isPreRelease(current)
        val flavour = Regex("-(android|jre)$").find(current)?.value
        return VERSION.findAll(metadata).map { it.groupValues[1].trim() }
            .filter { preReleases || !VersionComparator.isPreRelease(it) }
            .filter { flavour == null || it.endsWith(flavour) }
            .maxWithOrNull(VersionComparator)
    }

    /** `<lastUpdated>20261214154921</lastUpdated>` as epoch milliseconds (UTC), or null. */
    fun lastUpdated(metadata: String): Long? = LAST_UPDATED.find(metadata)?.let { parseStamp(it.groupValues[1]) }

    internal fun parseStamp(stamp: String): Long? = runCatching {
        java.time.LocalDateTime.parse(stamp, java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
            .toInstant(java.time.ZoneOffset.UTC).toEpochMilli()
    }.getOrNull()

    /** The `group:name` a POM relocates to, or null when it does not. A missing part stays the library's own. */
    fun relocation(pom: String, group: String, name: String): String? {
        val body = Regex("<relocation>(.*?)</relocation>", RegexOption.DOT_MATCHES_ALL).find(pom)?.groupValues?.get(1)
            ?: return null
        val g = Regex("<groupId>([^<]+)</groupId>").find(body)?.groupValues?.get(1) ?: group
        val n = Regex("<artifactId>([^<]+)</artifactId>").find(body)?.groupValues?.get(1) ?: name
        return "$g:$n"
    }

    /** The body of OSV's `querybatch` for these libraries (names and versions only). Commit builds are left out. */
    fun osvQuery(dependencies: List<Dependency>): String = buildString {
        append("{\"queries\":[")
        dependencies.forEachIndexed { i, d ->
            if (i > 0) append(',')
            append("{\"package\":{\"name\":").append(Json.quote(d.key)).append(",\"ecosystem\":\"Maven\"},")
            append("\"version\":").append(Json.quote(d.version)).append('}')
        }
        append("]}")
    }

    /** The vulnerability ids per query, in the order the queries were sent. */
    fun osvIds(answer: String, queries: Int): List<List<String>> {
        val results = ((Json.parse(answer) as? Map<*, *>)?.get("results") as? List<*>).orEmpty()
        return List(queries) { i ->
            ((results.getOrNull(i) as? Map<*, *>)?.get("vulns") as? List<*>).orEmpty()
                .mapNotNull { (it as? Map<*, *>)?.get("id") as? String }
        }
    }

    /** One OSV record. Null for a withdrawn one. */
    fun osvVulnerability(id: String, record: String?, dependency: Dependency): Vulnerability? {
        val json = record?.let { runCatching { Json.parse(it) }.getOrNull() as? Map<*, *> }
            ?: return Vulnerability(id, "", null, null)
        if (json.containsKey("withdrawn")) return null
        val summary = ((json["summary"] as? String)?.takeIf { it.isNotEmpty() }
            ?: (json["details"] as? String)?.lineSequence()?.firstOrNull().orEmpty()).take(200)
        val severity = ((json["database_specific"] as? Map<*, *>)?.get("severity") as? String)?.takeIf { it.isNotEmpty() }
        val fixed = ArrayList<String>()
        for (entry in (json["affected"] as? List<*>).orEmpty()) {
            val affected = entry as? Map<*, *> ?: continue
            if ((affected["package"] as? Map<*, *>)?.get("name") != dependency.key) continue
            for (range in (affected["ranges"] as? List<*>).orEmpty()) {
                for (event in ((range as? Map<*, *>)?.get("events") as? List<*>).orEmpty()) {
                    ((event as? Map<*, *>)?.get("fixed") as? String)?.takeIf { it.isNotEmpty() }?.let { fixed += it }
                }
            }
        }
        val fixedIn = fixed.filter { VersionComparator.compare(it, dependency.version) > 0 }.minWithOrNull(VersionComparator)
        return Vulnerability(id, summary, severity, fixedIn)
    }
}
