package com.shubham.speakingclock.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.util.TimeUtil

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun InfoRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(0.4f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            color = valueColor, textAlign = TextAlign.End)
    }
}

@Composable
fun ClickRow(title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** Preset chips plus a "Custom" chip that asks for a number of minutes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MinuteChoice(
    label: String, value: Int, presets: List<Int>, onChange: (Int) -> Unit,
    min: Int = 1, max: Int = 24 * 60, customTitle: String = "Custom (minutes)",
) {
    var custom by remember { mutableStateOf(false) }
    Text(label, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.forEach { m ->
            FilterChip(selected = value == m, onClick = { onChange(m) }, label = { Text(TimeUtil.durationLabel(m.toLong())) })
        }
        FilterChip(selected = value !in presets, onClick = { custom = true },
            label = { Text(if (value in presets) "Custom" else "Custom: ${TimeUtil.durationLabel(value.toLong())}") })
    }
    if (custom) NumberDialog(customTitle, value, min, max, onDismiss = { custom = false }) { onChange(it); custom = false }
}

@Composable
fun NumberDialog(title: String, initial: Int, min: Int, max: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    val n = text.toIntOrNull()
    val valid = n != null && n in min..max
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it.filter(Char::isDigit).take(5) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text("Between $min and $max") }, isError = !valid)
        },
        confirmButton = { TextButton(onClick = { onConfirm(n!!) }, enabled = valid) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun TextDialog(title: String, initial: String, singleLine: Boolean = false, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = singleLine, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeRow(title: String, minutes: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ClickRow(title, TimeUtil.minutesLabel(minutes)) { open = true }
    if (open) {
        val m = minutes.coerceIn(0, 24 * 60 - 1)
        val state = rememberTimePickerState(initialHour = m / 60, initialMinute = m % 60, is24Hour = false)
        AlertDialog(onDismissRequest = { open = false }, title = { Text(title) },
            text = { TimePicker(state) },
            confirmButton = { TextButton(onClick = { onChange(state.hour * 60 + state.minute); open = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } })
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String = "Confirm", onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun WarningCard(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/**
 * Editable list of phone numbers with no size limit: one row per number with Remove, plus "Add numbers"
 * (several can be pasted at once, one per line or comma-separated). With [onMakePrimary], the first row
 * is labelled primary and the others get a "Make primary" action.
 */
@Composable
fun NumberListEditor(
    numbers: List<String>,
    addTitle: String,
    emptyText: String,
    onMakePrimary: ((String) -> Unit)? = null,
    onRemove: (String) -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    if (numbers.isEmpty()) Hint(emptyText)
    numbers.forEachIndexed { i, n ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(n, style = MaterialTheme.typography.bodyLarge)
                if (onMakePrimary != null && i == 0) Text("Primary", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            if (onMakePrimary != null && i > 0) TextButton(onClick = { onMakePrimary(n) }) { Text("Make primary") }
            IconButton(onClick = { removing = n }) { Icon(Icons.Filled.Delete, "Remove $n") }
        }
    }
    OutlinedButton(onClick = { adding = true }) { Text("Add numbers") }

    if (adding) {
        var text by remember { mutableStateOf("") }
        val parsed = AppSettings.parseNumbers(text)
        val invalid = parsed.filterNot(SmsSender::isValid)
        AlertDialog(onDismissRequest = { adding = false }, title = { Text(addTitle) },
            text = {
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    isError = invalid.isNotEmpty(),
                    supportingText = {
                        Text(if (invalid.isNotEmpty()) "Not a valid number: ${invalid.joinToString()}"
                            else "One per line, with country code (e.g. +919876543210)")
                    })
            },
            confirmButton = {
                TextButton(onClick = { onAdd(parsed); adding = false }, enabled = parsed.isNotEmpty() && invalid.isEmpty()) {
                    Text(if (parsed.size > 1) "Add ${parsed.size}" else "Add")
                }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
    }
    removing?.let { n ->
        ConfirmDialog("Remove $n?", "It is removed from this list only.", "Remove",
            onDismiss = { removing = null }) { onRemove(n) }
    }
}

@Composable
fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
