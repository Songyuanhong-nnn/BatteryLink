package com.batterylink.app.model

/**
 * 增量设备信息。
 *
 * BLE 回调里只能拿到"本次事件相关的字段"，用可空字段表达"未变更"，
 * 避免把充电状态、连接状态等无关字段错误覆盖（旧实现用 copy() 默认值，
 * 会把 CONNECTED 降级成 DISCOVERED、把"充电中"冲成"未充电"）。
 */
data class DevicePatch(
    val id: String,
    val transport: Transport = Transport.BLE,
    val name: String? = null,
    val model: String? = null,
    val osVersion: String? = null,
    val deviceType: DeviceType? = null,
    val batteryLevel: Int? = null,
    val batterySource: BatterySource? = null,
    val isCharging: Boolean? = null,
    val powerSave: Boolean? = null,
    val connectionState: ConnectionState? = null,
    val wifiOn: Boolean? = null,
    val btOn: Boolean? = null,
    val rssi: Int? = null,
    val hasStandardBatteryService: Boolean? = null,
    val controllable: Boolean? = null,
    val nodeHash: Int? = null,
    val canonicalId: String? = null
)
