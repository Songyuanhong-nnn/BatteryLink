package com.batterylink.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * 定时开启 / 关闭监听。
 *
 * 采用 AlarmManager 每日重复：到点发广播 → 启动或停止前台服务。
 * 重启后由 BootReceiver 重新登记（系统会清空闹钟）。
 */
object Schedule {

    private const val REQ_START = 9101
    private const val REQ_STOP = 9102
    const val ACTION_START = "com.batterylink.app.SCHEDULE_START"
    const val ACTION_STOP = "com.batterylink.app.SCHEDULE_STOP"

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean("schedule_enabled", false)

    fun startMinute(context: Context): Int = prefs(context).getInt("schedule_start", 8 * 60)

    fun stopMinute(context: Context): Int = prefs(context).getInt("schedule_stop", 23 * 60)

    fun save(context: Context, enabled: Boolean, startMinute: Int, stopMinute: Int) {
        prefs(context).edit()
            .putBoolean("schedule_enabled", enabled)
            .putInt("schedule_start", startMinute)
            .putInt("schedule_stop", stopMinute)
            .apply()
        apply(context)
    }

    fun apply(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelAll(am, context)
        if (!isEnabled(context)) return

        scheduleDaily(am, context, startMinute(context), REQ_START, ACTION_START)
        scheduleDaily(am, context, stopMinute(context), REQ_STOP, ACTION_STOP)
    }

    private fun scheduleDaily(
        am: AlarmManager,
        context: Context,
        minuteOfDay: Int,
        requestCode: Int,
        action: String
    ) {
        val intent = Intent(context, ScheduleReceiver::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(context, requestCode, intent, flags)
        val trigger = nextOccurrence(minuteOfDay)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        }.onFailure {
            runCatching { am.set(AlarmManager.RTC_WAKEUP, trigger, pi) }
        }
    }

    private fun nextOccurrence(minuteOfDay: Int): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun cancelAll(am: AlarmManager, context: Context) {
        listOf(REQ_START to ACTION_START, REQ_STOP to ACTION_STOP).forEach { (code, action) ->
            val pi = PendingIntent.getBroadcast(
                context, code,
                Intent(context, ScheduleReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { am.cancel(pi) }
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
}

/** 定时开关的执行端：启动/停止服务后重新登记明日闹钟 */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Schedule.ACTION_START -> MonitorService.start(context)
            Schedule.ACTION_STOP -> MonitorService.stopNow(context)
        }
        // 每日重复：重新登记下一次
        Schedule.apply(context)
    }
}
