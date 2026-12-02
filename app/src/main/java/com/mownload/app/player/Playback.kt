package com.mownload.app.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.mownload.app.MownloadApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** [isPrivate] = from the vault: neutral title everywhere, no screenshots (security fix #4). */
/**
 * Blocks screenshots, screen recording and the Recent-apps preview while [secure] is true
 * (used for the vault and for vault playback — security fix #4).
 */
@androidx.compose.runtime.Composable
fun SecureWindow(secure: Boolean) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity ?: return
    androidx.compose.runtime.DisposableEffect(secure) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        if (secure) activity.window.addFlags(flag) else activity.window.clearFlags(flag)
        onDispose { if (secure) activity.window.clearFlags(flag) }
    }
}

data class PlayItem(val uri: String, val title: String, val isVideo: Boolean, val isPrivate: Boolean = false)

/** What the mini player / player screen shows. */
data class NowPlaying(val title: String, val isVideo: Boolean, val isPlaying: Boolean, val hasMedia: Boolean,
                      val isPrivate: Boolean = false)

/** App-wide access to the player running in [PlaybackService]. */
object Playback {
    private var future: ListenableFuture<MediaController>? = null
    private val _controller = MutableStateFlow<MediaController?>(null)
    val controller: StateFlow<MediaController?> = _controller
    private val _now = MutableStateFlow(NowPlaying("", false, false, false))
    val now: StateFlow<NowPlaying> = _now

    /** Sleep timer: when it will pause (epoch ms), or null */
    private val _sleepAt = MutableStateFlow<Long?>(null)
    val sleepAt: StateFlow<Long?> = _sleepAt
    private var sleepJob: Job? = null

    fun connect(context: Context, onReady: (MediaController) -> Unit = {}) {
        _controller.value?.let { onReady(it); return }
        val f = future ?: MediaController.Builder(context.applicationContext,
            SessionToken(context.applicationContext, ComponentName(context.applicationContext, PlaybackService::class.java)))
            .buildAsync().also { future = it }
        f.addListener({
            val c = f.get()
            if (_controller.value == null) {
                _controller.value = c
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = update(player)
                })
                update(c)
            }
            onReady(c)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun update(p: Player) {
        val md = p.mediaMetadata
        _now.value = NowPlaying(md.title?.toString().orEmpty(), md.extras?.getBoolean("video") == true,
            p.isPlaying, p.mediaItemCount > 0, md.extras?.getBoolean("private") == true)
    }

    /** Plays a list (e.g. all your music) starting at [start]; videos also open the full-screen player. */
    fun play(context: Context, items: List<PlayItem>, start: Int = 0, shuffle: Boolean = false) {
        if (items.isEmpty()) return
        connect(context) { c ->
            c.setMediaItems(items.map { it.toMediaItem() }, start.coerceIn(0, items.size - 1), 0)
            c.shuffleModeEnabled = shuffle
            c.prepare(); c.play()
        }
        if (items.getOrNull(start)?.isVideo == true) {
            context.startActivity(Intent(context, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun togglePlay() = _controller.value?.let { if (it.isPlaying) it.pause() else it.play() }

    fun stop() = _controller.value?.let { it.stop(); it.clearMediaItems(); setSleepTimer(0) }

    /** Pause playback after [minutes]; 0 cancels. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) { _sleepAt.value = null; return }
        _sleepAt.value = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = MownloadApp.appScope.launch(Dispatchers.Main) {
            delay(minutes * 60_000L)
            _controller.value?.pause()
            _sleepAt.value = null
        }
    }

    private fun PlayItem.toMediaItem(): MediaItem = MediaItem.Builder()
        .setUri(Uri.parse(uri))
        // private items: don't expose the file path to the notification / lock screen / Bluetooth
        .setMediaId(if (isPrivate) "private-" + uri.hashCode().toUInt() else uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title)
            .setExtras(bundleOf("video" to isVideo, "private" to isPrivate)).build())
        .build()
}
