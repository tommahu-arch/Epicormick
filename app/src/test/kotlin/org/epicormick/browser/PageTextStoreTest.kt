/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.nio.file.Files
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Holds file work until [runAll], so the test decides when the disk answers. */
private class QueueDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { queue += block }
    fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
}

class PageTextStoreTest {
    private val file: File = Files.createTempFile("page-texts", ".txt").toFile().also { it.delete(); it.deleteOnExit() }
    private val main = CoroutineScope(Dispatchers.Unconfined)
    private var now = 1000L
    private fun store(enabled: Boolean = true, io: CoroutineDispatcher = Dispatchers.Unconfined) =
        PageTextStore(file, main, enabled, io = io, saveDelayMs = 1_000_000, clock = { now })

    @Test fun `text is kept across a restart, and closed tabs lose theirs`() {
        val s = store()
        s.put("a", "https://a.example/", "Dormant buds")
        s.put("b", "https://b.example/", "Water sprouts")
        s.flush()
        val again = store()
        assertEquals("Dormant buds", again.texts.value["a"]?.text)
        again.retain(setOf("b"))
        assertNull(again.texts.value["a"])
        again.flush()
        assertNull(store().texts.value["a"])
    }

    @Test fun `changes made while the file is read are applied to what was read`() {
        store().apply { put("old", "https://o.example/", "from disk"); put("closed", "https://c.example/", "gone soon"); flush() }
        val io = QueueDispatcher()
        val s = store(io = io)
        s.put("new", "https://n.example/", "arrived early")
        s.retain(setOf("old", "new"))
        io.runAll() // the file is read now
        io.runAll() // and saved with the changes
        assertEquals(setOf("old", "new"), listOf("old", "new", "closed").filter { s.texts.value[it] != null }.toSet())
        assertNull(store().texts.value["closed"])
    }

    @Test fun `clearing since a time keeps older text`() {
        val s = store()
        s.put("a", "u", "older")
        now = 5000
        s.put("b", "u", "newer")
        s.clearSince(3000)
        assertEquals("older", s.texts.value["a"]?.text)
        assertNull(s.texts.value["b"])
        s.clearSince(0)
        assertEquals(0, s.texts.value.size)
    }

    @Test fun `turned off, nothing is kept and the file goes`() {
        store().apply { put("a", "u", "kept"); flush() }
        assertTrue(file.exists())
        val s = store()
        s.setEnabled(false)
        assertFalse(file.exists())
        assertEquals(0, s.texts.value.size)
        s.put("b", "u", "ignored")
        assertEquals(0, s.texts.value.size)
        // Off at start: the file is deleted without being read.
        store().apply { setEnabled(true); put("c", "u", "again"); flush() }
        assertTrue(file.exists())
        store(enabled = false)
        assertFalse(file.exists())
    }
}
