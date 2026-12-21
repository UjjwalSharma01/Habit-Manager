package com.agon.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agon.app.data.*
import com.agon.app.ui.components.*
import com.agon.app.viewmodel.DaymarkViewModel

@Composable
fun SettingsScreen(vm: DaymarkViewModel, data: DeviceData, notifications: Boolean, exact: Boolean, openSync: () -> Unit, archive: () -> Unit) {
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf("") }
    val start = if (data.monday) "Monday" else "Sunday"
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            PageTitle("Settings")
            FieldTitle("Your data")
            Panel {
                val sources = data.sources.size
                SettingRow("Sync & backup", Icons.Rounded.CloudSync,
                    subtitle = when {
                        data.conflicts > 0 -> "Sync paused · Review conflicts"
                        sources == 0 -> "Stored on this device · Works offline"
                        data.sources.any { it.error.isNotBlank() } -> "Saved locally · Source needs attention"
                        data.pendingSync -> "Saved locally · Sync pending"
                        sources == 1 -> "1 connected source"
                        else -> "$sources connected sources"
                    }, onClick = openSync)
                InnerLine(60.dp)
                SettingRow("Archived habits", Icons.Rounded.Archive, Color(0xFF8892A5), value = data.book.archived.size.toString(), onClick = archive)
                if (data.book.hasExamples) {
                    InnerLine(60.dp)
                    SettingRow("Starter data", Icons.Rounded.AutoAwesome, Color(0xFF3DC58F), subtitle = "Clear example habits and history", onClick = { dialog = "samples" })
                }
            }
        }
        item {
            FieldTitle("Preferences")
            Panel {
                SettingRow("Appearance", Icons.Rounded.Contrast, Color(0xFF555B72), value = data.appearance, onClick = { dialog = "appearance" })
                InnerLine(60.dp)
                SettingRow("Week starts on", Icons.Rounded.CalendarMonth, Color(0xFFFC6268), value = start, onClick = { dialog = "start" })
            }
        }
        item {
            FieldTitle("Reminders")
            Panel {
                SettingRow("Notifications", Icons.Rounded.Notifications, Color(0xFFFF9733), value = if (notifications) "On" else "Off", onClick = { context.notificationSettings() })
                InnerLine(60.dp)
                QuietHoursRow(vm)
                if (Build.VERSION.SDK_INT >= 31) {
                    InnerLine(60.dp)
                    SettingRow("Precise alarms", Icons.Rounded.Alarm, Color(0xFF8874EF), value = if (exact) "Allowed" else "Off", onClick = { context.notificationSettings(true) })
                }
            }
            Footnote(if (exact) "Reminders use your device’s time zone. Battery saving may affect very short intervals." else "Android may delay reminders. Allow precise alarms for more accurate timing.")
            Text("Daymark", Modifier.fillMaxWidth().padding(top = 20.dp), textAlign = TextAlign.Center, style = type.titleMedium, color = palette.onSurfaceVariant)
            TextButton(onClick = { dialog = "install" }, modifier = Modifier.fillMaxWidth()) { Text("Build & installation") }
        }
    }
    when (dialog) {
        "samples" -> StarterDialog({ dialog = "" }, vm::clean)
        "install" -> ActionSheet("Build & installation", { dialog = "" }) {
            SelectionContainer {
                Column {
                    Text("Install or update", style = type.titleMedium)
                    Footnote("On Android 7 or later, open app-debug.apk from a trusted source and tap Install or Update. If prompted, allow this installer temporarily, then turn that access off.")
                    Text("Keep your data", style = type.titleMedium)
                    Footnote("Before updating, use Sync & backup → Export JSON. Install over Daymark using the same signing key. If Android rejects the update, don’t uninstall or clear storage. Request a matching build instead.")
                    Text("Build from source", style = type.titleMedium)
                    Footnote("Use JDK 17, Android SDK 36 and Build Tools 36.0.0. Run these commands at the project root. On Windows, use gradlew.bat instead of ./gradlew.")
                    Panel {
                        Text("./gradlew :app:assembleDebug\n\nadb install -r app/build/outputs/apk/debug/app-debug.apk", Modifier.padding(14.dp), style = type.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    Footnote("The second command needs Android Platform Tools and a connected device with USB debugging authorized. Open Daymark, check your habits and allow notifications if you use reminders. Precise alarms are optional.")
                }
            }
        }
        "appearance" -> ActionSheet("Appearance", { dialog = "" }) {
            ChoicePanel(listOf("System", "Light", "Dark"), data.appearance) { vm.appearance(it); dialog = "" }
        }
        "start" -> ActionSheet("Week starts on", { dialog = "" }) {
            ChoicePanel(listOf("Monday", "Sunday"), start) { vm.startsMonday(it == "Monday"); dialog = "" }
        }
    }
}

@Composable
fun ArchiveScreen(vm: DaymarkViewModel, book: Book, back: () -> Unit) {
    var deleting by remember { mutableStateOf<Habit?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageBar("Archived habits", back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 30.dp)) {
            if (book.archived.isEmpty()) item { EmptyPanel(8, "No archived habits", "Open a habit and tap Edit to archive it without losing your history.") }
            items(book.archived, key = { it.id }) { habit ->
                Panel {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        HabitBadge(habit.icon, 44.dp)
                        Text(habit.name, Modifier.weight(1f).padding(start = 10.dp), style = type.titleSmall)
                        TextButton(onClick = { vm.archive(habit.id, false) }, modifier = Modifier.semantics { contentDescription = "Restore ${habit.name}" }) { Text("Restore") }
                        IconButton(onClick = { deleting = habit }) { Icon(Icons.Rounded.DeleteOutline, "Delete ${habit.name}", tint = palette.error) }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
    deleting?.let { h -> Confirm("Delete ${h.name}?", "All check-ins and reminders for this habit will be deleted.", "Delete", { deleting = null }) { vm.removeHabit(h.id) } }
}
