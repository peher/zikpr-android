package fr.peher.zikpr.playback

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
import fr.peher.zikpr.MainActivity
import fr.peher.zikpr.R
import fr.peher.zikpr.ZikprApp
import fr.peher.zikpr.data.OfflineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Service foreground dédié au téléchargement fiable de playlists et albums hors-ligne
 * (évite qu'Android mette en veille les transferts lorsque l'écran s'éteint).
 */
class OfflineDownloadService : Service() {

    companion object {
        private const val CHANNEL_ID = "zikpr_offline_downloads"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_START = "fr.peher.zikpr.ACTION_START_OFFLINE_DL"
        private const val ACTION_CANCEL = "fr.peher.zikpr.ACTION_CANCEL_OFFLINE_DL"

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, OfflineDownloadService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watchJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? ZikprApp
        if (app == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_CANCEL) {
            app.container.offlineCache.cancelManualDownloads()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val state = app.container.offlineCache.state.value
        val notification = buildNotification(state)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )

        if (state.downloadingPaths.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (watchJob == null) {
            val nm = getSystemService(NotificationManager::class.java)
            watchJob = serviceScope.launch {
                app.container.offlineCache.state.collectLatest { st ->
                    if (st.downloadingPaths.isEmpty()) {
                        ServiceCompat.stopForeground(this@OfflineDownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        nm?.notify(NOTIFICATION_ID, buildNotification(st))
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        watchJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Téléchargements hors-ligne",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progression du cache hors-ligne des playlists et albums"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(state: OfflineState): Notification {
        val total = state.batchTotal.coerceAtLeast(state.downloadingPaths.size)
        val completed = state.batchCompleted.coerceIn(0, total)
        val label = state.batchLabel?.takeIf { it.isNotBlank() } ?: "Musique hors-ligne"

        val openIntent = PendingIntent.getActivity(
            this,
            201,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelIntent = PendingIntent.getService(
            this,
            202,
            Intent(this, OfflineDownloadService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_car_notification)
            .setContentTitle("Hors-ligne : $label")
            .setContentText(
                if (total > 0) "$completed / $total titre${if (total > 1) "s" else ""}"
                else "Préparation du téléchargement..."
            )
            .setProgress(total.coerceAtLeast(1), completed, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Annuler", cancelIntent)
            .build()
    }
}
