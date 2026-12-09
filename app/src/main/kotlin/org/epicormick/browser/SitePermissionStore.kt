/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.epicormick.browser.engine.PermissionAnswer
import org.epicormick.browser.engine.PermissionKind
import org.epicormick.browser.engine.PermissionPolicy
import org.epicormick.browser.permissions.Setting
import org.epicormick.browser.permissions.SitePermission
import org.epicormick.browser.permissions.SitePermissions

/**
 * What sites may use. Classic tabs' answers and the defaults are saved in [file]; private tabs' answers live in
 * memory only, until the private tabs are closed ([forgetPrivate]), and private tabs follow the same defaults.
 * The engine asks it about every request.
 */
class SitePermissionStore(
    private val file: File?,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : PermissionPolicy {
    private val _rules = MutableStateFlow(load() ?: SitePermissions.EMPTY)
    /** Classic tabs' answers, and the defaults for all tabs. */
    val rules: StateFlow<SitePermissions> = _rules.asStateFlow()

    private val _privateRules = MutableStateFlow(SitePermissions.EMPTY)
    /** Private tabs' answers (their defaults are not used: [rules] has them). */
    val privateRules: StateFlow<SitePermissions> = _privateRules.asStateFlow()

    /** What applies to [site] in a classic or [private] tab. */
    fun effective(site: String, permission: SitePermission, private: Boolean): Setting =
        answer(site, permission, private) ?: _rules.value.default(permission)

    /** The site's own answer, or null when the default applies. */
    fun answer(site: String, permission: SitePermission, private: Boolean): Setting? =
        (if (private) _privateRules.value else _rules.value).answer(site, permission)

    /** Whether [site] is allowed anything, by its own answers or by a default. */
    fun anyAllowed(site: String, private: Boolean): Boolean =
        SitePermission.entries.any { effective(site, it, private) == Setting.Allow }

    /** Gives [site] its own [answer] (allow or block); null goes back to the default. */
    fun set(site: String, permission: SitePermission, answer: Setting?, private: Boolean) {
        if (private) _privateRules.value = _privateRules.value.set(site, permission, answer)
        else change { it.set(site, permission, answer) }
    }

    fun forget(site: String, private: Boolean) {
        if (private) _privateRules.value = _privateRules.value.forget(site) else change { it.forget(site) }
    }

    /** Forgets every site's answers, in classic and private tabs; the defaults stay. */
    fun forgetAllSites() {
        _privateRules.value = SitePermissions.EMPTY
        change { it.forgetAllSites() }
    }

    fun setDefault(permission: SitePermission, setting: Setting) = change { it.setDefault(permission, setting) }

    /** Puts [rules] in place of the present ones (a restore). */
    fun replaceAll(rules: SitePermissions) = change { rules }

    /** The private tabs were closed: their answers go with them. */
    fun forgetPrivate() {
        _privateRules.value = SitePermissions.EMPTY
    }

    override fun answer(site: String, kind: PermissionKind, private: Boolean): PermissionAnswer {
        val permission = permissionOf(kind) ?: return PermissionAnswer.Ask
        if (!SitePermissions.isValidSite(site)) return PermissionAnswer.Block
        return when (effective(site, permission, private)) {
            Setting.Allow -> PermissionAnswer.Allow
            Setting.Block -> PermissionAnswer.Block
            Setting.Ask -> PermissionAnswer.Ask
        }
    }

    override fun remember(site: String, kinds: Set<PermissionKind>, allow: Boolean, private: Boolean) {
        if (!SitePermissions.isValidSite(site)) return
        for (kind in kinds) {
            val permission = permissionOf(kind) ?: continue
            set(site, permission, if (allow) Setting.Allow else Setting.Block, private)
        }
    }

    private fun change(op: (SitePermissions) -> SitePermissions) {
        val old = _rules.value
        val new = op(old)
        if (new === old) return
        _rules.value = new
        save(new)
    }

    private fun load(): SitePermissions? =
        try {
            if (file != null && file.exists()) SitePermissions.parse(file.readText()) else null
        } catch (_: IOException) {
            null
        }

    private fun save(rules: SitePermissions) {
        val file = file ?: return
        val text = rules.serialize()
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // The next change tries again.
            }
        }
    }

    companion object {
        fun permissionOf(kind: PermissionKind): SitePermission? = when (kind) {
            PermissionKind.Location -> SitePermission.Location
            PermissionKind.Camera -> SitePermission.Camera
            PermissionKind.Microphone -> SitePermission.Microphone
            PermissionKind.Autoplay -> SitePermission.Autoplay
            PermissionKind.ProtectedContent -> SitePermission.ProtectedContent
            PermissionKind.LocalNetwork -> SitePermission.LocalNetwork
            PermissionKind.CrossSiteCookies -> null
        }
    }
}

/** The app's [SitePermissionStore], for the screens that show or change it. */
val LocalSitePermissions = staticCompositionLocalOf<SitePermissionStore> { error("No SitePermissionStore") }
