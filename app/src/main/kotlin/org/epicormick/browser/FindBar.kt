/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.FindResult

/**
 * Find in page: a text field, the number of matches, previous/next and close. [focusTick] changes every time
 * Ctrl+F is pressed again, to put the cursor back in the field with its text selected.
 */
@Composable
fun FindBar(tab: BrowserTab, focusTick: Int, onClose: () -> Unit, modifier: Modifier = Modifier, preset: String? = null) {
    val text = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    var result by remember { mutableStateOf<FindResult?>(null) }
    var searched by remember { mutableStateOf(false) }

    fun run(forward: Boolean) {
        val query = text.text.toString()
        if (query.isEmpty()) {
            tab.clearFind(); result = null; searched = false
        } else {
            tab.find(query, forward) { result = it; searched = true }
        }
    }

    LaunchedEffect(focusTick) {
        if (preset != null) {
            // Opened by the tab search: the words found, and no keyboard over the match.
            text.edit { replace(0, length, preset) }
        } else {
            focus.requestFocus()
            text.edit { selectAll() }
        }
    }
    LaunchedEffect(Unit) { snapshotFlow { text.text.toString() }.collect { run(true) } }
    // A page that was still loading (a tab just opened from the tab search) is searched again once loaded.
    LaunchedEffect(tab) {
        var wasLoading = false
        tab.state.collect { state ->
            if (wasLoading && !state.loading && text.text.isNotEmpty()) run(true)
            wasLoading = state.loading
        }
    }
    DisposableEffect(tab) { onDispose { tab.clearFind() } }

    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            BasicTextField(
                state = text,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = KeyboardActionHandler { run(true) },
                decorator = { inner ->
                    if (text.text.isEmpty()) Text("Find in page", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                },
                modifier = Modifier.widthIn(min = 160.dp, max = 280.dp).padding(vertical = 14.dp).focusRequester(focus),
            )
            Text(
                text = when {
                    !searched -> ""
                    result == null || result!!.total == 0 -> "No match"
                    else -> "${result!!.current} / ${result!!.total}"
                },
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            val has = (result?.total ?: 0) > 0
            IconButton(onClick = { run(false) }, enabled = has) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match") }
            IconButton(onClick = { run(true) }, enabled = has) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close find") }
        }
    }
}
