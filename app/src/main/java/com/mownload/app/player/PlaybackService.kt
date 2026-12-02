package com.mownload.app.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommands

/**
 * The one player of the app. Runs as a service so music keeps playing with the screen off,
 * and shows the standard media notification / lock-screen controls automatically.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)   // pause when headphones are unplugged
            .build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, PlayerActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(Gatekeeper()).build()
    }

    /**
     * Security fix #3: the service must be visible to Android (for the notification, lock screen, Bluetooth
     * and car controls), but other apps must not be able to control the player or read what's playing.
     */
    private inner class Gatekeeper : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val decision = ControllerPolicy.decide(
                isOwnApp = controller.packageName == packageName,
                isNotification = session.isMediaNotificationController(controller),
                isTrustedSystem = controller.isTrusted,
            )
            return when (decision) {
                ControllerPolicy.Access.FULL -> super.onConnect(session, controller)
                ControllerPolicy.Access.PLAYBACK_ONLY -> MediaSession.ConnectionResult.accept(
                    SessionCommands.EMPTY,
                    Player.Commands.Builder().addAllCommands()
                        .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS).build())
                ControllerPolicy.Access.DENY -> MediaSession.ConnectionResult.reject()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/** Who may control the player (pure + unit-tested). */
object ControllerPolicy {
    enum class Access { FULL, PLAYBACK_ONLY, DENY }

    fun decide(isOwnApp: Boolean, isNotification: Boolean, isTrustedSystem: Boolean): Access = when {
        isOwnApp || isNotification -> Access.FULL
        isTrustedSystem -> Access.PLAYBACK_ONLY   // lock screen, Bluetooth, car: play/pause/skip, but can't swap the playlist
        else -> Access.DENY                        // any other app
    }
}
