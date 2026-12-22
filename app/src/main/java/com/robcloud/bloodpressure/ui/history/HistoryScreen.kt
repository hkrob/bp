package com.robcloud.bloodpressure.ui.history

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.robcloud.bloodpressure.data.Averages
import com.robcloud.bloodpressure.data.Reading
import com.robcloud.bloodpressure.data.averageOf
import com.robcloud.bloodpressure.data.groupIntoSittings
import com.robcloud.bloodpressure.data.timeOfDayAverages
import com.robcloud.bloodpressure.ui.EqualWidthSegmentedRow
import com.robcloud.bloodpressure.ui.Formatters
import com.robcloud.bloodpressure.ui.theme.LocalStatusColors
import java.time.ZoneId
import kotlinx.coroutines.flow.filterNotNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(viewModel: HistoryViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val pendingReportShare by viewModel.pendingReportShare.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    // The id, not the reading: it survives rotation, and the reading is looked up when needed.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportDialogOpen by rememberSaveable { mutableStateOf(false) }

    // Registered through Compose rather than bridged via the Activity, so a result that arrives
    // after the Activity was recreated (rotation, dark-mode switch) still reaches the ViewModel.
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importCsv)
    }
    val backupFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::setBackupFolder)
    }
    val pickBackupFolder = { backupFolderLauncher.launch(null) }

    // Consume before showing: the snackbar suspends until dismissed, and leaving the tab
    // meanwhile would otherwise replay the message on the next visit. Collected in one
    // Unit-keyed effect — an effect keyed on the message would be cancelled (snackbar and
    // all) by the very recomposition that consuming it triggers.
    LaunchedEffect(Unit) {
        viewModel.message.filterNotNull().collect { msg ->
            viewModel.consumeMessage()
            snackbarHostState.showUserMessage(msg, viewModel::undo)
        }
    }

    LaunchedEffect(pendingReportShare) {
        pendingReportShare?.let { uri ->
            viewModel.consumeReportShare()
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Blood Pressure Report")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(share, "Share report"))
        }
    }

    if (exportDialogOpen) {
        ExportCsvDialog(
            defaultFileName = "bloodPressureReadings",
            onDismiss = { exportDialogOpen = false },
            onExport = { folderUri, fileName ->
                exportDialogOpen = false
                viewModel.exportCsvTo(folderUri, fileName)
            }
        )
    }

    state.allReadings.find { it.id == editingId }?.let { reading ->
        EditReadingDialog(
            reading = reading,
            onDismiss = { editingId = null },
            onSave = { updated ->
                viewModel.updateReading(updated)
                editingId = null
            },
            onDelete = { toDelete ->
                viewModel.deleteReading(toDelete)
                editingId = null
            }
        )
    }

    Box(Modifier.fillMaxSize()) {
        // One scrolling list, summary first: with a fixed summary above the table, landscape or
        // a large font left the table no height at all.
        ReadingsTable(
            readings = state.readings,
            onRowClick = { editingId = it.id },
            modifier = Modifier.fillMaxSize(),
            header = {
                Column {
                    Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // Pulled out by the text button's own padding, to line up with the text below.
                        Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
                            FlowRow(Modifier.weight(1f)) {
                                SyncButton(
                                    state,
                                    onClick = {
                                        if (!state.backup.configured || state.backup.needsRelink) {
                                            pickBackupFolder()
                                        } else {
                                            viewModel.syncNow()
                                        }
                                    }
                                )
                                if (state.backup.configured && !state.backup.needsRelink && !state.syncing) {
                                    TextButton(onClick = pickBackupFolder) { Text("Change folder") }
                                }
                            }
                            IconButton(onClick = { viewModel.generateReport() }) {
                                Icon(Icons.Filled.PictureAsPdf, contentDescription = "Share PDF report")
                            }
                            CsvMenu(
                                onImport = { importLauncher.launch(arrayOf("*/*")) },
                                onExport = { exportDialogOpen = true }
                            )
                        }

                        SyncStatusLine(state)

                        EqualWidthSegmentedRow(
                            options = Period.entries,
                            selected = state.period,
                            label = { it.shortLabel },
                            onSelect = viewModel::selectPeriod
                        )

                        PeriodStatsRow(state.readings)

                        ReadingsChart(state.readings)
                    }
                    HorizontalDivider()
                }
            }
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }
}

/** In words: as bare up and down arrows it was a guess which was the import and which the export. */
@Composable
private fun CsvMenu(onImport: () -> Unit, onExport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Import or export")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Import CSV") }, onClick = { open = false; onImport() })
            DropdownMenuItem(text = { Text("Export CSV") }, onClick = { open = false; onExport() })
        }
    }
}

/**
 * Shows [msg], with an Undo action when it has one. The duration is explicit: with an action
 * label Material 3 defaults to Indefinite, which would leave the snackbar up for good and hold
 * back every later message queued behind it.
 */
internal suspend fun SnackbarHostState.showUserMessage(msg: UserMessage, onUndo: (Undo) -> Unit) {
    val undo = msg.undo
    if (undo == null) {
        showSnackbar(msg.text)
        return
    }
    val result = showSnackbar(msg.text, actionLabel = "Undo", duration = SnackbarDuration.Long)
    if (result == SnackbarResult.ActionPerformed) onUndo(undo)
}

/**
 * Period-average summary for the readings currently shown on the chart, with the average's
 * AHA category so the user gets an at-a-glance verdict, not just numbers.
 */
@Composable
private fun PeriodStatsRow(readings: List<Reading>) {
    val avg = remember(readings) { averageOf(readings) } ?: return
    val sittingCount = remember(readings) { groupIntoSittings(readings).size }
    val split = remember(readings) { timeOfDayAverages(readings, ZoneId.systemDefault()) }
    val irregularCount = remember(readings) { readings.count { it.irregularHeartbeat } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Flows, so with large text the category moves to its own line instead of squeezing the numbers.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Average", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), itemVerticalAlignment = Alignment.Bottom) {
                    Text(
                        "${avg.systolic}/${avg.diastolic}",
                        style = MaterialTheme.typography.titleMedium,
                        color = categoryColor(avg.category)
                    )
                    Text(
                        "mmHg · ${avg.heartRate} bpm",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                avg.category.label,
                style = MaterialTheme.typography.labelLarge,
                color = categoryColor(avg.category)
            )
        }

        // Only worth a line when the two differ: with one reading per sitting it says nothing new.
        if (sittingCount < readings.size) {
            StatsNote("${readings.size} readings in $sittingCount sittings (readings up to 10 minutes apart count as one)")
        }

        // Home-monitoring advice compares morning and evening; a window with no readings is left out.
        if (split.morning != null && split.evening != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TimeOfDayAverage("Morning (before 12:00)", split.morning, Modifier.weight(1f))
                TimeOfDayAverage("Afternoon & evening", split.evening, Modifier.weight(1f))
            }
        }

        if (irregularCount > 0) {
            StatsNote(
                "Irregular heartbeat flagged on $irregularCount of ${readings.size} readings ($IRREGULAR_MARK in the list)",
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun TimeOfDayAverage(label: String, avg: Averages, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.Bottom) {
            Text(
                "${avg.systolic}/${avg.diastolic}",
                style = MaterialTheme.typography.titleSmall,
                color = categoryColor(avg.category)
            )
            Text(
                "${avg.heartRate} bpm",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatsNote(pluralize(avg.count, "reading"))
    }
}

@Composable
private fun StatsNote(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
private fun SyncButton(state: HistoryUiState, onClick: () -> Unit) {
    if (state.syncing) {
        CircularProgressIndicator(modifier = Modifier.padding(8.dp))
    } else {
        TextButton(onClick = onClick) {
            Text(
                when {
                    !state.backup.configured -> "Set backup"
                    state.backup.needsRelink -> "Re-link"
                    else -> "Sync now"
                }
            )
        }
    }
}

@Composable
private fun SyncStatusLine(state: HistoryUiState, modifier: Modifier = Modifier) {
    val backup = state.backup
    val readingWord = if (state.totalReadingsCount == 1) "reading" else "readings"
    val text = when {
        !backup.configured ->
            "No backup folder chosen yet · ${state.totalReadingsCount} $readingWord saved locally"
        backup.needsRelink ->
            "Lost access to \"${backup.folderName}\" (for example after moving to a new phone) · tap Re-link and choose it again"
        backup.lastError != null && !state.syncing -> {
            val lastGood = backup.lastSyncedAt?.let { " · last good sync ${Formatters.dateTime(it)}" }.orEmpty()
            "Sync failed: ${backup.lastError}$lastGood"
        }
        backup.lastSyncedAt != null -> {
            val staleNote = if (state.isBackupStale) " · tap Sync now, it's been a while" else ""
            "Backed up to \"${backup.folderName}\" · last synced ${Formatters.dateTime(backup.lastSyncedAt)}$staleNote"
        }
        else -> "Backup folder: \"${backup.folderName}\" · not yet synced"
    }
    val color = when {
        backup.needsRelink || (backup.lastError != null && !state.syncing) -> MaterialTheme.colorScheme.error
        state.isBackupStale -> LocalStatusColors.current.elevated
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color, modifier = modifier)
}
