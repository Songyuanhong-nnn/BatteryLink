package com.batterylink.app.core

import com.batterylink.app.model.AdvPayload
import com.batterylink.app.model.DeviceType
import java.util.UUID
import java.util.zip.CRC32

/**
 * BatteryLink 通信协议。
 *
 * BLE：
 *  - 广播 manufacturer data（10 字节）：
 *    magic('B') | ver | type | bat | chg | powerSave | nodeHash(4, big-endian)
 *    nodeHash = CRC32(稳定 nodeId) —— 用来识别 BLE / LAN 两条通道上的同一台设备
 *  - 自定义 GATT 服务 0xFB00：
 *    FB01 META    read/notify : JSON 元数据 + peers 数组
 *    FB02 STATUS  read/notify : bat|chg|ps 3 字节
 *    FB03 CONTROL write      : JSON 指令
 *    FB04 EVENT   notify      : JSON 回执 / 状态
 *  - 标准 Battery Service 0x180F 同时暴露
 *
 * LAN：UDP 9876，JSON，magic=BLNK
 */
object BleProtocol {

    val SERVICE_CUSTOM: UUID = uuid16(0xFB00)
    val CHAR_META: UUID = uuid16(0xFB01)
    val CHAR_STATUS: UUID = uuid16(0xFB02)
    val CHAR_CONTROL: UUID = uuid16(0xFB03)
    val CHAR_EVENT: UUID = uuid16(0xFB04)

    val SERVICE_BATTERY: UUID = uuid16(0x180F)
    val CHAR_BATTERY_LEVEL: UUID = uuid16(0x2A19)

    /** 标准设备信息服务：手环/耳机等通用外设常暴露，用于补全型号与固件 */
    val SERVICE_DEVICE_INFO: UUID = uuid16(0x180A)
    val CHAR_MODEL_NUMBER: UUID = uuid16(0x2A24)
    val CHAR_SERIAL_NUMBER: UUID = uuid16(0x2A25)
    val CHAR_FIRMWARE: UUID = uuid16(0x2A26)
    val CHAR_HARDWARE: UUID = uuid16(0x2A27)
    val CHAR_MANUFACTURER: UUID = uuid16(0x2A29)

    const val ADV_COMPANY_ID = 0xFFFF
    const val ADV_MAGIC: Byte = 0x42
    const val ADV_VERSION: Byte = 2
    const val ADV_LEN = 10

    const val LAN_DISCOVERY_PORT = 9876
    const val LAN_MAGIC = "BLNK"
    const val LAN_PROTOCOL_VERSION = 2

    /** 心跳与扫描参数（设置页可改，单位 ms） */
    @Volatile var heartbeatIntervalMs: Long = 30_000L
    @Volatile var scanWindowMs: Long = 10_000L
    @Volatile var scanPauseMs: Long = 20_000L

    fun uuid16(id: Int): UUID =
        UUID.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", id))

    /** 稳定节点指纹（跨通道一致） */
    fun nodeHash(nodeId: String): Int {
        val crc = CRC32()
        crc.update(nodeId.toByteArray(Charsets.UTF_8))
        return crc.value.toInt()
    }

    fun encodeAdv(
        type: DeviceType,
        battery: Int,
        charging: Boolean,
        powerSave: Boolean,
        nodeHash: Int
    ): ByteArray = byteArrayOf(
        ADV_MAGIC,
        ADV_VERSION,
        type.code.toByte(),
        battery.coerceIn(0, 100).toByte(),
        if (charging) 1 else 0,
        if (powerSave) 1 else 0,
        (nodeHash ushr 24).toByte(),
        (nodeHash ushr 16).toByte(),
        (nodeHash ushr 8).toByte(),
        nodeHash.toByte()
    )

    fun decodeAdv(data: ByteArray?): AdvPayload? {
        if (data == null || data.size < ADV_LEN) return null
        if (data[0] != ADV_MAGIC) return null
        val hash = ((data[6].toInt() and 0xFF) shl 24) or
            ((data[7].toInt() and 0xFF) shl 16) or
            ((data[8].toInt() and 0xFF) shl 8) or
            (data[9].toInt() and 0xFF)
        return AdvPayload(
            version = data[1].toInt() and 0xFF,
            deviceType = DeviceType.fromCode(data[2].toInt() and 0xFF),
            batteryLevel = (data[3].toInt() and 0xFF).coerceIn(-1, 100),
            isCharging = data[4].toInt() == 1,
            powerSave = data[5].toInt() == 1,
            nodeHash = hash
        )
    }

    fun encodeStatus(battery: Int, charging: Boolean, powerSave: Boolean): ByteArray =
        byteArrayOf(
            battery.coerceIn(0, 100).toByte(),
            if (charging) 1 else 0,
            if (powerSave) 1 else 0
        )

    fun decodeStatus(bytes: ByteArray?): Triple<Int, Boolean, Boolean>? {
        if (bytes == null || bytes.size < 3) return null
        return Triple(
            (bytes[0].toInt() and 0xFF).coerceIn(0, 100),
            bytes[1].toInt() == 1,
            bytes[2].toInt() == 1
        )
    }
}
