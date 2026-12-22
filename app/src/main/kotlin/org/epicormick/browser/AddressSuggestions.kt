/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One line under the address bar: a page, and whether it is a bookmark (shown with a star). */
data class AddressSuggestion(val url: String, val title: String, val bookmark: Boolean)

/** Bookmarks and history pages that match what is being typed in the address bar. Tap one to open it. */
@Composable
fun AddressSuggestions(
    entries: List<AddressSuggestion>,
    favicons: FaviconStore,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, shadowElevation = 4.dp, modifier = modifier) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            for (entry in entries) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(entry.url) }
                        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    // Only an icon already at hand: typing must not send requests to the listed sites.
                    val icon = favicons.iconFor(entry.url)
                    if (icon != null) {
                        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp)))
                    } else {
                        Spacer(Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text((if (entry.bookmark) "\u2605 " else "") + entry.title.ifBlank { entry.url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            entry.url,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
