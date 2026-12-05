/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

import android.app.Activity
import android.view.MenuItem
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession

private const val ACTION_SEARCH = "org.epicormick.browser.SEARCH_SELECTION"

/** GeckoView's text selection menu (cut, copy, paste...) with "Search in new tab" added after Copy. */
internal class SearchSelectionDelegate(
    activity: Activity,
    private val onSearch: () -> ((String) -> Unit)?,
) : BasicSelectionActionDelegate(activity) {
    override fun getAllActions(): Array<String> {
        val actions = super.getAllActions().toMutableList()
        actions.add(actions.indexOf(GeckoSession.SelectionActionDelegate.ACTION_COPY) + 1, ACTION_SEARCH)
        return actions.toTypedArray()
    }

    override fun isActionAvailable(id: String): Boolean {
        if (id != ACTION_SEARCH) return super.isActionAvailable(id)
        val selection = mSelection ?: return false
        // Text that may not be copied (a password field) is not sent to a search engine either.
        return onSearch() != null && selection.text.isNotBlank() &&
            selection.isActionAvailable(GeckoSession.SelectionActionDelegate.ACTION_COPY)
    }

    override fun prepareAction(id: String, item: MenuItem) {
        if (id != ACTION_SEARCH) return super.prepareAction(id, item)
        item.title = "Search in new tab"
    }

    override fun performAction(id: String, item: MenuItem): Boolean {
        if (id != ACTION_SEARCH) return super.performAction(id, item)
        val text = mSelection?.text ?: return false
        clearSelection()
        onSearch()?.invoke(text)
        return true
    }
}
