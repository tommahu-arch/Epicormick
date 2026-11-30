/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.epicormick.browser.tree.ClosedTabs
import org.epicormick.browser.tree.TabTree
import org.json.JSONException
import org.json.JSONObject

/**
 * Keeps the session in one private file (app storage, excluded from backup). Written to a temporary
 * file and renamed, so a crash mid-write leaves the previous version.
 */
class JsonSessionStorage(
    private val file: File,
    private val io: Executor = Executors.newSingleThreadExecutor(),
) : SessionStorage {

    override fun load(): StoredSession? {
        if (!file.exists()) return null
        return try {
            val root = JSONObject(file.readText())
            if (root.getInt("v") != VERSION) return null
            val tree = TabTree.parse(root.getString("tree")) ?: return null
            val tabs = root.getJSONObject("tabs")
            val infos = tree.ids.associateWith { id ->
                tabs.optJSONObject(id)?.let { TabInfo(it.optString("u"), it.optString("t")) }
                    ?: TabInfo("about:blank", "")
            }
            val closed = root.optString("closed").takeIf { it.isNotEmpty() }?.let(ClosedTabs::parse).orEmpty()
            StoredSession(
                tree, root.optString("selected"), infos, closed,
                splitFirst = root.optString("split1").takeIf { it.isNotEmpty() },
                splitSecond = root.optString("split2").takeIf { it.isNotEmpty() },
                splitRatio = root.optDouble("splitRatio", 0.5).toFloat(),
            )
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    override fun save(session: StoredSession) {
        // Build the text on the caller's thread so the background write sees a fixed snapshot.
        val tabs = JSONObject()
        for ((id, info) in session.infos) {
            tabs.put(id, JSONObject().put("u", info.url).put("t", info.title))
        }
        val text = JSONObject()
            .put("v", VERSION)
            .put("selected", session.selectedId)
            .put("tree", session.tree.serialize())
            .put("tabs", tabs)
            .put("closed", ClosedTabs.serialize(session.closed))
            .apply {
                if (session.splitFirst != null && session.splitSecond != null) {
                    put("split1", session.splitFirst).put("split2", session.splitSecond).put("splitRatio", session.splitRatio.toDouble())
                }
            }
            .toString()
        io.execute {
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
                // Nothing useful to do: the next change tries again.
            }
        }
    }

    private companion object {
        const val VERSION = 1
    }
}
