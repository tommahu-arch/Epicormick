/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.MediaDelegate.RecordingDevice
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource

/**
 * One tab's permission requests, answered from the app's [PermissionPolicy]. Gecko saves every answer to a
 * content request for good, refusals included, and then stops asking; so once a request is answered its saved
 * answer is reset to "ask", and the next request comes back here. Only cross-site cookie grants stay with
 * Gecko, which keeps them itself. Requests waiting for the user are shown one at a time ([current]).
 */
internal class GeckoPermissions(
    private val runtime: GeckoRuntime,
    private val private: Boolean,
    private val policy: () -> PermissionPolicy?,
    private val requester: () -> AndroidPermissionRequester?,
    /** The address of the page now in the tab. */
    private val pageUrl: () -> String,
) : PermissionDelegate, GeckoSession.MediaDelegate {
    private val waiting = ArrayDeque<PermissionRequest>()
    private val _current = MutableStateFlow<PermissionRequest?>(null)
    val current: StateFlow<PermissionRequest?> = _current.asStateFlow()

    private val _inUse = MutableStateFlow<Set<PermissionKind>>(emptySet())
    /** What the page is using now: camera and microphone while they record, location once allowed on this page. */
    val inUse: StateFlow<Set<PermissionKind>> = _inUse.asStateFlow()
    private var recording: Set<PermissionKind> = emptySet()
    private var locationUsed = false

    private val main = Handler(Looper.getMainLooper())

    /**
     * Gecko asks Android for camera and microphone access before it asks us about the page, so the site's
     * answer is checked here first: a blocked site never gets Android's dialog shown, and one to ask gets our
     * card first (Android's dialog follows only if the user allows it).
     */
    override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
        val ask = requester()
        val site = siteOf(pageUrl())
        val policy = policy()
        if (permissions.isNullOrEmpty() || ask == null || site == null || policy == null) {
            callback.reject()
            return
        }
        val toAndroid = {
            ask.request(arrayOf(*permissions)) { granted -> if (granted) callback.grant() else callback.reject() }
        }
        val kinds = permissions.mapNotNull(::kindOfAndroid).toSet()
        val answers = kinds.map { policy.answer(site, it, private) }
        when {
            PermissionAnswer.Block in answers -> callback.reject()
            answers.all { it == PermissionAnswer.Allow } -> toAndroid()
            else -> enqueue(
                PermissionRequest(site, kinds, null, emptyList()) { allow, _, remember ->
                    if (remember) policy()?.remember(site, kinds, allow, private)
                    if (allow) toAndroid() else callback.reject()
                },
            )
        }
    }

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> {
        val kind = kindOf(perm.permission)
        val site = siteOf(perm.uri)
        if (kind == null || site == null) return GeckoResult.fromValue(ContentPermission.VALUE_DENY)
        if (kind == PermissionKind.CrossSiteCookies) {
            // Always asked; a grant is kept by Gecko (it adds it itself), a refusal is not kept at all.
            val result = GeckoResult<Int>()
            enqueue(PermissionRequest(site, setOf(kind), siteOf(perm.thirdPartyOrigin), emptyList()) { allow, _, _ ->
                result.complete(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
            })
            return result
        }
        return when (policy()?.answer(site, kind, private) ?: PermissionAnswer.Block) {
            PermissionAnswer.Allow -> answered(perm, kind, true)
            PermissionAnswer.Block -> answered(perm, kind, false)
            PermissionAnswer.Ask -> {
                val result = GeckoResult<Int>()
                enqueue(PermissionRequest(site, setOf(kind), null, emptyList()) { allow, _, remember ->
                    if (remember) policy()?.remember(site, setOf(kind), allow, private)
                    answered(perm, kind, allow).accept { result.complete(it) }
                })
                result
            }
        }
    }

    private fun answered(perm: ContentPermission, kind: PermissionKind, allow: Boolean): GeckoResult<Int> {
        if (allow && kind == PermissionKind.Location) {
            locationUsed = true
            publish()
        }
        // Gecko saves the answer once it has it: put "ask" back a moment later.
        main.postDelayed({ runtime.storageController.setPermission(perm, ContentPermission.VALUE_PROMPT) }, FORGET_DELAY_MS)
        return GeckoResult.fromValue(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
    }

    /** Answers that Gecko still holds for the page just reached (saved by an older version, or not yet reset). */
    fun forgetSaved(perms: List<ContentPermission>) {
        for (p in perms) {
            val kind = kindOf(p.permission) ?: continue
            if (kind != PermissionKind.CrossSiteCookies && p.value != ContentPermission.VALUE_PROMPT) {
                runtime.storageController.setPermission(p, ContentPermission.VALUE_PROMPT)
            }
        }
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<out MediaSource>?,
        audio: Array<out MediaSource>?,
        callback: PermissionDelegate.MediaCallback,
    ) {
        val site = siteOf(uri)
        // Cameras only (no screen sharing), front camera first; microphones only.
        val cameras = video?.filter { it.source == MediaSource.SOURCE_CAMERA }
            ?.sortedByDescending { it.name.orEmpty().contains("front", ignoreCase = true) }.orEmpty()
        val mics = audio?.filter { it.source == MediaSource.SOURCE_MICROPHONE }.orEmpty()
        if (site == null || (video != null && cameras.isEmpty()) || (audio != null && mics.isEmpty()) || (video == null && audio == null)) {
            callback.reject()
            return
        }
        val kinds = buildSet {
            if (video != null) add(PermissionKind.Camera)
            if (audio != null) add(PermissionKind.Microphone)
        }
        val answers = kinds.map { policy()?.answer(site, it, private) ?: PermissionAnswer.Block }
        when {
            PermissionAnswer.Block in answers -> callback.reject()
            answers.all { it == PermissionAnswer.Allow } -> callback.grant(cameras.firstOrNull(), mics.firstOrNull())
            else -> enqueue(
                PermissionRequest(site, kinds, null, cameraNames(cameras)) { allow, camera, remember ->
                    if (remember) policy()?.remember(site, kinds, allow, private)
                    if (allow) callback.grant(cameras.getOrNull(camera) ?: cameras.firstOrNull(), mics.firstOrNull()) else callback.reject()
                },
            )
        }
    }

    override fun onRecordingStatusChanged(session: GeckoSession, devices: Array<out RecordingDevice>) {
        recording = devices.filter { it.status == RecordingDevice.Status.RECORDING }.mapNotNull {
            when (it.type) {
                RecordingDevice.Type.CAMERA -> PermissionKind.Camera
                RecordingDevice.Type.MICROPHONE -> PermissionKind.Microphone
                else -> null
            }
        }.toSet()
        publish()
    }

    /** A new page starts loading: what was waiting is refused, and location is no longer in use. */
    fun pageStarted() {
        locationUsed = false
        publish()
        cancelAll()
    }

    fun cancelAll() {
        val pending = listOfNotNull(_current.value) + waiting
        waiting.clear()
        _current.value = null
        pending.forEach { it.cancel() }
    }

    private fun publish() {
        _inUse.value = recording + if (locationUsed) setOf(PermissionKind.Location) else emptySet()
    }

    private fun enqueue(request: PermissionRequest) {
        val shown = PermissionRequest(request.site, request.kinds, request.thirdParty, request.cameras) { allow, camera, remember ->
            if (allow) request.allow(camera) else if (remember) request.block() else request.cancel()
            next()
        }
        if (_current.value == null) {
            _current.value = shown
        } else {
            waiting.addLast(shown)
        }
    }

    private fun next() {
        _current.value = waiting.removeFirstOrNull()
    }

    companion object {
        private const val FORGET_DELAY_MS = 1000L

        fun kindOf(permission: Int): PermissionKind? = when (permission) {
            PermissionDelegate.PERMISSION_GEOLOCATION -> PermissionKind.Location
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE, PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> PermissionKind.Autoplay
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> PermissionKind.ProtectedContent
            PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS, PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> PermissionKind.LocalNetwork
            PermissionDelegate.PERMISSION_STORAGE_ACCESS -> PermissionKind.CrossSiteCookies
            // Notifications, virtual reality, persistent storage: refused without asking.
            else -> null
        }

        private fun kindOfAndroid(permission: String): PermissionKind? = when (permission) {
            android.Manifest.permission.CAMERA -> PermissionKind.Camera
            android.Manifest.permission.RECORD_AUDIO -> PermissionKind.Microphone
            android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION -> PermissionKind.Location
            else -> null
        }

        /** "Front camera", "Back camera"... numbered when a device has several of a kind (a tablet with two back lenses). */
        private fun cameraNames(cameras: List<MediaSource>): List<String> {
            val names = cameras.map(::cameraName)
            val seen = HashMap<String, Int>()
            return names.map { name ->
                if (names.count { it == name } == 1) name else "$name ${seen.merge(name, 1, Int::plus)}"
            }
        }

        private fun cameraName(source: MediaSource): String {
            val name = source.name.orEmpty()
            return when {
                name.contains("front", ignoreCase = true) -> "Front camera"
                name.contains("back", ignoreCase = true) -> "Back camera"
                name.isNotBlank() -> name
                else -> "Camera"
            }
        }

        /** A page's origin: "https://example.com", "http://localhost:8765". Null for anything but http(s). */
        fun siteOf(url: String?): String? {
            val uri = try { java.net.URI(url ?: return null) } catch (_: java.net.URISyntaxException) { return null }
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase()?.removeSuffix(".")?.takeIf { it.isNotEmpty() } ?: return null
            val port = uri.port.takeIf { it != -1 && it != if (scheme == "https") 443 else 80 }
            return "$scheme://$host" + (port?.let { ":$it" } ?: "")
        }
    }
}
