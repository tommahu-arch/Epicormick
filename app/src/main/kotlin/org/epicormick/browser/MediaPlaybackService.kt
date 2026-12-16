/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.epicormick.browser.engine.MediaPlayback

/** The two lines of the media controls. A private tab gives away neither title nor site. */
fun mediaLines(playback: MediaPlayback): Pair<String, String> =
    if (playback.private) {
        "Media playing" to ""
    } else {
        val host = playback.pageUrl.substringAfter("://", "").substringBefore('/').removePrefix("www.")
        playback.title.ifEmpty { host.ifEmpty { "Media playing" } } to playback.artist.ifEmpty { host }
    }

/**
 * Runs while a page plays audio or video. Without it Android cuts an app off from the network about a minute
 * after it leaves the screen, and the stream stalls for good. It stays for [PAUSE_LIMIT_MS] after a pause, so
 * that playing again from the controls still finds the network.
 */
class MediaPlaybackService : Service() {
    private val scope: CoroutineScope = MainScope()
    private var session: MediaSession? = null
    private var expiry: Job? = null

    private val media get() = (application as EpicormickApp).engine.media

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Media playback", NotificationManager.IMPORTANCE_LOW),
        )
        session = MediaSession(this, "Epicormick").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = media.play()
                override fun onPause() = media.pause()
                override fun onStop() = media.stop()
            })
            isActive = true
        }
        // Android wants the notification at once; the collector below fills it in.
        startForeground(ID, notification(media.playback.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        scope.launch(Dispatchers.Main.immediate) { media.playback.collect(::show) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> media.play()
            ACTION_PAUSE -> media.pause()
        }
        // Nothing to play after the process was killed: do not come back.
        return START_NOT_STICKY
    }

    private fun show(playback: MediaPlayback?) {
        if (playback == null) return stopSelf()
        val (title, line) = mediaLines(playback)
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, line)
                .build(),
        )
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP,
                )
                .setState(
                    if (playback.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (playback.playing) 1f else 0f,
                )
                .build(),
        )
        notifyMedia(notification(playback))
        expiry?.cancel()
        expiry = if (playback.playing) {
            null
        } else {
            scope.launch {
                delay(PAUSE_LIMIT_MS)
                stopSelf()
            }
        }
    }

    // A notification of a media session needs no permission to be posted.
    @android.annotation.SuppressLint("MissingPermission", "NotificationPermission")
    private fun notifyMedia(notification: Notification) {
        getSystemService(NotificationManager::class.java).notify(ID, notification)
    }

    private fun notification(playback: MediaPlayback?): Notification {
        val (title, line) = playback?.let(::mediaLines) ?: ("Media playing" to "")
        val playing = playback?.playing != false
        val toggle = PendingIntent.getService(
            this,
            0,
            Intent(this, MediaPlaybackService::class.java).setAction(if (playing) ACTION_PAUSE else ACTION_PLAY),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(line)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, icon), if (playing) "Pause" else "Play", toggle).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0))
            .build()
    }

    /** Swiped away from the recent apps: that means stop. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        media.pause()
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "media"
        private const val ID = 1
        private const val ACTION_PLAY = "org.epicormick.browser.media.PLAY"
        private const val ACTION_PAUSE = "org.epicormick.browser.media.PAUSE"
        private const val PAUSE_LIMIT_MS = 10 * 60 * 1000L

        private var running = false

        /** Starts the service when something plays; once up it follows the player by itself. */
        fun follow(context: Context, playback: MediaPlayback?) {
            if (running || playback?.playing != true) return
            try {
                context.startForegroundService(Intent(context, MediaPlaybackService::class.java))
            } catch (e: IllegalStateException) {
                // Android refuses a start from the background (a page that begins to play out of sight).
                android.util.Log.w("Epicormick", "Could not start media playback", e)
            }
        }
    }
}
