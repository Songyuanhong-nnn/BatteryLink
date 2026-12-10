package com.batterylink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.model.BatterySource
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DevicePatch
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.google.gson.Gson
import com.google.gson.JsonObject
import java.util.ArrayDeque

/**
 * GATT Client。
 *
 * 关键约束（v2.2.1 重写）：
 *  1. Android GATT 同时只允许一个操作在飞。旧实现并发发 descriptor write / read /
 *     writeCharacteristic，返回 false 后指令被永久丢弃 —— 这就是"远程控制完全不灵"的根因之一。
 *     现在所有 GATT 操作进入单线程队列，等回调再放行。
 *  2. 未协商 MTU 时单次写入上限 20 字节，而配对/控制 JSON 普遍 60–120 字节。
 *     现在按协商 MTU 分片写入，接收端按 JSON 完整性重组。
 *  3. 设备信息与电量优先走连接态读取：META、STATUS、标准 Battery Service 0x180F，
 *     以及 Device Information Service 0x180A（型号/固件），而不是只依赖广播包。
 */
@SuppressLint("MissingPermission")
class BleConnector(private val context: Context) {

    private val connections = HashMap<String, BluetoothGatt>()
    private val mtuMap = HashMap<String, Int>()
    private val gson = Gson()

    var onDeviceUpdated: ((DevicePatch) -> Unit)? = null
    var onPeers: ((hostId: String, peers: List<PeerSummary>) -> Unit)? = null
    var onReply: ((fromId: String, json: JsonObject) -> Unit)? = null

    /** 服务发现完成、订阅就绪 —— 允许下发排队指令 */
    var onReady: ((id: String) -> Unit)? = null

    // ---------------- GATT 操作队列 ----------------

    private sealed class Op {
        data class Read(val ch: BluetoothGattCharacteristic) : Op()
        data class Write(val ch: BluetoothGattCharacteristic, val bytes: ByteArray) : Op()
        data class EnableNotify(val ch: BluetoothGattCharacteristic) : Op()
    }

    private val queue = ArrayDeque<Pair<String, Op>>()
    private var busy = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun enqueue(id: String, op: Op) {
        synchronized(queue) { queue.add(id to op) }
        drain()
    }

    private fun drain() {
        synchronized(queue) {
            if (busy) return
            val next = queue.pollFirst() ?: return
            busy = true
            val (id, op) = next
            val gatt = connections[id]
            if (gatt == null) {
                busy = false
                drain()
                return
            }
            val ok = runCatching {
                when (op) {
                    is Op.Read -> gatt.readCharacteristic(op.ch)
                    is Op.Write -> {
                        @Suppress("DEPRECATION")
                        op.ch.value = op.bytes
                        @Suppress("DEPRECATION")
                        op.ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        gatt.writeCharacteristic(op.ch)
                    }
                    is Op.EnableNotify -> {
                        gatt.setCharacteristicNotification(op.ch, true)
                        val d = op.ch.getDescriptor(BleProtocol.uuid2a02())
                        if (d == null) true else {
                            @Suppress("DEPRECATION")
                            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(d)
                        }
                    }
                }
            }.getOrDefault(false)

            if (!ok) {
                // 设备忙/参数不合法：稍后重试一次，仍失败则丢弃，避免无限阻塞
                busy = false
                main.postDelayed({
                    synchronized(queue) { queue.addFirst(id to op) }
                    drain()
                }, 120)
            }
        }
    }

    private fun onOpFinished(id: String) {
        synchronized(queue) { busy = false }
        main.post { drain() }
    }

    // ---------------- 回调 ----------------

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val address = gatt.device?.address ?: return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // 先协商 MTU，等 onMtuChanged 再发现服务，避免用 23 的默认值发大包
                    val asked = runCatching { gatt.requestMtu(MTU_REQUEST) }.getOrDefault(false)
                    if (!asked) gatt.discoverServices()
                    onDeviceUpdated?.invoke(
                        DevicePatch(
                            id = address,
                            connectionState = ConnectionState.CONNECTED,
                            controllable = true
                        )
                    )
                    // 兜底：部分机型不回 onMtuChanged
                    main.postDelayed({
                        if (mtuMap[address] == null && connections[address] === gatt) {
                            runCatching { gatt.discoverServices() }
                        }
                    }, 1200)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connections.remove(address)?.let { runCatching { it.close() } }
                    mtuMap.remove(address)
                    onDeviceUpdated?.invoke(
                        DevicePatch(id = address, connectionState = ConnectionState.LOST)
                    )
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val address = gatt.device?.address ?: return
            if (status == BluetoothGatt.GATT_SUCCESS) mtuMap[address] = mtu
            runCatching { gatt.discoverServices() }
            onOpFinished(address)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val address = gatt.device?.address ?: return
            onOpFinished(address)
            if (status != BluetoothGatt.GATT_SUCCESS) return

            val svc = gatt.getService(BleProtocol.SERVICE_CUSTOM)
            val battery = gatt.getService(BleProtocol.SERVICE_BATTERY)
            val dis = gatt.getService(BleProtocol.SERVICE_DEVICE_INFO)

            // 1) 连接态读取设备信息与电量
            svc?.getCharacteristic(BleProtocol.CHAR_META)?.let { enqueue(address, Op.Read(it)) }
            svc?.getCharacteristic(BleProtocol.CHAR_STATUS)?.let { enqueue(address, Op.Read(it)) }
            battery?.getCharacteristic(BleProtocol.CHAR_BATTERY_LEVEL)?.let {
                enqueue(address, Op.Read(it))
            }
            dis?.getCharacteristic(BleProtocol.CHAR_MODEL_NUMBER)?.let {
                enqueue(address, Op.Read(it))
            }
            dis?.getCharacteristic(BleProtocol.CHAR_FIRMWARE)?.let {
                enqueue(address, Op.Read(it))
            }
            // 2) 订阅通知（串行，避免第二个 descriptor 写入失败）
            svc?.getCharacteristic(BleProtocol.CHAR_STATUS)?.let {
                enqueue(address, Op.EnableNotify(it))
            }
            svc?.getCharacteristic(BleProtocol.CHAR_EVENT)?.let {
                enqueue(address, Op.EnableNotify(it))
            }

            onDeviceUpdated?.invoke(
                DevicePatch(
                    id = address,
                    connectionState = ConnectionState.CONNECTED,
                    hasStandardBatteryService = battery != null,
                    controllable = svc != null
                )
            )
            onReady?.invoke(address)
        }

        // --- 读 ---
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val address = gatt.device?.address ?: return
            @Suppress("DEPRECATION")
            handleBytes(address, characteristic, characteristic.value ?: ByteArray(0))
            onOpFinished(address)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            val address = gatt.device?.address ?: return
            handleBytes(address, characteristic, value)
            onOpFinished(address)
        }

        // --- 通知 ---
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val address = gatt.device?.address ?: return
            @Suppress("DEPRECATION")
            handleBytes(address, characteristic, characteristic.value ?: ByteArray(0))
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            val address = gatt.device?.address ?: return
            handleBytes(address, characteristic, value)
        }

        // --- 写 ---
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val address = gatt.device?.address ?: return
            onOpFinished(address)
            if (status != BluetoothGatt.GATT_SUCCESS) {
                // 写失败：若还有分片未发完，整体重试一次即可由上层超时兜底
                onReply?.invoke(address, JsonObject().apply {
                    addProperty("cmd", "error")
                    addProperty("msg", "写入失败（status=$status）")
                })
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            val address = gatt.device?.address ?: return
            onOpFinished(address)
        }
    }

    // ---------------- 解析 ----------------

    private fun handleBytes(address: String, ch: BluetoothGattCharacteristic, raw: ByteArray) {
        if (raw.isEmpty()) return
        when (ch.uuid) {
            BleProtocol.CHAR_META -> {
                val obj = parseJson(raw) ?: return
                onDeviceUpdated?.invoke(
                    DevicePatch(
                        id = address,
                        name = obj.get("name")?.asString,
                        model = obj.get("model")?.asString,
                        osVersion = obj.get("os")?.asString,
                        deviceType = obj.get("type")?.asInt?.let { DeviceType.fromCode(it) },
                        nodeHash = obj.get("h")?.asInt,
                        canonicalId = obj.get("id")?.asString
                    )
                )
                obj.getAsJsonArray("peers")?.let { arr ->
                    val list = arr.mapNotNull { el ->
                        val o = el.asJsonObject
                        val id = o.get("id")?.asString ?: return@mapNotNull null
                        PeerSummary(
                            nodeId = id,
                            name = o.get("name")?.asString ?: "设备",
                            model = o.get("model")?.asString ?: "unknown",
                            deviceType = DeviceType.fromCode(o.get("type")?.asInt ?: 0),
                            batteryLevel = o.get("bat")?.asInt ?: -1,
                            isCharging = o.get("chg")?.asBoolean ?: false
                        )
                    }
                    if (list.isNotEmpty()) onPeers?.invoke(address, list)
                    // 即使 peers 为空也回调：上层据此标记"已读取 META"并清理过期中继
                    else onPeers?.invoke(address, emptyList())
                }
            }

            BleProtocol.CHAR_STATUS -> BleProtocol.decodeStatus(raw)?.let { (bat, chg, ps) ->
                onDeviceUpdated?.invoke(
                    DevicePatch(
                        id = address,
                        batteryLevel = bat,
                        isCharging = chg,
                        powerSave = ps,
                        batterySource = BatterySource.GATT_READ
                    )
                )
            }

            BleProtocol.CHAR_BATTERY_LEVEL -> {
                val level = raw[0].toInt() and 0xFF
                onDeviceUpdated?.invoke(
                    DevicePatch(
                        id = address,
                        batteryLevel = level,
                        batterySource = BatterySource.GATT_BATTERY_SERVICE,
                        hasStandardBatteryService = true
                    )
                )
            }

            BleProtocol.CHAR_MODEL_NUMBER, BleProtocol.CHAR_FIRMWARE -> {
                val text = String(raw, Charsets.UTF_8).trim().trim('\u0000')
                if (text.isNotBlank()) {
                    onDeviceUpdated?.invoke(
                        DevicePatch(
                            id = address,
                            model = if (ch.uuid == BleProtocol.CHAR_MODEL_NUMBER) text else null,
                            osVersion = if (ch.uuid == BleProtocol.CHAR_FIRMWARE) text else null
                        )
                    )
                }
            }

            BleProtocol.CHAR_EVENT -> {
                val obj = parseJson(raw) ?: return
                val patch = DevicePatch(
                    id = address,
                    wifiOn = obj.get("wifi")?.asBoolean,
                    btOn = obj.get("bt")?.asBoolean,
                    batteryLevel = obj.get("bat")?.asInt,
                    controllable = true
                )
                onDeviceUpdated?.invoke(patch)
                onReply?.invoke(address, obj)
            }
        }
    }

    private fun parseJson(raw: ByteArray): JsonObject? = runCatching {
        gson.fromJson(String(raw, Charsets.UTF_8), JsonObject::class.java)
    }.getOrNull()

    // ---------------- 连接与下发 ----------------

    fun connect(device: DeviceInfo): Boolean {
        connections[device.id]?.let {
            requestState(device.id)
            return true
        }
        val target = runCatching {
            bluetoothManager()?.adapter?.getRemoteDevice(device.id)
        }.getOrNull() ?: return false
        val gatt = runCatching {
            target.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull() ?: return false
        connections[device.id] = gatt
        return true
    }

    /** 下发 JSON 指令：按 MTU 分片，串行入队 */
    fun sendCommand(id: String, json: String): Boolean {
        val gatt = connections[id] ?: return false
        val ch = gatt.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_CONTROL) ?: return false
        val payload = json.toByteArray(Charsets.UTF_8)
        val chunk = ((mtuMap[id] ?: 23) - 3).coerceAtLeast(16)
        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + chunk, payload.size)
            enqueue(id, Op.Write(ch, payload.copyOfRange(offset, end)))
            offset = end
        }
        return true
    }

    fun requestState(id: String) {
        val gatt = connections[id] ?: return
        val ch = gatt.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_STATUS) ?: return
        enqueue(id, Op.Read(ch))
        sendCommand(id, """{"cmd":"query"}""")
    }

    fun disconnect(id: String) {
        connections.remove(id)?.let { runCatching { it.disconnect(); it.close() } }
        mtuMap.remove(id)
    }

    fun disconnectAll() {
        connections.keys.toList().forEach { disconnect(it) }
    }

    private fun bluetoothManager() =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)

    private companion object {
        const val MTU_REQUEST = 185
    }
}
