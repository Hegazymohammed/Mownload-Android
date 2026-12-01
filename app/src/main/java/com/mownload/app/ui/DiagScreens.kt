package com.mownload.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mownload.app.R
import com.mownload.app.RemoteConfigStore
import com.mownload.app.Settings
import com.mownload.app.UpdateState
import com.mownload.app.Updater
import com.mownload.app.diag.CrashReporter
import com.mownload.app.diag.DeviceInfo
import com.mownload.app.diag.EventLog
import com.mownload.app.diag.Reports
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Opens the share sheet (email, Telegram, WhatsApp…) with the report — nothing is sent automatically. */
fun shareText(ctx: Context, subject: String, text: String) {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text), subject)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens a new GitHub issue with the report filled in (shortened to fit in a link). */
fun reportOnGithub(ctx: Context, title: String, text: String) {
    val url = "https://github.com/Hegazymohammed/Mownload-Android/issues/new?title=" + Uri.encode(title) +
        "&body=" + Uri.encode("```\n" + text.take(5500) + "\n```")
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** "Mownload closed unexpectedly — send report?" shown once after a crash. */
@Composable
fun CrashBanner() {
    val pending by CrashReporter.pending.collectAsState()
    if (pending.isEmpty()) return
    val ctx = LocalContext.current
    val title = stringResource(R.string.crash_title)
    Card(Modifier.fillMaxWidth().padding(10.dp), colors = CardDefaults.cardColors(containerColor = Coral.copy(alpha = 0.15f))) {
        Column(Modifier.padding(12.dp)) {
            Text("⚠ $title", fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.crash_text), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { CrashReporter.clearPending() }) { Text(stringResource(R.string.dismiss)) }
                TextButton(onClick = { reportOnGithub(ctx, title, CrashReporter.pendingText()); CrashReporter.clearPending() }) {
                    Text(stringResource(R.string.report_github))
                }
                Button(onClick = { shareText(ctx, "Mownload: $title", CrashReporter.pendingText()); CrashReporter.clearPending() },
                    colors = ButtonDefaults.buttonColors(containerColor = Coral)) { Text(stringResource(R.string.send_report)) }
            }
        }
    }
}

/** A message sent through config.json (e.g. "YouTube is having problems, we're on it"), dismissible. */
@Composable
fun NoticeBanner() {
    val cfg by RemoteConfigStore.current.collectAsState()
    val lang = Locale.getDefault().language
    val text = cfg.notice(lang)
    if (cfg.noticeId.isBlank() || text.isBlank() || Settings.isNoticeDismissed(cfg.noticeId)) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📢 $text", Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 14.sp)
            TextButton(onClick = { Settings.dismissNotice(cfg.noticeId) }) { Text(stringResource(R.string.dismiss)) }
        }
    }
}

/** Shown when config.json says this app version is too old to work (e.g. after a big YouTube change). */
@Composable
fun OutdatedBanner() {
    val cfg by RemoteConfigStore.current.collectAsState()
    val ctx = LocalContext.current
    if (!Updater.isNewer(cfg.minVersion, Updater.currentVersion(ctx))) return
    val update by Updater.state.collectAsState()
    if (update is UpdateState.Available) return   // the update banner is already showing
    val scope = rememberCoroutineScope()
    Card(Modifier.fillMaxWidth().padding(10.dp), colors = CardDefaults.cardColors(containerColor = Coral.copy(alpha = 0.2f))) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("⚠ " + stringResource(R.string.outdated), Modifier.weight(1f), fontSize = 14.sp)
            Button(onClick = { scope.launch { Updater.check(ctx) } }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.update_now))
            }
        }
    }
}

/** Settings → About → Diagnostics: the recent events with timings, shareable. */
@Composable
fun DiagnosticsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val events by EventLog.events.collectAsState()
    val timeFmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
    val title = stringResource(R.string.diagnostics)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
            Text(stringResource(R.string.diag_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                Button(onClick = {
                    shareText(ctx, "Mownload diagnostics",
                        Reports.build("Diagnostics", DeviceInfo.current(Updater.currentVersion(ctx)), events, lastEvents = 150))
                }, enabled = events.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                    Text(stringResource(R.string.share_report))
                }
                OutlinedButton(onClick = { EventLog.clear() }, enabled = events.isNotEmpty()) { Text(stringResource(R.string.clear)) }
            }
            if (events.isEmpty()) Text(stringResource(R.string.diag_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(events.reversed().take(150)) { e ->
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Row {
                    Text(e.kind, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f),
                        color = if (e.kind.endsWith("failed")) Coral else MaterialTheme.colorScheme.onSurface)
                    if (e.ms >= 0) Text(if (e.ms >= 1000) "%.1f s".format(e.ms / 1000.0) else "${e.ms} ms",
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
                Text(timeFmt.format(Date(e.time)) + " • " + e.detail, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
