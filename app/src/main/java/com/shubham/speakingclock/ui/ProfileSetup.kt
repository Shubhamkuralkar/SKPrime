package com.shubham.speakingclock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shubham.speakingclock.util.TimeUtil
import java.time.Instant
import java.time.ZoneOffset

/**
 * First-run (and editable) profile: first name, surname and date of birth. The name personalises
 * every announcement; the date of birth drives the birthday greeting. DOB is optional.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSetup(
    initialFirst: String = "", initialSurname: String = "", initialDob: Long = 0L,
    title: String = "Welcome to S-Prime", onSkip: (() -> Unit)? = null,
    onDone: (first: String, surname: String, dobMillis: Long) -> Unit,
) {
    var first by remember { mutableStateOf(initialFirst) }
    var surname by remember { mutableStateOf(initialSurname) }
    var dob by remember { mutableLongStateOf(initialDob) }
    var pickDate by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Tell S-Prime your name so greetings and reminders are personal. Your date of birth is used only for an " +
            "on-device birthday greeting — it is never shared.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(first, { first = it }, label = { Text("First name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(surname, { surname = it }, label = { Text("Surname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (dob > 0L) "Date of birth: ${TimeUtil.formatDate(dob)}" else "Set date of birth (optional)")
        }
        if (dob > 0L) TextButton(onClick = { dob = 0L }) { Text("Clear date of birth") }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onDone(first, surname, dob) }, enabled = first.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Save")
        }
        if (onSkip != null) TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) { Text("Skip for now") }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = if (dob > 0L) dob else null,
            selectableDates = object : SelectableDates {
                override fun isSelectableYear(year: Int) = year in 1900..TimeUtil.zdt(System.currentTimeMillis()).year
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            })
        DatePickerDialog(onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    // The picker works in UTC midnights; store the same calendar day in the local zone.
                    state.selectedDateMillis?.let { utc ->
                        val d = Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()
                        dob = d.atStartOfDay(TimeUtil.zone()).toInstant().toEpochMilli()
                    }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}
