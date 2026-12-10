package com.batterylink.app.net

import android.content.Context
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.core.DeviceMonitor
import com.batterylink.app.core.NodeIdentity
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 局域网通道（手机热点 / 同路由器）。
 *
 * 报文（JSON over UDP 9876）：
 *  announce    : {v,magic,t,h,id,name,model,os,type,bat,chg,ps,ts,peers[]}
 *  query       : {v,magic,t,id}                —— 新节点入网，请求立即应答
 *  cmd         : {v,magic,t,id,to,cmd,...}     —— 定向指令，仅 to==本机 才执行
 *  reply       : {v,magic,t,id,to,cmd,...}     —— 指令回执
 *
 * 心跳间隔读取 BleProtocol.heartbeatIntervalMs（可动态调整）；
 * socket 异常指数退避重建（1s→60s）。
 */
class LanTransport(
    private val context: Context,
    private val identity: NodeIdentity,
    private val peersProvider: () -> List<PeerSummary>
) {

    data class LanNode(
        val nodeId: String,
        val nodeHash: Int,
        val name: String,
        val model: String,
        val os: String,
        val type: DeviceType,
        val battery: Int,
        val charging: Boolean,
        val powerSave: Boolean,
        val timestamp: Long,
        val peers: List<PeerSummary>
    )

    private val gson = Gson()
    private val running = AtomicBoolean(false)
    @Volatile private var socket: DatagramSocket? = null
    private var thread: Thread? = null
    private var announceThread: Thread? = null

    var onNodeFound: ((LanNode) -> Unit)? = null
    var onCommand: ((fromId: String, json: JsonObject) -> Unit)? = null
    var onReply: ((fromId: String, json: JsonObject) -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    val nodeId: String get() = identity.nodeId

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread({ listenLoop() }, "bl-lan-listen").apply {
            isDaemon = true
            start()
        }
        announceThread = Thread({ announceLoop() }, "bl-lan-announce").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
        thread?.interrupt()
        announceThread?.interrupt()
    }

    fun announceNow() {
        Thread {
            sendBuild("announce")
            sendBuild("query")
        }.apply { isDaemon = true; start() }
    }

    fun sendCommand(toNodeId: String, json: String) {
        val body = runCatching { gson.fromJson(json, JsonObject::class.java) }.getOrNull() ?: return
        body.addProperty("v", BleProtocol.LAN_PROTOCOL_VERSION)
        body.addProperty("magic", BleProtocol.LAN_MAGIC)
        body.addProperty("t", "cmd")
        body.addProperty("id", identity.nodeId)
        body.addProperty("to", toNodeId)
        body.addProperty("ts", System.currentTimeMillis())
        send(body)
    }

    fun sendReply(toNodeId: String, json: String) {
        val body = runCatching { gson.fromJson(json, JsonObject::class.java) }.getOrNull() ?: return
        body.addProperty("v", BleProtocol.LAN_PROTOCOL_VERSION)
        body.addProperty("magic", BleProtocol.LAN_MAGIC)
        body.addProperty("t", "reply")
        body.addProperty("id", identity.nodeId)
        body.addProperty("to", toNodeId)
        send(body)
    }

    // ---------------- internals ----------------

    private fun announceJson(): JsonObject = JsonObject().apply {
        addProperty("v", BleProtocol.LAN_PROTOCOL_VERSION)
        addProperty("magic", BleProtocol.LAN_MAGIC)
        addProperty("t", "announce")
        addProperty("h", identity.hash)
        addProperty("id", identity.nodeId)
        addProperty("name", identity.alias ?: DeviceMonitor.displayName(context))
        addProperty("model", DeviceMonitor.modelName())
        addProperty("os", DeviceMonitor.osVersion())
        addProperty("type", DeviceMonitor.deviceType(context).code)
        addProperty("bat", DeviceMonitor.readBatteryLevel(context))
        addProperty("chg", DeviceMonitor.isCharging(context))
        addProperty("ps", false)
        addProperty("ts", System.currentTimeMillis())
        add("peers", JsonArray().apply {
            peersProvider().take(8).forEach { p ->
                add(JsonObject().apply {
                    addProperty("id", p.nodeId)
                    addProperty("name", p.name)
                    addProperty("model", p.model)
                    addProperty("type", p.deviceType.code)
                    addProperty("bat", p.batteryLevel)
                    addProperty("chg", p.isCharging)
                })
            }
        })
    }

    private fun sendBuild(type: String) {
        val json = if (type == "announce") announceJson() else JsonObject().apply {
            addProperty("v", BleProtocol.LAN_PROTOCOL_VERSION)
            addProperty("magic", BleProtocol.LAN_MAGIC)
            addProperty("t", "query")
            addProperty("id", identity.nodeId)
            addProperty("h", identity.hash)
        }
        send(json)
    }

    private fun listenLoop() {
        var backoff = 1000L
        while (running.get()) {
            try {
                val s = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 0
                    bind(InetSocketAddress(BleProtocol.LAN_DISCOVERY_PORT))
                }
                socket = s
                backoff = 1000L
                val buffer = ByteArray(4096)
                while (running.get()) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    s.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    runCatching { handlePacket(text, packet.address) }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    onError?.invoke("LAN: ${e.message}")
                    runCatching { Thread.sleep(backoff) } ?: return
                    backoff = (backoff * 2).coerceAtMost(60_000L)
                }
            } finally {
                runCatching { socket?.close() }
                socket = null
            }
        }
    }

    private fun handlePacket(text: String, from: InetAddress) {
        val json = runCatching { gson.fromJson(text, JsonObject::class.java) }.getOrNull() ?: return
        if (json.get("magic")?.asString != BleProtocol.LAN_MAGIC) return
        val type = json.get("t")?.asString ?: return
        val fromId = json.get("id")?.asString ?: return
        if (fromId == identity.nodeId) return

        if (type == "cmd" || type == "reply") {
            val to = json.get("to")?.asString
            if (to != null && to != identity.nodeId) return
            if (type == "cmd") onCommand?.invoke(fromId, json) else onReply?.invoke(fromId, json)
            return
        }

        if (type == "query") {
            send(announceJson(), from)
            return
        }

        if (type != "announce") return

        val peers = mutableListOf<PeerSummary>()
        json.getAsJsonArray("peers")?.forEach { el ->
            val o = el.asJsonObject
            peers.add(
                PeerSummary(
                    nodeId = o.get("id")?.asString ?: return@forEach,
                    name = o.get("name")?.asString ?: "设备",
                    model = o.get("model")?.asString ?: "unknown",
                    deviceType = DeviceType.fromCode(o.get("type")?.asInt ?: 0),
                    batteryLevel = o.get("bat")?.asInt ?: -1,
                    isCharging = o.get("chg")?.asBoolean ?: false
                )
            )
        }

        onNodeFound?.invoke(
            LanNode(
                nodeId = fromId,
                nodeHash = json.get("h")?.asInt ?: BleProtocol.nodeHash(fromId),
                name = json.get("name")?.asString ?: fromId,
                model = json.get("model")?.asString ?: "unknown",
                os = json.get("os")?.asString ?: "unknown",
                type = DeviceType.fromCode(json.get("type")?.asInt ?: 0),
                battery = json.get("bat")?.asInt ?: -1,
                charging = json.get("chg")?.asBoolean ?: false,
                powerSave = json.get("ps")?.asBoolean ?: false,
                timestamp = json.get("ts")?.asLong ?: System.currentTimeMillis(),
                peers = peers
            )
        )
    }

    private fun send(json: JsonObject, target: InetAddress? = null) {
        try {
            val bytes = gson.toJson(json).toByteArray(Charsets.UTF_8)
            val address = target ?: broadcastAddress()
            val active = socket
            if (active != null && !active.isClosed) {
                active.send(DatagramPacket(bytes, bytes.size, address, BleProtocol.LAN_DISCOVERY_PORT))
            } else {
                DatagramSocket().use { s ->
                    s.broadcast = true
                    s.send(DatagramPacket(bytes, bytes.size, address, BleProtocol.LAN_DISCOVERY_PORT))
                }
            }
        } catch (e: Exception) {
            onError?.invoke("LAN send: ${e.message}")
        }
    }

    private fun announceLoop() {
        while (running.get()) {
            try {
                send(announceJson())
                Thread.sleep(BleProtocol.heartbeatIntervalMs.coerceIn(10_000L, 600_000L))
            } catch (_: InterruptedException) {
                return
            } catch (_: Exception) {
            }
        }
    }

    private fun broadcastAddress(): InetAddress = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .firstOrNull { it.isUp && !it.isLoopback }
            ?.interfaceAddresses
            ?.firstOrNull { it.broadcast != null }
            ?.broadcast
            ?: InetAddress.getByName("255.255.255.255")
    } catch (_: Exception) {
        InetAddress.getByName("255.255.255.255")
    }

    companion object {
        fun toDeviceInfo(node: LanNode): DeviceInfo = DeviceInfo(
            id = "lan:" + node.nodeId,
            name = node.name,
            model = node.model,
            osVersion = node.os,
            deviceType = node.type,
            transport = Transport.LAN,
            batteryLevel = node.battery,
            isCharging = node.charging,
            powerSave = node.powerSave,
            connectionState = ConnectionState.CONNECTED,
            lastSeen = node.timestamp,
            nodeHash = node.nodeHash,
            canonicalId = node.nodeId
        )

        fun relayToDeviceInfo(peer: PeerSummary, parent: DeviceInfo): DeviceInfo = DeviceInfo(
            id = "relay:" + peer.nodeId,
            name = peer.name,
            model = peer.model,
            osVersion = "经 ${parent.displayName} 接入",
            deviceType = peer.deviceType,
            transport = parent.transport,
            batteryLevel = peer.batteryLevel,
            isCharging = peer.isCharging,
            connectionState = ConnectionState.CONNECTED,
            lastSeen = System.currentTimeMillis(),
            hop = com.batterylink.app.model.Hop.RELAY,
            parentId = parent.id,
            parentName = parent.displayName,
            nodeHash = BleProtocol.nodeHash(peer.nodeId),
            canonicalId = peer.nodeId,
            batterySource = com.batterylink.app.model.BatterySource.RELAY_REPORT
        )
    }
}
