package com.batterylink.app.core

import android.content.Context
import com.batterylink.app.ble.BleConnector
import com.batterylink.app.ble.BlePeripheral
import com.batterylink.app.ble.BleScanner
import com.batterylink.app.control.RemoteControl
import com.batterylink.app.model.BatterySource
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DevicePatch
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.Hop
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.batterylink.app.net.LanTransport
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
    private val pendingCommands = LinkedHashMap<String, String>()
    private val lastGattAttempt = HashMap<String, Long>()
    /** 各设备最近一次读到 META（含 peers）的时间 */
    private val peerMetaAt = HashMap<String, Long>()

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
        bleConnector.onPeers = { hostId, peers ->
            peerMetaAt[hostId] = System.currentTimeMillis()
            applyPeers(hostId, peers)
        }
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
        remoteControl.onPeerTrusted = { id, name -> onPeerTrusted(id, name) }
        remoteControl.onNotice = { msg -> alerts.toast(msg) }
        blePeripheral.onAdvertisingFailed = { reason -> alerts.toast("BLE 广播异常：$reason") }
        remoteControl.onPairRequest = { id, name, hash, reply ->
            pendingPairRequest = PendingPair(id, name, hash, reply)
            _pairRequest.value = pendingPairRequest
            // 前台弹窗 + 通知栏按钮双通道：对方不必在前台，也能从通知栏直接允许
            alerts.raiseWithActions(
                key = "pair:$id",
                title = "配对请求",
                message = "$name 请求控制本机。允许后对方可刷新状态、开面板、手电筒、震动、调音量或关闭本应用。",
                notifyId = 3611,
                actions = listOf(
                    Triple("允许", AlertCenter.ACTION_ALLOW, id),
                    Triple("拒绝", AlertCenter.ACTION_DENY, id)
                )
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

    /**
     * 被控端本地授权：在"本机"视角直接允许某台设备控制本机。
     * 这是配对的主路径 —— 不要求对端当时在前台、不要求握手回执送达。
     * 入参可能是裸 nodeId（来自通知栏按钮）或带通道前缀的 id，统一解析。
     */
    fun grantControl(peerId: String) {
        val peer = resolvePeer(peerId) ?: run {
            // 设备卡片可能还没建立（例如通知先于列表刷新到达）：直接按设备号授信
            remoteControl.grant(peerId.removePrefix("lan:").removePrefix("relay:"), 0, peerId)
            return
        }
        remoteControl.grant(peer.canonicalId ?: peer.id.removePrefix("lan:"), peer.nodeHash, peer.displayName)
        alerts.toast("已允许 ${peer.displayName} 控制本机")
        publish()
    }

    fun revokeControl(peerId: String) {
        val peer = resolvePeer(peerId) ?: return
        remoteControl.revoke(peer.canonicalId ?: peer.id.removePrefix("lan:"), peer.nodeHash)
        publish()
    }

    /** 本机是否已允许该设备控制本机 */
    fun hasGranted(peerId: String): Boolean {
        val peer = resolvePeer(peerId) ?: return false
        return store.isTrusted(peer.canonicalId ?: peer.id.removePrefix("lan:"), peer.nodeHash)
    }

    /** 裸 nodeId / lan:xxx / relay:xxx / MAC 统一解析为设备卡片 */
    private fun resolvePeer(ref: String): DeviceInfo? {
        val bare = ref.removePrefix("lan:").removePrefix("relay:")
        return merged[ref]
            ?: merged["lan:$bare"]
            ?: merged["relay:$bare"]
            ?: merged.values.firstOrNull {
                it.canonicalId == bare || it.id.removePrefix("lan:").removePrefix("relay:") == bare
            }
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
     * 发起配对：只发送请求并开始轮询"对端是否已授权本机"。
     * 不再等待对端回 pair_ack —— 对端可能在前台、锁屏或根本没弹窗。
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
        sendCommand(id, payload)
        if (device.transport == Transport.BLE) bleConnector.connect(device)
        alerts.raise(
            key = "pairing:${device.id}",
            title = "已请求配对",
            message = "请在「${device.displayName}」上打开 BatteryLink → 该设备详情 → 允许本机控制。" +
                "对方点「允许」后这里会自动变为已授权。",
            notifyId = 3610
        )
        startPairPolling(device)
        publish()
    }

    /**
     * 轮询确认：每 3 s 查一次对端状态，最多 60 s。
     * 只要对端返回 trust=yes，即认定配对成功 —— 不依赖对端主动回调。
     */
    private fun startPairPolling(device: DeviceInfo) {
        scope.launch {
            repeat(20) { round ->
                delay(3_000)
                val current = merged[device.id] ?: return@launch
                if (current.trusted) return@launch
                sendCommand(
                    device.id,
                    """{"cmd":"query","id":"${identity.nodeId}","h":${identity.hash}}"""
                )
                if (round == 19) {
                    merged[device.id]?.let {
                        merged[device.id] = it.copy(pairingPending = false)
                        publish()
                        alerts.toast("未收到对端确认，请检查对方是否已打开 BatteryLink")
                    }
                }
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

    /** 找到同一台设备的局域网通道（按稳定设备号匹配） */
    private fun lanSibling(device: DeviceInfo): DeviceInfo? {
        val canonical = device.canonicalId ?: return null
        if (device.transport == Transport.LAN) return device
        return merged.values.firstOrNull {
            it.transport == Transport.LAN && it.canonicalId == canonical && it.hop != Hop.RELAY
        }
    }

    /** 指令里补齐发送方身份，接收端据此判断是否已授权本机 */
    private fun withSelfId(json: String): String = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        if (!obj.has("id")) obj.addProperty("id", identity.nodeId)
        if (!obj.has("h")) obj.addProperty("h", identity.hash)
        obj.toString()
    }.getOrDefault(json)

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

    /** 发送远程指令：局域网优先（无连接、不受 GATT 队列影响），蓝牙回退 */
    fun sendCommand(deviceId: String, json: String): Boolean {
        val device = merged[deviceId] ?: return false
        if (device.hop == Hop.RELAY) {
            alerts.toast("间接设备不支持直接控制，请操作其上级设备")
            return false
        }

        // 同一台设备若同时有局域网通道，优先走 LAN：UDP 无连接，不受 MTU/GATT 队列影响
        val lanTwin = lanSibling(device)
        if (lanTwin != null && lanTwin.isOnline) {
            lanTransport.sendCommand(
                lanTwin.id.removePrefix("lan:"),
                withSelfId(json)
            )
            return true
        }

        return when (device.transport) {
            Transport.BLE -> {
                val ok = bleConnector.sendCommand(device.id, withSelfId(json))
                if (!ok) {
                    // 未连接或 MTU 不足：排队并在 onReady 时补发，同时确保建立连接
                    pendingCommands[device.id] = json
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
                lanTransport.sendCommand(device.id.removePrefix("lan:"), json)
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
        // 同一台设备已经直连：移除它的间接卡片，避免"直连 + 经 X 接入"两张重复
        val directHash = merged[dev.id]?.nodeHash ?: dev.nodeHash
        if (dev.hop == Hop.DIRECT && directHash != 0) {
            merged.keys
                .filter { it.startsWith("relay:") && merged[it]?.nodeHash == directHash }
                .forEach { merged.remove(it) }
        }
        publish()
        maybeConnectGatt(merged[dev.id] ?: merged[existingKey] ?: dev)
    }

    /**
     * 连接态读取：已授权设备，或电量未知的通用 BLE 外设，主动建立 GATT
     * 读取 META / STATUS / 0x2A19 / 0x180A，代替"只等广播"的被动方式。
     * 同一设备 90 秒内最多尝试一次，避免反复连接耗电。
     */
    private fun maybeConnectGatt(device: DeviceInfo) {
        if (device.transport != Transport.BLE || device.hop != Hop.DIRECT) return
        val now = System.currentTimeMillis()
        val metaAge = now - (peerMetaAt[device.id] ?: 0L)
        // 从未读过 META 的直连设备也要连一次：间接设备（peers）只能通过连接态读取拿到
        val needMeta = peerMetaAt[device.id] == null
        val staleMeta = device.trusted && metaAge > PEER_META_TTL_MS
        val unknownBattery = device.batteryLevel < 0
        if (!(needMeta || staleMeta || unknownBattery)) return
        if (now - (lastGattAttempt[device.id] ?: 0L) < GATT_RETRY_MS) return
        lastGattAttempt[device.id] = now
        bleConnector.connect(device)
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
    private fun mergePatch(patch: DevicePatch) {
        val current = merged[patch.id] ?: DeviceInfo(
            id = patch.id,
            name = patch.name ?: "BLE 设备",
            model = patch.model ?: "BLE",
            osVersion = patch.osVersion ?: "-",
            transport = patch.transport,
            connectionState = patch.connectionState ?: ConnectionState.DISCOVERED
        ).also { merged[patch.id] = it }

        merged[patch.id] = current.copy(
            name = patch.name?.takeIf { it.isNotBlank() } ?: current.name,
            model = patch.model?.takeIf { it.isNotBlank() } ?: current.model,
            osVersion = patch.osVersion?.takeIf { it.isNotBlank() } ?: current.osVersion,
            deviceType = patch.deviceType ?: current.deviceType,
            batteryLevel = patch.batteryLevel ?: current.batteryLevel,
            batterySource = patch.batterySource ?: current.batterySource,
            isCharging = patch.isCharging ?: current.isCharging,
            powerSave = patch.powerSave ?: current.powerSave,
            connectionState = patch.connectionState ?: current.connectionState,
            wifiOn = patch.wifiOn ?: current.wifiOn,
            btOn = patch.btOn ?: current.btOn,
            rssi = patch.rssi ?: current.rssi,
            hasStandardBatteryService = patch.hasStandardBatteryService
                ?: current.hasStandardBatteryService,
            controllable = patch.controllable ?: current.controllable,
            nodeHash = patch.nodeHash?.takeIf { it != 0 } ?: current.nodeHash,
            canonicalId = patch.canonicalId ?: current.canonicalId,
            trusted = if (patch.nodeHash != null && patch.nodeHash != 0)
                current.trusted || store.isTrusted(patch.id, patch.nodeHash) else current.trusted,
            lastSeen = System.currentTimeMillis()
        )
        // 拿到稳定设备号后，用它把同一台设备的间接卡片合并掉
        merged[patch.id]?.let { adoptCanonical(it) }
        publish()
    }

    /** 中继 peers：host 转发的一级设备，简略展示 */
    @Synchronized
    private fun applyPeers(hostId: String, peers: List<PeerSummary>) {
        val host = merged[hostId] ?: findByIdOrHash(hostId, 0) ?: return
        val now = System.currentTimeMillis()
        peerMetaAt[host.id] = now
        val seen = mutableSetOf<String>()
        val directHashes = merged.values
            .filter { it.hop != Hop.RELAY && it.nodeHash != 0 }
            .map { it.nodeHash }
            .toSet()
        val ctx = RelayPolicy.Context(
            selfId = identity.nodeId,
            selfHash = identity.hash,
            hostId = host.id,
            hostHash = host.nodeHash,
            hostIsRelay = host.hop == Hop.RELAY,
            hostParentId = host.parentId,
            directHashes = directHashes
        )

        peers.forEach { peer ->
            val peerHash = BleProtocol.nodeHash(
                peer.nodeId.removePrefix("lan:").removePrefix("relay:")
            )
            // 自引用 / 指向转发者 / 已是直连 / 回环 —— 统一交给 RelayPolicy 裁决
            if (RelayPolicy.rejectReason(peer.nodeId, peerHash, ctx) != null) return@forEach

            val relayId = "relay:" + peer.nodeId
            if (!seen.add(relayId)) return@forEach

            val existing = merged[relayId]
            val base = existing ?: LanTransport.relayToDeviceInfo(peer, host)
            merged[relayId] = base.copy(
                name = peer.name,
                model = peer.model,
                deviceType = peer.deviceType,
                batteryLevel = peer.batteryLevel,
                batterySource = BatterySource.RELAY_REPORT,
                isCharging = peer.isCharging,
                connectionState = ConnectionState.CONNECTED,
                lastSeen = now,
                parentId = host.id,
                parentName = host.displayName,
                // 记录接入路径（蓝牙 / 局域网），供 UI 展示
                transport = host.transport,
                osVersion = "经 ${host.displayName} 接入"
            )
        }

        // ⑤ 同一 host 名下、本轮未出现的旧中继卡片：立即移除（对端已不再声明该设备）
        merged.keys
            .filter { k -> k.startsWith("relay:") && merged[k]?.parentId == host.id && k !in seen }
            .forEach { merged.remove(it) }

        publish()
    }

    /** 清理失效中继：父设备消失/离线过久，或与自身/直连设备重复 */
    private fun pruneRelays(now: Long) {
        val directKeys = merged.values
            .filter { it.hop != Hop.RELAY }
            .flatMap { listOfNotNull(it.canonicalId, it.id) }
            .toSet()
        val directHashes = merged.values
            .filter { it.hop != Hop.RELAY && it.nodeHash != 0 }
            .map { it.nodeHash }
            .toSet()

        val dead = merged.values.filter { d ->
            d.hop == Hop.RELAY && (
                d.nodeHash == identity.hash ||
                    d.parentId == null ||
                    merged[d.parentId] == null ||
                    now - d.lastSeen > RELAY_STALE_MS ||
                    // 身份去重：同 canonicalId 或同 hash 已存在直连设备
                    (d.canonicalId != null && directKeys.contains(d.canonicalId)) ||
                    (d.nodeHash != 0 && directHashes.contains(d.nodeHash))
                )
        }.map { it.id }
        dead.forEach { merged.remove(it) }
    }

    /** 设备身份键：优先稳定设备号，其次 nodeHash，最后通道 id */
    private fun identityKey(dev: DeviceInfo): String = DeviceFold.identityKey(dev)

    /** a 是否应当取代 b 成为该身份的代表卡片 */
    private fun preferOver(a: DeviceInfo, b: DeviceInfo): Boolean = DeviceFold.preferOver(a, b)

    /** 直连设备一旦暴露稳定设备号，删除指向同一身份的间接卡片 */
    private fun adoptCanonical(device: DeviceInfo) {
        val canonical = device.canonicalId ?: return
        val hash = device.nodeHash
        merged.keys
            .filter { it != device.id && it.startsWith("relay:") }
            .filter { key ->
                val d = merged[key] ?: return@filter false
                d.canonicalId == canonical || (hash != 0 && d.nodeHash == hash)
            }
            .forEach { merged.remove(it) }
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
        // 回执里的 fromId 可能是裸设备号，而表键带 lan:/relay: 前缀 —— 必须统一解析，
        // 否则配对确认（trust=yes）会被静默丢弃，发起端永远停在"等待授权"。
        var device = resolvePeer(fromId) ?: return
        val cmd = json.get("cmd")?.asString

        // 所有字段在同一个副本上累积，避免后一个分支用旧对象覆盖前一个分支的结果
        // （此前 trust=yes 刚置位，就被下面的 wifi/bt 分支按旧值冲掉）
        var trustedNow = device.trusted
        val trust = json.get("trust")?.asString
        if (trust == "yes" && !device.trusted) {
            trustedNow = true
            store.trust(device.id, device.nodeHash, device.displayName)
            alerts.toast("${device.displayName} 已允许本机控制")
        } else if (trust == "no" && device.pairingPending) {
            alerts.toast("${device.displayName} 尚未授权本机")
        }

        val wifi = json.get("wifi")
        val bt = json.get("bt")
        device = device.copy(
            trusted = trustedNow,
            paired = if (trustedNow) true else device.paired,
            pairingPending = if (trustedNow) false else device.pairingPending,
            controllable = trustedNow || device.controllable,
            wifiOn = wifi?.asBoolean ?: device.wifiOn,
            btOn = bt?.asBoolean ?: device.btOn,
            batteryLevel = json.get("bat")?.asInt?.takeIf { it >= 0 } ?: device.batteryLevel,
            lastSeen = System.currentTimeMillis()
        )

        when (cmd) {
            "ack" -> {
                val label = json.get("for")?.asString ?: "指令"
                device = device.copy(controlNote = "已执行：$label")
                alerts.toast("${device.displayName} 已执行：$label")
            }
            "error" -> {
                val msg = json.get("msg")?.asString ?: "未知原因"
                device = device.copy(controlNote = "被拒绝：$msg")
                alerts.toast("${device.displayName} 拒绝：$msg")
            }
            "pair_ack" -> {
                device = device.copy(trusted = true, paired = true, pairingPending = false)
                store.trust(device.id, device.nodeHash, device.displayName)
                alerts.toast("${device.displayName} 已确认配对")
            }
            else -> json.get("msg")?.asString?.let { alerts.toast(it) }
        }

        merged[device.id] = device
        publish()
    }

    private fun onPeerTrusted(id: String, name: String) {
        val device = resolvePeer(id)
        if (device != null) {
            merged[device.id] = device.copy(
                trusted = true,
                paired = true,
                pairingPending = false,
                controllable = true
            )
            store.trust(id, device.nodeHash, name)
        } else {
            store.trust(id, 0, name)
        }
        alerts.toast("$name 已确认配对，可下发指令")
        publish()
    }

    private fun requestSelfStop() {
        alerts.toast("正在关闭 BatteryLink")
        // 标记"用户主动关闭"：服务不再自恢复，否则 START_STICKY 会把进程拉回来
        context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)
            .edit().putBoolean("stopped_by_user", true).apply()
        com.batterylink.app.service.MonitorService.stopNow(context)
        scope.launch {
            delay(400)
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
        batterySource = BatterySource.LOCAL,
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

    @Synchronized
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

    @Synchronized
    private fun publish() {
        // 清理是"尽力而为"：多线程回调下若与其它写操作相撞，跳过本轮即可，下次 publish 会重试
        runCatching { pruneRelays(System.currentTimeMillis()) }

        // 渲染层强制去重：无论合并逻辑是否漏判，同一身份在列表中只允许出现一次
        val folded = DeviceFold.fold(merged.values)

        val list = buildList {
            add(self)
            addAll(
                folded.sortedWith(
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

    private companion object {
        /** 同一设备 GATT 主动读取的最小间隔 */
        const val GATT_RETRY_MS = 90_000L
        /** 中继卡片多久没被重新声明即视为失效 */
        const val RELAY_STALE_MS = 120_000L
        /** 已授权设备的 META/电量刷新周期 */
        const val PEER_META_TTL_MS = 300_000L
    }
}
