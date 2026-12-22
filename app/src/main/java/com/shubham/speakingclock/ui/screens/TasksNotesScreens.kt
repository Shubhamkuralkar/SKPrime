package com.shubham.speakingclock.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shubham.speakingclock.data.Note
import com.shubham.speakingclock.data.TaskItem
import com.shubham.speakingclock.tasks.TaskScheduler
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.ConfirmDialog
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.Page
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.TextDialog
import com.shubham.speakingclock.ui.TimeRow
import com.shubham.speakingclock.util.TimeUtil
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY_HEADER = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.US)

@Composable
fun TasksScreen(vm: AppViewModel) {
    val s by vm.settings.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var editing by remember { mutableStateOf<TaskItem?>(null) }
    var deleting by remember { mutableStateOf<TaskItem?>(null) }
    var editMsg by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val open = tasks.filter { !it.done }
    val done = tasks.filter { it.done }

    Page {
        Button(onClick = {
            // Default: one hour from now, on the full minute.
            val due = LocalTime.now(TimeUtil.zone()).withSecond(0).withNano(0)
            editing = TaskItem(title = "", dueMillis = LocalDate.now(TimeUtil.zone()).atTime(due).plusHours(1)
                .atZone(TimeUtil.zone()).toInstant().toEpochMilli())
        }, modifier = Modifier.fillMaxWidth()) { Text("Add task") }

        if (open.isEmpty()) Hint("No open tasks. Add one with a date and time and S-Prime will say it out loud at that moment.")
        open.groupBy { TimeUtil.zdt(it.dueMillis).toLocalDate() }.forEach { (day, items) ->
            Section(when (day) {
                LocalDate.now(TimeUtil.zone()) -> "Today"
                LocalDate.now(TimeUtil.zone()).plusDays(1) -> "Tomorrow"
                else -> DAY_HEADER.format(day)
            }) {
                items.forEach { t -> TaskRow(t, overdue = t.dueMillis < now, onEdit = { editing = t },
                    onDone = { vm.setTaskDone(t, it) }, onDelete = { deleting = t }) }
            }
        }

        if (done.isNotEmpty()) Section("Completed (${done.size})") {
            done.take(30).forEach { t -> TaskRow(t, overdue = false, onEdit = { editing = t },
                onDone = { vm.setTaskDone(t, it) }, onDelete = { deleting = t }) }
            OutlinedButton(onClick = { vm.deleteCompletedTasks() }) { Text("Delete completed") }
        }

        Section("Reminder settings") {
            SwitchRow("Speak the reminder", s.taskVoice, "A notification is always shown as well") { v ->
                vm.update(Section.NONE) { it.copy(taskVoice = v) }
            }
            ClickRow("Spoken message", "Edit") { editMsg = true }
            Hint(s.taskMessage)
            Hint("Placeholders: {name}, {task}. Reminders use exact alarms, work while the app is closed and after a reboot, " +
                "and are given only once. A reminder missed while the phone was off is shown as a notification (not spoken).")
            OutlinedButton(onClick = { vm.previewVoice(TaskScheduler.text(s, "Call the doctor")) }) { Text("Test voice") }
        }
    }

    editing?.let { t -> TaskEditor(t, onDismiss = { editing = null }) { vm.saveTask(it); editing = null } }
    deleting?.let { t ->
        ConfirmDialog("Delete task?", "\"${t.title}\" will be removed.", "Delete", onDismiss = { deleting = null }) { vm.deleteTask(t) }
    }
    if (editMsg) TextDialog("Spoken message", s.taskMessage, onDismiss = { editMsg = false }) { v ->
        vm.update(Section.NONE) { it.copy(taskMessage = v.ifBlank { it.taskMessage }) }; editMsg = false
    }
}

@Composable
private fun TaskRow(t: TaskItem, overdue: Boolean, onEdit: () -> Unit, onDone: (Boolean) -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onEdit), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = t.done, onCheckedChange = onDone)
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                textDecoration = if (t.done) TextDecoration.LineThrough else null)
            Text(TimeUtil.formatTime(t.dueMillis) + when {
                t.done -> " · done"
                t.announced -> " · reminded"
                overdue -> " · overdue"
                else -> ""
            }, style = MaterialTheme.typography.bodySmall,
                color = if (overdue && !t.done) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.note.isNotBlank()) Text(t.note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onDelete) { Text("Delete") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskEditor(initial: TaskItem, onDismiss: () -> Unit, onSave: (TaskItem) -> Unit) {
    val start = TimeUtil.zdt(initial.dueMillis)
    var title by remember { mutableStateOf(initial.title) }
    var note by remember { mutableStateOf(initial.note) }
    var date by remember { mutableStateOf(start.toLocalDate()) }
    var minute by remember { mutableStateOf(start.hour * 60 + start.minute) }
    var pickDate by remember { mutableStateOf(false) }
    val due = date.atTime(minute / 60, minute % 60).atZone(TimeUtil.zone()).toInstant().toEpochMilli()
    val past = due <= System.currentTimeMillis()

    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "New task" else "Edit task") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Task") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
                ClickRow("Date", TimeUtil.DATE.format(date)) { pickDate = true }
                TimeRow("Time", minute) { minute = it }
                if (past) Text("This time has already passed – no reminder will be spoken.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onSave(initial.copy(title = title, note = note, dueMillis = due)) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })

    if (pickDate) {
        // The date picker works in UTC midnights.
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}

@Composable
fun NotesScreen(vm: AppViewModel) {
    val notes by vm.notes.collectAsState()
    var editing by remember { mutableStateOf<Note?>(null) }
    var query by remember { mutableStateOf("") }
    val shown = if (query.isBlank()) notes else notes.filter {
        it.title.contains(query, ignoreCase = true) || it.body.contains(query, ignoreCase = true)
    }

    Page {
        Button(onClick = { editing = Note(title = "", body = "") }, modifier = Modifier.fillMaxWidth()) { Text("New note") }
        if (notes.size > 3) OutlinedTextField(query, { query = it }, label = { Text("Search notes") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        if (notes.isEmpty()) Hint("No notes yet. Notes are stored only on this phone, behind your S-Prime PIN.")
        shown.forEach { n ->
            Card(Modifier.fillMaxWidth().clickable { editing = n },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(n.title.ifBlank { n.body.lineSequence().firstOrNull().orEmpty().take(40).ifBlank { "Untitled" } },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (n.body.isNotBlank()) Text(n.body, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(TimeUtil.formatDateTime(n.updatedAt), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    editing?.let { n -> NoteEditor(n, onDismiss = { editing = null }, onSave = { vm.saveNote(it); editing = null },
        onDelete = { vm.deleteNote(n); editing = null }) }
}

@Composable
private fun NoteEditor(initial: Note, onDismiss: () -> Unit, onSave: (Note) -> Unit, onDelete: () -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var body by remember { mutableStateOf(initial.body) }
    var confirmDelete by remember { mutableStateOf(false) }
    val changed = title != initial.title || body != initial.body
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(if (changed) "Discard" else "Close") }
                    Text(if (initial.id == 0L) "New note" else "Edit note", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium)
                    if (initial.id != 0L) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
                    Button(onClick = { onSave(initial.copy(title = title, body = body)) },
                        enabled = title.isNotBlank() || body.isNotBlank()) { Text("Save") }
                }
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(body, { body = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp))
            }
        }
    }
    if (confirmDelete) ConfirmDialog("Delete note?", "This note will be permanently removed.", "Delete",
        onDismiss = { confirmDelete = false }) { onDelete() }
}
