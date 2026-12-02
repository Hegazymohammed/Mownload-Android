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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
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
import com.mownload.app.R
import com.mownload.app.Settings
import com.mownload.app.Task
import com.mownload.app.TaskState
import com.mownload.app.UpdateState
import com.mownload.app.Updater
import com.mownload.app.fmtTime
import kotlinx.coroutines.launch

// Brand: coral -> orange (same as the app icon)
val Coral = Color(0xFFFF5F6D)
val Amber = Color(0xFFFFA640)
val Red = Coral
val Green = Color(0xFF2A9D8F)
val Gold = Color(0xFFD4A017)
val BrandGradient = Brush.linearGradient(listOf(Coral, Amber))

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
        primary = Coral, onPrimary = Color.White, secondary = Green,
        background = Color(0xFF121212), surface = Color(0xFF1E1E1E), surfaceVariant = Color(0xFF2A2A2A),
        surfaceContainer = Color(0xFF1A1A1A),
    ) else lightColorScheme(
        primary = Coral, onPrimary = Color.White, secondary = Green,
        background = Color(0xFFF6F6F6), surface = Color.White, surfaceVariant = Color(0xFFECECEC),
        surfaceContainer = Color(0xFFFFFFFF),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Tablets, unfolded foldables, Chromebooks and TVs (≥ 600 dp wide) get a side navigation rail. Unit-tested. */
fun isWideScreen(widthDp: Int) = widthDp >= 600

/** Shown quality names: "Best" and "Audio only (MP3)" are translated, heights stay as they are. */
@Composable
fun qualityLabel(q: String) = when {
    q == "Best" -> stringResource(R.string.quality_best)
    q.startsWith("Audio") -> stringResource(R.string.quality_audio)
    else -> q
}

// ====================================================================== app shell

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    if (!Settings.onboardingDone) {
        OnboardingScreen { Settings.finishOnboarding() }
        return
    }
    var tab by vm::tab   // 0 Browse, 1 Download, 2 History, 3 Settings
    val ctx = LocalContext.current
    val browser = remember { BrowserState() }
    remember { createWebView(ctx, browser) }   // one browser, kept alive while switching tabs
    val snackbar = remember { SnackbarHostState() }
    val tasks by DownloadManager.tasks.collectAsState()
    val active = tasks.count { it.isActive || it.state == TaskState.QUEUED }
    val wide = isWideScreen(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)

    // ---- "Link copied" detection when the app comes to the front
    val clipboard = LocalClipboardManager.current
    val focused = LocalWindowInfo.current.isWindowFocused
    var clipLink by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        val text = try { clipboard.getText()?.text } catch (_: Exception) { null } ?: return@LaunchedEffect
        val link = Regex("https?://\\S+").find(text)?.value ?: return@LaunchedEffect
        if (link != Settings.lastClipboardLink && link != vm.url) clipLink = link
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Mownload", fontWeight = FontWeight.ExtraBold, fontSize = 22.sp,
                        style = MaterialTheme.typography.titleLarge.copy(brush = BrandGradient))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        bottomBar = {
            Column {
                MiniPlayer()
                // phones: tabs at the bottom; tablets / foldables / TV: tabs in a side rail (see below)
                if (!wide) NavigationBar {
                    (0..4).forEach { i ->
                        NavigationBarItem(selected = tab == i, onClick = { tab = i },
                            icon = { TabIcon(i) }, label = { Text(tabLabel(i, active), maxLines = 1) })
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Row(Modifier.fillMaxSize().padding(pad).imePadding()) {
        if (wide) NavigationRail {
            Spacer(Modifier.height(8.dp))
            (0..4).forEach { i ->
                NavigationRailItem(selected = tab == i, onClick = { tab = i },
                    icon = { TabIcon(i) }, label = { Text(tabLabel(i, active), maxLines = 1) })
            }
        }
        Column(Modifier.weight(1f).fillMaxSize()) {
            UpdateBanner()
            OutdatedBanner()
            CrashBanner()
            NoticeBanner()
            clipLink?.let { link ->
                ClipboardBanner(link,
                    onDownload = {
                        Settings.lastClipboardLink = link; clipLink = null
                        vm.url = link; vm.search(fromOtherApp = true); tab = 1   // clipboard = not typed by the user
                    },
                    onDismiss = { Settings.lastClipboardLink = link; clipLink = null })
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> BrowseTab(browser, active = true, onPrefetch = { vm.prefetch(it) }) { link, title ->
                        vm.url = link; vm.search(title); tab = 1   // open it in the Download tab, ready to pick a quality
                    }
                    1 -> HomeTab(vm, tasks, snackbar)
                    2 -> MusicTab()
                    3 -> HistoryTab()
                    else -> SettingsTab()
                }
                if (tab != 0) DisposableEffect(Unit) { browser.webView?.onPause(); onDispose { } }
            }
        }
        }
    }
}

@Composable
private fun TabIcon(i: Int) = when (i) {
    0 -> Icon(Icons.Default.PlayArrow, null)
    1 -> Icon(Icons.Default.Home, null)
    2 -> Text("♪", fontSize = 20.sp)
    3 -> Icon(Icons.Default.List, null)
    else -> Icon(Icons.Default.Settings, null)
}

@Composable
private fun tabLabel(i: Int, active: Int): String = when (i) {
    0 -> stringResource(R.string.tab_browse)
    1 -> if (active > 0) stringResource(R.string.tab_download_count, active) else stringResource(R.string.tab_download)
    2 -> stringResource(R.string.tab_music)
    3 -> stringResource(R.string.tab_history)
    else -> stringResource(R.string.tab_settings)
}

@Composable
private fun UpdateBanner() {
    val state by Updater.state.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info = when (val s = state) {
        is UpdateState.Available -> s.info.takeIf { it.version != Updater.dismissedVersion }
        is UpdateState.Failed -> s.info
        else -> null
    } ?: return
    Card(Modifier.fillMaxWidth().padding(10.dp), colors = CardDefaults.cardColors(containerColor = Coral.copy(alpha = 0.15f))) {
        Column(Modifier.padding(12.dp)) {
            Text("🎉 " + stringResource(R.string.update_available, info.version), fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.update_browser_hint), color = muted, fontSize = 12.sp)
            (state as? UpdateState.Failed)?.let { Text(it.message, color = muted, fontSize = 12.sp) }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.later)) }
                Button(onClick = { Updater.openDownload(ctx, info) },
                    colors = ButtonDefaults.buttonColors(containerColor = Coral)) { Text(stringResource(R.string.update_now)) }
            }
        }
    }
}

@Composable
private fun ClipboardBanner(link: String, onDownload: () -> Unit, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("📋 " + stringResource(R.string.clip_found), fontSize = 12.sp, color = muted)
                Text(link, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
            Button(onClick = onDownload, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.clip_download))
            }
        }
    }
}

// ====================================================================== Download tab

@Composable
private fun HomeTab(vm: MainViewModel, tasks: List<Task>, snackbar: SnackbarHostState) {
    val engineStatus by MownloadApp.engineStatus.collectAsState()
    val unmetered by DownloadManager.unmetered.collectAsState()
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
                placeholder = { Text(stringResource(R.string.paste_hint)) },
                trailingIcon = {
                    if (vm.url.isNotEmpty()) IconButton(onClick = { vm.url = "" }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() }),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    clipboard.getText()?.text?.trim()?.let { vm.url = it; focus.clearFocus(); vm.search() }
                }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.paste)) }
                Button(onClick = { focus.clearFocus(); vm.search() }, enabled = !vm.loading,
                    modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.search))
                }
            }
        }
        if (engineStatus.isNotEmpty()) item {
            Text(if (engineStatus == "…") stringResource(R.string.preparing_engine) else engineStatus,
                color = muted, fontSize = 13.sp)
        }
        if (vm.loading) item {
            // instant preview: title + thumbnail now, qualities a moment later
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    vm.previewThumb?.let {
                        AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(8.dp)).background(Color.Gray))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        vm.previewTitle?.let { Text(it, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Coral)
                            Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.reading_link), color = muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        vm.error?.let { e -> item { Text("⚠ $e", color = Color(0xFFE07A5F)) } }

        vm.info?.let { info ->
            item { InfoCard(vm, info, startDownload) }
            if (info.kind == "playlist") {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.selected_of, vm.selected.size, info.entries.size), color = muted,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.selectAll(true) }) { Text(stringResource(R.string.all)) }
                        TextButton(onClick = { vm.selectAll(false) }) { Text(stringResource(R.string.none)) }
                    }
                }
                items(info.entries, key = { "e" + it.index }) { e ->
                    Row(Modifier.fillMaxWidth().clickable { vm.toggle(e.index) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = e.index in vm.selected, onCheckedChange = { vm.toggle(e.index) },
                            colors = CheckboxDefaults.colors(checkedColor = Coral))
                        Text("${e.index}. ${e.title}", Modifier.weight(1f), maxLines = 2,
                            overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        e.duration?.let { Text(fmtTime(it), color = muted, fontSize = 12.sp) }
                    }
                }
            }
        }

        item { DownloadsHeader(tasks, Settings.wifiOnly && !unmetered) }
        if (tasks.isEmpty()) item { Text(stringResource(R.string.no_downloads), color = muted, fontSize = 13.sp) }
        items(tasks, key = { it.id }) { t ->
            TaskCard(t, Settings.wifiOnly && !unmetered, if (DownloadManager.waitingForNight) Settings.nightFrom else null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoCard(vm: MainViewModel, info: MediaInfo, onDownload: () -> Unit) {
    val ctx = LocalContext.current
    var sheet by remember { mutableStateOf(false) }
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
                    val playlistMeta = stringResource(R.string.playlist_meta, info.entries.size)
                    val meta = buildString {
                        append("🌐 ${info.site}")
                        if (info.kind == "playlist") append(" • $playlistMeta")
                        if (info.uploader.isNotEmpty()) append(" • ${info.uploader}")
                        if (info.kind == "video") append(" • ${fmtTime(info.duration)}")
                    }
                    Text(meta, color = muted, fontSize = 12.sp, maxLines = 2)
                }
            }
            Spacer(Modifier.height(10.dp))

            // ---- quality: opens a sheet that shows the file size of every option
            val size = info.sizes[vm.quality]
            OutlinedButton(onClick = { sheet = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.quality) + ": " + qualityLabel(vm.quality), Modifier.weight(1f))
                if (size != null) Text(stringResource(R.string.size_approx, Formatter.formatShortFileSize(ctx, size)),
                    color = muted, fontSize = 13.sp)
                Icon(Icons.Default.KeyboardArrowDown, null)
            }

            // ---- subtitles (not for MP3)
            if (!vm.quality.startsWith("Audio")) {
                Spacer(Modifier.height(6.dp))
                val labels = linkedMapOf("off" to stringResource(R.string.sub_off),
                    "file" to stringResource(R.string.sub_file), "embed" to stringResource(R.string.sub_embed))
                Picker(stringResource(R.string.subtitles), labels.values.toList(), labels[vm.subMode] ?: labels["off"]!!) { picked ->
                    vm.subMode = labels.entries.first { it.value == picked }.key
                }
                if (vm.subMode != "off") {
                    OutlinedTextField(value = vm.subLangs, onValueChange = { vm.subLangs = it }, singleLine = true,
                        label = { Text(stringResource(R.string.sub_langs_label)) }, modifier = Modifier.fillMaxWidth())
                    val avail = when {
                        info.kind == "playlist" -> stringResource(R.string.sub_playlist_note)
                        info.subLangs.isNotEmpty() -> stringResource(R.string.sub_available,
                            info.subLangs.take(12).joinToString(", ") + (if (info.subLangs.size > 12) "…" else "")) +
                            (if (info.autoSubs) " " + stringResource(R.string.sub_auto_suffix) else "")
                        info.autoSubs -> stringResource(R.string.sub_only_auto)
                        else -> stringResource(R.string.sub_none)
                    }
                    Text(avail, color = muted, fontSize = 12.sp)
                }
            }

            if (info.kind == "playlist") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = vm.makeFolder, onCheckedChange = { vm.makeFolder = it },
                        colors = CheckboxDefaults.colors(checkedColor = Coral))
                    Text(stringResource(R.string.save_folder_named), fontSize = 14.sp)
                }
                if (vm.makeFolder) OutlinedTextField(value = vm.folderName, onValueChange = { vm.folderName = it },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            val dest = Settings.saveFolderLabel + if (info.kind == "playlist" && vm.makeFolder)
                "/" + MainViewModel.safeName(vm.folderName.ifBlank { info.title }) else ""
            Text(stringResource(R.string.saves_to, dest), color = muted, fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 6.dp))
            Button(onClick = onDownload, modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(if (info.kind == "video") stringResource(R.string.btn_download)
                else stringResource(R.string.btn_download_selected, vm.selected.size), fontWeight = FontWeight.Bold)
            }
        }
    }

    if (sheet) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { sheet = false }, sheetState = state) {
            Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
                Text(stringResource(R.string.choose_quality), fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    modifier = Modifier.padding(bottom = 8.dp))
                Engine.qualityChoices(info).forEach { q ->
                    Row(Modifier.fillMaxWidth().selectable(vm.quality == q) { vm.quality = q; sheet = false }
                        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = vm.quality == q, onClick = { vm.quality = q; sheet = false },
                            colors = RadioButtonDefaults.colors(selectedColor = Coral))
                        Text(qualityLabel(q), Modifier.weight(1f), fontSize = 16.sp)
                        val s = info.sizes[q]
                        Text(if (s != null) Formatter.formatShortFileSize(ctx, s)
                            else if (info.kind == "video") stringResource(R.string.size_unknown) else "",
                            color = muted, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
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
private fun DownloadsHeader(tasks: List<Task>, waitingWifi: Boolean) {
    var menu by remember { mutableStateOf(false) }
    val running = tasks.count { it.isActive }
    val waiting = tasks.count { it.state == TaskState.QUEUED }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.downloads), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (running + waiting > 0) Text(stringResource(R.string.status_counts, running, waiting) +
                (if (Settings.fastMode) " • " + stringResource(R.string.fast_mode_tag) else "") +
                (if (waitingWifi) " • " + stringResource(R.string.waiting_wifi) else ""), color = muted, fontSize = 12.sp)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.pause_all)) },
                    onClick = { DownloadManager.pauseAll(); menu = false })
                DropdownMenuItem(text = { Text(stringResource(R.string.resume_all)) },
                    onClick = { DownloadManager.resumeAll(); menu = false })
                DropdownMenuItem(text = { Text(stringResource(R.string.clear_finished)) },
                    onClick = { DownloadManager.clearFinished(); menu = false })
            }
        }
    }
}

@Composable
private fun TaskCard(t: Task, waitingWifi: Boolean, nightStart: Int?) {
    val ctx = LocalContext.current
    val history by History.items.collectAsState()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text(t.prefix + t.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f), fontSize = 14.sp)
                Text(qualityLabel(t.quality).substringBefore(" (") + if (t.subMode != "off") " • CC" else "",
                    color = muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            val color = when (t.state) {
                TaskState.DONE -> Green; TaskState.PAUSED -> Gold
                TaskState.FAILED, TaskState.CANCELLED -> Color.Gray
                else -> Coral
            }
            LinearProgressIndicator(progress = { (t.progress / 100f).coerceIn(0f, 1f) }, color = color,
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
            Spacer(Modifier.height(6.dp))
            val running = buildString {
                append("%.1f%%".format(t.progress))
                if (t.size.isNotEmpty()) append(" " + stringResource(R.string.progress_of, t.size))
                if (t.speed.isNotEmpty()) append(" • ${t.speed}")
                if (t.eta >= 0) append(" • " + stringResource(R.string.eta, fmtTime(t.eta.toDouble())))
            }
            val status = when (t.state) {
                TaskState.QUEUED -> when {
                    waitingWifi -> stringResource(R.string.waiting_wifi)
                    nightStart != null -> stringResource(R.string.waiting_schedule, com.mownload.app.NightWindow.label(nightStart))
                    else -> stringResource(R.string.st_queued)
                }
                TaskState.RUNNING -> t.message.ifEmpty { running }
                TaskState.PROCESSING -> t.message.ifEmpty { stringResource(R.string.st_processing) }
                TaskState.PAUSED -> stringResource(R.string.st_paused, t.progress.toInt())
                TaskState.DONE -> stringResource(R.string.st_done)
                TaskState.FAILED -> "⚠ " + t.message
                TaskState.CANCELLED -> stringResource(R.string.st_cancelled)
            }
            Text(status, color = if (t.state == TaskState.DONE) Green else muted, fontSize = 12.sp, maxLines = 3)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                when (t.state) {
                    TaskState.QUEUED, TaskState.RUNNING -> {
                        TextButton(onClick = { DownloadManager.pause(t.id) }) { Text(stringResource(R.string.pause)) }
                        TextButton(onClick = { DownloadManager.cancel(t.id) }) { Text(stringResource(R.string.cancel)) }
                    }
                    TaskState.PAUSED -> {
                        TextButton(onClick = { DownloadManager.resume(t.id) }) { Text(stringResource(R.string.resume)) }
                        TextButton(onClick = { DownloadManager.cancel(t.id) }) { Text(stringResource(R.string.cancel)) }
                    }
                    TaskState.FAILED -> {
                        TextButton(onClick = { DownloadManager.resume(t.id) }) { Text(stringResource(R.string.retry)) }
                        TextButton(onClick = { DownloadManager.remove(t.id) }) { Text(stringResource(R.string.remove)) }
                    }
                    TaskState.DONE -> {
                        TextButton(onClick = { DownloadManager.remove(t.id) }) { Text(stringResource(R.string.remove)) }
                        Button(onClick = {
                            // play inside Mownload when possible, otherwise hand it to another app
                            val h = history.firstOrNull { it.uri == t.resultUri }
                            if (h != null && com.mownload.app.player.MediaKinds.isPlayable(h.fileName)) playFromHistory(ctx, history, h)
                            else t.resultUri?.let { openFile(ctx, Uri.parse(it)) }
                        }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) { Text(stringResource(R.string.open)) }
                    }
                    TaskState.CANCELLED -> TextButton(onClick = { DownloadManager.remove(t.id) }) { Text(stringResource(R.string.remove)) }
                    TaskState.PROCESSING -> {}
                }
            }
        }
    }
}

// ====================================================================== History tab

@Composable
private fun HistoryTab() {
    var screen by rememberSaveable { mutableStateOf("list") }   // "list" | "vault" | "storage" | "send"
    when (screen) {
        "vault" -> if (!com.mownload.app.KidsMode.enabled) { VaultScreen { screen = "list" }; return }
        "storage" -> { StorageScreen { screen = "list" }; return }
        "send" -> { SendToPcScreen { screen = "list" }; return }
    }
    val items by History.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<HistoryItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val movedMsg = stringResource(R.string.moved_to_vault)
    val moveFailedMsg = stringResource(R.string.vault_move_failed)
    val shown = if (query.isBlank()) items else items.filter {
        it.title.contains(query, true) || it.fileName.contains(query, true) || it.folder.contains(query, true)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                // the vault is hidden in Kids-safe mode
                if (!com.mownload.app.KidsMode.enabled) OutlinedButton(onClick = { screen = "vault" }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.vault), maxLines = 1, fontSize = 13.sp)
                }
                OutlinedButton(onClick = { screen = "storage" }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.storage), maxLines = 1, fontSize = 13.sp)
                }
                OutlinedButton(onClick = { screen = "send" }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.send_to_pc), maxLines = 1, fontSize = 13.sp)
                }
            }
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.history_search)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, null) } })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.history_count, shown.size, items.size,
                    Formatter.formatShortFileSize(ctx, items.sumOf { it.sizeBytes })), color = muted, fontSize = 12.sp,
                    modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.clear_list)) }
            }
        }
        if (items.isEmpty()) item { Text(stringResource(R.string.history_empty), color = muted) }
        items(shown, key = { it.id }) { h ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp)) {
                    Text(h.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                    Text(
                        DateFormat.getMediumDateFormat(ctx).format(h.time) + " " +
                            DateFormat.getTimeFormat(ctx).format(h.time) + " • " +
                            Formatter.formatShortFileSize(ctx, h.sizeBytes) + " • " + qualityLabel(h.quality).substringBefore(" ("),
                        color = muted, fontSize = 12.sp)
                    Text("📁 ${h.folder}", color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()) {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.open_with)) },
                                    onClick = { menu = false; openFile(ctx, Uri.parse(h.uri)) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.share)) },
                                    onClick = { menu = false; shareFile(ctx, Uri.parse(h.uri)) })
                                if (!com.mownload.app.KidsMode.enabled) DropdownMenuItem(text = { Text(stringResource(R.string.move_to_vault)) }, onClick = {
                                    menu = false
                                    scope.launch {
                                        val ok = com.mownload.app.Vault.moveIn(ctx, h)
                                        Toast.makeText(ctx, if (ok) movedMsg else moveFailedMsg, Toast.LENGTH_SHORT).show()
                                    }
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.delete)) },
                                    onClick = { menu = false; confirmDelete = h })
                            }
                        }
                        Button(onClick = {
                            if (com.mownload.app.player.MediaKinds.isPlayable(h.fileName)) playFromHistory(ctx, items, h)
                            else openFile(ctx, Uri.parse(h.uri))
                        }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                            Text(stringResource(if (com.mownload.app.player.MediaKinds.isPlayable(h.fileName)) R.string.play else R.string.open))
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { h ->
        val deleted = stringResource(R.string.deleted)
        val removedOnly = stringResource(R.string.removed_only)
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_text, h.title)) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = History.deleteFile(ctx, h)
                    Toast.makeText(ctx, if (ok) deleted else removedOnly, Toast.LENGTH_SHORT).show()
                    confirmDelete = null
                }) { Text(stringResource(R.string.delete_file), color = Coral) }
            },
            dismissButton = {
                TextButton(onClick = { History.remove(h.id); confirmDelete = null }) { Text(stringResource(R.string.remove_from_list)) }
            },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_title)) },
        text = { Text(stringResource(R.string.clear_text)) },
        confirmButton = { TextButton(onClick = { History.clear(); confirmClear = false }) { Text(stringResource(R.string.clear_list)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

// ====================================================================== Settings tab

@Composable
private fun SettingsTab() {
    // Kids-safe mode: Settings need the parent PIN
    if (com.mownload.app.KidsMode.enabled && !com.mownload.app.KidsMode.settingsUnlocked) {
        var ask by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("🧒🔒", fontSize = 48.sp)
            Text(stringResource(R.string.kids_settings_locked), modifier = Modifier.padding(16.dp))
            Button(onClick = { ask = true }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.unlock))
            }
        }
        if (ask) PinDialog(stringResource(R.string.kids_enter_pin), confirm = false, onDismiss = { ask = false }) { pin ->
            com.mownload.app.KidsMode.tryPin(pin).also {
                if (it == com.mownload.app.PinResult.Ok) { com.mownload.app.KidsMode.settingsUnlocked = true; ask = false }
            }
        }
        return
    }
    val ctx = LocalContext.current
    var pinDialog by remember { mutableStateOf<String?>(null) }   // "enable" | "disable"
    var showDiag by rememberSaveable { mutableStateOf(false) }
    if (showDiag) { DiagnosticsScreen { showDiag = false }; return }
    val scope = rememberCoroutineScope()
    var atOnce by remember { mutableIntStateOf(DownloadManager.atOnce) }
    var subLangs by remember { mutableStateOf(Settings.subLangs) }
    var lang by remember { mutableStateOf(Settings.currentLanguage(ctx)) }
    val updateState by Updater.state.collectAsState()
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
        if (Build.VERSION.SDK_INT >= 33) {
            item { Section(stringResource(R.string.set_language)) }
            item {
                listOf("" to stringResource(R.string.lang_system), "en" to stringResource(R.string.lang_en),
                    "ar" to stringResource(R.string.lang_ar)).forEach { (key, label) ->
                    Row(Modifier.fillMaxWidth().selectable(lang == key) { lang = key; Settings.setLanguage(ctx, key) },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = lang == key, onClick = { lang = key; Settings.setLanguage(ctx, key) },
                            colors = RadioButtonDefaults.colors(selectedColor = Coral))
                        Text(label)
                    }
                }
            }
        }

        item { Section(stringResource(R.string.set_appearance)) }
        item {
            listOf("system" to stringResource(R.string.theme_system), "light" to stringResource(R.string.theme_light),
                "dark" to stringResource(R.string.theme_dark)).forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().selectable(Settings.theme == key) { Settings.updateTheme(key) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = Settings.theme == key, onClick = { Settings.updateTheme(key) },
                        colors = RadioButtonDefaults.colors(selectedColor = Coral))
                    Text(label)
                }
            }
        }

        item { Section(stringResource(R.string.set_save_folder)) }
        item {
            Text("📁 ${Settings.saveFolderLabel}", fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.save_folder_hint), color = muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button(onClick = { folderPicker.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                    Text(stringResource(R.string.choose_folder))
                }
                if (Settings.saveTreeUri != null) OutlinedButton(onClick = { Settings.setSaveFolder(null, null) }) {
                    Text(stringResource(R.string.use_default_folder))
                }
            }
        }

        item { Section(stringResource(R.string.set_network)) }
        item {
            SwitchRow(stringResource(R.string.fast_mode), stringResource(R.string.fast_mode_hint), Settings.fastMode) {
                Settings.updateFastMode(it)
            }
            SwitchRow("📶 " + stringResource(R.string.wifi_only), stringResource(R.string.wifi_only_hint), Settings.wifiOnly) {
                Settings.updateWifiOnly(it); if (!it) DownloadManager.pump()
            }
            SwitchRow(stringResource(R.string.schedule_title), stringResource(R.string.schedule_hint), Settings.nightOnly) {
                Settings.updateNight(it); DownloadManager.pump()
            }
            if (Settings.nightOnly) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.schedule_from))
                HourPicker(Settings.nightFrom) { Settings.updateNight(true, from = it); DownloadManager.pump() }
                Text(stringResource(R.string.schedule_to))
                HourPicker(Settings.nightTo) { Settings.updateNight(true, to = it); DownloadManager.pump() }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.at_once))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { n ->
                    FilterChip(selected = atOnce == n, onClick = { DownloadManager.atOnce = n; atOnce = n },
                        label = { Text("$n") })
                }
            }
        }

        item { Section(stringResource(R.string.set_family)) }
        item {
            SwitchRow(stringResource(R.string.kids_mode), stringResource(R.string.kids_hint), com.mownload.app.KidsMode.enabled) {
                pinDialog = if (it) "enable" else "disable"
            }
        }

        item { Section(stringResource(R.string.set_subtitles)) }
        item {
            listOf("off" to stringResource(R.string.sub_off), "file" to stringResource(R.string.sub_file),
                "embed" to stringResource(R.string.sub_embed)).forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().selectable(Settings.subMode == key) { Settings.setSubtitles(key, subLangs) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = Settings.subMode == key, onClick = { Settings.setSubtitles(key, subLangs) },
                        colors = RadioButtonDefaults.colors(selectedColor = Coral))
                    Text(label)
                }
            }
            OutlinedTextField(value = subLangs, onValueChange = { subLangs = it; Settings.setSubtitles(Settings.subMode, it) },
                singleLine = true, label = { Text(stringResource(R.string.sub_langs_label)) }, modifier = Modifier.fillMaxWidth())
        }

        item { Section(stringResource(R.string.set_about)) }
        item {
            Text(stringResource(R.string.about_line, Updater.currentVersion(ctx)), color = muted, fontSize = 12.sp)
            Text(stringResource(R.string.legal_line), color = muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = { scope.launch { Updater.check(ctx) } },
                    enabled = updateState !is UpdateState.Checking) {
                    Text(stringResource(R.string.check_updates))
                }
                Spacer(Modifier.width(10.dp))
                Text(when (val s = updateState) {
                    UpdateState.Checking -> stringResource(R.string.checking)
                    UpdateState.UpToDate -> "✔ " + stringResource(R.string.up_to_date)
                    is UpdateState.Failed -> if (s.info == null) stringResource(R.string.update_failed, s.message) else ""
                    else -> ""
                }, color = muted, fontSize = 12.sp)
            }
            OutlinedButton(onClick = { showDiag = true }, modifier = Modifier.padding(top = 6.dp)) {
                Text(stringResource(R.string.diagnostics))
            }
        }
    }

    when (pinDialog) {
        "enable" -> PinDialog(stringResource(R.string.kids_set_pin), confirm = true, onDismiss = { pinDialog = null }) { pin ->
            com.mownload.app.KidsMode.enable(pin); pinDialog = null; com.mownload.app.PinResult.Ok
        }
        "disable" -> PinDialog(stringResource(R.string.kids_enter_pin), confirm = false, onDismiss = { pinDialog = null }) { pin ->
            com.mownload.app.KidsMode.disable(pin).also { if (it == com.mownload.app.PinResult.Ok) pinDialog = null }
        }
    }
}

@Composable
private fun HourPicker(minutes: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(com.mownload.app.NightWindow.label(minutes)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (0 until 24).forEach { h ->
                DropdownMenuItem(text = { Text(com.mownload.app.NightWindow.label(h * 60)) }, onClick = { onPick(h * 60); open = false })
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(hint, color = muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Coral))
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, color = Coral, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 4.dp))
}

/** "primary:Movies/Clips" -> "Movies/Clips", "1A2B-3C4D:Videos" -> "SD card/Videos" */
private fun treeLabel(uri: Uri): String {
    val id = try { DocumentsContract.getTreeDocumentId(uri) } catch (_: Exception) { return "…" }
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
        Toast.makeText(ctx, ctx.getString(R.string.no_app_open), Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(ctx, ctx.getString(R.string.file_gone), Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(ctx: Context, uri: Uri) {
    val type = try { ctx.contentResolver.getType(uri) } catch (_: Exception) { null } ?: "video/*"
    try {
        ctx.startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ctx.getString(R.string.share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, ctx.getString(R.string.cant_share), Toast.LENGTH_SHORT).show()
    }
}
