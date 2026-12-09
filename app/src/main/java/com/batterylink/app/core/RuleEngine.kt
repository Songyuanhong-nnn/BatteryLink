package com.batterylink.app.core

import com.batterylink.app.model.ActionType
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop
import com.batterylink.app.model.Rule
import com.batterylink.app.model.TriggerType
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

/**
 * 程序块（规则）引擎：条件 → 动作。
 *
 * 触发条件：电量低于阈值 / 上线 / 离线 / 开始充电 / 每日定时
 * 动作：提醒、对端震动、打开对端 WiFi/蓝牙面板、刷新、手电筒、关闭对端程序
 * 每条规则带冷却时间（默认 5 分钟），定时规则每天最多一次。
 */
class RuleEngine(private val repo: DeviceRepository) {

    private val prefs = repo.context.getSharedPreferences("batterylink_rules", 0)
    private val gson = Gson()
    private val type = object : TypeToken<MutableList<Rule>>() {}.type

    private val _rules = MutableStateFlow<List<Rule>>(emptyList())
    val rules: StateFlow<List<Rule>> = _rules.asStateFlow()

    private var scope: CoroutineScope? = null

    private val prevBattery = HashMap<String, Int>()
    private val prevOnline = HashMap<String, Boolean>()
    private val prevCharging = HashMap<String, Boolean>()
    private val timeFiredToday = HashMap<String, Long>()

    init {
        _rules.value = load()
    }

    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = s
        s.launch {
            repo.devices.collect { list -> evaluateDevices(list) }
        }
        s.launch {
            while (true) {
                evaluateTime()
                delay(30_000)
            }
        }
    }

    fun stop() {
        scope?.cancel()
        scope = null
    }

    // ---------------- 规则 CRUD ----------------

    fun add(rule: Rule): Rule {
        val created = rule.copy(id = UUID.randomUUID().toString())
        _rules.value = _rules.value + created
        persist()
        return created
    }

    fun update(rule: Rule) {
        _rules.value = _rules.value.map { if (it.id == rule.id) rule else it }
        persist()
    }

    fun delete(id: String) {
        _rules.value = _rules.value.filterNot { it.id == id }
        persist()
    }

    fun toggle(id: String, enabled: Boolean) {
        _rules.value = _rules.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        persist()
    }

    private fun persist() {
        prefs.edit().putString(KEY, gson.toJson(_rules.value, type)).apply()
    }

    private fun load(): List<Rule> {
        val json = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { gson.fromJson<List<Rule>>(json, type) ?: emptyList() }
            .getOrDefault(emptyList())
    }

    // ---------------- 评估 ----------------

    private fun evaluateDevices(devices: List<DeviceInfo>) {
        val now = System.currentTimeMillis()
        devices.forEach { dev ->
            if (dev.isSelf) return@forEach
            val id = dev.id
            val prevB = prevBattery[id]
            val prevOn = prevOnline[id]
            val prevChg = prevCharging[id]

            val events = mutableListOf<Pair<TriggerType, Boolean>>()
            if (prevB != null && dev.batteryLevel >= 0) {
                events += TriggerType.BATTERY_BELOW to (dev.batteryLevel < (prevB))
            }
            if (prevOn != null && prevOn != dev.isOnline) {
                events += (if (dev.isOnline) TriggerType.DEVICE_ONLINE
                else TriggerType.DEVICE_OFFLINE) to true
            }
            if (prevChg != null && !prevChg && dev.isCharging) {
                events += TriggerType.CHARGING_START to true
            }

            prevBattery[id] = dev.batteryLevel
            prevOnline[id] = dev.isOnline
            prevCharging[id] = dev.isCharging

            _rules.value.filter { it.enabled && it.targetId == id }.forEach { rule ->
                val hit = when (rule.trigger) {
                    TriggerType.BATTERY_BELOW -> dev.batteryLevel in 0..rule.threshold
                    TriggerType.DEVICE_ONLINE -> events.any { it.first == TriggerType.DEVICE_ONLINE }
                    TriggerType.DEVICE_OFFLINE -> events.any { it.first == TriggerType.DEVICE_OFFLINE }
                    TriggerType.CHARGING_START -> events.any { it.first == TriggerType.CHARGING_START }
                    TriggerType.TIME_OF_DAY -> false
                }
                if (hit && now - rule.lastFired > rule.cooldownMs) {
                    fire(rule, dev)
                }
            }
        }
    }

    private fun evaluateTime() {
        val cal = Calendar.getInstance()
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val todayKey = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        val now = System.currentTimeMillis()
        _rules.value.filter { it.enabled && it.trigger == TriggerType.TIME_OF_DAY }.forEach { rule ->
            if (minute == rule.minuteOfDay && timeFiredToday[rule.id] != todayKey.toLong()) {
                timeFiredToday[rule.id] = todayKey.toLong()
                val target = repo.devices.value.firstOrNull { it.id == rule.targetId }
                fire(rule.copy(lastFired = now - rule.cooldownMs), target)
            }
        }
    }

    private fun fire(rule: Rule, target: DeviceInfo?) {
        val name = target?.displayName ?: "设备"
        val message = rule.describe(name)
        when (rule.action) {
            ActionType.NOTIFY -> repo.alerts.raise(
                key = "rule:${rule.id}",
                title = "规则触发 · ${rule.name}",
                message = message,
                notifyId = 3400 + rule.id.hashCode().and(0x7F)
            )
            ActionType.VIBRATE -> {
                repo.alerts.raise("rule:${rule.id}", "规则触发 · ${rule.name}", "$message → 对端震动", 3401)
                send(rule, """{"cmd":"vibrate","ms":600}""")
            }
            ActionType.OPEN_WIFI_PANEL -> {
                repo.alerts.raise("rule:${rule.id}", "规则触发 · ${rule.name}", "$message → 打开 WiFi 面板", 3402)
                send(rule, """{"cmd":"wifi_panel"}""")
            }
            ActionType.OPEN_BT_PANEL -> {
                repo.alerts.raise("rule:${rule.id}", "规则触发 · ${rule.name}", "$message → 打开蓝牙面板", 3403)
                send(rule, """{"cmd":"bt_panel"}""")
            }
            ActionType.REFRESH -> send(rule, """{"cmd":"refresh"}""")
            ActionType.TORCH_ON -> send(rule, """{"cmd":"torch","on":true}""")
            ActionType.TORCH_OFF -> send(rule, """{"cmd":"torch","on":false}""")
            ActionType.STOP_APP -> {
                repo.alerts.raise("rule:${rule.id}", "规则触发 · ${rule.name}", "$message → 关闭对端程序", 3404)
                send(rule, """{"cmd":"stop_app"}""")
            }
        }
        val updated = rule.copy(lastFired = System.currentTimeMillis())
        _rules.value = _rules.value.map { if (it.id == rule.id) updated else it }
        persist()
    }

    private fun send(rule: Rule, json: String) {
        val targetId = rule.actionTargetId.ifBlank { rule.targetId }
        val target = repo.devices.value.firstOrNull { it.id == targetId } ?: return
        if (target.hop == Hop.RELAY) return
        repo.sendCommand(targetId, json)
    }

    private companion object {
        const val KEY = "rules"
    }
}
