package com.robcloud.bloodpressure.update

import android.app.Application
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.robcloud.bloodpressure.BuildConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val release: ReleaseInfo) : UpdateUiState
    data class Downloading(val progress: Int, val sizeBytes: Long = 0L) : UpdateUiState
    data class ReadyToInstall(val file: File, val versionName: String, val sizeBytes: Long = 0L) : UpdateUiState
    data class Installing(val versionName: String) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

class UpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val store = UpdatePrefsStore(application)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    // Release cached by the last background check — non-null only when a newer version exists.
    // Populated at startup so the Add Reading banner is instant (no network call on open).
    private val _cachedRelease = MutableStateFlow<ReleaseInfo?>(null)
    val cachedRelease: StateFlow<ReleaseInfo?> = _cachedRelease.asStateFlow()

    // The install's outcome otherwise reaches only InstallResultReceiver, which left this screen on
    // "Installing…" for good when the user cancelled Android's dialog. Success needs no handling:
    // it replaces this process.
    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) = Unit
        override fun onBadgingChanged(sessionId: Int) = Unit
        override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
        override fun onProgressChanged(sessionId: Int, progress: Float) = Unit
        override fun onFinished(sessionId: Int, success: Boolean) {
            val installing = _state.value as? UpdateUiState.Installing ?: return
            if (!success) _state.value = UpdateUiState.Error("Version ${installing.versionName} wasn't installed.")
        }
    }
    private val packageInstaller = application.packageManager.packageInstaller

    override fun onCleared() = packageInstaller.unregisterSessionCallback(sessionCallback)

    init {
        packageInstaller.registerSessionCallback(sessionCallback, Handler(Looper.getMainLooper()))
        // Follows the prefs store rather than reading it once, so a release the periodic
        // UpdateCheckWorker finds (or clears) while this ViewModel is alive — the app backgrounded
        // but not killed — reaches cachedRelease/state too, not just a fresh process start.
        viewModelScope.launch {
            store.changes().collect {
                val cached = store.loadLatestRelease()
                val newerRelease = cached?.takeIf { UpdateManager.isNewer(it.versionName, BuildConfig.VERSION_NAME) }
                _cachedRelease.value = newerRelease
                if (newerRelease == null && cached != null) store.clearLatestRelease()
                // Only move into/out of the banner state when nothing else is in progress — a
                // background write shouldn't interrupt a check/download/install the user started.
                when (_state.value) {
                    is UpdateUiState.Idle, is UpdateUiState.UpToDate, is UpdateUiState.Available ->
                        // The Add reading banner sends the user here: show the update straight
                        // away rather than an idle "Check for updates" button.
                        _state.value = if (newerRelease != null) UpdateUiState.Available(newerRelease) else UpdateUiState.Idle
                    else -> Unit
                }
            }
        }
    }

    fun check() {
        if (!UpdateConfig.isConfigured) {
            _state.value = UpdateUiState.Error("Update source isn't configured in this build")
            return
        }
        _state.value = UpdateUiState.Checking
        viewModelScope.launch {
            try {
                val latest = UpdateManager.checkLatest()
                when {
                    latest == null -> {
                        _state.value = UpdateUiState.Error("The latest release on GitHub has no APK to install")
                    }
                    UpdateManager.isNewer(latest.versionName, BuildConfig.VERSION_NAME) -> {
                        store.saveLatestRelease(latest)
                        _cachedRelease.value = latest
                        _state.value = UpdateUiState.Available(latest)
                    }
                    else -> {
                        store.clearLatestRelease()
                        _cachedRelease.value = null
                        _state.value = UpdateUiState.UpToDate
                    }
                }
            } catch (e: UpdateCheckException) {
                _state.value = UpdateUiState.Error(e.message ?: "Update check failed")
            } catch (e: IOException) {
                _state.value = UpdateUiState.Error("Couldn't reach GitHub. Check your internet connection and try again.")
            } catch (e: Exception) {
                _state.value = UpdateUiState.Error(e.message ?: "Update check failed")
            }
        }
    }

    fun download(release: ReleaseInfo) {
        _state.value = UpdateUiState.Downloading(0, release.apkSizeBytes)
        viewModelScope.launch {
            try {
                val file = UpdateManager.download(getApplication(), release) { progress ->
                    _state.value = UpdateUiState.Downloading(progress, release.apkSizeBytes)
                }
                _state.value = UpdateUiState.ReadyToInstall(file, release.versionName, release.apkSizeBytes)
                // One tap: install straight away when Android already allows it; otherwise the screen asks first.
                if (ApkInstaller.canInstall(getApplication())) install(file, release.versionName)
            } catch (e: Exception) {
                _state.value = UpdateUiState.Error("Download failed: ${e.message}")
            }
        }
    }

    /** Hands a downloaded update to the system installer; the app restarts into the new version when it's done. */
    fun install(file: File, versionName: String) {
        _state.value = UpdateUiState.Installing(versionName)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                UpdateManager.install(getApplication(), file, versionName)
            } catch (e: Exception) {
                _state.value = UpdateUiState.Error("Install failed: ${e.message}")
            }
        }
    }

    private val _autoInstall = MutableStateFlow(store.autoInstall)
    val autoInstall: StateFlow<Boolean> = _autoInstall.asStateFlow()

    fun setAutoInstall(on: Boolean) {
        store.autoInstall = on
        _autoInstall.value = on
    }

    fun reset() {
        _state.value = UpdateUiState.Idle
    }
}
