package com.batterylink.app.core

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.MainActivity
import com.batterylink.app.R
import com.batterylink.app.model.DeviceInfo
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * 提醒中心：电量阈值告警（带迟滞，避免在阈值附近反复弹）、规则触发提醒、轻提示。
 * 前台时由 UI 以对话框呈现，后台时发系统通知。
 */
class AlertCenter(private val context: Context) {

    data class Alert(
        val key: String,
        val title: String,
        val message: String,
        val time: Long = System.currentTimeMillis()
    )

    val events = MutableSharedFlow<Alert>(extraBufferCapacity = 16)

    private val belowThreshold = HashSet<String>()
    private val handler = Handler(Looper.getMainLooper())

    /** 每次设备列表刷新都会调用；只在"跨越阈值"时提醒一次 */
    fun evaluateBattery(devices: List<DeviceInfo>) {
        devices.forEach { dev ->
            if (dev.batteryLevel < 0 || dev.hop == com.batterylink.app.model.Hop.RELAY) return@forEach
            val threshold = dev.threshold.coerceIn(5, 99)
            val key = dev.id
            if (dev.batteryLevel <= threshold) {
                if (!belowThreshold.contains(key)) {
                    belowThreshold.add(key)
                    raise(
                        key = "bat:$key",
                        title = "${dev.displayName} 电量偏低",
                        message = "剩余 ${dev.batteryLevel}%，已低于设定阈值 $threshold%",
                        notifyId = 3100 + key.hashCode().and(0xFF)
                    )
                }
            } else if (dev.batteryLevel > threshold + 3) {
                belowThreshold.remove(key)
            }
        }
    }

    fun raise(key: String, title: String, message: String, notifyId: Int = 3200) {
        events.tryEmit(Alert(key, title, message))
        notifySystem(title, message, notifyId)
    }

    fun toast(message: String) {
        handler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun notifySystem(title: String, message: String, notifyId: Int) {
        val pi = PendingIntent.getActivity(
            context, notifyId,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, BatteryLinkApp.CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(notifyId, n)
        }
    }
}
