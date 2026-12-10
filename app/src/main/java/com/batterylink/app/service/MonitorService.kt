package com.batterylink.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.MainActivity
import com.batterylink.app.R
import com.batterylink.app.core.DeviceMonitor

/**
 * 前台服务：维持 BLE 广播/扫描 + LAN 心跳 + 规则引擎，断线自动重连。
 * 服务类型 connectedDevice（Android 14+ 强制声明）。
 */
class MonitorService : Service() {

    private var batteryReceiver: BroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val repo = (application as BatteryLinkApp).repository
        repo.start()
        batteryReceiver = DeviceMonitor.observe(this) { level, charging ->
            repo.refreshSelf()
            repo.blePeripheral.refreshAdvertising()
            updateNotification(level, charging)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 用户（或被控端）主动关闭后，系统重启服务时不得自恢复
        val stoppedByUser = getSharedPreferences("batterylink", MODE_PRIVATE)
            .getBoolean("stopped_by_user", false)
        if (stoppedByUser && intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        when (intent?.action) {
            ACTION_REFRESH -> (application as BatteryLinkApp).repository.refreshAll()
            ACTION_STOP -> {
                (application as BatteryLinkApp).repository.stop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        // 正常运行时仍为 STICKY，但主动关闭已写 stopped_by_user，不会被拉回
        return START_STICKY
    }

    private fun startAsForeground() {
        val level = DeviceMonitor.readBatteryLevel(this)
        val charging = DeviceMonitor.isCharging(this)
        val notification = buildNotification(level, charging)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(level: Int, charging: Boolean) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(level, charging))
        }
    }

    private fun buildNotification(level: Int, charging: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val refreshIntent = PendingIntent.getService(
            this, 1,
            Intent(this, MonitorService::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val repo = (application as BatteryLinkApp).repository
        val online = repo.devices.value.count { it.isOnline && !it.isSelf }
        return NotificationCompat.Builder(this, BatteryLinkApp.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(
                getString(
                    R.string.notif_text,
                    if (level >= 0) "$level%" else "--",
                    if (charging) "⚡" else "",
                    online
                )
            )
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.action_refresh), refreshIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        batteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        (application as BatteryLinkApp).repository.stop()
        super.onDestroy()
    }

    companion object {
        const val NOTIF_ID = 1001
        const val ACTION_REFRESH = "com.batterylink.app.REFRESH"
        const val ACTION_STOP = "com.batterylink.app.STOP"
        const val ACTION_START = "com.batterylink.app.START"

        fun start(context: Context) {
            // 手动/定时启动时清掉"主动关闭"标记，否则会被上面的守卫立刻 stopSelf
            context.getSharedPreferences("batterylink", MODE_PRIVATE)
                .edit().putBoolean("stopped_by_user", false).apply()
            val intent = Intent(context, MonitorService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** 停服务并撤销通知（远程关闭 / 定时关闭 / 设置页关闭） */
        fun stopNow(context: Context) {
            context.getSharedPreferences("batterylink", MODE_PRIVATE)
                .edit().putBoolean("stopped_by_user", true).apply()
            (context.applicationContext as? BatteryLinkApp)?.repository?.stop()
            runCatching {
                context.stopService(Intent(context, MonitorService::class.java))
            }
            runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .cancel(NOTIF_ID)
            }
        }
    }
}

/** 开机自启 + 恢复定时任务 */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
        Schedule.apply(context)
        if (prefs.getBoolean("start_on_boot", false)) {
            MonitorService.start(context)
        }
    }
}
