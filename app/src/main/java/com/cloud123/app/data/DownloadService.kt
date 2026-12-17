package com.cloud123.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.cloud123.app.AppGraph
import com.cloud123.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 用户发起下载时运行的 dataSync 前台服务；任务完成后自行退出。 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    @Volatile private var latestStartId = 0
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "文件下载", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this,
            12302,
            notification("正在准备下载", 0),
            // dataSync 类型常量自 API 29 才有；Android 8/9 传 0，由清单声明决定类型。
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
    }
    private fun startMonitorIfNeeded() {
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch {
            val manager = getSystemService(NotificationManager::class.java)
            delay(1500)
            while (true) {
                val tasks = AppGraph.activeDownloadTasks()
                if (tasks.isEmpty()) {
                    val observedStartId = latestStartId
                    if (canStopTransferServiceForStart(observedStartId, latestStartId) &&
                        AppGraph.activeDownloadTasks().isEmpty() && stopSelfResult(observedStartId)
                    ) {
                        monitorJob = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        return@launch
                    }
                } else {
                    val total = tasks.sumOf { it.totalBytes }
                    val bytes = tasks.sumOf { it.bytes }
                    val percent = if (total > 0) (bytes.toDouble() * 100 / total).toInt().coerceIn(0, 100) else 0
                    manager.notify(12302, notification("${tasks.size} 个任务 · $percent%", percent))
                }
                delay(1000)
            }
        }
    }
    private fun notification(text: String, percent: Int): Notification {
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(com.cloud123.app.R.drawable.ic_stat_123)
            .setContentTitle("123云盘 · 下载中").setContentText(text)
            .setContentIntent(intent).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, percent, percent == 0).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        startMonitorIfNeeded()
        return START_NOT_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onTimeout(startId: Int, fgsType: Int) {
        AppGraph.pauseDownloadTasks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    companion object { private const val CHANNEL = "cloud123_managed_downloads" }
}
