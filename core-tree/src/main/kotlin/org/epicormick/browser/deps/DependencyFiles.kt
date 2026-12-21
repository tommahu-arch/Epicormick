/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.deps

import org.epicormick.browser.sync.Json

/** The list of libraries the build wrote, and the saved outcome of the last check. */
object DependencyFiles {
    /** `[{"group":..,"name":..,"version":..,"direct":true,"pin":..,"note":..,"final":..}, ...]`. Entries that are not whole are skipped. */
    fun parseList(text: String): List<Dependency> =
        (Json.parse(text) as? List<*>).orEmpty().mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            Dependency(
                group = m["group"] as? String ?: return@mapNotNull null,
                name = m["name"] as? String ?: return@mapNotNull null,
                version = m["version"] as? String ?: return@mapNotNull null,
                direct = m["direct"] == true,
                pin = (m["pin"] as? String)?.takeIf { it.isNotEmpty() },
                note = (m["note"] as? String)?.takeIf { it.isNotEmpty() },
                finalReason = (m["final"] as? String)?.takeIf { it.isNotEmpty() },
            )
        }

    /** A saved check: when it ran and what each library got. */
    class Saved(
        val checkedAt: Long,
        val results: List<DependencyResult>,
        /** The vulnerability database could not be read, so "no vulnerabilities" is not known. */
        val vulnerabilitiesUnknown: Boolean = false,
    )

    fun serialize(saved: Saved): String = buildString {
        append("{\"format\":1,\"checkedAt\":").append(saved.checkedAt)
        if (saved.vulnerabilitiesUnknown) append(",\"vulnerabilitiesUnknown\":true")
        append(",\"results\":[")
        saved.results.forEachIndexed { i, r ->
            if (i > 0) append(',')
            append("{\"key\":").append(Json.quote(r.dependency.key))
            append(",\"version\":").append(Json.quote(r.dependency.version))
            r.latest?.let { append(",\"latest\":").append(Json.quote(it)) }
            r.lastPublished?.let { append(",\"lastPublished\":").append(it) }
            r.movedTo?.let { append(",\"movedTo\":").append(Json.quote(it)) }
            r.error?.let { append(",\"error\":").append(Json.quote(it)) }
            append(",\"vulnerabilities\":[")
            r.vulnerabilities.forEachIndexed { j, v ->
                if (j > 0) append(',')
                append("{\"id\":").append(Json.quote(v.id)).append(",\"summary\":").append(Json.quote(v.summary))
                v.severity?.let { append(",\"severity\":").append(Json.quote(it)) }
                v.fixedIn?.let { append(",\"fixedIn\":").append(Json.quote(it)) }
                append('}')
            }
            append("]}")
        }
        append("]}")
    }

    /**
     * Reads a saved check against the current list. A result for a library that is gone, or kept for another
     * version than the one built now, is dropped: the answer is about a different build.
     */
    fun parseSaved(text: String, dependencies: List<Dependency>): Saved? {
        val root = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        if ((root["format"] as? Double)?.toInt() != 1) return null
        val byKey = dependencies.associateBy { it.key }
        val results = (root["results"] as? List<*>).orEmpty().mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val dependency = byKey[m["key"] as? String] ?: return@mapNotNull null
            if (dependency.version != m["version"]) return@mapNotNull null
            DependencyResult(
                dependency = dependency,
                latest = m["latest"] as? String,
                lastPublished = (m["lastPublished"] as? Double)?.toLong(),
                movedTo = m["movedTo"] as? String,
                vulnerabilities = (m["vulnerabilities"] as? List<*>).orEmpty().mapNotNull { v ->
                    val vm = v as? Map<*, *> ?: return@mapNotNull null
                    Vulnerability(
                        id = vm["id"] as? String ?: return@mapNotNull null,
                        summary = vm["summary"] as? String ?: "",
                        severity = vm["severity"] as? String,
                        fixedIn = vm["fixedIn"] as? String,
                    )
                },
                error = m["error"] as? String,
            )
        }
        return Saved((root["checkedAt"] as? Double)?.toLong() ?: 0L, results, root["vulnerabilitiesUnknown"] == true)
    }
}
