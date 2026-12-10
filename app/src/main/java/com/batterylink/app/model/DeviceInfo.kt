package com.batterylink.app.model

/** 传输通道：LOCAL 仅用于"本机"卡片 */
enum class Transport(val label: String) {
    BLE("蓝牙"),
    LAN("局域网"),
    LOCAL("本机")
}

/** 与本机的关系：本机 / 直连 / 经中继（二级接入） */
enum class Hop(val label: String) {
    SELF("本机"),
    DIRECT("直连"),
    RELAY("间接")
}

enum class DeviceType(val code: Int, val label: String) {
    PHONE(1, "手机"),
    TABLET(2, "平板"),
    LAPTOP(3, "笔记本"),
    BAND(4, "手环"),
    WATCH(5, "手表"),
    DESKTOP(6, "台式机"),
    UNKNOWN(0, "未知设备");

    companion object {
        fun fromCode(code: Int): DeviceType =
            entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

enum class ConnectionState(val label: String) {
    DISCOVERED("已发现"),
    CONNECTED("在线"),
    CONNECTING("连接中"),
    LOST("离线")
}

/**
 * 电量数据来源 —— 决定该读数可信度与刷新频率。
 * 手环等私有协议设备通常只能拿到 RELAY_REPORT 甚至 UNKNOWN。
 */
enum class BatterySource(val label: String) {
    LOCAL("本机系统"),
    ADVERTISEMENT("BLE 广播帧"),
    GATT_READ("已连接读取"),
    GATT_BATTERY_SERVICE("标准电池服务 0x180F"),
    RELAY_REPORT("中继设备上报"),
    UNKNOWN("未获取");
}

/**
 * 一台被观测设备的状态快照。
 * id 为通道内标识（BLE=MAC，LAN=lan:<nodeId>）；nodeHash 是跨通道稳定指纹。
 */
data class DeviceInfo(
    val id: String,
    val name: String = id,
    val alias: String? = null,
    val model: String = "unknown",
    val osVersion: String = "unknown",
    val deviceType: DeviceType = DeviceType.UNKNOWN,
    val transport: Transport = Transport.BLE,
    val batteryLevel: Int = -1,
    val isCharging: Boolean = false,
    val powerSave: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.DISCOVERED,
    val rssi: Int = 0,
    val lastSeen: Long = 0L,
    val firstSeen: Long = 0L,
    val paired: Boolean = false,
    val trusted: Boolean = false,
    val hop: Hop = Hop.DIRECT,
    val parentId: String? = null,
    val parentName: String? = null,
    val nodeHash: Int = 0,
    val controllable: Boolean = false,
    val wifiOn: Boolean = false,
    val btOn: Boolean = false,
    val threshold: Int = 20,
    /** 电量来源，用于 UI 标注与限制说明 */
    val batterySource: BatterySource = BatterySource.UNKNOWN,
    /** 对端是否暴露标准 Battery Service（0x180F），可尝试直读 */
    val hasStandardBatteryService: Boolean = false,
    /** 稳定设备号（BL-xxxxxxxxxx）；中继/直连统一用它做身份去重 */
    val canonicalId: String? = null,
    /** 最近一次控制指令的执行结果，供 UI 直接回显，避免"点了没反应" */
    val controlNote: String? = null,
    /** 已发出配对请求、等待对端确认 */
    val pairingPending: Boolean = false
) {
    val displayName: String
        get() = alias?.takeIf { it.isNotBlank() } ?: name

    val isSelf: Boolean get() = hop == Hop.SELF

    val isRelay: Boolean get() = hop == Hop.RELAY

    val isOnline: Boolean
        get() = hop == Hop.SELF ||
            (System.currentTimeMillis() - lastSeen < ONLINE_WINDOW_MS &&
                connectionState != ConnectionState.LOST)

    companion object {
        const val ONLINE_WINDOW_MS = 60_000L
        const val RELAY_WINDOW_MS = 90_000L
    }
}

/** BLE 广播轻量载荷（10 字节） */
data class AdvPayload(
    val version: Int,
    val deviceType: DeviceType,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val powerSave: Boolean,
    val nodeHash: Int
)

/** 中继转发的一级设备摘要（只要求基础信息） */
data class PeerSummary(
    val nodeId: String,
    val name: String,
    val model: String,
    val deviceType: DeviceType,
    val batteryLevel: Int,
    val isCharging: Boolean
)

/** 对端系统状态（远程查询返回） */
data class RemoteState(
    val wifiOn: Boolean = false,
    val btOn: Boolean = false,
    val battery: Int = -1,
    val charging: Boolean = false
)
