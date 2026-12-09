/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.content.ActivityNotFoundException
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.epicormick.browser.PromptValues.DateKind
import org.epicormick.browser.engine.BrowserTab
import org.epicormick.browser.engine.PagePrompt

/**
 * Shows what the page in [tab] asks (dialogs, lists, pickers, sign-in), one at a time. [site] names the page, so
 * its dialogs cannot pass for the app's own.
 */
@Composable
fun PagePrompts(tab: BrowserTab, site: String) {
    val prompt by tab.prompt.collectAsStateWithLifecycle()
    val current = prompt ?: return
    key(current) {
        when (current) {
            is PagePrompt.Alert -> MessageDialog(site, current.title, current.message, current.canBlock, cancel = null,
                onOk = { block -> current.ok(block) }, onDismiss = current::dismiss)
            is PagePrompt.Confirm -> MessageDialog(site, current.title, current.message, current.canBlock, cancel = { block ->
                current.answer(false, block) }, onOk = { block -> current.answer(true, block) }, onDismiss = current::dismiss)
            is PagePrompt.Text -> TextDialog(site, current)
            is PagePrompt.Auth -> AuthDialog(current)
            is PagePrompt.Choice -> ChoiceDialog(current)
            is PagePrompt.Color -> ColorDialog(current)
            is PagePrompt.DateTime -> DateTimeDialog(current)
            is PagePrompt.Files -> FilePicker(current)
            is PagePrompt.LeavePage -> YesNoDialog(
                "Leave this page?", "$site asks you to confirm. Something you entered may not be saved.",
                yes = "Leave", no = "Stay", onAnswer = current::answer, onDismiss = current::dismiss,
            )
            is PagePrompt.Resend -> YesNoDialog(
                "Send the form again?", "This page was the answer to a form. Showing it again sends the form again " +
                    "(a payment or a message could be repeated).",
                yes = "Send again", no = "Cancel", onAnswer = current::answer, onDismiss = current::dismiss,
            )
            is PagePrompt.Popup -> YesNoDialog(
                "Pop-up blocked", "$site tried to open a window on its own" +
                    (current.target.takeIf { it.isNotEmpty() && it != "about:blank" }?.let { ":\n$it" } ?: "."),
                yes = "Open it", no = "Block", onAnswer = current::answer, onDismiss = current::dismiss,
            )
            is PagePrompt.Share -> ShareSheet(current)
        }
    }
}

private fun heading(site: String, title: String) = title.ifBlank { if (site.isEmpty()) "This page says" else "$site says" }

/** The page's text: plain, selectable, and scrolling if long. */
@Composable
private fun PageText(text: String) {
    if (text.isEmpty()) return
    SelectionContainer(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { Text(text) }
}

@Composable
private fun BlockBox(canBlock: Boolean, checked: Boolean, onChange: (Boolean) -> Unit) {
    if (!canBlock) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text("Don't let this page show more dialogs", style = MaterialTheme.typography.bodyMedium)
    }
}

/** `alert()` (no [cancel]) and `confirm()`. */
@Composable
private fun MessageDialog(
    site: String,
    title: String,
    message: String,
    canBlock: Boolean,
    cancel: ((block: Boolean) -> Unit)?,
    onOk: (block: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var block by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading(site, title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageText(message)
                BlockBox(canBlock, block) { block = it }
            }
        },
        confirmButton = { TextButton(onClick = { onOk(block) }) { Text("OK") } },
        dismissButton = cancel?.let { { TextButton(onClick = { it(block) }) { Text("Cancel") } } },
    )
}

@Composable
private fun TextDialog(site: String, prompt: PagePrompt.Text) {
    var text by remember { mutableStateOf(prompt.default) }
    var block by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = { Text(heading(site, prompt.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageText(prompt.message)
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                BlockBox(prompt.canBlock, block) { block = it }
            }
        },
        confirmButton = { TextButton(onClick = { prompt.answer(text, block) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = prompt::dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AuthDialog(prompt: PagePrompt.Auth) {
    var user by remember { mutableStateOf(prompt.username) }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = { Text(if (prompt.proxy) "Sign in to the proxy" else "Sign in to ${prompt.host}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (prompt.crossOrigin) {
                    Text(
                        "A part of this page from ${prompt.host} asks for this. If you did not expect it, it may be an " +
                            "attempt to steal your password.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (prompt.failed) Text("The last attempt was refused.", color = MaterialTheme.colorScheme.error)
                PageText(prompt.message)
                if (!prompt.passwordOnly) {
                    OutlinedTextField(
                        value = user, onValueChange = { user = it }, label = { Text("User name") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { prompt.answer(user, password) }) { Text("Sign in") } },
        dismissButton = { TextButton(onClick = prompt::dismiss) { Text("Cancel") } },
    )
}

/** A `<select>`: tap an option (single), or tick options then OK (multiple). Groups are headings. */
@Composable
private fun ChoiceDialog(prompt: PagePrompt.Choice) {
    // Flattened: (item, depth) with groups as headings.
    val rows = remember(prompt) {
        buildList {
            fun add(items: List<PagePrompt.Choice.Item>, depth: Int) {
                for (item in items) {
                    add(item to depth)
                    if (item.children.isNotEmpty()) add(item.children, depth + 1)
                }
            }
            add(prompt.items, 0)
        }
    }
    val picked = remember(prompt) {
        mutableStateListOf<String>().apply { addAll(rows.map { it.first }.filter { it.selected && it.children.isEmpty() }.map { it.id }) }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = rows.indexOfFirst { it.first.selected }.coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = prompt.title.takeIf { it.isNotBlank() }?.let { { Text(it) } },
        text = {
            LazyColumn(state = list, modifier = Modifier.heightIn(max = 480.dp)) {
                items(rows.size) { index ->
                    val (item, depth) = rows[index]
                    val indent = Modifier.padding(start = (depth * 16).dp)
                    when {
                        item.separator -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        item.children.isNotEmpty() -> Text(
                            item.label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
                            modifier = indent.padding(vertical = 8.dp),
                        )
                        else -> {
                            val selected = item.id in picked
                            fun toggle() {
                                if (!prompt.multiple) prompt.answer(listOf(item.id))
                                else if (selected) picked.remove(item.id) else picked.add(item.id)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = indent.fillMaxWidth().clickable(enabled = item.enabled) { toggle() },
                            ) {
                                if (prompt.multiple) {
                                    Checkbox(checked = selected, onCheckedChange = { toggle() }, enabled = item.enabled)
                                } else {
                                    RadioButton(selected = selected, onClick = { toggle() }, enabled = item.enabled)
                                }
                                Text(
                                    item.label,
                                    color = if (item.enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (prompt.multiple) TextButton(onClick = { prompt.answer(picked.toList()) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = prompt::dismiss) { Text("Cancel") } },
    )
}

private val PALETTE = listOf(
    "#000000", "#5f6368", "#9aa0a6", "#ffffff", "#d93025", "#e8710a", "#f9ab00", "#1e8e3e",
    "#12b5cb", "#1a73e8", "#4b2bd6", "#a142f4", "#e52592", "#795548", "#8bc34a", "#00bcd4",
)

private fun parseColor(hex: String): Color? =
    hex.trim().removePrefix("#").takeIf { it.length == 6 && it.all { c -> c in "0123456789abcdefABCDEF" } }
        ?.let { Color(0xFF000000 or it.toLong(16)) }

private fun hexOf(color: Color) = "#%06x".format(color.toArgb() and 0xFFFFFF)

@Composable
private fun ColorDialog(prompt: PagePrompt.Color) {
    var text by remember { mutableStateOf(prompt.value.lowercase()) }
    val color = parseColor(text)
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = { Text(prompt.title.ifBlank { "Pick a colour" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (hex in (prompt.suggested + PALETTE).map { it.lowercase() }.distinct()) {
                        val swatch = parseColor(hex) ?: continue
                        val chosen = color != null && hexOf(color) == hexOf(swatch)
                        Spacer(
                            Modifier.size(36.dp).background(swatch, CircleShape)
                                .border(if (chosen) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable { text = hexOf(swatch) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spacer(Modifier.size(36.dp).background(color ?: Color.Transparent, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Hex") },
                        isError = color == null, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = color != null, onClick = { color?.let { prompt.answer(hexOf(it)) } }) { Text("OK") } },
        dismissButton = { TextButton(onClick = prompt::dismiss) { Text("Cancel") } },
    )
}

private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun utcDay(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** Date (then time, for date and time), month, week and time inputs. "Clear" empties the field. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateTimeDialog(prompt: PagePrompt.DateTime) {
    val dateKind = when (prompt.kind) {
        PagePrompt.DateTime.Kind.DATE -> DateKind.DATE
        PagePrompt.DateTime.Kind.MONTH -> DateKind.MONTH
        PagePrompt.DateTime.Kind.WEEK -> DateKind.WEEK
        PagePrompt.DateTime.Kind.DATE_TIME -> DateKind.DATE_TIME
        PagePrompt.DateTime.Kind.TIME -> null
    }
    var day by remember { mutableStateOf<LocalDate?>(null) } // picked, for date and time: now the time
    if (dateKind != null && day == null) {
        val initial = PromptValues.day(dateKind, prompt.value)
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial?.utcMillis(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    PromptValues.allowed(dateKind, utcDay(utcTimeMillis), prompt.min, prompt.max)
            },
        )
        DatePickerDialog(
            onDismissRequest = prompt::dismiss,
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    val picked = utcDay(state.selectedDateMillis ?: return@TextButton)
                    if (dateKind == DateKind.DATE_TIME) day = picked else prompt.answer(PromptValues.format(dateKind, picked))
                }) { Text(if (dateKind == DateKind.DATE_TIME) "Next" else "OK") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { prompt.answer("") }) { Text("Clear") }
                    TextButton(onClick = prompt::dismiss) { Text("Cancel") }
                }
            },
        ) {
            val label = when (dateKind) {
                DateKind.MONTH -> "Pick any day of the month"
                DateKind.WEEK -> "Pick any day of the week"
                else -> null
            }
            label?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) }
            DatePicker(state = state)
        }
        return
    }
    val initial = PromptValues.time(prompt.value) ?: LocalTime.now().withSecond(0).withNano(0)
    val context = LocalContext.current
    val state = rememberTimePickerState(initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = prompt::dismiss,
        title = { Text(prompt.title.ifBlank { "Time" }) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = {
                val time = LocalTime.of(state.hour, state.minute)
                val picked = day
                prompt.answer(if (picked != null) PromptValues.format(DateKind.DATE_TIME, picked, time) else PromptValues.formatTime(time))
            }) { Text("OK") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { prompt.answer("") }) { Text("Clear") }
                TextButton(onClick = prompt::dismiss) { Text("Cancel") }
            }
        },
    )
}

/** Opens Android's file picker straight away; nothing picked cancels the page's request. */
@Composable
private fun FilePicker(prompt: PagePrompt.Files) {
    val context = LocalContext.current
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        prompt.answer(context, listOfNotNull(uri))
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        prompt.answer(context, uris)
    }
    LaunchedEffect(prompt) {
        val types = prompt.types.mapNotNull { type ->
            if (type.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1).lowercase()) else type
        }.distinct().ifEmpty { listOf("*/*") }.toTypedArray()
        try {
            if (prompt.multiple) many.launch(types) else one.launch(types)
        } catch (_: ActivityNotFoundException) {
            prompt.dismiss()
        }
    }
}

@Composable
private fun YesNoDialog(title: String, message: String, yes: String, no: String, onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { PageText(message) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(yes) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(no) } },
    )
}

/** `navigator.share()`: Android's share sheet, with the page's text and address. */
@Composable
private fun ShareSheet(prompt: PagePrompt.Share) {
    val context = LocalContext.current
    LaunchedEffect(prompt) {
        val text = listOf(prompt.text, prompt.url).filter { it.isNotBlank() }.joinToString("\n")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .apply { if (prompt.title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, prompt.title) }
        try {
            context.startActivity(Intent.createChooser(send, null))
            prompt.answer(true)
        } catch (_: ActivityNotFoundException) {
            prompt.answer(false)
        }
    }
}
