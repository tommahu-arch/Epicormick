/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.content.Context
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.TranslationsController.SessionTranslation
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse

/** GeckoView backed engine. Create one per process, from the Application. */
class GeckoBrowserEngine(context: Context) : BrowserEngine {
    private val appContext = context.applicationContext

    /** Whether Android has a network that reaches the internet; true if it cannot tell. */
    private fun online(): Boolean = runCatching {
        val manager = appContext.getSystemService(android.net.ConnectivityManager::class.java)
        manager.getNetworkCapabilities(manager.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    private val runtime: GeckoRuntime = GeckoRuntime.create(appContext)

    init {
        installPasskeyFix(runtime)
        // Pinch zoom works on every page, also those that ask the browser to forbid it.
        runtime.settings.setForceUserScalableEnabled(true)
        answerClientCertificateRequests()
    }

    /**
     * A server may ask for a TLS client certificate (carrefour.fr does, optionally). Gecko then asks the app to
     * pick one through a prompt GeckoView has no public API for; the prompt fails and the load never finishes.
     * The browser holds no client certificates, so answer "none" instead of asking.
     * Experimental preference API: check after engine updates.
     */
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    private fun answerClientCertificateRequests() {
        GeckoPreferenceController.setGeckoPref(
            "security.default_personal_cert", "Select Automatically", GeckoPreferenceController.PREF_BRANCH_USER,
        ).accept({}, { android.util.Log.w("Epicormick", "Could not set the client certificate preference", it) })
    }

    // GeckoView marks its preference API experimental: check this still works after an engine update.
    @android.annotation.SuppressLint("UnsafeOptInUsageError")
    override fun setSelectionColors(background: Int, text: Int, handle: Int, onHandle: Int) {
        // The handles are Gecko's images, filled with the CSS AccentColor.
        val colors = listOf(
            "ui.highlight" to background,
            "ui.highlighttext" to text,
            "ui.accentcolor" to handle,
            "ui.accentcolortext" to onHandle,
        )
        for ((name, color) in colors) {
            val value = "#%06X".format(color and 0xFFFFFF)
            GeckoPreferenceController.setGeckoPref(name, value, GeckoPreferenceController.PREF_BRANCH_USER)
                .accept({}, { android.util.Log.w("Epicormick", "Could not set $name", it) })
        }
    }

    override fun setTextSize(percent: Int?) {
        val settings = runtime.settings
        if (percent == null) {
            settings.setAutomaticFontSizeAdjustment(true)
        } else {
            settings.setAutomaticFontSizeAdjustment(false)
            settings.setFontSizeFactor(percent / 100f)
        }
    }

    override val info: EngineInfo by lazy {
        // Not from the user agent: that leaves out the point release ("161.0" for 161.0.1).
        EngineInfo("Gecko (Firefox)", geckoConstant("MOZ_APP_VERSION"), geckoConstant("MOZ_APP_BUILDID"))
    }

    override fun setTrackingProtection(level: TrackingProtection) {
        val settings = runtime.settings.contentBlocking
        when (level) {
            TrackingProtection.Off -> settings.setEnhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.NONE)
            TrackingProtection.Standard -> settings
                .setEnhancedTrackingProtectionCategory(ContentBlocking.EtpCategory.STANDARD)
                .setEnhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
            TrackingProtection.Strict -> settings
                .setEnhancedTrackingProtectionCategory(ContentBlocking.EtpCategory.STRICT)
                .setEnhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
        }
    }

    override fun setTrustDeviceCertificates(trust: Boolean) {
        runtime.settings.setEnterpriseRootsEnabled(trust)
    }

    // Gecko reads Android's store when the setting is switched on, so switch it off and on.
    override fun reloadDeviceCertificates() {
        if (!runtime.settings.enterpriseRootsEnabled) return
        runtime.settings.setEnterpriseRootsEnabled(false)
        runtime.settings.setEnterpriseRootsEnabled(true)
    }

    override fun setCookiePolicy(policy: CookiePolicy) {
        val behavior = when (policy) {
            CookiePolicy.CrossSiteIsolated -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            CookiePolicy.NoCrossSite -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
            CookiePolicy.None -> ContentBlocking.CookieBehavior.ACCEPT_NONE
        }
        runtime.settings.contentBlocking.setCookieBehavior(behavior).setCookieBehaviorPrivateMode(behavior)
    }

    override fun clearData(what: EngineData, onDone: (Boolean) -> Unit) {
        var flags = 0L
        if (what.cookies) flags = flags or SIGN_OUT_FLAGS
        if (what.cache) flags = flags or StorageController.ClearFlags.ALL_CACHES
        if (what.permissions) flags = flags or StorageController.ClearFlags.PERMISSIONS
        if (flags == 0L) return onDone(true)
        runtime.storageController.clearData(flags).accept({ onDone(true) }, { onDone(false) })
    }

    override fun clearSiteData(baseDomain: String, host: String, onDone: (Boolean) -> Unit) {
        val flags = SIGN_OUT_FLAGS or StorageController.ClearFlags.ALL_CACHES
        val storage = runtime.storageController
        // Both: the base domain is a guess, and the engine's own idea of it may be narrower (shared hosting names).
        storage.clearDataFromBaseDomain(baseDomain, flags).then(
            { storage.clearDataFromHost(host, flags) },
            { _: Throwable -> storage.clearDataFromHost(host, flags) },
        ).accept({ onDone(true) }, { onDone(false) })
    }

    private val blocker = GeckoAdBlocker(runtime)
    private val readerExtension = GeckoReader(runtime)
    private val fieldPosition = GeckoFieldPosition(runtime)
    private val geckoMedia = GeckoMedia()
    override val media: MediaControls get() = geckoMedia
    override val adBlock: AdBlocker get() = blocker

    private val executor by lazy { GeckoWebExecutor(runtime) }

    override fun fetch(url: String, private: Boolean, referrer: String?, headers: Map<String, String>, onResult: (Result<DownloadRequest>) -> Unit) {
        val request = try {
            WebRequest.Builder(url).apply {
                referrer?.let { referrer(it) }
                headers.forEach { (name, value) -> addHeader(name, value) }
            }.build()
        } catch (e: IllegalArgumentException) {
            onResult(Result.failure(e))
            return
        }
        val flags = if (private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        executor.fetch(request, flags).accept(
            { response ->
                val body = response?.body
                when {
                    response == null || body == null -> onResult(Result.failure(java.io.IOException("empty response")))
                    response.statusCode !in 200..299 -> {
                        try { body.close() } catch (_: java.io.IOException) {}
                        onResult(Result.failure(java.io.IOException("HTTP ${response.statusCode}")))
                    }
                    else -> onResult(Result.success(DownloadRequest(response.uri, response.headers, body, private, response.statusCode)))
                }
            },
            { error -> onResult(Result.failure(error ?: java.io.IOException("fetch failed"))) },
        )
    }

    private var userAgentRule: ((String) -> UserAgentSpec?)? = null

    override fun setUserAgentRule(rule: ((String) -> UserAgentSpec?)?) {
        userAgentRule = rule
    }

    private var permissionPolicy: PermissionPolicy? = null
    private var androidPermissions: AndroidPermissionRequester? = null

    override fun setPermissionPolicy(policy: PermissionPolicy?) {
        permissionPolicy = policy
    }

    override fun setAndroidPermissionRequester(requester: AndroidPermissionRequester?) {
        androidPermissions = requester
    }

    override fun createTab(initialUri: String?, private: Boolean, userAgent: UserAgentSpec, popup: Boolean): BrowserTab =
        GeckoTab(runtime, blocker, readerExtension, fieldPosition, initialUri, private, userAgent, popup, { userAgentRule }, { permissionPolicy }, { androidPermissions }, ::online, geckoMedia)
}

internal class GeckoTab(
    runtime: GeckoRuntime,
    private val blocker: GeckoAdBlocker,
    private val readerExtension: GeckoReader,
    private val fieldPosition: GeckoFieldPosition,
    initialUri: String?,
    private: Boolean,
    userAgent: UserAgentSpec,
    popup: Boolean,
    private val rule: () -> ((String) -> UserAgentSpec?)?,
    permissionPolicy: () -> PermissionPolicy?,
    androidPermissions: () -> AndroidPermissionRequester?,
    private val online: () -> Boolean,
    private val media: GeckoMedia,
) : BrowserTab {
    internal val session = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(private)
            .userAgentMode(userAgentMode(userAgent.desktop))
            .viewportMode(viewportMode(userAgent.desktop))
            .apply { userAgent.override?.let { userAgentOverride(it) } }
            .build(),
    )
    private val _state = MutableStateFlow(TabState(userAgent = userAgent))
    override val state: StateFlow<TabState> = _state.asStateFlow()

    // The last URL the page actually committed to. onPageStart shows the pending URL in the state;
    // if the load ends without committing (stopped, failed), we go back to this one.
    private var committedUrl = ""

    /** The error page last handed to the engine (a data: address). */
    private var errorPageUri: String? = null

    /**
     * The "Review" links of the certificate warnings shown in this tab, each with its failed address. Each link
     * holds a random token, so a web page cannot open the review by navigating to one.
     */
    private val reviewLinks = mutableMapOf<String, String>()

    override fun dismissCertificateReview() {
        _state.update { it.copy(certificateReview = null) }
    }

    private fun loadErrorOf(error: WebRequestError): LoadError {
        val found = when (error.code) {
            WebRequestError.ERROR_OFFLINE -> LoadError.Offline
            WebRequestError.ERROR_UNKNOWN_HOST -> LoadError.UnknownHost
            WebRequestError.ERROR_CONNECTION_REFUSED -> LoadError.Refused
            WebRequestError.ERROR_NET_TIMEOUT -> LoadError.TimedOut
            WebRequestError.ERROR_NET_INTERRUPT, WebRequestError.ERROR_NET_RESET -> LoadError.Interrupted
            WebRequestError.ERROR_SECURITY_BAD_CERT, WebRequestError.ERROR_BAD_HSTS_CERT -> LoadError.Certificate
            WebRequestError.ERROR_SECURITY_SSL -> LoadError.Secure
            WebRequestError.ERROR_PROXY_CONNECTION_REFUSED, WebRequestError.ERROR_UNKNOWN_PROXY_HOST -> LoadError.Proxy
            WebRequestError.ERROR_REDIRECT_LOOP -> LoadError.RedirectLoop
            WebRequestError.ERROR_MALFORMED_URI, WebRequestError.ERROR_UNKNOWN_PROTOCOL -> LoadError.BadAddress
            else -> if (error.category == WebRequestError.ERROR_CATEGORY_SAFEBROWSING) LoadError.Unsafe else LoadError.Other
        }
        // Without a network the engine mostly reports an unknown address: say what is really wrong.
        val network = found == LoadError.UnknownHost || found == LoadError.Interrupted ||
            found == LoadError.TimedOut || found == LoadError.Other
        return if (network && !online()) LoadError.Offline else found
    }
    private var attachedView: GeckoView? = null

    init {
        fieldPosition.attach(session) { field -> (attachedView as? PullGeckoView)?.focusField(field) }
    }

    override var onNewWindow: ((String) -> BrowserTab?)? = null
    override var onCloseRequested: (() -> Unit)? = null
    override var onLinkLongPress: ((LinkPress) -> Unit)? = null
    override var onDownload: ((DownloadRequest) -> Unit)? = null
    override var onSearchSelection: ((String) -> Unit)? = null
    override var onLoadRequest: ((String) -> Boolean)? = null
    private val prompts = GeckoPrompts()
    override val prompt: StateFlow<PagePrompt?> = prompts.current
    private val _pull = MutableStateFlow(0f)
    override val pull: StateFlow<Float> = _pull.asStateFlow()
    override var onPullReleased: ((Float) -> Unit)? = null
    private val isPrivate = private
    private val permissions = GeckoPermissions(runtime, private, permissionPolicy, androidPermissions) { committedUrl }
    override val permissionRequest: StateFlow<PermissionRequest?> = permissions.current
    override val permissionsInUse: StateFlow<Set<PermissionKind>> = permissions.inUse
    private val readerTab = ReaderTab(session)
    override val reader: StateFlow<ReaderState> = readerTab.state
    override fun toggleReader() = readerTab.toggle()
    override var onPageText: ((String, String) -> Unit)?
        get() = readerTab.onText
        // The script already stays silent in private tabs; this makes sure.
        set(value) { readerTab.onText = if (isPrivate) null else value }

    init {
        session.translationsSessionDelegate = object : SessionTranslation.Delegate {
            override fun onTranslationStateChange(session: GeckoSession, translationState: SessionTranslation.TranslationState?) {
                val detected = translationState?.detectedLanguages
                _state.update {
                    it.copy(
                        pageLanguage = detected?.docLangTag ?: it.pageLanguage,
                        translation = when {
                            translationState == null -> it.translation
                            translationState.error != null -> TranslationStatus.Failed
                            translationState.requestedTranslationPair != null ->
                                if (translationState.hasVisibleChange == true) TranslationStatus.Translated else TranslationStatus.Translating
                            it.translation == TranslationStatus.Translating -> TranslationStatus.Translating
                            else -> TranslationStatus.Idle
                        },
                    )
                }
            }
        }
        session.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                val found = categoriesOf(event)
                if (found.isEmpty()) return
                _state.update { st ->
                    val counts = st.blocked.toMutableMap()
                    for (c in found) counts[c] = (counts[c] ?: 0) + 1
                    st.copy(blocked = counts)
                }
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                permissions.pageStarted()
                val error = url == errorPageUri
                _state.update { it.copy(loading = true, loadFailed = error, progress = 0, url = if (error) committedUrl else url, blocked = emptyMap(), translation = TranslationStatus.Idle, pageLanguage = null) }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                _state.update {
                    it.copy(loading = false, progress = 100, url = if (success) it.url else committedUrl)
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                _state.update { it.copy(progress = progress) }
            }

            override fun onSecurityChange(
                session: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
            ) {
                val cert = if (securityInfo.isSecure) securityInfo.certificate?.let(::describe) else null
                _state.update {
                    it.copy(
                        secure = securityInfo.isSecure,
                        certificate = cert,
                        verified = securityInfo.securityMode == GeckoSession.ProgressDelegate.SecurityInformation.SECURITY_MODE_VERIFIED ||
                            securityInfo.securityMode == GeckoSession.ProgressDelegate.SecurityInformation.SECURITY_MODE_IDENTIFIED,
                        mixedContent = securityInfo.mixedModeActive == GeckoSession.ProgressDelegate.SecurityInformation.CONTENT_LOADED ||
                            securityInfo.mixedModePassive == GeckoSession.ProgressDelegate.SecurityInformation.CONTENT_LOADED,
                    )
                }
            }
        }
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                // The error page stands for the address that failed.
                val error = url != null && url == errorPageUri
                if (!error) committedUrl = url.orEmpty()
                _state.update { it.copy(loadFailed = error) }
                prompts.pageChanged()
                permissions.forgetSaved(perms)
                // An empty page has no <title>, so no title change follows: drop the last page's title, which
                // would otherwise stay (Home shows the speed dial on about:blank).
                _state.update { if (committedUrl == "about:blank") it.copy(url = committedUrl, title = "") else it.copy(url = committedUrl) }
                // Reached by a link (not through load): switch to the site's remembered user agent and reload.
                ruleFor(committedUrl)?.let { spec ->
                    apply(spec)
                    session.reload()
                }
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String> {
                val failed = uri.orEmpty()
                val kind = loadErrorOf(error)
                val review = if (kind == LoadError.Certificate && failed.startsWith("https://", ignoreCase = true)) {
                    "https://epicormick.invalid/review-certificate?" + java.util.UUID.randomUUID()
                } else {
                    null
                }
                review?.let { reviewLinks[it] = failed }
                val page = ErrorPage.html(kind, failed, review).toByteArray()
                val data = "data:text/html;charset=utf-8;base64," + java.util.Base64.getEncoder().encodeToString(page)
                errorPageUri = data
                committedUrl = failed
                _state.update { it.copy(url = failed, loadFailed = true) }
                return GeckoResult.fromValue(data)
            }

            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                reviewLinks[request.uri]?.let { failed ->
                    _state.update { it.copy(certificateReview = failed) }
                    return GeckoResult.deny()
                }
                val handler = onLoadRequest ?: return null
                return if (handler(request.uri)) GeckoResult.deny() else null
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                _state.update { it.copy(canGoBack = canGoBack) }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                _state.update { it.copy(canGoForward = canGoForward) }
            }

            // target=_blank and window.open: the app makes a child tab and its (unopened) session is handed to
            // the engine, which opens it and loads the page. The page gets a real window, so a script that
            // writes into it or reads window.opener works (an invoice opened with window.open('') needs this).
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val child = onNewWindow?.invoke(uri) as? GeckoTab
                if (child != null) return GeckoResult.fromValue(child.session)
                if (uri.isNotEmpty()) session.loadUri(uri)
                return null
            }
        }
        media.attach(session, private, { committedUrl }, { _state.value.title })
        session.promptDelegate = prompts
        session.permissionDelegate = permissions
        session.mediaDelegate = permissions
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            // No content process, no media: the controls must not stay.
            override fun onCrash(session: GeckoSession) = media.ended(session)

            override fun onKill(session: GeckoSession) = media.ended(session)

            override fun onCloseRequest(session: GeckoSession) {
                onCloseRequested?.invoke()
            }

            override fun onTitleChange(session: GeckoSession, title: String?) {
                _state.update { it.copy(title = title.orEmpty()) }
            }

            // A file to save (Content-Disposition: attachment, or a type the engine cannot show).
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val body = response.body
                val handler = onDownload
                if (body == null || handler == null) {
                    try { body?.close() } catch (_: java.io.IOException) {}
                    return
                }
                handler(DownloadRequest(response.uri, response.headers, body, isPrivate))
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                val kind = when (element.type) {
                    GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE -> MediaKind.Image
                    GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO -> MediaKind.Video
                    GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO -> MediaKind.Audio
                    else -> null
                }
                val media = element.srcUri?.takeIf { kind != null && it.isNotEmpty() }?.let { PressedMedia(kind!!, it, element.altText.orEmpty()) }
                val link = element.linkUri.orEmpty()
                if (link.isEmpty() && media == null) return
                onLinkLongPress?.invoke(LinkPress(link, screenX, screenY, element.linkText.orEmpty(), media))
            }
        }
        // A popup's session is opened by the engine itself, when it is handed to the page's window request.
        if (!popup) session.open(runtime)
        blocker.attach(this)
        readerExtension.attach(readerTab)
        if (!popup) initialUri?.let(session::loadUri)
    }

    override fun readUserAgent(onResult: (String?) -> Unit) {
        session.userAgent.accept({ onResult(it) }, { onResult(null) })
    }

    override fun translationLanguages(onResult: (Pair<List<Pair<String, String>>, List<Pair<String, String>>>?) -> Unit) {
        org.mozilla.geckoview.TranslationsController.RuntimeTranslation.listSupportedLanguages().accept(
            { support ->
                if (support == null) onResult(null)
                else onResult(
                    support.fromLanguages.orEmpty().map { it.code to (it.localizedDisplayName ?: it.code) }.sortedBy { it.second } to
                        support.toLanguages.orEmpty().map { it.code to (it.localizedDisplayName ?: it.code) }.sortedBy { it.second },
                )
            },
            { onResult(null) },
        )
    }

    override fun saveAsPdf(onResult: (java.io.InputStream?) -> Unit) {
        session.saveAsPdf().accept({ onResult(it) }, { onResult(null) })
    }

    override fun find(text: String, forward: Boolean, onResult: (FindResult?) -> Unit) {
        val finder = session.finder
        finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        val flags = if (forward) GeckoSession.FINDER_FIND_FORWARD else GeckoSession.FINDER_FIND_BACKWARDS
        finder.find(text, flags).accept(
            { r -> onResult(r?.let { FindResult(if (it.found) it.current else 0, if (it.found) it.total else 0) }) },
            { onResult(null) },
        )
    }

    override fun clearFind() = session.finder.clear()

    override fun captureFullPage(onResult: (android.graphics.Bitmap?) -> Unit) {
        val view = attachedView
        if (view == null) { onResult(null); return }
        view.captureFullPage().accept({ onResult(it) }, { onResult(null) })
    }

    override fun translate(from: String, to: String) {
        _state.update { it.copy(translation = TranslationStatus.Translating) }
        val options = SessionTranslation.TranslationOptions.Builder().downloadModel(true).build()
        session.sessionTranslation?.translate(from, to, options)?.accept(
            { _state.update { s -> if (s.translation == TranslationStatus.Translating) s.copy(translation = TranslationStatus.Translated) else s } },
            { _state.update { s -> s.copy(translation = TranslationStatus.Failed) } },
        )
    }

    override fun restoreOriginal() {
        session.sessionTranslation?.restoreOriginalPage()?.accept(
            { _state.update { it.copy(translation = TranslationStatus.Idle) } },
            { _state.update { it.copy(translation = TranslationStatus.Failed) } },
        )
    }

    override fun setUserAgent(spec: UserAgentSpec) {
        if (_state.value.userAgent == spec) return
        apply(spec)
        session.reload()
    }

    private fun apply(spec: UserAgentSpec) {
        session.settings.userAgentMode = userAgentMode(spec.desktop)
        session.settings.viewportMode = viewportMode(spec.desktop)
        session.settings.userAgentOverride = spec.override
        _state.update { it.copy(userAgent = spec) }
    }

    /** The user agent the user asked to remember for the site of [url], if it differs from the tab's. */
    private fun ruleFor(url: String): UserAgentSpec? = rule()?.invoke(url)?.takeIf { it != _state.value.userAgent }

    override fun load(uri: String) {
        ruleFor(uri)?.let(::apply) // before the request, so the site sees it from the first byte
        session.loadUri(uri)
    }
    override fun reload() = session.reload()
    override fun stop() = session.stop()
    override fun goBack() = session.goBack()
    override fun goForward() = session.goForward()

    override fun createView(context: Context): View =
        PullGeckoView(context, onPull = { _pull.value = it }, onRelease = { onPullReleased?.invoke(it) }).also {
            // Before setSession: the view installs its own plain selection menu only if the session has none.
            context.findActivity()?.let { activity -> session.selectionActionDelegate = SearchSelectionDelegate(activity) { onSearchSelection } }
            it.setSession(session)
            // Tell Android (and so the keyboard and the autofill service) that this view has login forms.
            it.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            it.setAutofillEnabled(true)
            attachedView = it
            blocker.setActive(session, true)
        }

    override fun releaseView(view: View) {
        (view as? GeckoView)?.releaseSession()
        if (attachedView === view) {
            attachedView = null
            session.selectionActionDelegate = null // it holds the activity
            blocker.setActive(session, false)
        }
    }

    override fun close() {
        prompts.dismissAll()
        permissions.cancelAll()
        attachedView?.releaseSession()
        attachedView = null
        blocker.detach(this)
        readerExtension.detach(readerTab)
        fieldPosition.detach(session)
        media.detach(session)
        session.close()
    }
}

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun userAgentMode(desktop: Boolean) =
    if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE

private fun viewportMode(desktop: Boolean) =
    if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE

private fun categoriesOf(event: ContentBlocking.BlockEvent): List<BlockCategory> {
    val result = ArrayList<BlockCategory>()
    val at = event.antiTrackingCategory
    fun has(bit: Int) = at and bit != 0
    if (has(ContentBlocking.AntiTracking.AD)) result += BlockCategory.Ads
    if (has(ContentBlocking.AntiTracking.ANALYTIC)) result += BlockCategory.Analytics
    if (has(ContentBlocking.AntiTracking.SOCIAL) || has(ContentBlocking.AntiTracking.STP)) result += BlockCategory.Social
    if (has(ContentBlocking.AntiTracking.CONTENT)) result += BlockCategory.Content
    if (has(ContentBlocking.AntiTracking.CRYPTOMINING)) result += BlockCategory.Cryptominers
    if (has(ContentBlocking.AntiTracking.FINGERPRINTING)) result += BlockCategory.Fingerprinters
    if (has(ContentBlocking.AntiTracking.EMAIL)) result += BlockCategory.EmailTrackers
    if (event.cookieBehaviorCategory != 0) result += BlockCategory.Cookies
    if (event.safeBrowsingCategory != 0) result += BlockCategory.SafeBrowsing
    return result
}

private fun hex(bytes: ByteArray) = bytes.joinToString(":") { "%02X".format(it) }

/** Reads the interesting fields of a certificate. Anything it cannot read is left empty. */
private fun describe(cert: java.security.cert.X509Certificate): CertificateInfo {
    val der = cert.encoded
    fun digest(alg: String) = hex(java.security.MessageDigest.getInstance(alg).digest(der))
    val key = cert.publicKey
    val keyText = when (key) {
        is java.security.interfaces.RSAPublicKey -> "RSA ${key.modulus.bitLength()} bits"
        is java.security.interfaces.ECPublicKey -> "EC ${key.params.order.bitLength()} bits"
        else -> key.algorithm
    }
    val names = try {
        cert.subjectAlternativeNames.orEmpty().mapNotNull { entry ->
            val type = entry.getOrNull(0) as? Int
            val value = entry.getOrNull(1) as? String
            if ((type == 2 || type == 7) && value != null) value else null
        }
    } catch (_: java.security.cert.CertificateParsingException) {
        emptyList()
    }
    return CertificateInfo(
        subject = cert.subjectX500Principal.getName(javax.security.auth.x500.X500Principal.RFC1779),
        issuer = cert.issuerX500Principal.getName(javax.security.auth.x500.X500Principal.RFC1779),
        notBefore = cert.notBefore.time,
        notAfter = cert.notAfter.time,
        serialNumber = hex(cert.serialNumber.toByteArray()),
        sha256 = digest("SHA-256"),
        sha1 = digest("SHA-1"),
        signatureAlgorithm = cert.sigAlgName,
        publicKey = keyText,
        altNames = names,
        pem = certificatePem(der),
    )
}

/** Cookies, site storage and HTTP sign-ins: what signs the user out of a site. */
private const val SIGN_OUT_FLAGS = StorageController.ClearFlags.COOKIES or
    StorageController.ClearFlags.DOM_STORAGES or StorageController.ClearFlags.AUTH_SESSIONS

/**
 * A constant of GeckoView's BuildConfig, read while running. Named directly it is copied into our classes when
 * they compile, and an incremental build after an engine update can keep the old value (0.0.23 test build).
 */
private fun geckoConstant(name: String): String =
    org.mozilla.geckoview.BuildConfig::class.java.getField(name).get(null) as String
