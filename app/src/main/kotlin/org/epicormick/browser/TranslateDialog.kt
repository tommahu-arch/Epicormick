/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.epicormick.browser.engine.TranslationStatus

/** Asks which language to translate from and to. [detected] is the page language the engine found, if any. */
@Composable
fun TranslateDialog(
    languages: Pair<List<Pair<String, String>>, List<Pair<String, String>>>?,
    loaded: Boolean,
    detected: String?,
    status: TranslationStatus,
    onTranslate: (from: String, to: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val deviceLang = androidx.compose.ui.platform.LocalLocale.current.platformLocale.language
    var from by remember(detected) { mutableStateOf(detected) }
    var to by remember { mutableStateOf<String?>(deviceLang) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translate this page") },
        text = {
            Column {
                when {
                    !loaded -> Text("Loading languages…")
                    languages == null -> Text("Translation is not available on this device.")
                    else -> {
                        Text(
                            if (detected == null) "The page language was not detected. Choose it:"
                            else "Detected page language: ${languages.first.firstOrNull { it.first == detected }?.second ?: detected}",
                        )
                        LanguagePicker("From", languages.first, from) { from = it }
                        LanguagePicker("To", languages.second, to) { to = it }
                        if (status == TranslationStatus.Failed) {
                            Text("The last attempt failed.", modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = languages != null && from != null && to != null && from != to,
                onClick = { onTranslate(from!!, to!!) },
            ) { Text("Translate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LanguagePicker(label: String, options: List<Pair<String, String>>, selected: String?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${options.firstOrNull { it.first == selected }?.second ?: "choose…"}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (code, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { onSelect(code); open = false })
            }
        }
    }
}
