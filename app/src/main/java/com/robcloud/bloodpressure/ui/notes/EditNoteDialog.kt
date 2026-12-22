package com.robcloud.bloodpressure.ui.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.robcloud.bloodpressure.data.DEFAULT_NOTE_TIME
import com.robcloud.bloodpressure.data.NOTE_DETAILS_MAX_LENGTH
import com.robcloud.bloodpressure.data.Note
import com.robcloud.bloodpressure.data.NoteType
import com.robcloud.bloodpressure.ui.AdaptiveRow
import com.robcloud.bloodpressure.ui.showDatePickerFor
import com.robcloud.bloodpressure.ui.showTimePickerFor
import com.robcloud.bloodpressure.ui.validateTakenAt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val editNoteDateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
private val editNoteTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

/** This note with the dialog's values; only Medication Taken has a [time] that means anything. */
internal fun Note.edited(date: LocalDate, noteType: NoteType, details: String, time: LocalTime): Note = copy(
    date = date,
    noteType = noteType,
    details = details.trim(),
    time = when (noteType) {
        NoteType.MEDICATION_TAKEN -> time
        this.noteType -> this.time
        else -> DEFAULT_NOTE_TIME
    }
)

/** Error message if [note] can't be saved, else null. */
internal fun validateNote(note: Note, zone: ZoneId, now: Instant = Instant.now()): String? = when {
    // Medication Taken stands on its own (type + time say it all); the rest is free text.
    note.noteType != NoteType.MEDICATION_TAKEN ->
        if (note.details.isEmpty()) "Enter some details for the note" else null
    else -> validateTakenAt(note.date.atTime(note.time).atZone(zone).toInstant(), now)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditNoteDialog(
    note: Note,
    onDismiss: () -> Unit,
    onSave: (Note) -> Unit,
    onDelete: (Note) -> Unit
) {
    val context = LocalContext.current
    var date by rememberSaveable { mutableStateOf(note.date) }
    var time by rememberSaveable { mutableStateOf(note.time) }
    var noteType by rememberSaveable { mutableStateOf(note.noteType) }
    var details by rememberSaveable { mutableStateOf(note.details) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete note?") },
            text = { Text("This removes the note from the app and from the backup file on the next sync.") },
            confirmButton = {
                TextButton(onClick = { onDelete(note) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
        return
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Edit note", style = MaterialTheme.typography.titleLarge)

                AdaptiveRow(weights = if (noteType == NoteType.MEDICATION_TAKEN) listOf(1f, 0.8f, 0.6f) else listOf(1f, 0.6f)) {
                    OutlinedButton(
                        onClick = { showDatePickerFor(context, date) { date = it } },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            Icons.Filled.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Text(editNoteDateFormatter.format(date), maxLines = 1)
                    }
                    // Medication Taken is the one type whose time is real data (when the dose
                    // was taken), so it's the one type whose time can be corrected here.
                    if (noteType == NoteType.MEDICATION_TAKEN) {
                        OutlinedButton(
                            onClick = { showTimePickerFor(context, time.hour, time.minute) { h, m -> time = LocalTime.of(h, m) } },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text(editNoteTimeFormatter.format(time), maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = { date = LocalDate.now() },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("Today", maxLines = 1)
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = typeMenuExpanded,
                    onExpandedChange = { typeMenuExpanded = it }
                ) {
                    OutlinedTextField(
                        value = noteType.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Note type") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeMenuExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false }
                    ) {
                        NoteType.entries.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(type.label) },
                                onClick = {
                                    // Its old time is only a sort key, not when a dose was taken.
                                    if (type == NoteType.MEDICATION_TAKEN && note.noteType != type) time = nowMinute()
                                    noteType = type
                                    errorMessage = null
                                    typeMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = details,
                        onValueChange = {
                            details = it.take(NOTE_DETAILS_MAX_LENGTH)
                            errorMessage = null
                        },
                        label = { Text("Details") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "${details.length} / $NOTE_DETAILS_MAX_LENGTH",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End)
                    )
                }

                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                    // Takes the rest of its line, so Save stays at the right edge when Delete is on another.
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        TextButton(onClick = {
                            val edited = note.edited(date, noteType, details, time)
                            val error = validateNote(edited, ZoneId.systemDefault())
                            if (error != null) errorMessage = error else onSave(edited)
                        }) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}
