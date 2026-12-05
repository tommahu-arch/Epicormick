/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineUpdateTest {
    private val old = "20261118180411"
    private val new = "20261130185826"

    private fun metadata(vararg versions: String) =
        "<metadata><versioning><versions>" + versions.joinToString("") { "<version>$it</version>" } + "</versions></versioning></metadata>"

    private class MapBacking : SettingsBacking {
        val map = HashMap<String, Any>()
        override fun getString(key: String) = map[key] as String?
        override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        override fun put(key: String, value: Boolean) { map[key] = value }
    }

    private fun checker(backing: SettingsBacking, build: String = old, now: () -> Long = { 1_000L }, fetch: () -> String) =
        EngineUpdateChecker("161.0", build, backing, CoroutineScope(Dispatchers.Unconfined), fetch, Dispatchers.Unconfined, now)

    @Test fun `the newest release is found in an unordered list`() {
        val xml = metadata("160.0.20261116130455", "161.0.$new", "161.0.$old", "99.0.20220411174855")
        assertEquals(EngineRelease(161, new), latestRelease(xml))
        assertNull(latestRelease("<html>not the list</html>"))
    }

    @Test fun `a later build or a higher major is newer`() {
        assertTrue(isNewer(EngineRelease(161, new), "161.0", old))
        assertTrue(isNewer(EngineRelease(162, old), "161.0.1", old))
        assertFalse(isNewer(EngineRelease(161, new), "161.0.1", new))
        assertFalse(isNewer(EngineRelease(160, new), "161.0", old)) // a late build of an older line
    }

    @Test fun `a newer release is reported and remembered`() {
        val backing = MapBacking()
        val c = checker(backing) { metadata("161.0.$new") }
        c.check()
        assertEquals(EngineRelease(161, new), c.state.value.newer)
        assertEquals(1_000L, c.state.value.checkedAt)
        assertEquals(EngineRelease(161, new), checker(backing) { error("offline") }.state.value.newer)
        // Once the app has been updated, the remembered release is no longer news.
        assertNull(checker(backing, build = new) { error("offline") }.state.value.newer)
    }

    @Test fun `a failed check keeps what was known and stays due`() {
        var calls = 0
        val c = checker(MapBacking()) { calls++; error("offline") }
        c.check()
        c.check()
        assertEquals(2, calls)
        assertTrue(c.state.value.failed)
        assertEquals(0L, c.state.value.checkedAt)
    }

    @Test fun `once a day unless forced`() {
        var now = 1_000L
        var calls = 0
        val c = checker(MapBacking(), now = { now }) { calls++; metadata("161.0.$old") }
        c.check()
        now += 60_000
        c.check()
        assertEquals(1, calls)
        c.check(force = true)
        now += UpdateSchedule.INTERVAL_MS
        c.check()
        assertEquals(3, calls)
        assertNull(c.state.value.newer)
    }
}
