package com.batterylink.app.core

import android.content.Context
import com.batterylink.app.ble.BleConnector
import com.batterylink.app.ble.BlePeripheral
import com.batterylink.app.ble.BleScanner
import com.batterylink.app.control.RemoteControl
import com.batterylink.app.model.BatterySource
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.Hop
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.batterylink.app.net.LanTransport
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 设备注册表：合并 BLE 广播、LAN 心跳与中继 peers，维护本机卡片与远程控制。
 *
 * 归并规则（v2 修正）：
 *  1. 同一通道 id 命中 → 原地更新
 *  2. 不同通道但 nodeHash 相同 → 同一物理设备，保留原 id 并合并字段（BLE MAC / LAN 节点号）
 *  3. 其余一律视为新设备 —— 不再用"名称+型号"猜测，避免两台同型号手机被错误合并
 *  4. 中继设备（hop=RELAY）以 relay:<nodeId> 存储，带 parentId，只展示基础信息
 */
class DeviceRepository(val context: Context) {

    val identity = NodeIdentity(context)
    val store = KnownDeviceStore(context)
    val alerts = AlertCenter(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _devices = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val devices: StateFlow<List<DeviceInfo>> = _devices.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val merged = LinkedHashMap<String, DeviceInfo>()
    private val gson = com.google.gson.Gson()
    private val pendingCommands = LinkedHashMap<String, String>()

    val bleScanner = BleScanner(context)
    val bleConnector = BleConnector(context)
    val blePeripheral = BlePeripheral(context, identity) { directSummaries() }
    val lanTransport = LanTransport(context, identity) { directSummaries() }
    val remoteControl = RemoteControl(context, identity, store)
    val ruleEngine = RuleEngine(this)
    val updateChecker = UpdateChecker(context)
    val apkUpdater = ApkUpdater(context)

    private var self: DeviceInfo = buildSelf()

    init {
        val prefs = context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
        prefs.getInt("heartbeat_s", 30).coerceIn(5, 600).let {
            BleProtocol.heartbeatIntervalMs = it * 1000L
        }

        bleScanner.onDeviceFound = { upsert(it) }
        bleConnector.onDeviceUpdated = { patch -> mergePatch(patch) }
        // 关键修复：指令必须等 GATT 服务发现完成后再发，否则特征值句柄未就绪、写入静默失败
        bleConnector.onReady = { id -> flushPending(id) }
        // MTU 协商完成后可发更长指令，重新尝试此前排队的负载
        bleConnector.onMtuChanged = { id, _ -> flushPending(id) }
        bleConnector.onPeers = { hostId, peers -> applyPeers(hostId, peers) }
        bleConnector.onReply = { fromId, json -> handleReply(fromId, json) }

        lanTransport.onNodeFound = { node ->
            upsert(LanTransport.toDeviceInfo(node))
            val host = merged["lan:" + node.nodeId] ?: findByIdOrHash("lan:" + node.nodeId, node.nodeHash)
            if (host != null) applyPeers(host.id, node.peers)
        }
        lanTransport.onCommand = { fromId, json -> remoteControl.handle(fromId, json) { reply -> lanTransport.sendReply(fromId, reply) } }
        lanTransport.onReply = { fromId, json -> handleReply(fromId, json) }

        blePeripheral.onCommand = { address, json, reply -> remoteControl.handle(address, json, reply) }

        remoteControl.onStopRequested = { requestSelfStop() }
        remoteControl.onPeerTrusted = { id, hash, name -> onPeerTrusted(id, hash, name) }
        remoteControl.onNotice = { msg -> alerts.toast(msg) }
        remoteControl.onPairRequest = { id, name, hash, reply ->
            pendingPairRequest = PendingPair(id, name, hash, reply)
            _pairRequest.value = pendingPairRequest
            alerts.raise(
                key = "pair:$id",
                title = "配对请求",
                message = "$name 请求与你的设备配对并获取控制权限，请确认。",
                notifyId = 3600
            )
        }
    }

    /** 待用户确认的配对请求（UI 弹窗用） */
    data class PendingPair(
        val id: String,
        val name: String,
        val hash: Int,
        val reply: (String) -> Unit
    )

    private var pendingPairRequest: PendingPair? = null
    private val _pairRequest = MutableStateFlow<PendingPair?>(null)
    val pairRequest: StateFlow<PendingPair?> = _pairRequest.asStateFlow()

    fun approvePendingPair() {
        val p = pendingPairRequest ?: return
        remoteControl.approvePair(p.id, p.name, p.hash, p.reply)
        pendingPairRequest = null
        _pairRequest.value = null
        alerts.toast("已同意 ${p.name} 的配对请求")
    }

    fun rejectPendingPair() {
        val p = pendingPairRequest ?: return
        remoteControl.rejectPair(p.id, p.reply)
        pendingPairRequest = null
        _pairRequest.value = null
    }

    // ---------------- 生命周期 ----------------

    fun start() {
        if (_isRunning.value) return
        _isRunning.value = true
        refreshSelf()
        blePeripheral.start()
        bleScanner.start()
        lanTransport.start()
        ruleEngine.start()
        scope.launch {
            while (_isRunning.value) {
                runCatching {
                    bleScanner.stop()
                    bleScanner.start()
                    reaper()
                    refreshConnectedBattery()
                    refreshSelf()
                }
                delay(BleProtocol.scanWindowMs + BleProtocol.scanPauseMs)
            }
        }
    }

    fun stop() {
        _isRunning.value = false
        bleScanner.stop()
        blePeripheral.stop()
        lanTransport.stop()
        bleConnector.disconnectAll()
        ruleEngine.stop()
        publish()
    }

    fun destroy() {
        stop()
        scope.cancel()
    }

    fun refreshAll() {
        refreshSelf()
        blePeripheral.refreshAdvertising()
        lanTransport.announceNow()
        merged.values
            .filter { it.transport == Transport.BLE && it.connectionState == ConnectionState.CONNECTED }
            .forEach { bleConnector.refreshBattery(it.id) }
        merged.values
            .filter { it.hop == Hop.DIRECT && it.trusted }
            .forEach { sendCommand(it.id, """{"cmd":"refresh"}""") }
        alerts.toast("已请求全部设备刷新")
    }

    /** 本机状态刷新（电池变化时由前台服务调用） */
    fun refreshSelf() {
        self = buildSelf()
        publish()
    }

    fun connectDevice(id: String) {
        val device = merged[id] ?: return
        if (device.transport == Transport.BLE) bleConnector.connect(device)
    }

    // ---------------- 用户操作 ----------------

    /**
     * 发起配对：只发送请求，**不预先置为已信任**。
     * 必须等对端用户点"同意"回 pair_ack 后才建立信任，
     * 否则会出现"本机显示已配对、对端仍拒绝指令"的错位。
     */
    fun requestPair(id: String) {
        val device = merged[id] ?: return
        if (device.hop == Hop.RELAY) {
            alerts.toast("间接设备不支持配对，请在其上级设备上操作")
            return
        }
        merged[id] = device.copy(pairingPending = true, paired = false, trusted = false)
        val payload = JsonObject().apply {
            addProperty("cmd", "pair_request")
            addProperty("id", identity.nodeId)
            addProperty("h", identity.hash)
            addProperty("name", identity.alias ?: DeviceMonitor.displayName(context))
            addProperty("model", DeviceMonitor.modelName())
        }.toString()
        val ok = sendCommand(id, payload)
        if (device.transport == Transport.BLE) connectDevice(id)
        alerts.toast(
            if (ok) "已向 ${device.displayName} 发送配对请求，请在对端点「同意」"
            else "请求已排队，待连接建立后自动发送"
        )
        publish()

        // 90 秒无确认则回滚等待状态，避免按钮永久卡在"等待确认"
        scope.launch {
            delay(90_000)
            if (merged[id]?.pairingPending == true) {
                merged[id] = merged[id]!!.copy(pairingPending = false)
                alerts.toast("${device.displayName} 未确认配对，已取消等待")
                publish()
            }
        }
    }

    fun unpair(id: String) {
        merged[id]?.let {
            merged[id] = it.copy(paired = false, trusted = false, pairingPending = false)
        }
        store.untrust(id, merged[id]?.nodeHash ?: 0)
        bleConnector.disconnect(id)
        publish()
    }

    fun isPaired(id: String): Boolean = merged[id]?.trusted ?: false

    fun rename(id: String, alias: String?) {
        merged[id]?.let {
            merged[id] = it.copy(alias = alias?.takeIf { a -> a.isNotBlank() })
        }
        val key = store.profileFor(id, merged[id]?.nodeHash ?: 0)?.id ?: id
        store.setAlias(key, alias)
        publish()
    }

    fun setThreshold(id: String, threshold: Int) {
        merged[id]?.let { merged[id] = it.copy(threshold = threshold.coerceIn(5, 99)) }
        val key = store.profileFor(id, merged[id]?.nodeHash ?: 0)?.id ?: id
        store.setThreshold(key, threshold)
        publish()
    }

    fun renameSelf(alias: String?) {
        identity.alias = alias?.takeIf { it.isNotBlank() }
        refreshSelf()
        blePeripheral.refreshAdvertising()
        lanTransport.announceNow()
    }

    /** 统一注入发送方身份，供对端按 nodeHash 校验信任（BLE 链路尤其必要） */
    private fun injectIdentity(json: String): String = runCatching {
        val obj = gson.fromJson(json, JsonObject::class.java) ?: return@runCatching json
        if (obj.get("from") == null) obj.addProperty("from", identity.nodeId)
        if (obj.get("h") == null) obj.addProperty("h", identity.hash)
        obj.toString()
    }.getOrDefault(json)

    /** 发送远程指令：BLE 走 GATT，LAN 走定向 UDP */
    fun sendCommand(deviceId: String, json: String): Boolean {
        val device = merged[deviceId] ?: return false
        val payload = injectIdentity(json)
        if (device.hop == Hop.RELAY) {
            alerts.toast("间接设备不支持直接控制，请操作其上级设备")
            return false
        }
        return when (device.transport) {
            Transport.BLE -> {
                val ok = bleConnector.sendCommand(device.id, payload)
                if (!ok) {
                    // 未连接：排队并在 onReady / MTU 就绪后补发
                    pendingCommands[device.id] = payload
                    bleConnector.connect(device)
                }
                ok
            }
            Transport.LAN -> {
                // LAN 为无连接 UDP，只要节点在线即可发；离线则不入队，避免误判成功
                if (!device.isOnline) {
                    alerts.toast("${device.displayName} 当前离线，指令未发送")
                    return false
                }
                lanTransport.sendCommand(device.id.removePrefix("lan:"), payload)
                true
            }
            Transport.LOCAL -> false
        }
    }

    // ---------------- 归并 ----------------

    @Synchronized
    private fun upsert(dev: DeviceInfo) {
        val now = System.currentTimeMillis()
        val existingKey = merged.keys.firstOrNull { key ->
            key == dev.id || (dev.nodeHash != 0 && merged[key]?.nodeHash == dev.nodeHash &&
                merged[key]?.hop != Hop.RELAY)
        }

        if (existingKey != null) {
            val base = merged[existingKey] ?: dev
            val sameChannel = base.id == dev.id
            merged[existingKey] = base.copy(
                name = dev.name.takeIf { it.isNotBlank() && it != dev.id } ?: base.name,
                model = if (dev.model.isBlank() || dev.model == "BLE" || dev.model == "unknown")
                    base.model else dev.model,
                osVersion = if (dev.osVersion.isBlank() || dev.osVersion == "-" ||
                    dev.osVersion == "unknown"
                ) base.osVersion else dev.osVersion,
                deviceType = if (dev.deviceType != DeviceType.UNKNOWN) dev.deviceType else base.deviceType,
                transport = if (sameChannel) base.transport else dev.transport,
                batteryLevel = if (dev.batteryLevel >= 0) dev.batteryLevel else base.batteryLevel,
                batterySource = if (dev.batteryLevel >= 0 && dev.batterySource != BatterySource.UNKNOWN)
                    dev.batterySource else base.batterySource,
                hasStandardBatteryService = base.hasStandardBatteryService || dev.hasStandardBatteryService,
                isCharging = dev.isCharging,
                powerSave = dev.powerSave,
                connectionState = maxState(base.connectionState, dev.connectionState),
                rssi = if (dev.rssi != 0) dev.rssi else base.rssi,
                lastSeen = maxOf(base.lastSeen, dev.lastSeen.takeIf { it > 0 } ?: now),
                nodeHash = if (dev.nodeHash != 0) dev.nodeHash else base.nodeHash
            )
        } else {
            val profile = store.upsert(
                id = dev.id,
                name = dev.name,
                model = dev.model,
                type = dev.deviceType,
                nodeHash = dev.nodeHash
            )
            merged[dev.id] = dev.copy(
                alias = profile.alias,
                threshold = profile.threshold,
                paired = profile.paired,
                trusted = profile.trusted,
                firstSeen = if (profile.firstSeen > 0) profile.firstSeen else now,
                lastSeen = dev.lastSeen.takeIf { it > 0 } ?: now
            )
        }
        publish()
    }

    private fun maxState(a: ConnectionState, b: ConnectionState): ConnectionState {
        val rank = mapOf(
            ConnectionState.LOST to 0,
            ConnectionState.DISCOVERED to 1,
            ConnectionState.CONNECTING to 2,
            ConnectionState.CONNECTED to 3
        )
        return if ((rank[a] ?: 0) >= (rank[b] ?: 0)) a else b
    }

    @Synchronized
    private fun mergePatch(patch: DeviceInfo) {
        val current = merged[patch.id] ?: return
        merged[patch.id] = current.copy(
            name = if (patch.name.isNotBlank() && patch.name != patch.id) patch.name else current.name,
            model = if (patch.model != "unknown" && patch.model != "BLE") patch.model else current.model,
            osVersion = if (patch.osVersion != "unknown" && patch.osVersion != "-")
                patch.osVersion else current.osVersion,
            deviceType = if (patch.deviceType != DeviceType.UNKNOWN) patch.deviceType else current.deviceType,
            batteryLevel = if (patch.batteryLevel >= 0) patch.batteryLevel else current.batteryLevel,
            batterySource = if (patch.batteryLevel >= 0 && patch.batterySource != BatterySource.UNKNOWN)
                patch.batterySource else current.batterySource,
            hasStandardBatteryService = current.hasStandardBatteryService || patch.hasStandardBatteryService,
            isCharging = patch.isCharging,
            powerSave = patch.powerSave,
            connectionState = patch.connectionState,
            wifiOn = patch.wifiOn,
            btOn = patch.btOn,
            controllable = true,
            lastSeen = System.currentTimeMillis()
        )
        publish()
    }

    /** 中继 peers：host 转发的一级设备，简略展示 */
    @Synchronized
    private fun applyPeers(hostId: String, peers: List<PeerSummary>) {
        val host = merged[hostId] ?: findByIdOrHash(hostId, 0) ?: return
        peers.forEach { peer ->
            if (peer.nodeId == identity.nodeId) return@forEach
            val relayId = "relay:" + peer.nodeId
            val info = LanTransport.relayToDeviceInfo(peer, host)
            val existing = merged[relayId]
            merged[relayId] = if (existing == null) info else existing.copy(
                name = peer.name,
                model = peer.model,
                deviceType = peer.deviceType,
                batteryLevel = peer.batteryLevel,
                batterySource = BatterySource.RELAY_REPORT,
                isCharging = peer.isCharging,
                connectionState = ConnectionState.CONNECTED,
                lastSeen = System.currentTimeMillis(),
                parentId = host.id,
                parentName = host.displayName,
                osVersion = "经 ${host.displayName} 接入"
            )
        }
        publish()
    }

    private fun findByIdOrHash(id: String, hash: Int): DeviceInfo? =
        merged[id] ?: merged.values.firstOrNull { hash != 0 && it.nodeHash == hash }

    private fun flushPending(id: String) {
        val json = pendingCommands.remove(id) ?: return
        // 服务刚就绪时特征值句柄可能仍需一次事件循环才可用，失败则重排一次
        if (!bleConnector.sendCommand(id, json)) {
            scope.launch {
                delay(400)
                if (!bleConnector.sendCommand(id, json)) {
                    pendingCommands[id] = json
                }
            }
        }
    }

    private fun handleReply(fromId: String, json: JsonObject) {
        val device = merged[fromId] ?: findByIdOrHash(fromId, 0) ?: return
        val cmd = json.get("cmd")?.asString
        val wifi = json.get("wifi")
        val bt = json.get("bt")
        if (wifi != null || bt != null) {
            merged[device.id] = device.copy(
                wifiOn = wifi?.asBoolean ?: device.wifiOn,
                btOn = bt?.asBoolean ?: device.btOn,
                batteryLevel = json.get("bat")?.asInt?.takeIf { it >= 0 } ?: device.batteryLevel,
                controllable = true,
                lastSeen = System.currentTimeMillis()
            )
            publish()
        }
        when (cmd) {
            "ack" -> alerts.toast("${device.displayName} 已执行：${json.get("for")?.asString ?: "指令"}")
            "error" -> alerts.toast("${device.displayName} 拒绝：${json.get("msg")?.asString ?: "未知原因"}")
            "pair_ack" -> onPeerTrusted(fromId, device.nodeHash, json.get("name")?.asString ?: device.displayName)
            else -> json.get("msg")?.asString?.let { alerts.toast(it) }
        }
    }

    private fun onPeerTrusted(id: String, hash: Int = 0, name: String = "") {
        val device = findByIdOrHash(id, hash)
        if (device != null) {
            merged[device.id] = device.copy(
                trusted = true,
                paired = true,
                pairingPending = false,
                controllable = true
            )
            store.trust(id, if (hash != 0) hash else device.nodeHash, name)
        } else {
            store.trust(id, hash, name)
        }
        alerts.toast("$name 已确认配对，可下发指令")
        publish()
    }

    private fun requestSelfStop() {
        alerts.toast("正在关闭 BatteryLink")
        com.batterylink.app.service.MonitorService.stopNow(context)
        scope.launch {
            delay(300)
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    // ---------------- 内部维护 ----------------

    private fun buildSelf(): DeviceInfo = DeviceInfo(
        id = identity.nodeId,
        name = DeviceMonitor.displayName(context),
        alias = identity.alias,
        model = DeviceMonitor.modelName(),
        osVersion = DeviceMonitor.osVersion(),
        deviceType = DeviceMonitor.deviceType(context),
        transport = Transport.LOCAL,
        batteryLevel = DeviceMonitor.readBatteryLevel(context),
        isCharging = DeviceMonitor.isCharging(context),
        connectionState = ConnectionState.CONNECTED,
        lastSeen = System.currentTimeMillis(),
        firstSeen = 0L,
        paired = true,
        trusted = true,
        hop = Hop.SELF,
        nodeHash = identity.hash,
        controllable = true,
        wifiOn = runCatching {
            (context.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager)
                .isWifiEnabled
        }.getOrDefault(false),
        btOn = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)
                .adapter?.isEnabled == true
        }.getOrDefault(false)
    )

    private fun directSummaries(): List<PeerSummary> = synchronized(this) {
        merged.values
            .filter { it.hop == Hop.DIRECT && it.transport != Transport.LOCAL }
            .take(8)
            .map {
                PeerSummary(
                    nodeId = it.id.removePrefix("lan:"),
                    name = it.displayName,
                    model = it.model,
                    deviceType = it.deviceType,
                    batteryLevel = it.batteryLevel,
                    isCharging = it.isCharging
                )
            }
    }

    private var lastBatteryRefresh = 0L

    /** 连接态下每 5 分钟主动读一次标准电量（0x2A19），广播停发也能刷新 */
    private fun refreshConnectedBattery() {
        val now = System.currentTimeMillis()
        if (now - lastBatteryRefresh < 5 * 60_000L) return
        lastBatteryRefresh = now
        merged.values
            .filter { it.transport == Transport.BLE && it.connectionState == ConnectionState.CONNECTED }
            .forEach { bleConnector.refreshBattery(it.id) }
    }

    private fun reaper() {
        val now = System.currentTimeMillis()
        var changed = false
        merged.forEach { (id, dev) ->
            val window = if (dev.hop == Hop.RELAY) DeviceInfo.RELAY_WINDOW_MS
            else DeviceInfo.ONLINE_WINDOW_MS
            if (dev.connectionState != ConnectionState.LOST &&
                dev.connectionState != ConnectionState.CONNECTING &&
                now - dev.lastSeen > window
            ) {
                merged[id] = dev.copy(connectionState = ConnectionState.LOST)
                changed = true
            }
        }
        if (changed) publish()
    }

    private fun publish() {
        val list = buildList {
            add(self)
            addAll(
                merged.values.sortedWith(
                    compareByDescending<DeviceInfo> { it.isOnline }
                        .thenBy { if (it.hop == Hop.DIRECT) 0 else 1 }
                        .thenByDescending { it.paired }
                        .thenBy { it.displayName.lowercase() }
                )
            )
        }
        _devices.value = list
        alerts.evaluateBattery(list.filter { !it.isSelf })
    }

    fun device(id: String): DeviceInfo? = if (id == identity.nodeId) self else merged[id]

    /** 更新检查所用的仓库：设置页可改，默认指向本项目 */
    fun updateRepo(): String {
        val prefs = context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
        return prefs.getString("update_repo", null)?.takeIf { it.isNotBlank() }
            ?: UpdateChecker.DEFAULT_REPO
    }

    fun markUpdateChecked() {
        context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
            .edit().putLong("update_last_check", System.currentTimeMillis()).apply()
    }

    fun lastUpdateCheck(): Long =
        context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
            .getLong("update_last_check", 0L)

    /** 启动时静默检查（24 小时一次），有新版本则弹窗提示 */
    suspend fun autoCheckUpdate() {
        val now = System.currentTimeMillis()
        if (now - lastUpdateCheck() < 24 * 3600_000L) return
        val result = updateChecker.check(updateRepo())
        markUpdateChecked()
        result.onSuccess { info ->
            if (info.hasUpdate) {
                alerts.raise(
                    key = "update:${info.tagName}",
                    title = "发现新版本 ${info.tagName}",
                    message = "当前 v${updateChecker.currentVersion()} → 最新 v${info.latestVersion}，可在设置中下载安装。",
                    notifyId = 3500
                )
            }
        }
    }
}
