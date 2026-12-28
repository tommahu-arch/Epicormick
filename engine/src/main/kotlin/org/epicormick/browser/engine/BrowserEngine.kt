/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.content.Context
import android.view.View
import kotlinx.coroutines.flow.StateFlow

/**
 * What a tab tells websites about itself: [desktop] picks the desktop or mobile version of the engine's own
 * user agent and viewport, and [override] (when not null) replaces the user agent string altogether.
 */
data class UserAgentSpec(val desktop: Boolean = true, val override: String? = null)

/** How much of the web's tracking the engine blocks (Firefox's Enhanced Tracking Protection). */
enum class TrackingProtection { Off, Standard, Strict }

/** Which cookies sites may keep. Every choice keeps the cookies of the site in the address bar unless it is [None]. */
enum class CookiePolicy {
    /** Cross-site cookies are allowed but kept apart per site (Firefox's Total Cookie Protection). */
    CrossSiteIsolated,
    /** No cross-site cookies at all. Some sign-ins and embedded content can break. */
    NoCrossSite,
    /** No cookies at all. Most sign-ins break. */
    None,
}

/** What [BrowserEngine.clearData] clears. */
data class EngineData(
    /** Cookies, site storage (local storage, IndexedDB...) and HTTP sign-ins: signs out of sites. */
    val cookies: Boolean = false,
    /** The network and image caches. */
    val cache: Boolean = false,
    /** What the engine itself remembers per site (storage access grants, exceptions). */
    val permissions: Boolean = false,
)

/** What was blocked on a page, grouped the way Firefox groups it. */
enum class BlockCategory(val label: String) {
    Ads("Ad trackers"),
    Analytics("Analytics trackers"),
    Social("Social trackers"),
    Content("Content trackers"),
    Cryptominers("Cryptominers"),
    Fingerprinters("Fingerprinters"),
    EmailTrackers("Email trackers"),
    Cookies("Cross-site cookies"),
    SafeBrowsing("Harmful content"),
}

/** The certificate of a secure page, parsed. Dates are epoch milliseconds; fingerprints are hex with colons. */
data class CertificateInfo(
    val subject: String,
    val issuer: String,
    val notBefore: Long,
    val notAfter: Long,
    val serialNumber: String,
    val sha256: String,
    val sha1: String,
    val signatureAlgorithm: String,
    val publicKey: String,
    val altNames: List<String>,
    /** The certificate itself, PEM encoded (for saving it). */
    val pem: String = "",
)

/** [der] (an encoded certificate) as PEM: Base64 in lines of 64 characters between the BEGIN and END lines. */
fun certificatePem(der: ByteArray): String =
    "-----BEGIN CERTIFICATE-----\n" +
        java.util.Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n") +
        "\n-----END CERTIFICATE-----\n"

/** Result of a find in page: the [current] match (1-based, 0 if none) out of [total]. */
data class FindResult(val current: Int, val total: Int)

/** Where page translation stands for a tab. */
enum class TranslationStatus { Idle, Translating, Translated, Failed }

/**
 * Reader view for a tab: [available] when the page looks like an article, [on] while the reader view shows,
 * [failed] when the last try found no article after all.
 */
data class ReaderState(val available: Boolean = false, val on: Boolean = false, val failed: Boolean = false)

/** What the UI needs to know about a tab. Nothing here is engine specific. */
data class TabState(
    val url: String = "",
    val title: String = "",
    val loading: Boolean = false,
    /** The address did not load and an error page shows in its place. */
    val loadFailed: Boolean = false,
    /** The address whose certificate the user asked to review, from the warning page. */
    val certificateReview: String? = null,
    /** 0..100 while [loading]. */
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val secure: Boolean = false,
    /** How the tab presents itself to websites. */
    val userAgent: UserAgentSpec = UserAgentSpec(),
    /** The page's certificate, when it was loaded over a secure connection. */
    val certificate: CertificateInfo? = null,
    /** The certificate was checked against a trusted authority. */
    val verified: Boolean = false,
    /** The secure page loads some content over plain http. */
    val mixedContent: Boolean = false,
    /** Number of items blocked on this page, by category. */
    val blocked: Map<BlockCategory, Int> = emptyMap(),
    val translation: TranslationStatus = TranslationStatus.Idle,
    /** Language tag of the page as the engine detected it, if it did (e.g. "de"). */
    val pageLanguage: String? = null,
)

/**
 * A long press on a link or a picture, video or sound: the link's URL (empty if it is not a link), the text of the
 * link (may be empty), where on the view it happened, and the [media] pressed, if any.
 */
data class LinkPress(val url: String, val x: Int, val y: Int, val text: String = "", val media: PressedMedia? = null)

/** A picture, video or sound the user long-pressed: what it is, its address and its alternative text. */
data class PressedMedia(val kind: MediaKind, val src: String, val alt: String = "")

enum class MediaKind { Image, Video, Audio }

/** Which engine the browser is built on: its [version] (e.g. "161.0") and [buildId] (a yyyyMMddHHmmss stamp). */
data class EngineInfo(val name: String, val version: String, val buildId: String)

/** One browsing session. */
interface BrowserTab {
    val state: StateFlow<TabState>

    /** Called when the page offers a file to download (a download link, or a type the browser cannot show). */
    var onDownload: ((DownloadRequest) -> Unit)?

    /**
     * Called when the page asks for a new window (target=_blank, window.open) with the URL to open (empty for a
     * blank window the page will fill itself). Answer with a tab made by [BrowserEngine.createTab] with
     * `popup = true`: the engine loads the page into it and gives the page a real window to script against
     * (a null answer refuses the window; the URL, if any, then loads in this tab).
     */
    var onNewWindow: ((url: String) -> BrowserTab?)?

    /** Called when the page closes its own window (window.close()). */
    var onCloseRequested: (() -> Unit)?

    /** Called when the user long-presses a link or media. Positions are in pixels, relative to the tab's view. */
    var onLinkLongPress: ((LinkPress) -> Unit)?

    /** Called with the selected text when the user picks "Search in new tab" in the selection menu. */
    var onSearchSelection: ((text: String) -> Unit)?
        get() = null
        set(_) {}

    /** What the page is asking the user now (a dialog or a picker), or null. Show it while the tab is on screen. */
    val prompt: StateFlow<PagePrompt?> get() = NO_PROMPT

    /** A permission the page asks for and the user must answer now, or null. Show it while the tab is on screen. */
    val permissionRequest: StateFlow<PermissionRequest?> get() = NO_PERMISSION_REQUEST

    /** What the page uses now: camera and microphone while recording, location once allowed on this page. */
    val permissionsInUse: StateFlow<Set<PermissionKind>> get() = NO_PERMISSIONS_IN_USE

    /** Reader view: whether the page can be shown as an article, and whether it is. */
    val reader: StateFlow<ReaderState> get() = NO_READER

    /** Shows the page as an article (only the text and its pictures), or the page again. */
    fun toggleReader() {}

    /** How far the user is pulling the page down from its top, in pixels (0: no pull). For pull to refresh. */
    val pull: StateFlow<Float> get() = NO_PULL

    /** Called when the user lets go of a pull, with how far it went in pixels. */
    var onPullReleased: ((Float) -> Unit)?
        get() = null
        set(_) {}

    /**
     * Asked before the page goes to another address (links and redirects included, fragment kept). Answering
     * true stops the load: the app handles the address itself. Used to catch a sign-in redirect.
     */
    var onLoadRequest: ((uri: String) -> Boolean)?
        get() = null
        set(_) {}

    /** The review asked for in [TabState.certificateReview] is over. */
    fun dismissCertificateReview() {}

    /**
     * Called with the visible text of the page (at most about 100,000 characters) once it has settled and again
     * when the user leaves it, for the tab search. Private tabs never call it.
     */
    var onPageText: ((url: String, text: String) -> Unit)?
        get() = null
        set(_) {}

    /** The user agent string the tab really sends, as the engine builds it. [onResult] is null if it cannot be read. */
    fun readUserAgent(onResult: (String?) -> Unit)

    /** Changes how the tab presents itself to websites and reloads the page. */
    fun setUserAgent(spec: UserAgentSpec)

    /** The languages pages can be translated from and to, as (code, display name) pairs. [onResult] is null if the engine cannot say. */
    fun translationLanguages(onResult: (Pair<List<Pair<String, String>>, List<Pair<String, String>>>?) -> Unit) = onResult(null)

    /** Translates the page from language [from] to [to] (language codes). The state's [TabState.translation] follows the progress. */
    fun translate(from: String, to: String) {}

    /** Shows the page untranslated again. */
    fun restoreOriginal() {}

    /** Captures the whole page (not just what is on screen) as a bitmap. Needs the tab's view to be showing. [onResult] is null on failure. */
    fun captureFullPage(onResult: (android.graphics.Bitmap?) -> Unit) = onResult(null)

    /** The page rendered as a PDF. [onResult] gets the PDF's bytes as a stream (read it off the main thread), or null on failure. */
    fun saveAsPdf(onResult: (java.io.InputStream?) -> Unit) = onResult(null)

    /** Finds [text] in the page, highlighting every match, and moves to the next ([forward]) or previous one. [onResult] is null on failure. */
    fun find(text: String, forward: Boolean, onResult: (FindResult?) -> Unit) = onResult(null)

    /** Removes the find highlights. */
    fun clearFind() {}

    fun load(uri: String)
    fun reload()
    fun stop()
    fun goBack()
    fun goForward()

    /** A view that renders this tab. Call [releaseView] when it leaves the screen. */
    fun createView(context: Context): View
    fun releaseView(view: View)

    /** Closes the session. Safe to call while a view is attached: the view is released first. */
    fun close()
}

private val NO_PULL: StateFlow<Float> = kotlinx.coroutines.flow.MutableStateFlow(0f)
private val NO_PROMPT: StateFlow<PagePrompt?> = kotlinx.coroutines.flow.MutableStateFlow(null)
private val NO_READER: StateFlow<ReaderState> = kotlinx.coroutines.flow.MutableStateFlow(ReaderState())
private val NO_PERMISSION_REQUEST: StateFlow<PermissionRequest?> = kotlinx.coroutines.flow.MutableStateFlow(null)
private val NO_PERMISSIONS_IN_USE: StateFlow<Set<PermissionKind>> = kotlinx.coroutines.flow.MutableStateFlow(emptySet())

/** Creates tabs. The Gecko implementation lives in [GeckoBrowserEngine]. */
interface BrowserEngine {
    /** A new tab. A [private] tab keeps no cookies, cache or history once it is closed. Its [userAgent] is how it presents itself to websites. A [popup] tab is the window a page just asked for: it
     * is only valid as the answer to that request and must not be given an address of its own. */
    fun createTab(
        initialUri: String? = null,
        private: Boolean = false,
        userAgent: UserAgentSpec = UserAgentSpec(),
        popup: Boolean = false,
    ): BrowserTab

    /**
     * Fetches [url] the way a tab would (same cookies; a [private] fetch shares none with classic tabs) and
     * hands back the response as a download. [headers] are added to the request (a `Range`, for resuming).
     * [onResult] is called on the main thread.
     */
    fun fetch(
        url: String,
        private: Boolean,
        referrer: String?,
        headers: Map<String, String> = emptyMap(),
        onResult: (Result<DownloadRequest>) -> Unit,
    ) {
        onResult(Result.failure(UnsupportedOperationException("fetching is not supported")))
    }

    /**
     * Sites the user gave a user agent of their own: [rule] says which one a page address should get (null =
     * none). Tabs apply it before they load an address, and when a page of such a site is reached by a link.
     */
    fun setUserAgentRule(rule: ((url: String) -> UserAgentSpec?)?) {}

    /** The app's rules for what pages may use (location, camera...). Without one, every request is refused. */
    fun setPermissionPolicy(policy: PermissionPolicy?) {}

    /** Who asks Android for location, camera and microphone access when a page that was allowed needs it. */
    fun setAndroidPermissionRequester(requester: AndroidPermissionRequester?) {}

    /** The audio and video of all tabs, for Android's media controls. */
    val media: MediaControls get() = NoMedia

    /** Sets the tracking protection level for every tab. Open pages need a reload to feel it. */
    fun setTrackingProtection(level: TrackingProtection) {}

    /** Which cookies sites may keep, in classic and private tabs. Open pages need a reload to feel it. */
    fun setCookiePolicy(policy: CookiePolicy) {}

    /** Also trust the certificate authorities the user installed in Android. */
    fun setTrustDeviceCertificates(trust: Boolean) {}

    /** The installed authorities changed: read them again, if they are trusted. */
    fun reloadDeviceCertificates() {}

    /** Clears [what] for every site and all time. [onDone] (true = cleared) is called on the main thread. */
    fun clearData(what: EngineData, onDone: (Boolean) -> Unit) { onDone(true) }

    /**
     * Clears cookies, storage, sign-ins and cache of one site: everything under [baseDomain], and [host] itself.
     * [onDone] (true = cleared) is called on the main thread.
     */
    fun clearSiteData(baseDomain: String, host: String, onDone: (Boolean) -> Unit) { onDone(true) }

    /** Text size on web pages in percent, or null to follow Android's font size. */
    fun setTextSize(percent: Int?) {}

    /**
     * The colours (ARGB) of selected text in web pages; a page with a selection style of its own keeps it. [handle]
     * is the engine's accent: the selection handles, and also form controls of pages that pick no colour.
     */
    fun setSelectionColors(background: Int, text: Int, handle: Int, onHandle: Int) {}

    /** The engine's name, version and build stamp, for the About page. */
    val info: EngineInfo get() = EngineInfo("unknown", "", "")

    /** uBlock Origin. Engines without extension support keep the default, which does nothing. */
    val adBlock: AdBlocker get() = NoAdBlocker
}
