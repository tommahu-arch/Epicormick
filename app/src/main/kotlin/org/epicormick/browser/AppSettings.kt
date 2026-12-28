/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user can set. */
data class AppSettings(
    /** The engine for searches typed in standard tabs. */
    val searchEngine: SearchEngine = SearchEngine.Google,
    /** The engine for searches typed in private tabs. */
    val privateSearchEngine: SearchEngine = SearchEngine.DuckDuckGo,
    /** What the app shows when it opens a tab of its own. */
    val startPage: StartPage = StartPage.Bookmarks,
    /** The address for [StartPage.Custom], as the user typed it. */
    val customStartPage: String = "",
    /** A folder chosen with the system folder picker (its tree address), or null for the Downloads folder. */
    val downloadFolder: String? = null,
    /** Ask before a download the page started on its own (a link the user chose to save never asks). */
    val askBeforeDownload: Boolean = true,
    /** Fingerprint (or screen lock) before the private tabs are shown. */
    val requirePrivateLock: Boolean = true,
    /** New tabs ask sites for their desktop version. By default on a tablet, not on a phone. */
    val desktopSite: Boolean = true,
    /** Firefox's Enhanced Tracking Protection level. */
    val trackingProtection: org.epicormick.browser.engine.TrackingProtection = org.epicormick.browser.engine.TrackingProtection.Standard,
    /** Text size on web pages, in percent, or null to follow Android's font size. */
    val textSize: Int? = null,
    /** Keep the text of each tab's page, so the tab tree's magnifier can search inside pages. */
    val keepPageText: Boolean = true,
    /** Which cookies sites may keep. */
    val cookiePolicy: org.epicormick.browser.engine.CookiePolicy = org.epicormick.browser.engine.CookiePolicy.CrossSiteIsolated,
    /** Also trust the certificate authorities installed in Android. Off by default; not backed up. */
    val trustDeviceCertificates: Boolean = false,
    /** Light or dark. */
    val theme: ThemeMode = ThemeMode.System,
    /** The accent (ARGB), or null for the default of the light or dark theme. */
    val accentColor: Int? = null,
    /** The address bar's background in standard tabs (ARGB), or null for the theme's surface. */
    val barColor: Int? = null,
    /** The address bar's background in private tabs (ARGB), or null for the theme's default. */
    val privateBarColor: Int? = null,
) {
    /** Whether any colour differs from the defaults (the theme is not a colour: it is left out). */
    val customColors: Boolean get() = accentColor != null || barColor != null || privateBarColor != null
}

/** The text sizes offered, in percent. */
val TEXT_SIZES = listOf(80, 90, 100, 110, 120, 130, 150, 175, 200)

/** Where settings are kept. The app uses SharedPreferences; tests use a map. */
interface SettingsBacking {
    fun getString(key: String): String?
    fun getBoolean(key: String, default: Boolean): Boolean
    fun put(key: String, value: String?)
    fun put(key: String, value: Boolean)
}

class PrefsBacking(private val prefs: SharedPreferences) : SettingsBacking {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun put(key: String, value: String?) = prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    override fun put(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
}

/** The settings as a flow for the UI; every change is saved at once. */
class SettingsStore(
    private val backing: SettingsBacking,
    /** What [AppSettings.desktopSite] is until the user chooses: true on a tablet. */
    private val defaultDesktopSite: Boolean = true,
) {
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load() = AppSettings(
        searchEngine = SearchEngine.entries.firstOrNull { it.name == backing.getString(SEARCH_ENGINE) } ?: SearchEngine.Google,
        privateSearchEngine = SearchEngine.entries.firstOrNull { it.name == backing.getString(PRIVATE_SEARCH_ENGINE) } ?: SearchEngine.DuckDuckGo,
        startPage = StartPage.entries.firstOrNull { it.name == backing.getString(START_PAGE) } ?: StartPage.Bookmarks,
        customStartPage = backing.getString(CUSTOM_START_PAGE).orEmpty(),
        downloadFolder = backing.getString(DOWNLOAD_FOLDER)?.takeIf { it.isNotBlank() },
        askBeforeDownload = backing.getBoolean(ASK_BEFORE_DOWNLOAD, true),
        keepPageText = backing.getBoolean(KEEP_PAGE_TEXT, true),
        requirePrivateLock = backing.getBoolean(PRIVATE_LOCK, true),
        desktopSite = backing.getBoolean(DESKTOP_SITE, defaultDesktopSite),
        trackingProtection = org.epicormick.browser.engine.TrackingProtection.entries
            .firstOrNull { it.name == backing.getString(TRACKING_PROTECTION) } ?: org.epicormick.browser.engine.TrackingProtection.Standard,
        textSize = backing.getString(TEXT_SIZE)?.toIntOrNull()?.takeIf { it in TEXT_SIZES },
        cookiePolicy = cookiePolicyOf(backing.getString(COOKIE_POLICY)) ?: org.epicormick.browser.engine.CookiePolicy.CrossSiteIsolated,
        trustDeviceCertificates = backing.getBoolean(TRUST_DEVICE_CERTIFICATES, false),
        theme = ThemeMode.entries.firstOrNull { it.name == backing.getString(THEME) } ?: ThemeMode.System,
        accentColor = AppColors.parse(backing.getString(ACCENT_COLOR)),
        barColor = AppColors.parse(backing.getString(BAR_COLOR)),
        privateBarColor = AppColors.parse(backing.getString(PRIVATE_BAR_COLOR)),
    )

    private fun cookiePolicyOf(name: String?) = org.epicormick.browser.engine.CookiePolicy.entries.firstOrNull { it.name == name }

    /** What "Cover your tracks" cleared last time: the dialog starts from it. Not backed up. */
    fun clearChoice(): org.epicormick.browser.privacy.ClearChoice =
        org.epicormick.browser.privacy.ClearChoice.parse(backing.getString(CLEAR_CHOICE))

    fun setClearChoice(choice: org.epicormick.browser.privacy.ClearChoice) = backing.put(CLEAR_CHOICE, choice.serialize())

    fun setTrustDeviceCertificates(trust: Boolean) {
        backing.put(TRUST_DEVICE_CERTIFICATES, trust)
        _settings.value = _settings.value.copy(trustDeviceCertificates = trust)
    }

    fun setCookiePolicy(policy: org.epicormick.browser.engine.CookiePolicy) {
        backing.put(COOKIE_POLICY, policy.name)
        _settings.value = _settings.value.copy(cookiePolicy = policy)
    }

    /** The settings that make sense on another device (not the download folder), as text for the backup. */
    fun export(): Map<String, String> = with(_settings.value) {
        mapOf(
            SEARCH_ENGINE to searchEngine.name,
            PRIVATE_SEARCH_ENGINE to privateSearchEngine.name,
            START_PAGE to startPage.name,
            CUSTOM_START_PAGE to customStartPage,
            ASK_BEFORE_DOWNLOAD to askBeforeDownload.toString(),
            KEEP_PAGE_TEXT to keepPageText.toString(),
            PRIVATE_LOCK to requirePrivateLock.toString(),
            DESKTOP_SITE to desktopSite.toString(),
            TRACKING_PROTECTION to trackingProtection.name,
            TEXT_SIZE to (textSize?.toString() ?: TEXT_SIZE_SYSTEM),
            COOKIE_POLICY to cookiePolicy.name,
            THEME to theme.name,
            ACCENT_COLOR to colorText(accentColor),
            BAR_COLOR to colorText(barColor),
            PRIVATE_BAR_COLOR to colorText(privateBarColor),
        )
    }

    private fun colorText(color: Int?) = color?.let(AppColors::format) ?: COLOR_DEFAULT

    /** A backed-up colour: [COLOR_DEFAULT], a colour, or (missing or odd) nothing to change. */
    private fun restoreColor(text: String?, set: (Int?) -> Unit) {
        if (text == COLOR_DEFAULT) set(null) else AppColors.parse(text)?.let(set)
    }

    /**
     * Applies what [export] gave on another device; unknown or odd values are ignored. Desktop sites follows
     * only a device of the [sameType] (phone or tablet). The private tabs' lock is never switched off, unless
     * [exact]: this device going back to one of its own snapshots.
     */
    fun restore(values: Map<String, String>, sameType: Boolean, exact: Boolean = false) {
        SearchEngine.entries.firstOrNull { it.name == values[SEARCH_ENGINE] }?.let(::setSearchEngine)
        SearchEngine.entries.firstOrNull { it.name == values[PRIVATE_SEARCH_ENGINE] }?.let(::setPrivateSearchEngine)
        StartPage.entries.firstOrNull { it.name == values[START_PAGE] }?.let(::setStartPage)
        values[CUSTOM_START_PAGE]?.let(::setCustomStartPage)
        values[ASK_BEFORE_DOWNLOAD]?.toBooleanStrictOrNull()?.let(::setAskBeforeDownload)
        values[KEEP_PAGE_TEXT]?.toBooleanStrictOrNull()?.let(::setKeepPageText)
        values[PRIVATE_LOCK]?.toBooleanStrictOrNull()?.takeIf { it || exact }?.let(::setRequirePrivateLock)
        if (sameType) values[DESKTOP_SITE]?.toBooleanStrictOrNull()?.let(::setDesktopSite)
        // A size that suits a tablet's screen may not suit a phone's.
        if (sameType) when (val size = values[TEXT_SIZE]) {
            TEXT_SIZE_SYSTEM -> setTextSize(null)
            else -> size?.toIntOrNull()?.takeIf { it in TEXT_SIZES }?.let(::setTextSize)
        }
        org.epicormick.browser.engine.TrackingProtection.entries
            .firstOrNull { it.name == values[TRACKING_PROTECTION] }?.let(::setTrackingProtection)
        cookiePolicyOf(values[COOKIE_POLICY])?.let(::setCookiePolicy)
        ThemeMode.entries.firstOrNull { it.name == values[THEME] }?.let(::setTheme)
        restoreColor(values[ACCENT_COLOR], ::setAccentColor)
        restoreColor(values[BAR_COLOR], ::setBarColor)
        restoreColor(values[PRIVATE_BAR_COLOR], ::setPrivateBarColor)
    }

    fun setTheme(mode: ThemeMode) {
        backing.put(THEME, mode.name)
        _settings.value = _settings.value.copy(theme = mode)
    }

    /** null = the app's default accent. */
    fun setAccentColor(color: Int?) {
        backing.put(ACCENT_COLOR, color?.let(AppColors::format))
        _settings.value = _settings.value.copy(accentColor = color?.let(::opaque))
    }

    /** null = the app's default. */
    fun setBarColor(color: Int?) {
        backing.put(BAR_COLOR, color?.let(AppColors::format))
        _settings.value = _settings.value.copy(barColor = color?.let(::opaque))
    }

    /** null = the app's default for private tabs. */
    fun setPrivateBarColor(color: Int?) {
        backing.put(PRIVATE_BAR_COLOR, color?.let(AppColors::format))
        _settings.value = _settings.value.copy(privateBarColor = color?.let(::opaque))
    }

    /** Back to the default accent and address bar colours; the theme (light or dark) stays. */
    fun resetColors() {
        setAccentColor(null)
        setBarColor(null)
        setPrivateBarColor(null)
    }

    private fun opaque(color: Int) = color or 0xFF000000.toInt()

    fun setTrackingProtection(level: org.epicormick.browser.engine.TrackingProtection) {
        backing.put(TRACKING_PROTECTION, level.name)
        _settings.value = _settings.value.copy(trackingProtection = level)
    }

    /** null = follow Android's font size. */
    fun setTextSize(percent: Int?) {
        require(percent == null || percent in TEXT_SIZES)
        backing.put(TEXT_SIZE, percent?.toString())
        _settings.value = _settings.value.copy(textSize = percent)
    }

    fun setSearchEngine(engine: SearchEngine) {
        backing.put(SEARCH_ENGINE, engine.name)
        _settings.value = _settings.value.copy(searchEngine = engine)
    }

    fun setPrivateSearchEngine(engine: SearchEngine) {
        backing.put(PRIVATE_SEARCH_ENGINE, engine.name)
        _settings.value = _settings.value.copy(privateSearchEngine = engine)
    }

    fun setStartPage(page: StartPage) {
        backing.put(START_PAGE, page.name)
        _settings.value = _settings.value.copy(startPage = page)
    }

    fun setCustomStartPage(address: String) {
        backing.put(CUSTOM_START_PAGE, address)
        _settings.value = _settings.value.copy(customStartPage = address)
    }

    /** null = the Downloads folder. */
    fun setDownloadFolder(folder: String?) {
        backing.put(DOWNLOAD_FOLDER, folder)
        _settings.value = _settings.value.copy(downloadFolder = folder)
    }

    fun setKeepPageText(keep: Boolean) {
        backing.put(KEEP_PAGE_TEXT, keep)
        _settings.value = _settings.value.copy(keepPageText = keep)
    }

    fun setAskBeforeDownload(ask: Boolean) {
        backing.put(ASK_BEFORE_DOWNLOAD, ask)
        _settings.value = _settings.value.copy(askBeforeDownload = ask)
    }

    fun setRequirePrivateLock(require: Boolean) {
        backing.put(PRIVATE_LOCK, require)
        _settings.value = _settings.value.copy(requirePrivateLock = require)
    }

    fun setDesktopSite(desktop: Boolean) {
        backing.put(DESKTOP_SITE, desktop)
        _settings.value = _settings.value.copy(desktopSite = desktop)
    }

    private companion object {
        const val TRACKING_PROTECTION = "tracking_protection"
        const val TEXT_SIZE = "text_size"
        const val COOKIE_POLICY = "cookie_policy"
        const val TRUST_DEVICE_CERTIFICATES = "trust_device_certificates"
        const val CLEAR_CHOICE = "clear_choice"
        const val TEXT_SIZE_SYSTEM = "system"
        const val START_PAGE = "start_page"
        const val CUSTOM_START_PAGE = "custom_start_page"
        const val DESKTOP_SITE = "desktop_site"
        const val SEARCH_ENGINE = "search_engine"
        const val PRIVATE_SEARCH_ENGINE = "private_search_engine"
        const val DOWNLOAD_FOLDER = "download_folder"
        const val ASK_BEFORE_DOWNLOAD = "ask_before_download"
        const val KEEP_PAGE_TEXT = "keep_page_text"
        const val PRIVATE_LOCK = "require_private_lock"
        const val THEME = "theme"
        const val ACCENT_COLOR = "accent_color"
        const val BAR_COLOR = "bar_color"
        const val PRIVATE_BAR_COLOR = "private_bar_color"
        const val COLOR_DEFAULT = "default"
    }
}
