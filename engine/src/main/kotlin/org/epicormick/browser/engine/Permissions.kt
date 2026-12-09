/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

/** What a page can ask to use. [CrossSiteCookies] is never remembered by the app: the engine keeps those itself. */
enum class PermissionKind { Location, Camera, Microphone, Autoplay, ProtectedContent, LocalNetwork, CrossSiteCookies }

/** How the app answers a page's request before anyone is asked. */
enum class PermissionAnswer { Allow, Block, Ask }

/**
 * The app's rules for page permissions. Every request goes through [answer]; when it says [PermissionAnswer.Ask],
 * the tab shows a [PermissionRequest] and the user's choice comes back through [remember]. The engine keeps no
 * answer of its own (except for [PermissionKind.CrossSiteCookies]), so a change in the app's rules applies to the
 * next request. Notifications, virtual reality and persistent storage are refused without asking.
 */
interface PermissionPolicy {
    /** [site] is the page's origin ("https://example.com"). */
    fun answer(site: String, kind: PermissionKind, private: Boolean): PermissionAnswer

    fun remember(site: String, kinds: Set<PermissionKind>, allow: Boolean, private: Boolean)
}

/**
 * A page asks to use [kinds] (camera and microphone can come together). [site] is the page's origin; for
 * [PermissionKind.CrossSiteCookies], [thirdParty] is the embedded site that wants its cookies. [cameras] are
 * the names of the cameras on offer, when the page wants one. Answer once with [allow] or [block]; a request
 * left unanswered is refused when the page changes.
 */
class PermissionRequest internal constructor(
    val site: String,
    val kinds: Set<PermissionKind>,
    val thirdParty: String?,
    val cameras: List<String>,
    private val onAnswer: (allow: Boolean, camera: Int, remember: Boolean) -> Unit,
) {
    private var answered = false

    /** Allows it, with the [camera] at that index of [cameras] (if the page wants one). */
    fun allow(camera: Int = 0) = answer(true, camera, remember = true)

    fun block() = answer(false, 0, remember = true)

    /** Refuses it without remembering anything: the page went away before the user answered. */
    internal fun cancel() = answer(false, 0, remember = false)

    private fun answer(allow: Boolean, camera: Int, remember: Boolean) {
        if (answered) return
        answered = true
        onAnswer(allow, camera, remember)
    }
}

/** Asks Android for runtime permissions (location, camera, microphone) on the engine's behalf. */
fun interface AndroidPermissionRequester {
    fun request(permissions: Array<String>, onResult: (granted: Boolean) -> Unit)
}
