/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.deps

/** A library compiled into the app, as listed by the build. */
data class Dependency(
    val group: String,
    val name: String,
    val version: String,
    /** Declared by the project itself, not pulled in by another library. */
    val direct: Boolean,
    /** Why the version is held back on purpose, if it is: shown, and it does not raise the warning. */
    val pin: String? = null,
    /** What the library is for, or something worth knowing about it. */
    val note: String? = null,
    /** Why a library nobody has published in years is complete rather than abandoned, if it is. */
    val finalReason: String? = null,
) {
    val key: String get() = "$group:$name"
}

data class Vulnerability(val id: String, val summary: String, val severity: String?, val fixedIn: String?)

/** In order of how much they need attention. */
enum class DependencyStatus { Vulnerable, Obsolete, Update, HeldBack, Unknown, Final, UpToDate }

/** What the lookup found for one library. [now] is passed in so the rules can be tested. */
class DependencyResult(
    val dependency: Dependency,
    val latest: String?,
    /** When the library last published anything (epoch ms). */
    val lastPublished: Long?,
    /** `group:name` the library has moved to, if its newest POM says so. */
    val movedTo: String?,
    val vulnerabilities: List<Vulnerability>,
    val error: String?,
) {
    val hasNewer: Boolean =
        latest != null && !VersionComparator.isCommit(dependency.version) &&
            VersionComparator.compare(latest, dependency.version) > 0

    fun isStale(now: Long): Boolean = !hasNewer && lastPublished != null && now - lastPublished > STALE_MS

    fun status(now: Long): DependencyStatus = when {
        vulnerabilities.isNotEmpty() -> DependencyStatus.Vulnerable
        movedTo != null -> DependencyStatus.Obsolete
        isStale(now) && dependency.finalReason != null -> DependencyStatus.Final
        isStale(now) -> DependencyStatus.Obsolete
        // A commit build cannot be compared with releases, but a recorded reason makes it a decision.
        VersionComparator.isCommit(dependency.version) && dependency.pin != null -> DependencyStatus.HeldBack
        hasNewer && dependency.pin == null -> DependencyStatus.Update
        hasNewer -> DependencyStatus.HeldBack
        latest == null || VersionComparator.isCommit(dependency.version) -> DependencyStatus.Unknown
        else -> DependencyStatus.UpToDate
    }

    /** Something to act on: the warning on the menu entry is about this. */
    fun needsAttention(now: Long): Boolean =
        status(now) == DependencyStatus.Vulnerable || status(now) == DependencyStatus.Update

    companion object {
        /** No release for three years. */
        const val STALE_MS = 3L * 365 * 24 * 60 * 60 * 1000
    }
}
