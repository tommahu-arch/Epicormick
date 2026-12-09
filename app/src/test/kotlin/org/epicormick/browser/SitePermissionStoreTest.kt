/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import org.epicormick.browser.engine.PermissionAnswer
import org.epicormick.browser.engine.PermissionKind
import org.epicormick.browser.permissions.Setting
import org.epicormick.browser.permissions.SitePermission
import org.epicormick.browser.permissions.SitePermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SitePermissionStoreTest {
    private val site = "https://example.com"

    @Test
    fun answersFollowTheDefaultsUntilTheUserAnswers() {
        val store = SitePermissionStore(file = null)
        assertEquals(PermissionAnswer.Ask, store.answer(site, PermissionKind.Camera, private = false))
        assertEquals(PermissionAnswer.Block, store.answer(site, PermissionKind.Autoplay, private = false))
        store.remember(site, setOf(PermissionKind.Camera, PermissionKind.Microphone), allow = true, private = false)
        assertEquals(PermissionAnswer.Allow, store.answer(site, PermissionKind.Camera, private = false))
        assertEquals(PermissionAnswer.Allow, store.answer(site, PermissionKind.Microphone, private = false))
        assertTrue(store.anyAllowed(site, private = false))
        store.set(site, SitePermission.Camera, null, private = false)
        assertEquals(PermissionAnswer.Ask, store.answer(site, PermissionKind.Camera, private = false))
    }

    @Test
    fun privateAnswersStayApartAndGoWhenThePrivateTabsClose() {
        val store = SitePermissionStore(file = null)
        store.remember(site, setOf(PermissionKind.Location), allow = true, private = true)
        assertEquals(PermissionAnswer.Allow, store.answer(site, PermissionKind.Location, private = true))
        assertEquals(PermissionAnswer.Ask, store.answer(site, PermissionKind.Location, private = false))
        assertEquals(0, store.rules.value.size)
        // Private tabs follow the same defaults.
        store.setDefault(SitePermission.Location, Setting.Block)
        assertEquals(PermissionAnswer.Block, store.answer("https://other.example", PermissionKind.Location, private = true))
        store.forgetPrivate()
        assertEquals(PermissionAnswer.Block, store.answer(site, PermissionKind.Location, private = true))
        assertFalse(store.anyAllowed(site, private = true))
    }

    @Test
    fun crossSiteCookiesAreAlwaysAskedAndNeverKept() {
        val store = SitePermissionStore(file = null)
        assertEquals(PermissionAnswer.Ask, store.answer(site, PermissionKind.CrossSiteCookies, private = false))
        store.remember(site, setOf(PermissionKind.CrossSiteCookies), allow = true, private = false)
        assertEquals(SitePermissions.EMPTY, store.rules.value)
    }

    @Test
    fun savedAndReadBack() {
        val file = java.io.File.createTempFile("permissions", ".txt").apply { delete() }
        try {
            val store = SitePermissionStore(file, io = { it.run() })
            store.remember(site, setOf(PermissionKind.Location), allow = false, private = false)
            store.setDefault(SitePermission.Autoplay, Setting.Ask)
            val again = SitePermissionStore(file)
            assertEquals(PermissionAnswer.Block, again.answer(site, PermissionKind.Location, private = false))
            assertEquals(PermissionAnswer.Ask, again.answer(site, PermissionKind.Autoplay, private = false))
        } finally {
            file.delete()
        }
    }
}
