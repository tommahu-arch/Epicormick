/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.epicormick.browser.deps.Dependency
import org.epicormick.browser.deps.DependencyFiles
import org.epicormick.browser.deps.DependencyLookup
import org.epicormick.browser.deps.DependencyResult
import org.epicormick.browser.deps.Vulnerability
import org.epicormick.browser.deps.VersionComparator

/** The two kinds of request the check makes. Replaced by a fake in tests. */
interface DependencyHttp {
    /** The body, or null when the server says 404. Anything else that is not a success throws. */
    fun get(url: String): String?

    fun post(url: String, json: String): String
}

private const val MAX_BYTES = 4 * 1024 * 1024

/** Plain `HttpURLConnection`. Sends only the library names and versions in the URL or body, and no cookies. */
class UrlDependencyHttp : DependencyHttp {
    override fun get(url: String): String? = request(url, null)

    override fun post(url: String, json: String): String = request(url, json) ?: throw IOException("HTTP 404 for $url")

    private fun request(url: String, body: String?): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            // The system's default names the device model; there is no reason to send it.
            connection.setRequestProperty("User-Agent", "Epicormick")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            if (code == 404) return null
            if (code != 200) throw IOException("HTTP $code for $url")
            connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    bytes.write(buffer, 0, n)
                    if (bytes.size() > MAX_BYTES) throw IOException("answer too large")
                }
                return bytes.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}

/** What a check found. [vulnerabilitiesUnknown]: OSV could not be read, so "none" is not known. */
class CheckOutcome(val results: List<DependencyResult>, val vulnerabilitiesUnknown: Boolean)

/**
 * Looks the libraries up: the newest release in the Maven repositories (Google, Maven Central and JitPack publish
 * `maven-metadata.xml`), a move to another coordinate in the newest POM of a direct library, and known
 * vulnerabilities at OSV (osv.dev). Nothing is sent but library names and versions.
 */
class DependencyChecker(
    private val http: DependencyHttp,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun check(dependencies: List<Dependency>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): CheckOutcome =
        coroutineScope {
            val gate = Semaphore(8)
            val done = AtomicInteger()
            val lookups = dependencies.map { d ->
                async(io) {
                    gate.withPermit { lookUp(d) }.also { onProgress(done.incrementAndGet(), dependencies.size) }
                }
            }
            val vulnerable = async(io) { runCatching { findVulnerabilities(dependencies, gate) }.getOrNull() }
            val found = vulnerable.await()
            CheckOutcome(
                results = dependencies.mapIndexed { i, d ->
                    val l = lookups[i].await()
                    DependencyResult(d, l.latest, l.lastPublished, l.movedTo, found?.get(d.key).orEmpty(), l.error)
                },
                vulnerabilitiesUnknown = found == null,
            )
        }

    private class Lookup(val latest: String?, val lastPublished: Long?, val movedTo: String?, val error: String?)

    private fun repositoriesOf(group: String): List<String> = when {
        group.startsWith("androidx.") || group.startsWith("com.google.android.") || group.startsWith("com.android.") ->
            listOf(GOOGLE, CENTRAL)
        group.startsWith("com.github.") -> listOf(JITPACK, CENTRAL)
        else -> listOf(CENTRAL, GOOGLE, JITPACK)
    }

    private fun lookUp(d: Dependency): Lookup {
        val path = d.group.replace('.', '/') + "/" + d.name
        var error: String? = null
        for (repository in repositoriesOf(d.group)) {
            val metadata = try {
                http.get("$repository/$path/maven-metadata.xml") ?: continue
            } catch (e: IOException) {
                error = e.message ?: e.toString()
                continue
            }
            val latest = DependencyLookup.latest(metadata, d.version)
            val moved = if (d.direct && latest != null && repository == CENTRAL) {
                val pom = try { http.get("$CENTRAL/$path/$latest/${d.name}-$latest.pom") } catch (_: IOException) { null }
                pom?.let { DependencyLookup.relocation(it, d.group, d.name) }
            } else {
                null
            }
            return Lookup(latest, DependencyLookup.lastUpdated(metadata), moved, null)
        }
        return Lookup(null, null, null, error ?: "Not found in Google, Maven Central or JitPack")
    }

    private suspend fun findVulnerabilities(dependencies: List<Dependency>, gate: Semaphore): Map<String, List<Vulnerability>> =
        coroutineScope {
            val queried = dependencies.filter { !VersionComparator.isCommit(it.version) }
            val ids = DependencyLookup.osvIds(http.post("$OSV/querybatch", DependencyLookup.osvQuery(queried)), queried.size)
            val details = ids.flatten().distinct().associateWith { id ->
                async(io) { gate.withPermit { runCatching { http.get("$OSV/vulns/$id") }.getOrNull() } }
            }
            val out = LinkedHashMap<String, List<Vulnerability>>()
            queried.forEachIndexed { i, d ->
                val list = ids[i].mapNotNull { id -> DependencyLookup.osvVulnerability(id, details.getValue(id).await(), d) }
                if (list.isNotEmpty()) out[d.key] = list
            }
            out
        }

    private companion object {
        const val GOOGLE = "https://dl.google.com/dl/android/maven2"
        const val CENTRAL = "https://repo1.maven.org/maven2"
        const val JITPACK = "https://jitpack.io"
        const val OSV = "https://api.osv.dev/v1"
    }
}

/** What the Software dependencies screen shows. */
data class DependencyCheckState(
    /** The libraries of this build, checked or not. */
    val libraries: List<Dependency> = emptyList(),
    val results: List<DependencyResult> = emptyList(),
    /** When a check last reached the repositories (epoch ms), 0 if never. */
    val checkedAt: Long = 0,
    val checking: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** The last attempt reached nothing (offline): [results] are from an earlier check, or empty. */
    val failed: Boolean = false,
    val vulnerabilitiesUnknown: Boolean = false,
    val loaded: Boolean = false,
)

/**
 * The libraries of this build and what the last check found. A check runs when the screen is opened and the last one
 * is a day old, or when asked; never in the background. The answer is kept in a file in app storage.
 */
class DependencyChecks(
    private val readList: () -> String,
    private val file: File,
    private val checker: DependencyChecker,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(DependencyCheckState())
    val state: StateFlow<DependencyCheckState> = _state.asStateFlow()
    private var list: List<Dependency> = emptyList()

    init {
        scope.launch {
            val (deps, saved) = withContext(io) {
                val deps = runCatching { DependencyFiles.parseList(readList()) }.getOrDefault(emptyList())
                deps to runCatching { DependencyFiles.parseSaved(file.readText(), deps) }.getOrNull()
            }
            list = deps
            // A check made for other versions (the app was updated) no longer says anything about this build: due.
            val covers = saved != null && deps.all { d -> saved.results.any { it.dependency.key == d.key } }
            _state.value = _state.value.copy(
                libraries = deps,
                results = saved?.results.orEmpty(),
                checkedAt = if (covers) saved?.checkedAt ?: 0 else 0,
                vulnerabilitiesUnknown = saved?.vulnerabilitiesUnknown ?: false,
                loaded = true,
            )
        }
    }

    /** Whether something known needs doing: a vulnerability, or an update nobody held back on purpose. */
    fun needsAttention(): Boolean {
        val now = clock()
        return _state.value.results.any { it.needsAttention(now) }
    }

    /** Checks if the last successful check is a day old, or always with [force]. */
    fun check(force: Boolean = false) {
        val current = _state.value
        if (!current.loaded || current.checking || list.isEmpty()) return
        if (!force && !UpdateSchedule.isDue(current.checkedAt, clock())) return
        _state.value = current.copy(checking = true, done = 0, total = list.size, failed = false)
        scope.launch {
            val outcome = withContext(io) {
                runCatching { checker.check(list) { done, total -> _state.value = _state.value.copy(done = done, total = total) } }.getOrNull()
            }
            // Every library failing means the network was out: keep what was known.
            if (outcome == null || outcome.results.all { it.error != null }) {
                _state.value = _state.value.copy(checking = false, failed = true)
            } else {
                val now = clock()
                _state.value = _state.value.copy(
                    results = outcome.results,
                    checkedAt = now,
                    checking = false,
                    vulnerabilitiesUnknown = outcome.vulnerabilitiesUnknown,
                )
                withContext(io) {
                    runCatching { file.writeText(DependencyFiles.serialize(DependencyFiles.Saved(now, outcome.results, outcome.vulnerabilitiesUnknown))) }
                }
            }
        }
    }
}
