package com.mownload.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.mownload.app.DownloadManager
import com.mownload.app.Engine
import com.mownload.app.History
import com.mownload.app.HistoryItem
import com.mownload.app.MediaInfo
import com.mownload.app.MownloadApp
import com.mownload.app.Settings
import com.mownload.app.Task
import com.mownload.app.TaskState
import com.mownload.app.fmtTime
import kotlinx.coroutines.launch

val Red = Color(0xFFE5383B)
val Green = Color(0xFF2A9D8F)
val Gold = Color(0xFFD4A017)

private val muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/** Follows the phone's light/dark mode unless the user picked one in Settings. */
@Composable
fun MownloadTheme(content: @Composable () -> Unit) {
    val dark = when (Settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dark) darkColorScheme(
        primary = Red, onPrimary = Color.White, secondary = Green,
        background = Color(0xFF121212), surface = Color(0xFF1E1E1E), surfaceVariant = Color(0xFF2A2A2A),
        surfaceContainer = Color(0xFF1A1A1A),
    ) else lightColorScheme(
        primary = Red, onPrimary = Color.White, secondary = Green,
        background = Color(0xFFF6F6F6), surface = Color.White, surfaceVariant = Color(0xFFECECEC),
        surfaceContainer = Color(0xFFFFFFFF),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

// ====================================================================== app shell with 3 tabs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    var tab by vm::tab   // 0 Browse, 1 Download, 2 History, 3 Settings
    val ctx = LocalContext.current
    val browser = remember { BrowserState() }
    remember { createWebView(ctx, browser) }   // one browser, kept alive while switching tabs
    val snackbar = remember { SnackbarHostState() }
    val tasks by DownloadManager.tasks.collectAsState()
    val active = tasks.count { it.isActive || it.state == TaskState.QUEUED }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("▶ Mownload", color = Red, fontWeight = FontWeight.Bold, fontSize = 22.sp) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.PlayArrow, null) }, label = { Text("Browse") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.Home, null) },
                    label = { Text(if (active > 0) "Download ($active)" else "Download") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.List, null) }, label = { Text("History") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 },
                    icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).imePadding()) {
            when (tab) {
                0 -> BrowseTab(browser, active = true) { link ->
                    vm.url = link; vm.search(); tab = 1   // open it in the Download tab, ready to pick a quality
                }
                1 -> HomeTab(vm, tasks, snackbar)
                2 -> HistoryTab()
                else -> SettingsTab()
            }
            if (tab != 0) DisposableEffect(Unit) { browser.webView?.onPause(); onDispose { } }
        }
    }
}

// ====================================================================== Download tab

@Composable
private fun HomeTab(vm: MainViewModel, tasks: List<Task>, snackbar: SnackbarHostState) {
    val engineStatus by MownloadApp.engineStatus.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val ctx = LocalContext.current
    // Fast start: notification permission is asked only when the first download starts
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val startDownload: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        val msg = vm.download()
        scope.launch { snackbar.showSnackbar(msg) }
        Unit
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            OutlinedTextField(
                value = vm.url, onValueChange = { vm.url = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Paste a video or playlist link…") },
                trailingIcon = {
                    if (vm.url.isNotEmpty()) IconButton(onClick = { vm.url = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() }),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    clipboard.getText()?.text?.trim()?.let { vm.url = it; focus.clearFocus(); vm.search() }
                }, modifier = Modifier.weight(1f)) { Text("Paste") }
                Button(onClick = { focus.clearFocus(); vm.search() }, enabled = !vm.loading,
                    modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Search")
                }
            }
        }
        if (engineStatus.isNotEmpty()) item { Text(engineStatus, color = muted, fontSize = 13.sp) }
        if (vm.loading) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text("Reading link…", color = muted)
            }
        }
        vm.error?.let { e -> item { Text("⚠ $e", color = Color(0xFFE07A5F)) } }

        vm.info?.let { info ->
            item { InfoCard(vm, info, startDownload) }
            if (info.kind == "playlist") {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${vm.selected.size} of ${info.entries.size} selected", color = muted,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.selectAll(true) }) { Text("All") }
                        TextButton(onClick = { vm.selectAll(false) }) { Text("None") }
                    }
                }
                items(info.entries, key = { "e" + it.index }) { e ->
                    Row(Modifier.fillMaxWidth().clickable { vm.toggle(e.index) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = e.index in vm.selected, onCheckedChange = { vm.toggle(e.index) },
                            colors = CheckboxDefaults.colors(checkedColor = Red))
                        Text("${e.index}. ${e.title}", Modifier.weight(1f), maxLines = 2,
                            overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        e.duration?.let { Text(fmtTime(it), color = muted, fontSize = 12.sp) }
                    }
                }
            }
        }

        item { DownloadsHeader(tasks) }
        if (tasks.isEmpty()) item {
            Text("No downloads yet. Tip: in YouTube tap Share → Mownload.", color = muted, fontSize = 13.sp)
        }
        items(tasks, key = { it.id }) { t -> TaskCard(t) }
    }
}

@Composable
private fun InfoCard(vm: MainViewModel, info: MediaInfo, onDownload: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row {
                if (info.thumbnail != null) {
                    AsyncImage(model = info.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color.Gray))
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(info.title, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val meta = buildString {
                        append("🌐 ${info.site}")
                        if (info.kind == "playlist") append(" • Playlist • ${info.entries.size} videos")
                        if (info.uploader.isNotEmpty()) append(" • ${info.uploader}")
                        if (info.kind == "video") append(" • ${fmtTime(info.duration)}")
                    }
                    Text(meta, color = muted, fontSize = 12.sp, maxLines = 2)
                }
            }
            Spacer(Modifier.height(10.dp))
            Picker("Quality", Engine.qualityChoices(info), vm.quality) { vm.quality = it }

            // ---- subtitles (not for MP3)
            if (!vm.quality.startsWith("Audio")) {
                Spacer(Modifier.height(6.dp))
                val labels = mapOf("off" to "Off", "file" to "Separate .srt file", "embed" to "Embed in the video")
                Picker("Subtitles", labels.values.toList(), labels[vm.subMode] ?: "Off") { picked ->
                    vm.subMode = labels.entries.first { it.value == picked }.key
                }
                if (vm.subMode != "off") {
                    OutlinedTextField(value = vm.subLangs, onValueChange = { vm.subLangs = it }, singleLine = true,
                        label = { Text("Languages (e.g. en,ar,fr)") }, modifier = Modifier.fillMaxWidth())
                    val avail = when {
                        info.kind == "playlist" -> "Each video's subtitles are checked when it downloads."
                        info.subLangs.isNotEmpty() ->
                            "Available: " + info.subLangs.take(12).joinToString(", ") +
                                (if (info.subLangs.size > 12) "…" else "") + (if (info.autoSubs) " + auto-generated" else "")
                        info.autoSubs -> "Only auto-generated subtitles are available."
                        else -> "This video has no subtitles."
                    }
                    Text(avail, color = muted, fontSize = 12.sp)
                }
            }

            if (info.kind == "playlist") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = vm.makeFolder, onCheckedChange = { vm.makeFolder = it },
                        colors = CheckboxDefaults.colors(checkedColor = Red))
                    Text("Save in a folder named:", fontSize = 14.sp)
                }
                if (vm.makeFolder) OutlinedTextField(value = vm.folderName, onValueChange = { vm.folderName = it },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            val dest = Settings.saveFolderLabel + if (info.kind == "playlist" && vm.makeFolder)
                "/" + MainViewModel.safeName(vm.folderName.ifBlank { info.title }) else ""
            Text("📁 Saves to: $dest  (change in Settings)", color = muted, fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 6.dp))
            Button(onClick = onDownload, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                Text(if (info.kind == "video") "⬇  Download" else "⬇  Download selected (${vm.selected.size})")
            }
        }
    }
}

@Composable
private fun Picker(label: String, choices: List<String>, value: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: $value", Modifier.weight(1f))
            Icon(Icons.Default.KeyboardArrowDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { q -> DropdownMenuItem(text = { Text(q) }, onClick = { onPick(q); open = false }) }
        }
    }
}

@Composable
private fun DownloadsHeader(tasks: List<Task>) {
    var menu by remember { mutableStateOf(false) }
    val running = tasks.count { it.isActive }
    val waiting = tasks.count { it.state == TaskState.QUEUED }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Downloads", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (running + waiting > 0) Text("$running downloading • $waiting waiting" +
                if (Settings.fastMode) " • ⚡ fast mode" else "", color = muted, fontSize = 12.sp)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("⏸  Pause all") }, onClick = { DownloadManager.pauseAll(); menu = false })
                DropdownMenuItem(text = { Text("▶  Resume all") }, onClick = { DownloadManager.resumeAll(); menu = false })
                DropdownMenuItem(text = { Text("🧹  Clear finished") }, onClick = { DownloadManager.clearFinished(); menu = false })
            }
        }
    }
}

@Composable
private fun TaskCard(t: Task) {
    val ctx = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text(t.prefix + t.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f), fontSize = 14.sp)
                Text(t.quality.substringBefore(" (") + if (t.subMode != "off") " • CC" else "", color = muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            val color = when (t.state) {
                TaskState.DONE -> Green; TaskState.PAUSED -> Gold
                TaskState.FAILED, TaskState.CANCELLED -> Color.Gray
                else -> Red
            }
            LinearProgressIndicator(progress = { (t.progress / 100f).coerceIn(0f, 1f) }, color = color,
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
            Spacer(Modifier.height(6.dp))
            val status = when (t.state) {
                TaskState.QUEUED -> "Waiting in queue…"
                TaskState.RUNNING -> t.message.ifEmpty {
                    "%.1f%%".format(t.progress) + (if (t.size.isNotEmpty()) " of ${t.size}" else "") +
                        (if (t.speed.isNotEmpty()) " • ${t.speed}" else "") +
                        (if (t.eta >= 0) " • ETA ${fmtTime(t.eta.toDouble())}" else "")
                }
                TaskState.PROCESSING -> t.message.ifEmpty { "Processing…" }
                TaskState.PAUSED -> "⏸ Paused at %.0f%%".format(t.progress)
                TaskState.DONE -> "✔ Completed"
                TaskState.FAILED -> "⚠ " + t.message
                TaskState.CANCELLED -> "Cancelled"
            }
            Text(status, color = if (t.state == TaskState.DONE) Green else muted, fontSize = 12.sp, maxLines = 3)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                when (t.state) {
                    TaskState.QUEUED, TaskState.RUNNING -> {
                        TextButton(onClick = { DownloadManager.pause(t.id) }) { Text("Pause") }
                        TextButton(onClick = { DownloadManager.cancel(t.id) }) { Text("Cancel") }
                    }
                    TaskState.PAUSED -> {
                        TextButton(onClick = { DownloadManager.resume(t.id) }) { Text("Resume") }
                        TextButton(onClick = { DownloadManager.cancel(t.id) }) { Text("Cancel") }
                    }
                    TaskState.FAILED -> {
                        TextButton(onClick = { DownloadManager.resume(t.id) }) { Text("Retry") }
                        TextButton(onClick = { DownloadManager.remove(t.id) }) { Text("Remove") }
                    }
                    TaskState.DONE -> {
                        TextButton(onClick = { DownloadManager.remove(t.id) }) { Text("Remove") }
                        Button(onClick = { t.resultUri?.let { openFile(ctx, Uri.parse(it)) } },
                            colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Open") }
                    }
                    TaskState.CANCELLED -> TextButton(onClick = { DownloadManager.remove(t.id) }) { Text("Remove") }
                    TaskState.PROCESSING -> {}
                }
            }
        }
    }
}

// ====================================================================== History tab

@Composable
private fun HistoryTab() {
    val items by History.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<HistoryItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val shown = if (query.isBlank()) items else items.filter {
        it.title.contains(query, true) || it.fileName.contains(query, true) || it.folder.contains(query, true)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search your downloads…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, null) } })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${shown.size} of ${items.size} downloads • " +
                    Formatter.formatShortFileSize(ctx, items.sumOf { it.sizeBytes }), color = muted, fontSize = 12.sp,
                    modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Clear list") }
            }
        }
        if (items.isEmpty()) item { Text("Finished downloads will appear here.", color = muted) }
        items(shown, key = { it.id }) { h ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text(h.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    Text(
                        DateFormat.getMediumDateFormat(ctx).format(h.time) + " " +
                            DateFormat.getTimeFormat(ctx).format(h.time) + " • " +
                            Formatter.formatShortFileSize(ctx, h.sizeBytes) + " • " + h.quality.substringBefore(" ("),
                        color = muted, fontSize = 12.sp)
                    Text("📁 ${h.folder}", color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { confirmDelete = h }) { Text("Delete") }
                        TextButton(onClick = { shareFile(ctx, Uri.parse(h.uri)) }) { Text("Share") }
                        Button(onClick = { openFile(ctx, Uri.parse(h.uri)) },
                            colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Open") }
                    }
                }
            }
        }
    }

    confirmDelete?.let { h ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this download?") },
            text = { Text("\"${h.title}\"\n\nDelete file removes it from your phone for good. " +
                "Remove from list keeps the file.") },
            confirmButton = {
                TextButton(onClick = {
                    val ok = History.deleteFile(ctx, h)
                    Toast.makeText(ctx, if (ok) "File deleted" else "Removed from list (file was already gone)",
                        Toast.LENGTH_SHORT).show()
                    confirmDelete = null
                }) { Text("Delete file", color = Red) }
            },
            dismissButton = {
                TextButton(onClick = { History.remove(h.id); confirmDelete = null }) { Text("Remove from list") }
            },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear the history list?") },
        text = { Text("Your downloaded files stay on the phone. Only this list is cleared.") },
        confirmButton = { TextButton(onClick = { History.clear(); confirmClear = false }) { Text("Clear list") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

// ====================================================================== Settings tab

@Composable
private fun SettingsTab() {
    val ctx = LocalContext.current
    var atOnce by remember { mutableIntStateOf(DownloadManager.atOnce) }
    var subLangs by remember { mutableStateOf(Settings.subLangs) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            Settings.saveTreeUri?.let { old ->
                try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) } catch (_: Exception) {}
            }
            ctx.contentResolver.takePersistableUriPermission(uri, flags)
            Settings.setSaveFolder(uri.toString(), treeLabel(uri))
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Section("Appearance") }
        item {
            listOf("system" to "Follow phone setting", "light" to "Light", "dark" to "Dark").forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().selectable(Settings.theme == key) { Settings.updateTheme(key) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = Settings.theme == key, onClick = { Settings.updateTheme(key) },
                        colors = RadioButtonDefaults.colors(selectedColor = Red))
                    Text(label)
                }
            }
        }

        item { Section("Save folder") }
        item {
            Text("📁 ${Settings.saveFolderLabel}", fontWeight = FontWeight.SemiBold)
            Text("Pick any folder, including an SD card. Playlists get their own folder inside it.",
                color = muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { folderPicker.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Text("Choose folder")
                }
                if (Settings.saveTreeUri != null) OutlinedButton(onClick = { Settings.setSaveFolder(null, null) }) {
                    Text("Use Download/Mownload")
                }
            }
        }

        item { Section("Speed") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("⚡ Fast mode")
                    Text("Downloads each file over 16 connections (aria2c). Turn off if a site has problems.",
                        color = muted, fontSize = 12.sp)
                }
                Switch(checked = Settings.fastMode, onCheckedChange = { Settings.updateFastMode(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Red))
            }
            Spacer(Modifier.height(8.dp))
            Text("Downloads at the same time")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { n ->
                    FilterChip(selected = atOnce == n, onClick = { DownloadManager.atOnce = n; atOnce = n },
                        label = { Text("$n") })
                }
            }
        }

        item { Section("Subtitles (default)") }
        item {
            listOf("off" to "Off", "file" to "Separate .srt file", "embed" to "Embed in the video").forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().selectable(Settings.subMode == key) { Settings.setSubtitles(key, subLangs) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = Settings.subMode == key, onClick = { Settings.setSubtitles(key, subLangs) },
                        colors = RadioButtonDefaults.colors(selectedColor = Red))
                    Text(label)
                }
            }
            OutlinedTextField(value = subLangs, onValueChange = { subLangs = it; Settings.setSubtitles(Settings.subMode, it) },
                singleLine = true, label = { Text("Languages (e.g. en,ar,fr)") }, modifier = Modifier.fillMaxWidth())
        }

        item { Section("About") }
        item {
            val version = remember {
                try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }
            }
            Text("Mownload $version • powered by yt-dlp", color = muted, fontSize = 12.sp)
            Text("Only download videos you have the right to save.", color = muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, color = Red, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 4.dp))
}

/** "primary:Movies/Clips" -> "Movies/Clips", "1A2B-3C4D:Videos" -> "SD card/Videos" */
private fun treeLabel(uri: Uri): String {
    val id = try { DocumentsContract.getTreeDocumentId(uri) } catch (_: Exception) { return "Chosen folder" }
    val vol = id.substringBefore(':')
    val path = id.substringAfter(':', "")
    val root = if (vol == "primary") "Phone" else "SD card"
    return if (path.isEmpty()) root else if (vol == "primary") path else "$root/$path"
}

// ====================================================================== file helpers

private fun openFile(ctx: Context, uri: Uri) {
    val type = ctx.contentResolver.getType(uri) ?: "video/*"
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app found to open this file", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(ctx, "The file was moved or deleted", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(ctx: Context, uri: Uri) {
    val type = try { ctx.contentResolver.getType(uri) } catch (_: Exception) { null } ?: "video/*"
    try {
        ctx.startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, "Can't share this file", Toast.LENGTH_SHORT).show()
    }
}
