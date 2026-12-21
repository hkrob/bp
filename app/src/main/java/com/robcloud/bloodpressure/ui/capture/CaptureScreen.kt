package com.robcloud.bloodpressure.ui.capture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingFlat
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.robcloud.bloodpressure.data.Arm
import com.robcloud.bloodpressure.data.BpCategory
import com.robcloud.bloodpressure.data.Reading
import com.robcloud.bloodpressure.data.bpCategory
import com.robcloud.bloodpressure.ocr.ScanStage
import com.robcloud.bloodpressure.ocr.newOcrPhotoUri
import com.robcloud.bloodpressure.ui.DIASTOLIC_MAX
import com.robcloud.bloodpressure.ui.EqualWidthSegmentedRow
import com.robcloud.bloodpressure.ui.Formatters
import com.robcloud.bloodpressure.ui.SYSTOLIC_MAX
import com.robcloud.bloodpressure.ui.history.categoryColor
import com.robcloud.bloodpressure.ui.isFieldComplete
import com.robcloud.bloodpressure.ui.showDatePicker
import com.robcloud.bloodpressure.ui.showTimePicker
import com.robcloud.bloodpressure.ui.theme.LocalStatusColors
import com.robcloud.bloodpressure.update.UpdateViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    onOpenHistory: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: CaptureViewModel = viewModel(),
    updateViewModel: UpdateViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val scanStage by viewModel.scanStage.collectAsState()
    val lastReading by viewModel.lastReading.collectAsState()
    val previousReading by viewModel.previousReading.collectAsState()
    val cachedRelease by updateViewModel.cachedRelease.collectAsState()
    // What was dismissed, not just that something was: a newer version, or a different backup
    // problem, still gets its banner.
    var dismissedUpdate by rememberSaveable { mutableStateOf<String?>(null) }
    var dismissedBackupBanner by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    // Bumped on each save so the Last reading card can pulse. Starts at 0 and lives with this
    // composition, so returning to the tab never replays it.
    var savePulse by remember { mutableIntStateOf(0) }
    val diastolicFocus = remember { FocusRequester() }
    val heartRateFocus = remember { FocusRequester() }

    // Holds the Uri the camera was asked to write to, between launching it and getting the
    // success/failure callback — TakePicture() doesn't hand the Uri back itself. Saveable, because
    // Android may recreate this Activity while the camera is in front of it.
    var pendingPhotoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) pendingPhotoUri?.let(viewModel::scanReading)
    }
    val pickPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(viewModel::scanReading)
    }
    // What CaptureViewModel.scanReading captured as the model name when this scan started — not
    // re-read live, so switching the active server mid-scan (About tab, another window) can't
    // make the progress row describe the wrong one (see the ViewModel for why that matters).
    val scanningModelName by viewModel.scanningModelName.collectAsState()

    // Counts up once a second while actually waiting on the model (by far the slowest, most
    // variable part), so a slow self-hosted model reads as "still working", not "stuck".
    var waitingSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(scanStage) {
        waitingSeconds = 0
        if (scanStage == ScanStage.WAITING_FOR_REPLY) {
            while (true) {
                delay(1_000)
                waitingSeconds++
            }
        }
    }

    // Flags are consumed before the snackbar shows: showSnackbar suspends until it is dismissed,
    // and leaving the tab meanwhile would otherwise replay the haptic and message on return.
    // Collected in Unit-keyed effects — an effect keyed on the flag would be cancelled, snackbar
    // and all, by the recomposition that consuming the flag triggers.
    LaunchedEffect(Unit) {
        viewModel.uiState.map { it.justSaved }.distinctUntilChanged().filter { it }.collect {
            viewModel.consumeSavedFlag()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            savePulse++
            snackbarHostState.showSnackbar("Reading saved")
        }
    }

    LaunchedEffect(Unit) {
        viewModel.uiState.map { it.savedMedication }.distinctUntilChanged().filterNotNull().collect { note ->
            viewModel.consumeSavedMedication()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            // One tap records a dose, so one tap has to be able to take it back.
            val result = snackbarHostState.showSnackbar(
                "Medication taken at ${Formatters.time(note.time)} noted",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undoMedicationTaken(note)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.uiState.map { it.scanFilled }.distinctUntilChanged().filter { it }.collect {
            viewModel.consumeScanFilledFlag()
            snackbarHostState.showSnackbar("Filled from photo — check the numbers before saving")
        }
    }

    state.crisisBp?.let { bp ->
        CrisisWarningDialog(bp = bp, onDismiss = viewModel::consumeCrisisWarning)
    }

    // Move the form's time on to now, and re-check the backup status, whenever this screen comes
    // to the foreground — on app launch/resume and on returning to this tab (adding the observer
    // while already RESUMED replays ON_RESUME). A date or time the user picked is kept: they may
    // be back-filling from a monitor's memory and only switched apps to read it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTakenAt()
                viewModel.refreshBackupStatus()
                viewModel.refreshScanAvailability()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Keep the displayed time current while the form follows the clock (saving stamps the
    // actual moment anyway; this just stops the button showing a stale minute).
    LaunchedEffect(state.takenAtEdited) {
        if (state.takenAtEdited) return@LaunchedEffect
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            viewModel.refreshTakenAt()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = "New reading",
                style = MaterialTheme.typography.headlineMedium
            )

            // Hidden until a scan server is set up (About tab) — showing a button that can only
            // ever error with "set up a scan server first" isn't worth the space on this form.
            if (state.scanAvailable) {
                ScanReadingRow(
                    scanning = scanStage != null,
                    onTakePhoto = {
                        val uri = newOcrPhotoUri(context)
                        pendingPhotoUri = uri
                        takePhotoLauncher.launch(uri)
                    },
                    onPickPhoto = {
                        pickPhotoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                )
                scanStage?.let { stage ->
                    ScanProgressRow(stage = stage, model = scanningModelName ?: "", waitingSeconds = waitingSeconds)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = state.systolic,
                    onValueChange = { value ->
                        viewModel.updateSystolic(value)
                        if (isFieldComplete(value, SYSTOLIC_MAX)) diastolicFocus.requestFocus()
                    },
                    label = { Text("Systolic") },
                    suffix = { Text("mmHg") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = state.diastolic,
                    onValueChange = { value ->
                        viewModel.updateDiastolic(value)
                        if (isFieldComplete(value, DIASTOLIC_MAX)) heartRateFocus.requestFocus()
                    },
                    label = { Text("Diastolic") },
                    suffix = { Text("mmHg") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(diastolicFocus),
                    singleLine = true
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = state.heartRate,
                    onValueChange = viewModel::updateHeartRate,
                    label = { Text("Heart rate") },
                    suffix = { Text("bpm") },
                    leadingIcon = { Icon(Icons.Filled.Favorite, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(heartRateFocus),
                    singleLine = true
                )
                EqualWidthSegmentedRow(
                    options = Arm.entries,
                    selected = state.arm,
                    label = { if (it == Arm.LEFT) "Left" else "Right" },
                    onSelect = viewModel::updateArm,
                    modifier = Modifier.weight(1f)
                )
            }

            IrregularHeartbeatCheckbox(
                checked = state.irregularHeartbeat,
                onCheckedChange = viewModel::updateIrregularHeartbeat
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showDatePicker(context, state.takenAt, viewModel::updateTakenAt) },
                    modifier = Modifier.weight(1.2f),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Filled.CalendarToday, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(Formatters.date(state.takenAt), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showTimePicker(context, state.takenAt, viewModel::updateTakenAt) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(Formatters.time(state.takenAt), maxLines = 1)
                }
                OutlinedButton(
                    onClick = viewModel::setTakenAtNow,
                    modifier = Modifier.weight(0.7f),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Now", maxLines = 1)
                }
            }

            state.errorMessage?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            Button(
                onClick = viewModel::save,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Save reading")
            }

            OutlinedButton(
                onClick = viewModel::saveMedicationTaken,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Medication, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Medication taken")
            }

            // Update banner — only visible when a newer version was found and not yet dismissed.
            cachedRelease?.versionName?.takeIf { it != dismissedUpdate }?.let { version ->
                ActionBanner(
                    message = "Version $version is available",
                    actionLabel = "View update",
                    onAction = onOpenAbout,
                    onDismiss = { dismissedUpdate = version },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            // Backup-at-risk banner — no folder, lost access, failing syncs, or on-device only.
            state.backupBanner?.takeIf { it != dismissedBackupBanner }?.let { message ->
                ActionBanner(
                    message = message,
                    actionLabel = "Open History",
                    onAction = onOpenHistory,
                    onDismiss = { dismissedBackupBanner = message },
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            }

            // Reference only — kept below the entry fields so capturing a reading never needs a scroll.
            lastReading?.let { LastReadingCard(it, previousReading, savePulse) }
        }

        SnackbarHost(hostState = snackbarHostState)
    }
}

/**
 * Scans a monitor's display with the camera, or from an existing photo, and fills in the
 * systolic/diastolic/heart rate fields from whatever it can read — a best-effort guess the user
 * still has to check, not an auto-fill they can trust blindly (see [CaptureViewModel.scanReading]).
 */
@Composable
private fun ScanReadingRow(scanning: Boolean, onTakePhoto: () -> Unit, onPickPhoto: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        OutlinedButton(onClick = onTakePhoto, enabled = !scanning, modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text("Scan reading")
        }
        OutlinedButton(onClick = onPickPhoto, enabled = !scanning) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = "Choose a photo instead")
        }
    }
}

/**
 * What [CaptureViewModel.scanReading] is doing right now, spelled out — a self-hosted model can
 * take anywhere from a couple of seconds to the better part of a minute, and the biggest risk to
 * trust in a background feature like this is it going quiet while working. [model] is shown as
 * configured (not validated here); [waitingSeconds] only counts up during [ScanStage.WAITING_FOR_REPLY].
 */
@Composable
private fun ScanProgressRow(stage: ScanStage, model: String, waitingSeconds: Int, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(
            when (stage) {
                ScanStage.PREPARING_PHOTO -> "Preparing the photo…"
                ScanStage.SENDING -> "Sending to \"$model\"…"
                ScanStage.WAITING_FOR_REPLY -> "Waiting for \"$model\"… ${waitingSeconds}s"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Shared with the edit dialog. The whole row toggles, not just the box. */
@Composable
fun IrregularHeartbeatCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(
            "Monitor showed an irregular heartbeat",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

/** A notice with a button that goes where it can be dealt with. */
@Composable
private fun ActionBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    containerColor: Color,
    contentColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Dismiss", color = contentColor) }
                TextButton(onClick = onAction) { Text(actionLabel, color = contentColor) }
            }
        }
    }
}

private val ACCENT_BAR_WIDTH = 6.dp
private const val PULSE_PEAK_ALPHA = 0.3f

@Composable
private fun LastReadingCard(reading: Reading, previous: Reading?, savePulse: Int) {
    val category = reading.bpCategory()
    val accent by animateColorAsState(categoryColor(category), label = "categoryAccent")

    // A brief wash of the category colour after a save. Animatable follows the system animation
    // scale, so with animations turned off it jumps straight back to nothing.
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(savePulse) {
        if (savePulse > 0) {
            pulse.snapTo(PULSE_PEAK_ALPHA)
            pulse.animateTo(0f, tween(durationMillis = 900))
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .drawBehind {
                    drawRect(accent.copy(alpha = pulse.value))
                    drawRect(accent, size = Size(ACCENT_BAR_WIDTH.toPx(), size.height))
                }
                .padding(start = 16.dp + ACCENT_BAR_WIDTH, top = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Last reading",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    category.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${reading.systolicMmHg}/${reading.diastolicMmHg}",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    "mmHg  ·  ${reading.heartRateBpm} bpm" + if (reading.irregularHeartbeat) " (irregular)" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            previous?.let { TrendRow(reading, it) }
            Text(
                Formatters.dateTime(reading.takenAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun TrendRow(latest: Reading, previous: Reading) {
    val sysDelta = latest.systolicMmHg - previous.systolicMmHg
    val diaDelta = latest.diastolicMmHg - previous.diastolicMmHg
    // Red for up and green for down only fits readings that are normal or high: with a low one on
    // either side, falling further isn't good news.
    val low = latest.bpCategory() == BpCategory.LOW || previous.bpCategory() == BpCategory.LOW
    val neutral = MaterialTheme.colorScheme.onPrimaryContainer
    val (icon, tint) = when {
        sysDelta > 0 -> Icons.Filled.ArrowUpward to (if (low) neutral else LocalStatusColors.current.high)
        sysDelta < 0 -> Icons.Filled.ArrowDownward to (if (low) neutral else LocalStatusColors.current.normal)
        else -> Icons.AutoMirrored.Filled.TrendingFlat to neutral
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            "${signed(sysDelta)}/${signed(diaDelta)} mmHg vs the one before",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

private fun signed(value: Int): String = if (value > 0) "+$value" else value.toString()

/**
 * Advisory shown after saving a reading in the hypertensive-crisis range (≥180 systolic or
 * ≥120 diastolic, per AHA). The reading is already saved — this never blocks data entry.
 * Custom Dialog+Surface rather than AlertDialog: see ReminderSettingsDialog for the
 * touch-unresponsive AlertDialog buttons this app hit on this device.
 */
@Composable
private fun CrisisWarningDialog(bp: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Very high reading",
                    style = MaterialTheme.typography.titleLarge,
                    color = LocalStatusColors.current.high
                )
                Text(
                    "$bp mmHg is in the hypertensive crisis range (180+ systolic or " +
                        "120+ diastolic). Rest for a few minutes and take a second reading. " +
                        "If it stays this high, or you have symptoms such as chest pain, " +
                        "shortness of breath, numbness, or vision changes, seek medical " +
                        "attention right away.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "The reading has been saved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("OK") }
                }
            }
        }
    }
}

