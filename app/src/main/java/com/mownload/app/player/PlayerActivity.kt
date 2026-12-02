package com.mownload.app.player

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.mownload.app.R
import com.mownload.app.ui.MownloadTheme

/** Full-screen video player: picture-in-picture, speed and sleep timer. Audio continues in the background. */
class PlayerActivity : ComponentActivity() {
    private var inPip by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Playback.connect(this)
        if (Build.VERSION.SDK_INT >= 31) setPictureInPictureParams(pipParams(auto = true))
        setContent {
            // security fix #4: vault videos can't be screenshotted or seen in the Recent apps preview
            val now by Playback.now.collectAsState()
            SecureWindow(now.isPrivate)
            MownloadTheme { PlayerScreen(inPip, onPip = { enterPip() }, onClose = { finish() }) }
        }
    }

    private fun pipParams(auto: Boolean): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(auto) }
        .build()

    private fun enterPip() { enterPictureInPictureMode(pipParams(auto = true)) }

    // Android 10-11: go to picture-in-picture when the user presses Home during a video
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && Playback.now.value.isPlaying && Playback.now.value.isVideo) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }
}

@Composable
private fun PlayerScreen(inPip: Boolean, onPip: () -> Unit, onClose: () -> Unit) {
    val controller by Playback.controller.collectAsState()
    val now by Playback.now.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        controller?.let { c ->
            AndroidView(factory = { ctx -> PlayerView(ctx).apply { player = c; setShowSubtitleButton(true) } },
                update = { it.useController = !inPip; it.player = c },
                modifier = Modifier.fillMaxSize())
        }
        if (!inPip) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("✕", color = Color.White) }
                Text(now.title, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
                SpeedButton()
                SleepButton()
                if (now.isVideo) TextButton(onClick = onPip) { Text("⧉", color = Color.White) }
            }
        }
    }
}

@Composable
fun SpeedButton(color: Color = Color.White) {
    var open by remember { mutableStateOf(false) }
    val controller by Playback.controller.collectAsState()
    var speed by remember { mutableStateOf(controller?.playbackParameters?.speed ?: 1f) }
    Box {
        TextButton(onClick = { open = true }) { Text("${speed}×", color = color) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                DropdownMenuItem(text = { Text("${s}×") }, onClick = { controller?.setPlaybackSpeed(s); speed = s; open = false })
            }
        }
    }
}

@Composable
fun SleepButton(color: Color = Color.White) {
    var open by remember { mutableStateOf(false) }
    val sleepAt by Playback.sleepAt.collectAsState()
    Box {
        TextButton(onClick = { open = true }) { Text(if (sleepAt != null) "🌙✓" else "🌙", color = color) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(stringResource(R.string.sleep_timer), modifier = Modifier.padding(12.dp))
            listOf(15, 30, 45, 60, 90).forEach { m ->
                DropdownMenuItem(text = { Text(stringResource(R.string.sleep_minutes, m)) },
                    onClick = { Playback.setSleepTimer(m); open = false })
            }
            if (sleepAt != null) DropdownMenuItem(text = { Text(stringResource(R.string.sleep_off)) },
                onClick = { Playback.setSleepTimer(0); open = false })
        }
    }
}
