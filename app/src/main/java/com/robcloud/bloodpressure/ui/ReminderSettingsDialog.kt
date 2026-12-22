package com.robcloud.bloodpressure.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.robcloud.bloodpressure.reminders.NotificationHelper
import com.robcloud.bloodpressure.reminders.ReminderSettings
import com.robcloud.bloodpressure.reminders.ReminderTime
import java.time.LocalTime

private val reminderTimesSaver = listSaver<SnapshotStateList<ReminderTime>, String>(
    save = { times -> times.map { "${it.id},${it.hour},${it.minute}" } },
    restore = { saved ->
        saved.map { entry ->
            val (id, hour, minute) = entry.split(",")
            ReminderTime(id, hour.toInt(), minute.toInt())
        }.toMutableStateList()
    }
)

@Composable
fun ReminderSettingsDialog(
    settings: ReminderSettings,
    onDismiss: () -> Unit,
    onSave: (ReminderSettings) -> Unit
) {
    val context = LocalContext.current
    var enabled by rememberSaveable { mutableStateOf(settings.enabled) }
    val times = rememberSaveable(saver = reminderTimesSaver) { mutableStateListOf(*settings.times.toTypedArray()) }
    val notificationsBlocked = remember { !NotificationHelper.canShowReminders(context) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("Daily reminders", style = MaterialTheme.typography.titleLarge)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Remind me every day", modifier = Modifier.weight(1f).padding(end = 12.dp))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }

                if (enabled && notificationsBlocked) {
                    Text(
                        "Notifications are currently off for BP Tracker, so reminders won't appear. " +
                            "Saving will ask for permission; if it was refused before, allow it in settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }) { Text("Open notification settings") }
                }

                if (enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        times.forEach { time ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(onClick = {
                                    showTimePickerFor(context, time.hour, time.minute) { h, m ->
                                        val index = times.indexOfFirst { it.id == time.id }
                                        if (index >= 0) times[index] = time.copy(hour = h, minute = m)
                                    }
                                }) {
                                    Text(Formatters.time(LocalTime.of(time.hour, time.minute)))
                                }
                                IconButton(
                                    onClick = { times.removeAll { it.id == time.id } },
                                    enabled = times.size > 1
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove the ${Formatters.time(LocalTime.of(time.hour, time.minute))} reminder")
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        // Ask for the time straight away: adding another 9:00 only made a duplicate to fix.
                        showTimePickerFor(context, 20, 0) { h, m -> times.add(ReminderTime(hour = h, minute = m)) }
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text("Add reminder")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = { onSave(ReminderSettings(enabled, times.distinctBy { it.hour to it.minute })) }) {
                        Text("Save")
                    }
                }
            }
        }
    }
}
