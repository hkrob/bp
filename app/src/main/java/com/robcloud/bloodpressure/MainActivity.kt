package com.robcloud.bloodpressure

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.robcloud.bloodpressure.reminders.NotificationHelper
import com.robcloud.bloodpressure.reminders.ReminderScheduler
import com.robcloud.bloodpressure.reminders.ReminderStore
import com.robcloud.bloodpressure.reminders.opensReading
import com.robcloud.bloodpressure.ui.ReminderSettingsDialog
import com.robcloud.bloodpressure.ui.about.AboutScreen
import com.robcloud.bloodpressure.ui.capture.CaptureScreen
import com.robcloud.bloodpressure.ui.history.HistoryScreen
import com.robcloud.bloodpressure.ui.history.LogScreen
import com.robcloud.bloodpressure.ui.notes.NoteScreen
import com.robcloud.bloodpressure.ui.theme.BloodPressureTheme
import com.robcloud.bloodpressure.ui.theme.ThemeMode
import com.robcloud.bloodpressure.ui.theme.ThemeStore

// The scrims androidx.activity uses by default for 3-button navigation.
private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

private const val REMINDERS_BLOCKED_MESSAGE =
    "Notifications are blocked for BP Tracker, so reminders won't appear. Allow them in system settings."

class MainActivity : ComponentActivity() {
    /** Counts reminder taps that arrived while the app was open. A fresh start is on Reading anyway. */
    private var reminderTaps by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.opensReading()) reminderTaps++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val themeStore = ThemeStore(this)
        setContent {
            var themeMode by remember { mutableStateOf(themeStore.get()) }
            val darkTheme = when (themeMode) {
                ThemeMode.DARK, ThemeMode.CONSOLE -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            // Status/navigation bar icons must contrast with the app's theme, which can differ
            // from the system's (e.g. Dark or Console chosen on a light-mode phone).
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(DARK_SCRIM)
                    } else {
                        SystemBarStyle.light(LIGHT_SCRIM, DARK_SCRIM)
                    }
                )
                onDispose {}
            }
            BloodPressureTheme(themeMode) {
                BpTrackerApp(
                    themeMode = themeMode,
                    reminderTaps = reminderTaps,
                    onThemeChange = { mode ->
                        themeMode = mode
                        themeStore.set(mode)
                    }
                )
            }
        }
    }
}

/** [label] names the tab in the bar; [heading] is the title above its screen. */
private enum class AppTab(val label: String, val heading: String, val icon: ImageVector) {
    CAPTURE("Reading", "New reading", Icons.Filled.MonitorHeart),
    NOTE("Note", "Add note", Icons.AutoMirrored.Filled.NoteAdd),
    HISTORY("History", "History", Icons.AutoMirrored.Filled.ShowChart),
    LOG("Log", "Log", Icons.AutoMirrored.Filled.List),
    ABOUT("About", "About", Icons.Filled.Info)
}

/** Below this window height (a phone on its side) the tabs go down the side instead of along the bottom. */
private const val COMPACT_HEIGHT_DP = 480

@Composable
private fun BpTrackerApp(
    themeMode: ThemeMode,
    reminderTaps: Int,
    onThemeChange: (ThemeMode) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var themeMenuOpen by remember { mutableStateOf(false) }
    var reminderDialogOpen by rememberSaveable { mutableStateOf(false) }
    val tabs = AppTab.entries
    // Keeps each tab's scroll position, filters and dismissed banners while another one is showing.
    val tabStates = rememberSaveableStateHolder()
    LaunchedEffect(reminderTaps) { if (reminderTaps > 0) selectedTab = AppTab.CAPTURE.ordinal }
    BackHandler(enabled = selectedTab != 0) { selectedTab = 0 }
    val context = LocalContext.current
    val reminderStore = remember { ReminderStore(context) }
    var reminderSettings by remember { mutableStateOf(reminderStore.get()) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(context, REMINDERS_BLOCKED_MESSAGE, Toast.LENGTH_LONG).show()
    }

    if (reminderDialogOpen) {
        ReminderSettingsDialog(
            settings = reminderSettings,
            onDismiss = { reminderDialogOpen = false },
            onSave = { newSettings ->
                reminderDialogOpen = false
                // Save and schedule first, so nothing is lost if the Activity is recreated while
                // the permission prompt is showing.
                reminderStore.set(newSettings)
                reminderSettings = newSettings
                if (newSettings.enabled) {
                    ReminderScheduler.schedule(context, newSettings.times)
                    if (!NotificationHelper.canShowReminders(context)) {
                        val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        if (canAsk) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            Toast.makeText(context, REMINDERS_BLOCKED_MESSAGE, Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    ReminderScheduler.cancel(context)
                }
            }
        )
    }

    // Five labels share the width, so they stop growing at 1.3x; beyond that they were cut off.
    val fontScale = LocalDensity.current.fontScale
    val tabLabelSize = (12 * minOf(fontScale, 1.3f) / fontScale).sp
    val useRail = LocalConfiguration.current.screenHeightDp < COMPACT_HEIGHT_DP
    Scaffold(
        bottomBar = {
            if (!useRail) {
                NavigationBar {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label, maxLines = 1, fontSize = tabLabelSize) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .padding(innerPadding)
                // Consumed first, so imePadding adds only what the keyboard covers beyond the
                // bars already padded for.
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .fillMaxSize()
        ) {
            if (useRail) {
                // Scrolls, as five items are taller than a small phone is wide.
                NavigationRail(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    tabs.forEachIndexed { index, tab ->
                        NavigationRailItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.padding(start = 20.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tabs[selectedTab].heading,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).semantics { heading() }
                    )
                    IconButton(onClick = { reminderDialogOpen = true }) {
                        Icon(Icons.Filled.NotificationsActive, contentDescription = "Daily reminder")
                    }
                    Box {
                        IconButton(onClick = { themeMenuOpen = true }) {
                            Icon(Icons.Filled.Palette, contentDescription = "Theme")
                        }
                        DropdownMenu(
                            expanded = themeMenuOpen,
                            onDismissRequest = { themeMenuOpen = false }
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(mode.label) },
                                    leadingIcon = {
                                        if (mode == themeMode) {
                                            Icon(Icons.Filled.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        onThemeChange(mode)
                                        themeMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
                val tab = tabs[selectedTab]
                tabStates.SaveableStateProvider(tab.name) {
                    when (tab) {
                        AppTab.CAPTURE -> CaptureScreen(
                            onOpenHistory = { selectedTab = AppTab.HISTORY.ordinal },
                            onOpenAbout = { selectedTab = AppTab.ABOUT.ordinal }
                        )
                        AppTab.NOTE -> NoteScreen()
                        AppTab.HISTORY -> HistoryScreen()
                        AppTab.LOG -> LogScreen()
                        AppTab.ABOUT -> AboutScreen()
                    }
                }
            }
        }
    }
}
