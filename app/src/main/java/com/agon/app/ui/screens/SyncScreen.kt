package com.agon.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.agon.app.data.*
import com.agon.app.ui.components.*
import com.agon.app.viewmodel.DaymarkViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SyncScreen(vm: DaymarkViewModel, data: DeviceData, back: () -> Unit) {
    var dialog by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf<Source?>(null) }
    val busy = vm.syncing
    val linked = data.sources.isNotEmpty()
    val paused = data.conflicts > 0
    val problems = data.sources.any { it.error.isNotEmpty() }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let { uri -> vm.linkFile(uri, true) } }
    val link = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> vm.linkFile(uri, false) } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportFile) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importFile) }
    val fileTypes = arrayOf("application/json", "text/*", "application/octet-stream")
    fun choose(action: () -> Unit) {
        if (busy) { vm.say("Wait for the current sync to finish."); return }
        try { action() } catch (_: Exception) { vm.say("No compatible file picker is available on this device.") }
    }
    Column(Modifier.fillMaxSize()) {
        PageBar("Sync & backup", back)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 32.dp)) {
            item {
                Panel {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val symbol = when {
                                paused -> Icons.AutoMirrored.Rounded.CompareArrows
                                !linked -> Icons.Rounded.PhoneAndroid
                                problems -> Icons.Rounded.CloudOff
                                data.pendingSync -> Icons.Rounded.CloudSync
                                else -> Icons.Rounded.CloudDone
                            }
                            Icon(symbol, null, Modifier.size(25.dp), tint = if (paused || problems) Color(0xFFE89330) else palette.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(when {
                                paused -> "Sync paused"
                                !linked -> "On this device"
                                problems || data.pendingSync -> "Sync pending"
                                else -> "Synced"
                            }, style = type.titleLarge)
                        }
                        val status = when {
                            paused && problems -> "Your edits are still here. Check the sources below and reconnect before reviewing conflicts."
                            paused -> (if (data.conflicts == 1) "One conflict needs" else "${data.conflicts} conflicts need") + " your review. Choose which edits to keep before syncing."
                            !linked -> "Your habits, history and reminders work offline. Sync is optional."
                            problems -> "Changes are saved locally. Check the sources below and retry when available."
                            data.pendingSync -> "Your changes are saved offline and will be included in the next sync."
                            else -> "Your habits are stored on this device and available offline."
                        }
                        Text(status, Modifier.padding(top = 8.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
                        if (linked) BlueButton(when { busy -> "Working…"; paused -> "Review conflicts"; problems -> "Retry sync"; else -> "Sync now" },
                            { vm.sync() }, Modifier.padding(top = 16.dp), enabled = !busy, icon = if (paused) Icons.AutoMirrored.Rounded.CompareArrows else Icons.Rounded.Sync)
                    }
                    if (data.sources.isNotEmpty()) {
                        InnerLine()
                        ToggleRow("Sync automatically", data.autoSync, subtitle = if (data.autoSync) "On app open and after edits" else "Manual sync only",
                            enabled = !busy, change = vm::autoSync)
                    }
                }
                FieldTitle("Portable backup")
                Panel {
                    SettingRow("Export JSON", Icons.Rounded.FileUpload, Color(0xFF2DBA8D),
                        subtitle = if (data.lastExport == 0L) "Save a copy to a file" else "Last export · ${dateTime(data.lastExport)}",
                        onClick = { choose { export.launch("daymark-${vm.today.dateText("yyyy-MM-dd")}.json") } })
                    InnerLine(60.dp)
                    SettingRow("Import & merge", Icons.Rounded.FileDownload, Color(0xFF9481E8), subtitle = "Preview changes before saving",
                        onClick = { choose { import.launch(fileTypes) } })
                    if (data.book.hasExamples) {
                        InnerLine(60.dp)
                        SettingRow("Starter data", Icons.Rounded.AutoAwesome, Color(0xFF3DC58F), subtitle = "Examples stay on this device", onClick = { dialog = "samples" })
                    }
                }
                Footnote("JSON includes your habits, history, rest days and reminders, not device settings or tokens. Keep the file private.")
            }
            if (data.sources.isNotEmpty()) item { FieldTitle("Connected sources") }
            items(data.sources, key = { it.id }) { source ->
                val time = if (source.lastSync == 0L) "Not synced yet" else "Last sync · ${dateTime(source.lastSync)}"
                Panel {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 13.dp, bottom = 13.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (source.type == SourceType.GITHUB) Icons.Rounded.Code else Icons.AutoMirrored.Rounded.InsertDriveFile, null, Modifier.size(26.dp), tint = palette.primary)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(source.label, style = type.titleSmall)
                            Text(time, style = type.bodySmall, color = palette.onSurfaceVariant)
                            if (source.error.isNotBlank()) Text(source.error, Modifier.padding(top = 5.dp), style = type.bodySmall, color = palette.error)
                        }
                        IconButton(onClick = { remove = source }, enabled = !busy) { Icon(Icons.Rounded.LinkOff, "Disconnect ${source.label}", tint = palette.onSurfaceVariant) }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            item {
                FieldTitle("Connect a source")
                Panel {
                    SettingRow("Google Drive or files", Icons.Rounded.Folder, Color(0xFF308AFB), subtitle = "Link a writable JSON file", onClick = { choose { dialog = "file" } })
                    InnerLine(60.dp)
                    SettingRow("Private GitHub repository", Icons.Rounded.Code, Color(0xFF353942), onClick = { choose { dialog = "github" } })
                }
                FieldTitle("When devices disagree")
                Panel {
                    SettingRow("Conflict handling", Icons.AutoMirrored.Rounded.CompareArrows, Color(0xFFFF9939),
                        subtitle = "Review overlapping edits", onClick = { dialog = "conflicts" })
                }
            }
        }
    }
    remove?.let { s -> Confirm("Disconnect source?", "${s.label} will no longer sync. This won't erase local or remote files.", "Disconnect", { remove = null }) { vm.disconnect(s) } }
    vm.review?.let { plan -> ReviewSheet(plan, busy, vm::cancelReview, vm::confirmReview) }
    when (dialog) {
        "conflicts" -> ActionSheet("Conflict handling", { dialog = "" }) {
            Panel {
                SettingRow("Separate changes merge", Icons.Rounded.Merge, Color(0xFF27BD91), subtitle = "New habits, different days and independent reminders are kept together. Check-ins aren’t added twice.")
                InnerLine(60.dp)
                SettingRow("You choose what to keep", Icons.AutoMirrored.Rounded.CompareArrows, Color(0xFFFF9939), subtitle = "If both copies change the same record, sync pauses. Compare values and edit times before saving. This applies to imports, too.")
                InnerLine(60.dp)
                SettingRow("Deletions sync too", Icons.Rounded.DeleteOutline, Color(0xFF7786AD), subtitle = "An explicit deletion removes an unchanged item. If it was edited elsewhere, you can choose to keep it. Missing items in a file don’t erase local data.")
            }
            Footnote("You can always keep using Daymark offline. Sync again to review any pending changes.")
        }
        "samples" -> StarterDialog({ dialog = "" }, vm::clean)
        "file" -> ActionSheet("Link a file", { dialog = "" }) {
            Text("Choose Google Drive in the Android file picker, or another provider that supports writable files. Create a file on the first device, then link the same file on your other devices.", style = type.bodyMedium, color = palette.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))
            Panel {
                SettingRow("Create sync file", Icons.AutoMirrored.Rounded.NoteAdd, onClick = { dialog = ""; choose { create.launch("daymark.json") } })
                InnerLine(60.dp)
                SettingRow("Link existing file", Icons.Rounded.FolderOpen, onClick = { dialog = ""; choose { link.launch(fileTypes) } })
            }
            Footnote("A file in local storage stays on this device unless another app syncs its folder.")
        }
        "github" -> GithubSheet({ dialog = "" }) { repo, token -> dialog = ""; vm.linkGithub(repo, token) }
    }
}

private fun dateTime(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a", Locale.US))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewSheet(plan: MergePlan, busy: Boolean, close: () -> Unit, confirm: (List<Int>) -> Unit) {
    val conflicts = plan.conflicts
    val selections = remember(plan) { mutableStateMapOf<Int, Int>() }
    val file = if (plan.importing) plan.inputs.single().book else null
    val remaining = conflicts.size - selections.size
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = palette.background) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (plan.importing) "Import preview" else "Review conflicts", Modifier.weight(1f), style = type.headlineSmall)
                TextButton(onClick = close) { Text("Cancel") }
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp)) {
                if (file != null) item {
                    Panel {
                        val active = file.habits.filterNot { it.deleted }
                        val saved = plan.local.portable().habits.mapTo(hashSetOf()) { it.id }
                        val entries = active.sumOf { it.entries.count { (_, e) -> !e.cleared || e.alertDone } }
                        val removals = file.habits.count { it.deleted } + file.reminders.count { it.deleted }
                        Column(Modifier.padding(16.dp)) {
                            Text("In this backup", style = type.titleMedium)
                            Text("Habits: ${active.size} · New: ${active.count { it.id !in saved }} · Archived: ${file.archived.size}",
                                Modifier.padding(top = 8.dp), style = type.bodyMedium, color = palette.onSurfaceVariant)
                            Text("Entries: $entries · Reminders: ${file.reminders.count { !it.deleted }}", style = type.bodyMedium, color = palette.onSurfaceVariant)
                            if (removals > 0) Text("Deletion records: $removals", Modifier.padding(top = 5.dp), style = type.bodySmall, color = palette.onSurfaceVariant)
                        }
                    }
                }
                item {
                    Footnote(if (conflicts.isEmpty()) "No conflicts. Other habits stay on this device. Importing does not link the file."
                        else "Choose which version to keep for each conflict. Other changes merge automatically. Nothing changes until you confirm.")
                }
                itemsIndexed(conflicts) { i, conflict ->
                    Panel(Modifier.padding(bottom = 10.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(conflict.habit, style = type.titleMedium)
                            Text(conflict.field, style = type.bodySmall, color = palette.onSurfaceVariant)
                        }
                        conflict.versions.forEachIndexed { j, version ->
                            val chosen = selections[i] == j
                            InnerLine(0.dp)
                            Row(Modifier.fillMaxWidth().background(if (chosen) palette.primaryContainer else Color.Transparent)
                                .semantics { selected = chosen }.clickable(role = Role.RadioButton) { selections[i] = j }
                                .padding(start = 6.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(chosen, onClick = null, modifier = Modifier.padding(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(version.source, style = type.labelMedium, color = palette.onPrimaryContainer)
                                    Text(version.description, Modifier.padding(vertical = 3.dp), style = type.titleSmall)
                                    Text(dateTime(version.time), style = type.bodySmall, color = palette.onSurfaceVariant)
                                }
                                version.icon?.let { HabitBadge(it, 36.dp) }
                            }
                        }
                    }
                }
            }
            if (conflicts.isNotEmpty()) Text("${selections.size} of ${conflicts.size} resolved", Modifier.padding(vertical = 6.dp), style = type.labelMedium, color = palette.onSurfaceVariant)
            BlueButton(if (plan.importing) "Confirm import" else "Apply & sync", { confirm(conflicts.indices.map { selections.getValue(it) }) },
                enabled = !busy && remaining == 0)
        }
    }
}

@Composable
private fun GithubSheet(close: () -> Unit, connect: (String, String) -> Unit) {
    var repo by rememberSaveable { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val valid = SyncService.validRepo(repo.trim()) && token.isNotBlank() && token.trim().none { it.isWhitespace() }
    ActionSheet("Private GitHub repo", close) {
        Text("Use an initialized private repository. Daymark reads and writes daymark.json on its default branch.", style = type.bodyMedium, color = palette.onSurfaceVariant)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(repo, onValueChange = { repo = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Owner/repository") }, placeholder = { Text("alex/my-habits") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(token, onValueChange = { token = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Fine-grained access token") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
        Footnote("Grant Contents: Read and write for this repository only. The token is encrypted on your device using Android Keystore. Git history retains past versions.")
        BlueButton("Connect & sync", { connect(repo.trim(), token.trim()); token = "" }, Modifier.padding(top = 10.dp), enabled = valid)
    }
}
