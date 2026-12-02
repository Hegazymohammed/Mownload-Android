package com.mownload.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.text.format.DateFormat
import android.text.format.Formatter
import android.util.LruCache
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.mownload.app.History
import com.mownload.app.HistoryItem
import com.mownload.app.R
import com.mownload.app.StorageReport
import com.mownload.app.Vault
import com.mownload.app.VaultItem
import com.mownload.app.player.MediaKinds
import com.mownload.app.player.PlayItem
import com.mownload.app.player.Playback
import com.mownload.app.player.SleepButton
import com.mownload.app.player.SpeedButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val mutedColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/** Plays [item] inside Mownload, with the other files of the same kind (videos or songs) as the queue. */
fun playFromHistory(ctx: android.content.Context, all: List<HistoryItem>, item: HistoryItem) {
    val video = MediaKinds.isVideo(item.fileName)
    val list = all.filter { if (video) MediaKinds.isVideo(it.fileName) else MediaKinds.isAudio(it.fileName) }
    Playback.play(ctx, list.map { PlayItem(it.uri, it.title, video) }, list.indexOfFirst { it.id == item.id }.coerceAtLeast(0))
}

// ====================================================================== cover art

private val artCache = LruCache<String, Bitmap>(60)

/** Album art embedded in the MP3 (yt-dlp adds the video thumbnail), or a gradient note. */
@Composable
fun CoverArt(uri: String, size: Int = 52) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(artCache.get(uri), uri) {
        if (value == null) value = withContext(Dispatchers.IO) {
            try {
                MediaMetadataRetriever().run {
                    setDataSource(ctx, Uri.parse(uri))
                    val bytes = embeddedPicture; release()
                    bytes?.let {
                        BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 4 })
                    }?.also { b -> artCache.put(uri, b) }
                }
            } catch (_: Exception) { null }
        }
    }
    val m = Modifier.size(size.dp).clip(RoundedCornerShape(10.dp))
    if (bmp != null) Image(bmp!!.asImageBitmap(), null, m, contentScale = ContentScale.Crop)
    else Box(m.background(BrandGradient), contentAlignment = Alignment.Center) { Text("♪", color = Color.White, fontSize = (size / 2).sp) }
}

// ====================================================================== Music tab

@Composable
fun MusicTab() {
    val ctx = LocalContext.current
    val all by History.items.collectAsState()
    val songs = all.filter { MediaKinds.isAudio(it.fileName) }
    val sleepAt by Playback.sleepAt.collectAsState()
    val play = { start: Int, shuffle: Boolean ->
        Playback.play(ctx, songs.map { PlayItem(it.uri, it.title, false) }, start, shuffle)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.music_count, songs.size), fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    modifier = Modifier.weight(1f))
                SleepButton(color = MaterialTheme.colorScheme.onSurface)
            }
            sleepAt?.let { Text(stringResource(R.string.sleep_active, DateFormat.getTimeFormat(ctx).format(it)),
                color = mutedColor, fontSize = 12.sp) }
            if (songs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Button(onClick = { play(0, false) }, colors = ButtonDefaults.buttonColors(containerColor = Coral),
                    modifier = Modifier.weight(1f)) { Text(stringResource(R.string.play_all)) }
                OutlinedButton(onClick = { play((songs.indices).random(), true) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.shuffle))
                }
            }
        }
        if (songs.isEmpty()) item { Text(stringResource(R.string.music_empty), color = mutedColor) }
        items(songs.size, key = { songs[it].id }) { i ->
            val s = songs[i]
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { play(i, false) }.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CoverArt(s.uri)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(Formatter.formatShortFileSize(ctx, s.sizeBytes), color = mutedColor, fontSize = 12.sp)
                }
            }
        }
    }
}

// ====================================================================== mini player

@Composable
fun MiniPlayer() {
    val now by Playback.now.collectAsState()
    val ctx = LocalContext.current
    if (!now.hasMedia) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().clickable {
            ctx.startActivity(android.content.Intent(ctx, com.mownload.app.player.PlayerActivity::class.java))
        }.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (now.isVideo) "🎬" else "🎵", fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), fontSize = 14.sp)
            SpeedButton(color = MaterialTheme.colorScheme.onSurface)
            TextButton(onClick = { Playback.togglePlay() }) { Text(if (now.isPlaying) "⏸" else "▶", fontSize = 20.sp) }
            TextButton(onClick = { Playback.stop() }) { Text("✕") }
        }
    }
}

// ====================================================================== Vault

@Composable
fun VaultScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val unlocked by Vault.unlocked.collectAsState()
    val items by Vault.items.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<VaultItem?>(null) }
    val authenticators = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_WEAK or DEVICE_CREDENTIAL else BIOMETRIC_WEAK
    val canAuth = BiometricManager.from(ctx).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS ||
        (Build.VERSION.SDK_INT < 30 && (ctx.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true))
    val title = stringResource(R.string.vault_unlock)
    val sub = stringResource(R.string.vault_unlock_sub)
    fun unlock() {
        val activity = ctx as? FragmentActivity ?: return
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(ctx), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { Vault.setUnlocked(true) }
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(sub).apply {
            if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(authenticators)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        prompt.authenticate(info)
    }
    LaunchedEffect(Unit) { if (!unlocked && canAuth) unlock() }
    // security fix #4: no screenshots / Recent-apps preview of the vault
    com.mownload.app.player.SecureWindow(true)
    val privateVideo = stringResource(R.string.vault_private_video)
    val privateAudio = stringResource(R.string.vault_private_audio)

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.vault), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            if (unlocked) TextButton(onClick = { Vault.setUnlocked(false); onClose() }) { Text(stringResource(R.string.lock)) }
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        when {
            !canAuth -> Text(stringResource(R.string.vault_no_lock), color = mutedColor)
            !unlocked -> Button(onClick = { unlock() }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.vault_unlock))
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (items.isEmpty()) item { Text(stringResource(R.string.vault_empty), color = mutedColor) }
                items(items, key = { it.id }) { v ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(v.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(Formatter.formatShortFileSize(ctx, v.sizeBytes), color = mutedColor, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                TextButton(onClick = { confirm = v }) { Text(stringResource(R.string.delete)) }
                                val movedOut = stringResource(R.string.moved_out)
                                TextButton(onClick = {
                                    scope.launch { if (Vault.moveOut(ctx, v)) Toast.makeText(ctx, movedOut, Toast.LENGTH_SHORT).show() }
                                }) { Text(stringResource(R.string.move_out)) }
                                if (MediaKinds.isPlayable(v.fileName)) Button(onClick = {
                                    scope.launch {
                                        // decrypted to a private temp file; shown everywhere as "Private video"
                                        val f = Vault.fileForPlayback(v)
                                        val video = MediaKinds.isVideo(v.fileName)
                                        Playback.play(ctx, listOf(PlayItem(Uri.fromFile(f).toString(),
                                            if (video) privateVideo else privateAudio, video, isPrivate = true)))
                                    }
                                }, colors = ButtonDefaults.buttonColors(containerColor = Coral)) { Text(stringResource(R.string.play)) }
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { v ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.vault_delete_text, v.title)) },
            confirmButton = { TextButton(onClick = { Vault.delete(v); confirm = null }) { Text(stringResource(R.string.delete_file), color = Coral) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

// ====================================================================== Storage manager

@Composable
fun StorageScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val items by History.items.collectAsState()
    val selected = remember { mutableStateListOf<String>() }
    val dups = remember(items) { StorageReport.duplicates(items) }
    // pre-select the older copies of each duplicate group (the newest stays)
    LaunchedEffect(dups) { selected.clear(); dups.forEach { g -> selected.addAll(g.drop(1).map { it.id }) } }
    val free = remember { try { StatFs(Environment.getExternalStorageDirectory().path).availableBytes } catch (_: Exception) { 0L } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.storage), fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
            }
            Text(stringResource(R.string.storage_used, Formatter.formatShortFileSize(ctx, StorageReport.totalBytes(items))))
            Text(stringResource(R.string.storage_free, Formatter.formatShortFileSize(ctx, free)), color = mutedColor)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.duplicates), color = Coral, fontWeight = FontWeight.Bold)
            HorizontalDivider()
            if (dups.isEmpty()) Text(stringResource(R.string.no_duplicates), color = mutedColor, modifier = Modifier.padding(vertical = 6.dp))
        }
        dups.forEach { g -> items(g, key = { "d" + it.id }) { h -> SelectRow(h, h.id in selected) { if (it) selected += h.id else selected -= h.id } } }
        item {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.biggest), color = Coral, fontWeight = FontWeight.Bold)
            HorizontalDivider()
        }
        items(StorageReport.biggest(items), key = { "b" + it.id }) { h ->
            SelectRow(h, h.id in selected) { if (it) selected += h.id else selected -= h.id }
        }
        item {
            val freedTpl = stringResource(R.string.freed, "%s")
            Button(onClick = {
                val chosen = items.filter { it.id in selected }
                val bytes = chosen.sumOf { it.sizeBytes }
                chosen.forEach { History.deleteFile(ctx, it) }
                selected.clear()
                Toast.makeText(ctx, freedTpl.replace("%s", Formatter.formatShortFileSize(ctx, bytes)), Toast.LENGTH_SHORT).show()
            }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Coral)) {
                Text(stringResource(R.string.delete_selected, selected.size))
            }
        }
    }
}

@Composable
private fun SelectRow(h: HistoryItem, checked: Boolean, onCheck: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable { onCheck(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheck, colors = CheckboxDefaults.colors(checkedColor = Coral))
        Column(Modifier.weight(1f)) {
            Text(h.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(Formatter.formatShortFileSize(ctx, h.sizeBytes) + " • " + DateFormat.getMediumDateFormat(ctx).format(h.time),
                color = mutedColor, fontSize = 12.sp)
        }
    }
}
