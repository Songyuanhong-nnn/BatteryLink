package com.batterylink.app.core

import android.content.Context
import com.batterylink.app.model.DeviceType
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * 已知设备档案：别名、阈值、首次发现时间、配对/信任关系，全部落盘。
 *
 * 持久化键为 nodeId（LAN 稳定 ID）或 BLE MAC；nodeHash 用于把两种键指向同一档案。
 */
class KnownDeviceStore(context: Context) {

    data class Profile(
        val id: String,
        var alias: String? = null,
        var model: String = "",
        var deviceType: Int = 0,
        var firstSeen: Long = 0L,
        var lastSeen: Long = 0L,
        var paired: Boolean = false,
        var trusted: Boolean = false,
        var threshold: Int = 20,
        var nodeHash: Int = 0
    )

    private val prefs = context.getSharedPreferences("batterylink_devices", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<MutableMap<String, Profile>>() {}.type
    private val profiles: MutableMap<String, Profile> = load()

    private fun load(): MutableMap<String, Profile> {
        val json = prefs.getString(KEY, null) ?: return LinkedHashMap()
        return runCatching {
            gson.fromJson<MutableMap<String, Profile>>(json, type) ?: LinkedHashMap()
        }.getOrElse { LinkedHashMap() }
    }

    fun save() {
        prefs.edit().putString(KEY, gson.toJson(profiles)).apply()
    }

    fun profileFor(id: String, nodeHash: Int = 0): Profile? {
        profiles[id]?.let { return it }
        if (nodeHash != 0) profiles.values.firstOrNull { it.nodeHash == nodeHash }?.let { return it }
        return null
    }

    fun upsert(
        id: String,
        name: String,
        model: String,
        type: DeviceType,
        nodeHash: Int
    ): Profile {
        val existing = profileFor(id, nodeHash)
        val p = existing ?: Profile(id = id, firstSeen = System.currentTimeMillis())
        if (existing != null && existing.id != id) {
            // 同一台设备换了通道 id：迁移到新键，保留用户设置
            profiles.remove(existing.id)
        }
        p.model = if (model.isNotBlank() && model != "BLE" && model != "unknown") model else p.model
        p.deviceType = if (type != DeviceType.UNKNOWN) type.code else p.deviceType
        p.lastSeen = System.currentTimeMillis()
        p.nodeHash = if (nodeHash != 0) nodeHash else p.nodeHash
        p.alias = p.alias ?: name.takeIf { it.isNotBlank() }
        profiles[id] = p
        return p
    }

    fun setAlias(id: String, alias: String?) {
        profiles[id]?.let {
            it.alias = alias?.takeIf { a -> a.isNotBlank() }
            save()
        }
    }

    fun setThreshold(id: String, threshold: Int) {
        profiles[id]?.let {
            it.threshold = threshold.coerceIn(1, 99)
            save()
        }
    }

    fun setPaired(id: String, paired: Boolean) {
        profiles[id]?.let {
            it.paired = paired
            it.trusted = paired
            save()
        }
    }

    fun setTrusted(id: String, trusted: Boolean) {
        profiles[id]?.let { it.trusted = trusted; save() }
    }

    fun trustedIds(): Set<String> = profiles.values.filter { it.trusted }.map { it.id }.toSet()

    fun all(): List<Profile> = profiles.values.toList()

    private companion object {
        const val KEY = "profiles"
    }
}
