package com.batterylink.app.model

/** 规则触发条件 */
enum class TriggerType(val label: String) {
    BATTERY_BELOW("电量低于"),
    DEVICE_ONLINE("设备上线"),
    DEVICE_OFFLINE("设备离线"),
    CHARGING_START("开始充电"),
    TIME_OF_DAY("每天定时")
}

/** 规则动作 */
enum class ActionType(val label: String) {
    NOTIFY("弹窗提醒"),
    VIBRATE("对端震动"),
    OPEN_WIFI_PANEL("对端打开 WiFi 面板"),
    OPEN_BT_PANEL("对端打开蓝牙面板"),
    REFRESH("刷新对端状态"),
    TORCH_ON("对端开手电筒"),
    TORCH_OFF("对端关手电筒"),
    STOP_APP("关闭对端程序")
}

/**
 * 程序块模式：满足条件 → 触发动作。
 * 同一规则带冷却时间，避免抖动重复触发。
 */
data class Rule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val trigger: TriggerType = TriggerType.BATTERY_BELOW,
    val targetId: String = "",
    val threshold: Int = 20,
    val minuteOfDay: Int = 8 * 60,
    val action: ActionType = ActionType.NOTIFY,
    val actionTargetId: String = "",
    val cooldownMs: Long = 5 * 60_000L,
    val lastFired: Long = 0L
) {
    fun describe(deviceName: String): String = when (trigger) {
        TriggerType.BATTERY_BELOW -> "$deviceName 电量低于 ${threshold}%"
        TriggerType.DEVICE_ONLINE -> "$deviceName 上线"
        TriggerType.DEVICE_OFFLINE -> "$deviceName 离线"
        TriggerType.CHARGING_START -> "$deviceName 开始充电"
        TriggerType.TIME_OF_DAY -> "每天 %02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
    }
}
