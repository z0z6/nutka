package pl.nutka.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Usługa pierwszoplanowa: pokazuje powiadomienie z postępem i nie pozwala systemowi
 * zabić aplikacji w trakcie pobierania (np. gdy wrócisz do aplikacji YouTube).
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannels(this)
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        ServiceCompat.startForeground(this, NOTIF_PROGRESS, buildProgress(Downloads.tasks.value), type)

        if (watcher == null) {
            watcher = scope.launch {
                Downloads.tasks.conflate().collect { list ->
                    if (list.none { it.isActive }) {
                        finish(list)
                    } else {
                        notificationManager().notify(NOTIF_PROGRESS, buildProgress(list))
                        delay(700) // nie odświeżamy powiadomienia częściej niż ~1,5 raza na sekundę
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(list: List<DownloadTask>) {
        val recent = list.filter { it.finishedAt >= startedAt }
        val ok = recent.count { it.state == TaskState.DONE }
        val failed = recent.count { it.state == TaskState.FAILED }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (ok + failed > 0) {
            val text = buildString {
                append("Pobrano: $ok")
                if (failed > 0) append(" · Błędy: $failed")
            }
            val n = NotificationCompat.Builder(this, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Nutka – gotowe")
                .setContentText(text + " → " + Storage.describeTarget(this))
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build()
            notificationManager().notify(NOTIF_DONE, n)
        }
        watcher?.cancel()
        watcher = null
        startedAt = 0L
        stopSelf()
    }

    private fun buildProgress(list: List<DownloadTask>): Notification {
        val running = list.firstOrNull { it.state == TaskState.RUNNING }
        val queued = list.count { it.state == TaskState.QUEUED }
        val b = NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .setContentTitle(running?.title ?: "Nutka – przygotowanie pobierania")
            .setContentText(
                buildString {
                    append(running?.message?.lineSequence()?.firstOrNull() ?: "W kolejce")
                    if (queued > 0) append(" · w kolejce: $queued")
                }
            )
        val p = running?.progress ?: -1f
        if (p >= 0f) b.setProgress(100, (p * 100).toInt(), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_DONE = "done"
        private const val NOTIF_PROGRESS = 1
        private const val NOTIF_DONE = 2

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            }
        }

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, "Postęp pobierania", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Zakończone pobrania", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }
}
