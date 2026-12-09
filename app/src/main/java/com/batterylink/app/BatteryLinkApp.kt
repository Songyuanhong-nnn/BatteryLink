package com.batterylink.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.batterylink.app.core.DeviceRepository

class BatteryLinkApp : Application() {

    lateinit var repository: DeviceRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        repository = DeviceRepository(this)
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITOR,
                getString(R.string.channel_monitor),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_monitor_desc)
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERT,
                getString(R.string.channel_alert),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_alert_desc)
                enableVibration(true)
            }
        )
    }

    companion object {
        const val CHANNEL_MONITOR = "batterylink_monitor"
        const val CHANNEL_ALERT = "batterylink_alert"
        lateinit var instance: BatteryLinkApp
            private set
    }
}
