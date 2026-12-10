/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Settings > Colours: light or dark, the accent, the address bar of standard and private tabs, and a reset. */
@Composable
fun ColorSettings(settings: AppSettings, store: SettingsStore) {
    for (mode in ThemeMode.entries) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { store.setTheme(mode) },
        ) {
            RadioButton(selected = settings.theme == mode, onClick = { store.setTheme(mode) })
            Text(mode.label)
        }
    }
    // The defaults of the theme in use, before the user's colours.
    val base = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) darkColorScheme() else lightColorScheme()

    ColorChoice(
        title = "Accent",
        description = "Section titles, switches, the open bookmark folder, the uBlock shield and other highlights.",
        value = settings.accentColor,
        default = base.primary,
        offered = AppColors.ACCENTS,
        onPick = store::setAccentColor,
    )
    ColorChoice(
        title = "Address bar, standard tabs",
        description = null,
        value = settings.barColor,
        default = base.surface,
        offered = AppColors.BARS,
        onPick = store::setBarColor,
        sample = true,
    )
    ColorChoice(
        title = "Address bar, private tabs",
        description = "Tells private tabs apart at a glance.",
        value = settings.privateBarColor,
        default = base.tertiaryContainer,
        offered = AppColors.BARS,
        onPick = store::setPrivateBarColor,
        sample = true,
    )
    OutlinedButton(
        onClick = store::resetColors,
        enabled = settings.customColors,
        modifier = Modifier.padding(top = 12.dp),
    ) { Text("Restore default colours") }
    Text(
        "The accent and both address bars go back to the default colours. Light or dark stays as chosen.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One colour: "Default", the offered swatches, and "Custom…" for any #RRGGBB. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoice(
    title: String,
    description: String?,
    value: Int?,
    default: Color,
    offered: List<Int>,
    onPick: (Int?) -> Unit,
    sample: Boolean = false,
) {
    var custom by remember { mutableStateOf(false) }
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            FilterChip(selected = value == null, onClick = { onPick(null) }, label = { Text("Default") })
            for (color in offered) Swatch(color, selected = value == color, onClick = { onPick(color) })
            val other = value != null && value !in offered
            if (other) Swatch(value!!, selected = true, onClick = { custom = true })
            FilterChip(selected = false, onClick = { custom = true }, label = { Text("Custom…") })
        }
        if (sample) BarSample(value?.let(::Color) ?: default)
    }
    if (custom) {
        CustomColorDialog(
            initial = value,
            onDismiss = { custom = false },
            onPick = { custom = false; onPick(it) },
        )
    }
}

@Composable
private fun Swatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .size(36.dp)
            .border(BorderStroke(if (selected) 3.dp else 1.dp, ring), CircleShape)
            .padding(if (selected) 5.dp else 2.dp)
            .background(Color(color), CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = AppColors.format(color)
                this.selected = selected
            },
    )
}

/** A strip of address bar in [color], with text in the colour the app will put on it. */
@Composable
private fun BarSample(color: Color) {
    val argb = (0xFF shl 24) or ((color.red * 255).toInt() shl 16) or ((color.green * 255).toInt() shl 8) or (color.blue * 255).toInt()
    val text = if (AppColors.wantsDarkContent(argb)) Color(0xFF1C1B1F) else Color(0xFFF4EFF4)
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .padding(top = 8.dp)
            .fillMaxWidth(0.6f)
            .background(color, RoundedCornerShape(28.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("https://example.org", color = text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CustomColorDialog(initial: Int?, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial?.let(AppColors::format) ?: "#") }
    val color = AppColors.parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(9) },
                    label = { Text("Colour") },
                    placeholder = { Text("#9CC8B0") },
                    supportingText = { Text(if (color == null) "Six hexadecimal digits: #RRGGBB" else " ") },
                    isError = color == null && text.length > 1,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .background(color?.let(::Color) ?: Color.Transparent, CircleShape),
                )
            }
        },
        confirmButton = { TextButton(onClick = { color?.let(onPick) }, enabled = color != null) { Text("Use") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
