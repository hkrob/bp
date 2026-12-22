package com.robcloud.bloodpressure.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.robcloud.bloodpressure.data.Arm
import com.robcloud.bloodpressure.data.DEFAULT_NOTE_TIME
import com.robcloud.bloodpressure.data.Note
import com.robcloud.bloodpressure.data.NoteType
import com.robcloud.bloodpressure.data.Reading
import com.robcloud.bloodpressure.ui.EqualWidthSegmentedRow
import com.robcloud.bloodpressure.ui.notes.EditNoteDialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.filterNotNull

private val logDateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yy HH:mm")
private val logDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yy")

private const val DATE_HEADER = "DATE     TIME  "
private const val VALUES_HEADER = "SYS/DIA  HR ARM"
private const val LONGEST_ROW = "31/12/26 23:59 260/150 220  L $IRREGULAR_MARK"

private enum class ArmFilter(val label: String) {
    ALL("All"),
    LEFT("L"),
    RIGHT("R")
}

private sealed class LogEntry(val sortInstant: Instant) {
    data class ReadingEntry(val reading: Reading) : LogEntry(reading.takenAt)
    data class NoteEntry(val note: Note) :
        LogEntry(note.date.atTime(note.time).atZone(ZoneId.systemDefault()).toInstant())
}

/**
 * Information-dense, text-only log: one fixed-width line per reading, newest first.
 * Supports its own period + arm filters, independent of the History tab's period.
 * Notes can be toggled in/out, interleaved by date; reading rows are tappable for edit/delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(viewModel: HistoryViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Deletes made here report through the shared ViewModel; show them here rather than
    // leaving them to pop up later on the History tab. Same pattern as HistoryScreen: a
    // Unit-keyed collector, so consuming the message doesn't cancel its own snackbar.
    LaunchedEffect(Unit) {
        viewModel.message.filterNotNull().collect { msg ->
            viewModel.consumeMessage()
            snackbarHostState.showUserMessage(msg, viewModel::undo)
        }
    }
    var editingReadingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var armFilter by rememberSaveable { mutableStateOf(ArmFilter.ALL) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var showMeds by rememberSaveable { mutableStateOf(true) }

    state.allReadings.find { it.id == editingReadingId }?.let { reading ->
        EditReadingDialog(
            reading = reading,
            onDismiss = { editingReadingId = null },
            onSave = { updated ->
                viewModel.updateReading(updated)
                editingReadingId = null
            },
            onDelete = { toDelete ->
                viewModel.deleteReading(toDelete)
                editingReadingId = null
            }
        )
    }

    state.allNotes.find { it.id == editingNoteId }?.let { note ->
        EditNoteDialog(
            note = note,
            onDismiss = { editingNoteId = null },
            onSave = { updated ->
                viewModel.updateNote(updated)
                editingNoteId = null
            },
            onDelete = { toDelete ->
                viewModel.deleteNote(toDelete)
                editingNoteId = null
            }
        )
    }

    val filteredReadings = remember(state.allReadings, state.allNotes, period, armFilter) {
        filterByPeriod(state.allReadings, period, state.allNotes).filter { reading ->
            when (armFilter) {
                ArmFilter.ALL -> true
                ArmFilter.LEFT -> reading.arm == Arm.LEFT
                ArmFilter.RIGHT -> reading.arm == Arm.RIGHT
            }
        }
    }
    val filteredNotes = remember(state.allNotes, period, showNotes, showMeds) {
        filterNotesByPeriod(state.allNotes, period).filter { note ->
            if (note.noteType == NoteType.MEDICATION_TAKEN) showMeds else showNotes
        }
    }
    val entries = remember(filteredReadings, filteredNotes) {
        (filteredReadings.map { LogEntry.ReadingEntry(it) } + filteredNotes.map { LogEntry.NoteEntry(it) })
            .sortedByDescending { it.sortInstant }
    }

    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // With large text a whole row no longer fits: put the date on its own line above the values,
        // rather than let the last columns break up.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val twoLines = remember(mono, density, maxWidth) {
            measurer.measure(LONGEST_ROW, mono).size.width > with(density) { (maxWidth - 24.dp).toPx() }
        }
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EqualWidthSegmentedRow(
                    options = Period.entries,
                    selected = period,
                    label = { it.shortLabel },
                    onSelect = { period = it },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SingleChoiceSegmentedButtonRow {
                    ArmFilter.entries.forEachIndexed { index, filter ->
                        SegmentedButton(
                            selected = armFilter == filter,
                            onClick = { armFilter = filter },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = ArmFilter.entries.size)
                        ) {
                            Text(filter.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Text(
                    "${filteredReadings.size} ${if (filteredReadings.size == 1) "reading" else "readings"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LabelledSwitch("Show notes", showNotes) { showNotes = it }
                LabelledSwitch("Show meds", showMeds) { showMeds = it }
            }
    
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    // Columns match LogRow: "dd/MM/yy HH:mm " then a 7-wide BP, 3-wide HR, arm.
                    if (twoLines) "$DATE_HEADER\n$VALUES_HEADER" else DATE_HEADER + VALUES_HEADER,
                    style = mono.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
    
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize()) {
                    Text(
                        if (state.allReadings.isEmpty() && state.allNotes.isEmpty()) {
                            "Nothing here yet — add a reading on the Reading tab"
                        } else {
                            "Nothing matches these filters"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                return@Column
            }
    
            LazyColumn(Modifier.fillMaxSize()) {
                items(
                    entries,
                    key = { entry ->
                        when (entry) {
                            is LogEntry.ReadingEntry -> "r-${entry.reading.id}"
                            is LogEntry.NoteEntry -> "n-${entry.note.id}"
                        }
                    }
                ) { entry ->
                    when (entry) {
                        is LogEntry.ReadingEntry ->
                            LogRow(entry.reading, mono, twoLines, onClick = { editingReadingId = entry.reading.id })
                        is LogEntry.NoteEntry ->
                            NoteLogRow(entry.note, mono, twoLines, onClick = { editingNoteId = entry.note.id })
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }
}

@Composable
private fun LabelledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** The date and time, then [values] beside it, or below it when [twoLines]. */
@Composable
private fun LogLine(
    dateTime: String,
    mono: TextStyle,
    twoLines: Boolean,
    onClick: () -> Unit,
    values: @Composable RowScope.() -> Unit
) {
    val modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 5.dp)
    if (twoLines) {
        Column(modifier) {
            Text(dateTime.trim(), style = mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(content = values)
        }
        HorizontalDivider()
    } else {
        Row(modifier) {
            Text("$dateTime ", style = mono)
            values()
        }
    }
}

@Composable
private fun LogRow(
    reading: Reading,
    mono: TextStyle,
    twoLines: Boolean,
    onClick: () -> Unit
) {
    val dateTime = logDateTimeFormatter.format(reading.takenAt.atZone(ZoneId.systemDefault()))
    val bpText = "${reading.systolicMmHg}/${reading.diastolicMmHg}"
    // On its own line the value starts under the date; in one line it lines up on the right.
    val bp = if (twoLines) bpText.padEnd(7) else bpText.padStart(7)
    val hr = reading.heartRateBpm.toString().padStart(3)
    val arm = if (reading.arm == Arm.LEFT) "L" else "R"

    LogLine(dateTime, mono, twoLines, onClick) {
        Text(bp, style = mono.copy(fontWeight = FontWeight.Medium), color = readingStatusColor(reading))
        Text(" $hr  $arm", style = mono)
        // Only on flagged rows, after the last column, so the fixed-width columns keep lining up.
        if (reading.irregularHeartbeat) {
            Text(" $IRREGULAR_MARK", style = mono, color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * Same one-line, fixed-width shape as [LogRow] — the note shares the DATE/TIME columns so it lines
 * up with readings, and is set in the muted variant colour with a `[TYPE]` tag as the only cue.
 * The content is the note's details, or the type label when there are none (e.g. Medication Taken).
 */
@Composable
private fun NoteLogRow(note: Note, mono: TextStyle, twoLines: Boolean, onClick: () -> Unit) {
    // Only Medication Taken notes carry a real clock time; for the others 00:01 is just a sort
    // key, so the time column is left blank rather than showing a time that never happened.
    val dateTime = if (note.noteType == NoteType.MEDICATION_TAKEN || note.time != DEFAULT_NOTE_TIME) {
        logDateTimeFormatter.format(note.date.atTime(note.time))
    } else {
        logDateFormatter.format(note.date) + "      "
    }
    val content = note.details.trim().ifEmpty { note.noteType.label }

    LogLine(dateTime, mono, twoLines, onClick) {
        Text(
            "[${note.noteType.abbreviation}] $content",
            style = mono.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}
