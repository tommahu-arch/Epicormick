/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A GeckoView release as Maven names it: "161.0.20261130185826" is major 161, build stamp 20261130185826. */
data class EngineRelease(val major: Int, val buildId: String) {
    val mavenVersion: String get() = "$major.0.$buildId"
}

private val MAVEN_VERSION = Regex("""(\d{1,4})\.\d{1,4}\.(\d{14})""")

fun parseRelease(version: String): EngineRelease? =
    MAVEN_VERSION.matchEntire(version.trim())?.let { EngineRelease(it.groupValues[1].toInt(), it.groupValues[2]) }

/** The newest release named in a maven-metadata.xml (the list there is not in order), or null if it names none. */
fun latestRelease(metadata: String): EngineRelease? =
    Regex("<version>([^<]*)</version>").findAll(metadata)
        .mapNotNull { parseRelease(it.groupValues[1]) }
        .maxWithOrNull(compareBy<EngineRelease> { it.major }.thenBy { it.buildId })

/** Whether [latest] replaces the engine of version [version] ("161.0.1") built at [buildId]. */
fun isNewer(latest: EngineRelease, version: String, buildId: String): Boolean {
    val major = version.substringBefore('.').toIntOrNull() ?: return false
    return latest.major > major || (latest.major == major && latest.buildId > buildId)
}

/** What is known about newer engines. [newer] stays known while offline. */
data class EngineUpdateState(
    val newer: EngineRelease? = null,
    /** When Mozilla's list was last read successfully (epoch ms), 0 if never. */
    val checkedAt: Long = 0,
    val checking: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Asks Mozilla's Maven repository which GeckoView is the newest, at most once a day (and when the About page
 * is opened). It is a plain download of the public version list: nothing about the user is sent.
 */
class EngineUpdateChecker(
    private val version: String,
    private val buildId: String,
    private val backing: SettingsBacking,
    private val scope: CoroutineScope,
    private val fetch: () -> String = ::fetchMetadata,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(
        EngineUpdateState(
            newer = backing.getString(LATEST)?.let(::parseRelease)?.takeIf { isNewer(it, version, buildId) },
            checkedAt = backing.getString(CHECKED_AT)?.toLongOrNull() ?: 0,
        ),
    )
    val state: StateFlow<EngineUpdateState> = _state.asStateFlow()

    /** Checks if the last successful check is a day old, or always with [force]. */
    fun check(force: Boolean = false) {
        val current = _state.value
        if (current.checking || (!force && !UpdateSchedule.isDue(current.checkedAt, clock()))) return
        _state.value = current.copy(checking = true, failed = false)
        scope.launch {
            val latest = withContext(io) { runCatching { latestRelease(fetch()) }.getOrNull() }
            if (latest == null) {
                _state.value = _state.value.copy(checking = false, failed = true)
            } else {
                val now = clock()
                backing.put(LATEST, latest.mavenVersion)
                backing.put(CHECKED_AT, now.toString())
                _state.value = EngineUpdateState(newer = latest.takeIf { isNewer(it, version, buildId) }, checkedAt = now)
            }
        }
    }

    private companion object {
        const val LATEST = "engine_latest"
        const val CHECKED_AT = "engine_checked_at"
    }
}

private const val METADATA_URL = "https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-arm64-v8a/maven-metadata.xml"
private const val MAX_METADATA_BYTES = 1024 * 1024

private fun fetchMetadata(): String {
    val connection = URL(METADATA_URL).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.useCaches = false
        // The system's default names the device model; there is no reason to send it.
        connection.setRequestProperty("User-Agent", "Epicormick")
        if (connection.responseCode != 200) throw java.io.IOException("HTTP ${connection.responseCode}")
        connection.inputStream.use { input ->
            val bytes = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                bytes.write(buffer, 0, n)
                if (bytes.size() > MAX_METADATA_BYTES) throw java.io.IOException("list too large")
            }
            return bytes.toString("UTF-8")
        }
    } finally {
        connection.disconnect()
    }
}
