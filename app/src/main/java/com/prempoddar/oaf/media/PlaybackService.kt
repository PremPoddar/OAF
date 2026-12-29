package com.prempoddar.oaf.media

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.prempoddar.oaf.MainActivity

/**
 * Plays audio and video for the whole app, so music keeps going with the screen off and shows
 * its controls on the lock screen and in the notification shade.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        SleepTimer.attach(player)
    }

    /**
     * Only OAF itself and the system (lock screen, notification shade, headset buttons via
     * Bluetooth) may connect. The service is exported so the system can reach it, but any
     * other app binding a MediaController could otherwise read the queue and file names,
     * control playback, and make OAF play arbitrary URIs with OAF's storage access.
     */
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val uid = controllerInfo.uid
        val pkg = controllerInfo.packageName
        val allowed = uid == android.os.Process.myUid() ||
            uid == android.os.Process.SYSTEM_UID ||
            pkg == packageName || pkg == "android" ||
            pkg == "com.android.systemui" || pkg == "com.android.bluetooth"
        return if (allowed) session else null
    }

    /** Swiping OAF away stops playback unless something is actually playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        SleepTimer.cancel()
        super.onDestroy()
    }
}
