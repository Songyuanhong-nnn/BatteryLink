package com.batterylink.app.core

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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

    /**
     * 带操作按钮的通知：用于"配对请求"这类必须由用户裁决的事件。
     * 按钮直接落地为广播，不依赖 App 在前台。
     */
    fun raiseWithActions(
        key: String,
        title: String,
        message: String,
        notifyId: Int,
        actions: List<Triple<String, String, String>>  // label, action, peerId
    ) {
        events.tryEmit(Alert(key, title, message))
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = NotificationCompat.Builder(context, BatteryLinkApp.CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent(notifyId))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(false)

        actions.forEachIndexed { index, (label, action, peerId) ->
            val pi = PendingIntent.getBroadcast(
                context,
                notifyId * 10 + index,
                Intent(context, PairActionReceiver::class.java).apply {
                    this.action = action
                    putExtra(EXTRA_PEER_ID, peerId)
                    putExtra(EXTRA_NOTIFY_ID, notifyId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, label, pi)
        }
        runCatching { nm.notify(notifyId, builder.build()) }
    }

    fun cancel(notifyId: Int) {
        runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .cancel(notifyId)
        }
    }

    fun toast(message: String) {
        handler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun openAppIntent(notifyId: Int): PendingIntent = PendingIntent.getActivity(
        context, notifyId,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun notifySystem(title: String, message: String, notifyId: Int) {
        val n = NotificationCompat.Builder(context, BatteryLinkApp.CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_link)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent(notifyId))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(notifyId, n)
        }
    }

    companion object {
        const val ACTION_ALLOW = "com.batterylink.app.PAIR_ALLOW"
        const val ACTION_DENY = "com.batterylink.app.PAIR_DENY"
        const val EXTRA_PEER_ID = "peer_id"
        const val EXTRA_NOTIFY_ID = "notify_id"
    }
}

/** 通知按钮的回执接收器：允许/拒绝都在这里落地，不要求 App 在前台 */
class PairActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val peerId = intent.getStringExtra(AlertCenter.EXTRA_PEER_ID) ?: return
        val notifyId = intent.getIntExtra(AlertCenter.EXTRA_NOTIFY_ID, 3611)
        val repo = BatteryLinkApp.instance.repository
        when (intent.action) {
            AlertCenter.ACTION_ALLOW -> {
                repo.grantControl(peerId)
                repo.approvePendingPair()
                Toast.makeText(context, "已允许对方控制本机", Toast.LENGTH_SHORT).show()
            }
            AlertCenter.ACTION_DENY -> {
                repo.rejectPendingPair()
                Toast.makeText(context, "已拒绝配对请求", Toast.LENGTH_SHORT).show()
            }
        }
        repo.alerts.cancel(notifyId)
    }
}
