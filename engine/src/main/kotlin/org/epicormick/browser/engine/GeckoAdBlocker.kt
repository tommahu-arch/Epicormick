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
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** uBlock Origin on GeckoView's WebExtension support. Public GeckoView APIs only. */
internal class GeckoAdBlocker(private val runtime: GeckoRuntime) : AdBlocker {
    private val controller = runtime.webExtensionController
    private val _state = MutableStateFlow(AdBlockState())
    private val _prompt = MutableStateFlow<InstallPrompt?>(null)
    private val _popup = MutableStateFlow<ExtensionPopup?>(null)
    override val state: StateFlow<AdBlockState> = _state.asStateFlow()
    override val installPrompt: StateFlow<InstallPrompt?> = _prompt.asStateFlow()
    override val popup: StateFlow<ExtensionPopup?> = _popup.asStateFlow()
    private val _update = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    override val update: StateFlow<UpdateStatus> = _update.asStateFlow()
    private val _badges = MutableStateFlow<Map<BrowserTab, String>>(emptyMap())
    override val badges: StateFlow<Map<BrowserTab, String>> = _badges.asStateFlow()
    override var onOpenTab: ((String) -> Unit)? = null

    private var extension: WebExtension? = null
    private var defaultAction: WebExtension.Action? = null
    private val tabs = LinkedHashMap<GeckoSession, GeckoTab>()
    private val actions = HashMap<GeckoSession, WebExtension.Action>()

    init {
        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                _prompt.value = object : InstallPrompt {
                    override val name = extension.metaData.name ?: "uBlock Origin"
                    override val isUpdate = false
                    override val permissions = permissions.toList()
                    override val origins = origins.toList()
                    override fun accept() = answer(true)
                    override fun deny() = answer(false)
                    private fun answer(allow: Boolean) {
                        _prompt.value = null
                        // Allowed in private tabs too: a blocker that switches off there would be a surprise.
                        result.complete(WebExtension.PermissionPromptResponse(allow, allow, false))
                    }
                }
                return result
            }

            // An update that asks for more permissions than the installed version has.
            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<String>,
                newOrigins: Array<String>,
                newDataCollectionPermissions: Array<String>,
            ): GeckoResult<AllowOrDeny> {
                val result = GeckoResult<AllowOrDeny>()
                _prompt.value = object : InstallPrompt {
                    override val name = extension.metaData.name ?: "uBlock Origin"
                    override val isUpdate = true
                    override val permissions = newPermissions.toList()
                    override val origins = newOrigins.toList()
                    override fun accept() = answer(AllowOrDeny.ALLOW)
                    override fun deny() = answer(AllowOrDeny.DENY)
                    private fun answer(choice: AllowOrDeny) {
                        _prompt.value = null
                        result.complete(choice)
                    }
                }
                return result
            }
        })
        // Pick up an installation from an earlier run. The profile keeps it, enabled or not.
        controller.list().accept(
            { list ->
                val found = list?.firstOrNull { it.id == UBLOCK_ID }
                if (found != null) adopt(found) else _state.value = AdBlockState(AdBlockStatus.NotInstalled)
            },
            { _state.value = AdBlockState(AdBlockStatus.NotInstalled) },
        )
    }

    /** Tabs register here so the extension can see them (for its per-tab popup and counters). */
    fun attach(tab: GeckoTab) {
        tabs[tab.session] = tab
        extension?.let { hook(tab.session, it) }
    }

    fun detach(tab: GeckoTab) {
        tabs.remove(tab.session)
        actions.remove(tab.session)
        _badges.update { it - tab }
    }

    fun setActive(session: GeckoSession, active: Boolean) = controller.setTabActive(session, active)

    private fun adopt(ext: WebExtension) {
        if (!ext.metaData.allowedInPrivateBrowsing) {
            // An install from before private tabs existed: let it run there as well.
            controller.setAllowedInPrivateBrowsing(ext, true).accept({ updated -> if (updated != null) adopt(updated) }, {})
        }
        extension = ext
        ext.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) defaultAction = action
            }

            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = newPopup()
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = newPopup()
        })
        ext.setTabDelegate(object : WebExtension.TabDelegate {
            // The extension's own tab (dashboard, welcome page): the app opens it as an ordinary tab.
            override fun onNewTab(extension: WebExtension, details: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                details.url?.let { dismissPopup(); onOpenTab?.invoke(it) }
                return null
            }

            override fun onOpenOptionsPage(extension: WebExtension) {
                extension.metaData.optionsPageUrl?.let { dismissPopup(); onOpenTab?.invoke(it) }
            }
        })
        tabs.keys.forEach { hook(it, ext) }
        _state.value = AdBlockState(
            status = if (ext.metaData.enabled) AdBlockStatus.Enabled else AdBlockStatus.Disabled,
            version = ext.metaData.version,
        )
    }

    private fun hook(session: GeckoSession, ext: WebExtension) {
        // uBlock blocks a page by cancelling the request and moving the tab (tabs.update) to its own
        // "page blocked" screen, which offers to open the page anyway or trust the site. GeckoView leaves the
        // move to the app: without this the tab just stops, with nothing said.
        session.webExtensionController.setTabDelegate(ext, object : WebExtension.SessionTabDelegate {
            override fun onUpdateTab(
                extension: WebExtension,
                session: GeckoSession,
                details: WebExtension.UpdateTabDetails,
            ): GeckoResult<AllowOrDeny> {
                val url = details.url ?: return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                val own = extension.metaData.baseUrl
                val allowed = url.startsWith("https://", ignoreCase = true) ||
                    url.startsWith("http://", ignoreCase = true) ||
                    (own.isNotEmpty() && url.startsWith(own))
                if (!allowed) return GeckoResult.fromValue(AllowOrDeny.DENY)
                session.loadUri(url)
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        })
        session.webExtensionController.setActionDelegate(ext, object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) return
                val merged = action.withDefault(defaultAction ?: action)
                actions[session] = merged
                tabs[session]?.let { tab -> _badges.update { it + (tab to merged.badgeText.orEmpty()) } }
            }

            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = newPopup()
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = newPopup()
        })
    }

    private fun newPopup(): GeckoResult<GeckoSession> {
        _popup.value?.close()
        val session = GeckoSession()
        session.open(runtime)
        _popup.value = object : ExtensionPopup {
            private var view: GeckoView? = null
            override fun createView(context: Context): View =
                GeckoView(context).also { it.setSession(session); view = it }

            override fun close() {
                view?.releaseSession()
                view = null
                session.close()
            }
        }
        return GeckoResult.fromValue(session)
    }

    override fun install() {
        val state = _state.value.status
        if (state == AdBlockStatus.Installing || state == AdBlockStatus.Enabled || state == AdBlockStatus.Disabled) return
        _state.value = AdBlockState(AdBlockStatus.Installing)
        controller.install(AMO_URL, WebExtensionController.INSTALLATION_METHOD_MANAGER).accept(
            { ext -> if (ext != null) adopt(ext) else fail("no extension returned") },
            { error -> fail(error?.let { describe(it) } ?: "unknown error") },
        )
    }

    override fun checkForUpdate() {
        val ext = extension ?: return
        if (_update.value == UpdateStatus.Checking) return
        _update.value = UpdateStatus.Checking
        val before = ext.metaData.version
        controller.update(ext).accept(
            { updated ->
                if (updated != null) adopt(updated)
                val now = updated?.metaData?.version
                _update.value = if (now != null && now != before) UpdateStatus.Updated(now) else UpdateStatus.UpToDate
            },
            { error -> _update.value = UpdateStatus.Failed(error?.let(::describe) ?: "unknown error") },
        )
    }

    override fun uninstall() {
        val ext = extension ?: return
        controller.uninstall(ext).accept(
            {
                extension = null
                defaultAction = null
                actions.clear()
                _badges.value = emptyMap()
                dismissPopup()
                _state.value = AdBlockState(AdBlockStatus.NotInstalled)
            },
            { error -> fail(error?.let(::describe) ?: "unknown error") },
        )
    }

    private fun fail(message: String) {
        _state.value = AdBlockState(AdBlockStatus.Failed, message)
    }

    private fun describe(error: Throwable): String =
        (error as? WebExtension.InstallException)?.let { "install error ${it.code}" } ?: (error.message ?: error.toString())

    override fun setEnabled(enabled: Boolean) {
        val ext = extension ?: return
        val change = if (enabled) controller.enable(ext, WebExtensionController.EnableSource.USER)
        else controller.disable(ext, WebExtensionController.EnableSource.USER)
        change.accept({ updated -> if (updated != null) adopt(updated) }, { error -> fail(error?.let(::describe) ?: "unknown error") })
    }

    override fun openPanel(tab: BrowserTab) {
        val session = (tab as? GeckoTab)?.session
        (session?.let { actions[it] } ?: defaultAction)?.click()
    }

    override fun dismissPopup() {
        _popup.value?.close()
        _popup.value = null
    }

    companion object {
        const val UBLOCK_ID = "uBlock0@raymondhill.net"
        const val AMO_URL = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    }
}
