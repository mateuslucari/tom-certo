package io.github.tomcerto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val CHANNEL = "downloads"
private const val NOTIFICATION = 2

/** Mantém a fila de downloads viva com o app em segundo plano. */
@UnstableApi
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var shown = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW),
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tomcerto:downloads")
            .also { it.acquire(3 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val tasks = Downloads.get(this).tasks
        startForeground(NOTIFICATION, notification(tasks.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (tasks.value.none { it.active }) {
            finish()
        } else if (watcher == null) {
            watcher = scope.launch { tasks.collect { show(it) } }
        }
        return START_NOT_STICKY
    }

    private fun show(tasks: List<DownloadTask>) {
        if (tasks.none { it.active }) {
            finish()
            return
        }
        val current = tasks.firstOrNull { it.status == Status.RUNNING } ?: return
        val text = "${current.title} ${current.step} ${(current.progress * 100).toInt()}"
        if (text != shown) {
            shown = text
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(tasks))
        }
    }

    private fun notification(tasks: List<DownloadTask>): Notification {
        val current = tasks.firstOrNull { it.status == Status.RUNNING }
        val waiting = tasks.count { it.status == Status.WAITING }
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val queue = if (waiting > 0) " · $waiting na fila" else ""
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(current?.title ?: "Downloads")
            .setContentText("${current?.step.orEmpty()}$queue")
            .setProgress(100, ((current?.progress ?: 0f) * 100).toInt(), false)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** O Android limita o tempo desse tipo de serviço. */
    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}
