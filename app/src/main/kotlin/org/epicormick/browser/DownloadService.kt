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
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.epicormick.browser.downloads.DownloadLog
import org.epicormick.browser.downloads.DownloadRecord

/** The notification's title, text and progress (percent, or null when a size is unknown) for the running downloads. */
class DownloadLines(val title: String, val text: String, val percent: Int?)

/**
 * What the notification says about [running]. A private download gives away neither name nor site: the
 * notification shows on the lock screen.
 */
fun downloadLines(running: List<DownloadRecord>, bytesPerSecond: Long? = null): DownloadLines {
    if (running.isEmpty()) return DownloadLines("Downloading", "", null)
    val total = running.sumOf { it.total.coerceAtLeast(0) }
    val done = running.sumOf { it.done }
    val known = running.all { it.total > 0 }
    val percent = if (known && total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else null
    val sizes = if (known) "${formatSize(done)} of ${formatSize(total)}" else formatSize(done)
    val progress = listOfNotNull(
        sizes,
        bytesPerSecond?.takeIf { it > 0 }?.let(::formatSpeed),
        if (known) formatTimeLeft(total - done, bytesPerSecond) else null,
    ).joinToString(" · ")
    return if (running.size == 1) {
        val one = running.single()
        DownloadLines(if (one.isPrivate) "Downloading" else one.fileName, progress, percent)
    } else {
        DownloadLines("Downloading ${running.size} files", progress, percent)
    }
}

/**
 * Runs while a download does. Without it Android cuts an app off from the network about a minute after it
 * leaves the screen and a large file stops half way. The notification shows the progress and can cancel.
 * Posting it needs no permission, but on Android 13 and later it is only listed in the Task Manager until the
 * user allows notifications for the app in Android's settings (the app does not ask).
 */
class DownloadService : Service() {
    private val scope: CoroutineScope = MainScope()
    private var lastStartId = 0
    private val meter = SpeedMeter()
    private var speed: Long? = null

    private val downloader get() = (application as EpicormickApp).downloader

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW),
        )
        scope.launch(Dispatchers.Main.immediate) {
            downloader.log.collect { log -> show(log) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Android wants the notification within seconds of every startForegroundService.
        startForeground(ID, notification(downloader.log.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (intent?.action == ACTION_CANCEL) downloader.cancelAll()
        // A killed process has no downloads to carry on: do not come back.
        return START_NOT_STICKY
    }

    private fun show(log: DownloadLog) {
        if (log.running().isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(lastStartId)
            return
        }
        speed = meter.update(System.currentTimeMillis(), log.running().sumOf { it.done })
        notifyDownloads(notification(log))
    }

    // The posting needs no permission; without the user's allowance it is simply not shown.
    @android.annotation.SuppressLint("MissingPermission", "NotificationPermission")
    private fun notifyDownloads(notification: Notification) {
        getSystemService(NotificationManager::class.java).notify(ID, notification)
    }

    private fun notification(log: DownloadLog): Notification {
        val lines = downloadLines(log.running(), speed)
        val open = PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(
            this,
            0,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(lines.title)
            .setContentText(lines.text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setProgress(100, lines.percent ?: 0, lines.percent == null)
            .addAction(Notification.Action.Builder(null, "Cancel", cancel).build())
            .build()
    }

    /**
     * Not expected for a special use service. If Android ever cuts the service short, only the service stops: the
     * downloads go on while the app is alive (cancelling them here made every download fail within seconds when
     * the type was dataSync, whose time allowance was already used up).
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 2
        private const val ACTION_CANCEL = "org.epicormick.browser.downloads.CANCEL"

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DownloadService::class.java))
            } catch (e: IllegalStateException) {
                // Android refuses a start from the background; the downloads still run while the app is alive.
                android.util.Log.w("Epicormick", "Could not start the download service", e)
            }
        }
    }
}
