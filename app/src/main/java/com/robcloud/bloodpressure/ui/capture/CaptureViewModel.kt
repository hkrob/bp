package com.robcloud.bloodpressure.ui.capture

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.robcloud.bloodpressure.BloodPressureApp
import com.robcloud.bloodpressure.backup.BackupSyncWorker
import com.robcloud.bloodpressure.backup.backupBannerMessage
import com.robcloud.bloodpressure.backup.status
import com.robcloud.bloodpressure.data.Arm
import com.robcloud.bloodpressure.data.BpCategory
import com.robcloud.bloodpressure.data.Note
import com.robcloud.bloodpressure.data.NoteType
import com.robcloud.bloodpressure.data.Reading
import com.robcloud.bloodpressure.data.recoveringFromBadRows
import com.robcloud.bloodpressure.ocr.ReadingOcrResult
import com.robcloud.bloodpressure.ocr.ScanStage
import com.robcloud.bloodpressure.ocr.VisionServerNotConfiguredException
import com.robcloud.bloodpressure.ocr.VisionServerStore
import com.robcloud.bloodpressure.ocr.discardOcrPhoto
import com.robcloud.bloodpressure.ocr.scanReadingPhoto
import com.robcloud.bloodpressure.ui.validateReading
import com.robcloud.bloodpressure.ui.validateTakenAt
import com.robcloud.bloodpressure.widget.LastReadingWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The crisis advisory says "act now", which only fits a reading taken about now, not a back-dated one. */
private val CRISIS_ADVICE_WINDOW: Duration = Duration.ofHours(1)

data class CaptureUiState(
    val systolic: String = "",
    val diastolic: String = "",
    val heartRate: String = "",
    val arm: Arm = Arm.LEFT,
    val irregularHeartbeat: Boolean = false,
    val takenAt: Instant = Instant.now(),
    /** True once the user picks a date or time; until then the form follows the clock. */
    val takenAtEdited: Boolean = false,
    val errorMessage: String? = null,
    val justSaved: Boolean = false,
    val savedMedication: Note? = null,
    /** Whether a scan server is configured — the screen hides the scan buttons until it is. */
    val scanAvailable: Boolean = false,
    /** One-shot: a scan just filled in one or more fields, which the screen should call out. */
    val scanFilled: Boolean = false,
    /** "sys/dia" of a just-saved reading in the hypertensive-crisis range, for the advisory dialog. */
    val crisisBp: String? = null,
    /** Backup problem to warn about, if any (see [backupBannerMessage]). */
    val backupBanner: String? = null
)

/** Clears the entry for the next reading (the irregular-heartbeat flag too); keeps the arm and backup status. */
internal fun CaptureUiState.afterSave(crisisBp: String?, now: Instant): CaptureUiState = copy(
    systolic = "",
    diastolic = "",
    heartRate = "",
    irregularHeartbeat = false,
    takenAt = now,
    takenAtEdited = false,
    errorMessage = null,
    justSaved = true,
    crisisBp = crisisBp
)

/** The time to record: the picked one, or the moment of saving when nothing was picked. */
internal fun CaptureUiState.effectiveTakenAt(now: Instant): Instant = if (takenAtEdited) takenAt else now

private const val KEY_SYSTOLIC = "systolic"
private const val KEY_DIASTOLIC = "diastolic"
private const val KEY_HEART_RATE = "heart_rate"
private const val KEY_IRREGULAR = "irregular_heartbeat"
private const val KEY_TAKEN_AT = "taken_at_millis"

/**
 * The half-typed entry, as plain values for [SavedStateHandle]. Android may kill the app while
 * it is in the background (checking the monitor, answering a call); this is what brings the
 * numbers back. A time that wasn't picked isn't saved, since it should follow the clock anyway.
 */
internal fun CaptureUiState.toSavedEntry(): Map<String, Any?> = mapOf(
    KEY_SYSTOLIC to systolic,
    KEY_DIASTOLIC to diastolic,
    KEY_HEART_RATE to heartRate,
    KEY_IRREGULAR to irregularHeartbeat,
    KEY_TAKEN_AT to if (takenAtEdited) takenAt.toEpochMilli() else null
)

internal fun CaptureUiState.withSavedEntry(saved: (String) -> Any?): CaptureUiState {
    val pickedMillis = saved(KEY_TAKEN_AT) as? Long
    return copy(
        systolic = saved(KEY_SYSTOLIC) as? String ?: systolic,
        diastolic = saved(KEY_DIASTOLIC) as? String ?: diastolic,
        heartRate = saved(KEY_HEART_RATE) as? String ?: heartRate,
        irregularHeartbeat = saved(KEY_IRREGULAR) as? Boolean ?: irregularHeartbeat,
        takenAt = pickedMillis?.let(Instant::ofEpochMilli) ?: takenAt,
        takenAtEdited = pickedMillis != null || takenAtEdited
    )
}

class CaptureViewModel(
    application: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(application) {
    private val app = application as BloodPressureApp
    private val dao = app.database.readingDao()
    private val noteDao = app.database.noteDao()
    private val prefs = CapturePrefsStore(application)

    private val _uiState = MutableStateFlow(
        CaptureUiState(arm = prefs.lastArm()).withSavedEntry { savedState[it] }
    )
    val uiState: StateFlow<CaptureUiState> = _uiState.asStateFlow()

    // Guards against a double tap inserting the same reading twice while the first insert runs.
    private var savingReading = false
    private var savingMedication = false
    private var scanningReading = false

    init {
        refreshBackupStatus()
        refreshScanAvailability()
    }

    // Separate from CaptureUiState/SavedStateHandle: this changes rapidly, is reported from
    // scanReadingPhoto's background thread (see scanReading below), and a scan interrupted by
    // process death should just be abandoned on restart, not resumed — so it has no business
    // going through update()'s SavedStateHandle write on every change.
    private val _scanStage = MutableStateFlow<ScanStage?>(null)
    val scanStage: StateFlow<ScanStage?> = _scanStage.asStateFlow()

    // Resolved once, when the scan starts — not read live from the store while displayed. The
    // active profile can change (in About, on another tab) while a scan is still waiting on the
    // one that was active when it started; showing whichever is active *now* would describe the
    // wrong server entirely, up to and including showing success/failure against the new one's
    // name for a request that was actually made — and answered — by the old one.
    private val _scanningModelName = MutableStateFlow<String?>(null)
    val scanningModelName: StateFlow<String?> = _scanningModelName.asStateFlow()

    // Room's enum converters throw on a row this build doesn't recognise, which would otherwise
    // crash the app on this, the default tab, the moment it queries the latest reading(s) — see
    // recoveringFromBadRows. No user-facing message here: this screen has no snackbar, and the
    // same bad row also fails HistoryViewModel's uiState, which does tell the user about it on
    // the History/Log tabs.
    val lastReading: StateFlow<Reading?> = dao.observeLatest()
        .recoveringFromBadRows(null) { }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The reading before the latest one, if any — used to show a trend vs. last time. */
    val previousReading: StateFlow<Reading?> = dao.observeLatestTwo()
        .recoveringFromBadRows(emptyList()) { }
        .map { it.getOrNull(1) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun updateSystolic(value: String) = update { it.copy(systolic = value.filterDigits(3), errorMessage = null) }
    fun updateDiastolic(value: String) = update { it.copy(diastolic = value.filterDigits(3), errorMessage = null) }
    fun updateHeartRate(value: String) = update { it.copy(heartRate = value.filterDigits(3), errorMessage = null) }

    fun updateIrregularHeartbeat(value: Boolean) = update { it.copy(irregularHeartbeat = value) }

    fun updateArm(arm: Arm) {
        prefs.setLastArm(arm)
        update { it.copy(arm = arm) }
    }

    fun updateTakenAt(instant: Instant) = update { it.copy(takenAt = instant, takenAtEdited = true, errorMessage = null) }
    fun setTakenAtNow() = update { it.copy(takenAt = Instant.now(), takenAtEdited = false, errorMessage = null) }

    /** Moves the displayed time on to now — unless the user picked one, which is never overwritten. */
    fun refreshTakenAt() = update { if (it.takenAtEdited) it else it.copy(takenAt = Instant.now()) }

    fun refreshBackupStatus() {
        viewModelScope.launch {
            val banner = withContext(Dispatchers.IO) {
                backupBannerMessage(app.backupFolderStore.status(), Instant.now())
            }
            update { it.copy(backupBanner = banner) }
        }
    }

    /** Call whenever the scan server setting might have changed (e.g. returning from About). */
    fun refreshScanAvailability() {
        update { it.copy(scanAvailable = VisionServerStore(app).config() != null) }
    }

    fun save() {
        if (savingReading) return
        val state = _uiState.value
        val systolic = state.systolic.toIntOrNull()
        val diastolic = state.diastolic.toIntOrNull()
        val heartRate = state.heartRate.toIntOrNull()
        val now = Instant.now()
        val takenAt = state.effectiveTakenAt(now)

        val error = validateReading(systolic, diastolic, heartRate) ?: validateTakenAt(takenAt, now)
        if (error != null) {
            update { it.copy(errorMessage = error) }
            return
        }

        savingReading = true
        viewModelScope.launch {
            try {
                dao.insert(
                    Reading(
                        systolicMmHg = systolic!!,
                        diastolicMmHg = diastolic!!,
                        heartRateBpm = heartRate!!,
                        arm = state.arm,
                        takenAt = takenAt,
                        irregularHeartbeat = state.irregularHeartbeat
                    )
                )
                BackupSyncWorker.enqueue(app)
                LastReadingWidgetProvider.refresh(app)
                val isCrisis = BpCategory.of(systolic, diastolic) == BpCategory.CRISIS &&
                    !takenAt.isBefore(now.minus(CRISIS_ADVICE_WINDOW))
                update { it.afterSave(crisisBp = if (isCrisis) "$systolic/$diastolic" else null, now = Instant.now()) }
            } finally {
                savingReading = false
            }
        }
    }

    /**
     * Quick-logs a Medication Taken note at the date & time shown in the form (now, unless one was
     * picked), recording the real clock time so it sorts among readings in the Log. Leaves any
     * in-progress reading input untouched.
     */
    fun saveMedicationTaken() {
        if (savingMedication) return
        val now = Instant.now()
        val takenAt = _uiState.value.effectiveTakenAt(now)
        validateTakenAt(takenAt, now)?.let { error ->
            update { it.copy(errorMessage = error) }
            return
        }
        val zoned = takenAt.atZone(ZoneId.systemDefault())
        savingMedication = true
        viewModelScope.launch {
            try {
                val note = Note(
                    date = zoned.toLocalDate(),
                    noteType = NoteType.MEDICATION_TAKEN,
                    details = "",
                    time = zoned.toLocalTime().withSecond(0).withNano(0)
                )
                noteDao.insert(note)
                BackupSyncWorker.enqueue(app)
                update { it.copy(savedMedication = note) }
            } finally {
                savingMedication = false
            }
        }
    }

    /**
     * Reads a photo of a monitor's display (just taken, or picked from the gallery) and fills in
     * whatever fields [scanReadingPhoto] could make out, for the user to check before saving —
     * it never saves by itself. Existing field values are kept where the scan found nothing for
     * them, so a reading that's already half-typed isn't wiped by a scan that only reads part of
     * the display.
     */
    fun scanReading(uri: Uri) {
        if (scanningReading) return
        scanningReading = true
        _scanningModelName.value = VisionServerStore(app).activeProfile()?.model
        _scanStage.value = ScanStage.PREPARING_PHOTO
        update { it.copy(errorMessage = null) }
        viewModelScope.launch {
            try {
                val result = scanReadingPhoto(app, uri) { stage -> _scanStage.value = stage }
                applyScanResult(result)
            } catch (e: VisionServerNotConfiguredException) {
                update { it.copy(errorMessage = e.message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update { it.copy(errorMessage = "Couldn't read that photo: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                discardOcrPhoto(app, uri)
                scanningReading = false
                _scanStage.value = null
                _scanningModelName.value = null
            }
        }
    }

    private fun applyScanResult(result: ReadingOcrResult) {
        if (result.isEmpty) {
            update { it.copy(errorMessage = "Couldn't read numbers from that photo — enter them manually") }
            return
        }
        update {
            it.copy(
                systolic = result.systolic?.toString() ?: it.systolic,
                diastolic = result.diastolic?.toString() ?: it.diastolic,
                heartRate = result.heartRate?.toString() ?: it.heartRate,
                scanFilled = true
            )
        }
    }

    fun consumeScanFilledFlag() = update { it.copy(scanFilled = false) }

    fun consumeSavedFlag() = update { it.copy(justSaved = false) }

    fun consumeSavedMedication() = update { it.copy(savedMedication = null) }

    fun undoMedicationTaken(note: Note) {
        viewModelScope.launch {
            noteDao.deleteWithTombstone(note.id)
            BackupSyncWorker.enqueue(app)
        }
    }

    fun consumeCrisisWarning() = update { it.copy(crisisBp = null) }

    private fun update(transform: (CaptureUiState) -> CaptureUiState) {
        val next = transform(_uiState.value)
        _uiState.value = next
        next.toSavedEntry().forEach { (key, value) -> savedState[key] = value }
    }
}

private fun String.filterDigits(maxLen: Int): String = filter { it.isDigit() }.take(maxLen)
