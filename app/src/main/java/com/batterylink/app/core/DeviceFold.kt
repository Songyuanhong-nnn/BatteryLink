package com.batterylink.app.core

import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop

/**
 * 列表折叠：按设备身份去重，同一台设备只保留一张卡片。
 *
 * 抽成纯函数的意义：合并逻辑（upsert / applyPeers / pruneRelays）受多线程回调影响，
 * 总有漏判的可能；这一层是最后一道闸门，且可以被直接单测覆盖。
 *
 * 身份键优先级：稳定设备号 canonicalId > nodeHash > 通道 id。
 * 代表卡片选择：直连 > 间接；在线 > 离线；有电量 > 无电量；较新 > 较旧。
 */
object DeviceFold {

    fun identityKey(dev: DeviceInfo): String = when {
        !dev.canonicalId.isNullOrBlank() -> "nid:${dev.canonicalId}"
        dev.nodeHash != 0 -> "hash:${dev.nodeHash}"
        else -> "id:" + dev.id.removePrefix("lan:").removePrefix("relay:")
    }

    fun preferOver(a: DeviceInfo, b: DeviceInfo): Boolean {
        if (a.hop != b.hop) return a.hop == Hop.DIRECT
        if (a.isOnline != b.isOnline) return a.isOnline
        val aHas = a.batteryLevel >= 0
        val bHas = b.batteryLevel >= 0
        if (aHas != bHas) return aHas
        return a.lastSeen > b.lastSeen
    }

    /** 折叠结果保持输入顺序，便于 UI 稳定排序 */
    fun fold(devices: Collection<DeviceInfo>): List<DeviceInfo> {
        val out = LinkedHashMap<String, DeviceInfo>()
        devices.forEach { dev ->
            val key = identityKey(dev)
            val prev = out[key]
            out[key] = if (prev == null || preferOver(dev, prev)) dev else prev
        }
        return out.values.toList()
    }
}
