package com.batterylink.app.core

import android.content.Context
import android.provider.Settings
import java.util.UUID

/**
 * 本机身份：稳定设备号（持久化，首次生成后不变）。
 * 用于 LAN 节点标识、规则条件、远程控制寻址与设备列表归并。
 */
class NodeIdentity(private val context: Context) {

    private val prefs = context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)

    val nodeId: String = prefs.getString(KEY_ID, null) ?: generate().also {
        prefs.edit().putString(KEY_ID, it).apply()
    }

    val hash: Int = BleProtocol.nodeHash(nodeId)

    var alias: String?
        get() = prefs.getString(KEY_ALIAS, null)
        set(value) {
            prefs.edit().putString(KEY_ALIAS, value).apply()
        }

    private fun generate(): String {
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        val seed = androidId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().replace("-", "").take(12)
        return "BL-${seed.take(10).uppercase()}"
    }

    /** 展示用设备号（分组更易读） */
    val displayId: String
        get() = nodeId

    companion object {
        private const val KEY_ID = "node_id"
        private const val KEY_ALIAS = "node_alias"
    }
}
