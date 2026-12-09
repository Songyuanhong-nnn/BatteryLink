package com.batterylink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.model.BatterySource
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.google.gson.Gson
import com.google.gson.JsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * GATT 客户端。
 *
 * 关键约束（此前远程控制失效的直接原因）：
 *  1. Android BLE 同一时刻只允许一个未完成操作。并发 read/write 会被静默丢弃，
 *     因此这里用**单队列串行执行**所有读写与描述符订阅，并带 1.5s 看门狗。
 *  2. MTU 协商完成前单次写入载荷只有 20 字节，长指令会被截断。
 *     指令按协商后的 MTU 分片，首字节 0x01=续片，0x00=末片。
 *  3. 服务发现完成才可下发指令，就绪后回调 onReady。
 *
 * 电量/信息读取优先走连接态：标准 Battery Service 0x2A19（读 + 通知）、
 * Device Information 0x180A（型号/固件/厂商），其次才是自定义特征值。
 */
@SuppressLint("MissingPermission")
class BleConnector(private val context: Context) {

    private class Session(
        val gatt: BluetoothGatt,
        var mtu: Int = 23,
        var ready: Boolean = false
    ) {
        var inFlight = false
        var token = 0
        val queue = ArrayDeque<(Session) -> Boolean>()
    }

    private val sessions = ConcurrentHashMap<String, Session>()
    private val gson = Gson()
    private val main = Handler(Looper.getMainLooper())

    var onDeviceUpdated: ((DeviceInfo) -> Unit)? = null
    var onPeers: ((hostId: String, peers: List<PeerSummary>) -> Unit)? = null
    var onReply: ((fromId: String, json: JsonObject) -> Unit)? = null
    /** 服务发现完成、特征值就绪 */
    var onReady: ((id: String) -> Unit)? = null
    /** MTU 协商完成，可重发此前因长度被拒的指令 */
    var onMtuChanged: ((id: String, mtu: Int) -> Unit)? = null

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val address = gatt.device?.address ?: return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    emit(address) { copy(connectionState = ConnectionState.CONNECTED) }
                    runCatching { gatt.requestMtu(517) }
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    sessions.remove(address)?.let { runCatching { it.gatt.close() } }
                    emit(address) { copy(connectionState = ConnectionState.LOST, controllable = false) }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val address = gatt.device?.address ?: return
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val session = sessions[address] ?: return

            // 串行：自定义服务 → 标准电池服务 → 设备信息服务 → 订阅
            enqueue(address) { readChar(it, BleProtocol.SERVICE_CUSTOM, BleProtocol.CHAR_META) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_CUSTOM, BleProtocol.CHAR_STATUS) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_BATTERY, BleProtocol.CHAR_BATTERY_LEVEL) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_DEVICE_INFO, BleProtocol.CHAR_MODEL_NUMBER) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_DEVICE_INFO, BleProtocol.CHAR_FIRMWARE) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_DEVICE_INFO, BleProtocol.CHAR_HARDWARE) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_DEVICE_INFO, BleProtocol.CHAR_MANUFACTURER) }
            enqueue(address) { readChar(it, BleProtocol.SERVICE_DEVICE_INFO, BleProtocol.CHAR_SERIAL_NUMBER) }
            enqueue(address) { subscribe(it, BleProtocol.SERVICE_CUSTOM, BleProtocol.CHAR_STATUS) }
            enqueue(address) { subscribe(it, BleProtocol.SERVICE_CUSTOM, BleProtocol.CHAR_EVENT) }
            enqueue(address) { subscribe(it, BleProtocol.SERVICE_BATTERY, BleProtocol.CHAR_BATTERY_LEVEL) }
            enqueue(address) {
                it.ready = true
                emit(address) {
                    copy(
                        connectionState = ConnectionState.CONNECTED,
                        hasStandardBatteryService = it.gatt.getService(BleProtocol.SERVICE_BATTERY) != null
                    )
                }
                onReady?.invoke(address)
                false   // 同步操作，不占用异步槽位
            }
            session.ready = false
            pump(address)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val address = gatt.device?.address ?: return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                sessions[address]?.mtu = mtu
                onMtuChanged?.invoke(address, mtu)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, characteristic.value)
            done(gatt.device?.address ?: return)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, characteristic.value)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, value)
            done(gatt.device?.address ?: return)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, value)
        }

        @Deprecated("Deprecated in Java")
        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            done(gatt.device?.address ?: return)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            done(gatt.device?.address ?: return)
        }
    }

    // ---------------- 串行队列 ----------------

    private fun enqueue(id: String, op: (Session) -> Boolean) {
        val s = sessions[id] ?: return
        synchronized(s) { s.queue.addLast(op) }
        pump(id)
    }

    private fun pump(id: String) {
        val s = sessions[id] ?: return
        val op: ((Session) -> Boolean)?
        val token: Int
        synchronized(s) {
            if (s.inFlight) return
            op = s.queue.removeFirstOrNull() ?: return
            s.inFlight = true
            s.token += 1
            token = s.token
        }
        val started = runCatching { op!!.invoke(s) }.getOrDefault(false)
        if (!started) {
            synchronized(s) { s.inFlight = false }
            pump(id)
            return
        }
        // 看门狗：某些设备不回回调，避免整条队列卡死
        main.postDelayed({
            val stillStuck = synchronized(s) { s.inFlight && s.token == token }
            if (stillStuck) done(id)
        }, 1500)
    }

    private fun done(id: String) {
        sessions[id]?.let { s -> synchronized(s) { s.inFlight = false } }
        pump(id)
    }

    private fun readChar(s: Session, service: java.util.UUID, char: java.util.UUID): Boolean {
        val c = s.gatt.getService(service)?.getCharacteristic(char) ?: return false
        return runCatching { s.gatt.readCharacteristic(c) }.getOrDefault(false)
    }

    @Deprecated("Deprecated in Java")
    private fun subscribe(s: Session, service: java.util.UUID, char: java.util.UUID): Boolean {
        val c = s.gatt.getService(service)?.getCharacteristic(char) ?: return false
        val ok = runCatching { s.gatt.setCharacteristicNotification(c, true) }.getOrDefault(false)
        if (!ok) return false
        val desc = c.getDescriptor(BleProtocol.uuid16(0x2902)) ?: return false
        desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return runCatching { s.gatt.writeDescriptor(desc) }.getOrDefault(false)
    }

    // ---------------- 数据解析 ----------------

    private fun handleBytes(address: String, ch: BluetoothGattCharacteristic, raw: ByteArray?) {
        if (raw == null || raw.isEmpty()) return
        when (ch.uuid) {
            BleProtocol.CHAR_META -> {
                val obj = runCatching { gson.fromJson(String(raw, Charsets.UTF_8), JsonObject::class.java) }
                    .getOrNull() ?: return
                val name = obj.get("name")?.asString
                val model = obj.get("model")?.asString
                val os = obj.get("os")?.asString
                val type = obj.get("type")?.asInt
                emit(address) {
                    copy(
                        name = name ?: this.name,
                        model = model ?: this.model,
                        osVersion = os ?: this.osVersion,
                        deviceType = type?.let { DeviceType.fromCode(it) } ?: this.deviceType
                    )
                }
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
                }
            }

            BleProtocol.CHAR_STATUS -> {
                BleProtocol.decodeStatus(raw)?.let { (bat, chg, ps) ->
                    emit(address) {
                        copy(
                            batteryLevel = bat,
                            isCharging = chg,
                            powerSave = ps,
                            batterySource = BatterySource.ADVERTISEMENT
                        )
                    }
                }
            }

            BleProtocol.CHAR_BATTERY_LEVEL -> {
                val level = raw[0].toInt() and 0xFF
                if (level in 0..100) {
                    emit(address) {
                        copy(
                            batteryLevel = level,
                            batterySource = BatterySource.GATT_BATTERY_SERVICE,
                            hasStandardBatteryService = true
                        )
                    }
                }
            }

            BleProtocol.CHAR_MODEL_NUMBER,
            BleProtocol.CHAR_MANUFACTURER,
            BleProtocol.CHAR_FIRMWARE,
            BleProtocol.CHAR_HARDWARE,
            BleProtocol.CHAR_SERIAL_NUMBER -> {
                val text = String(raw, Charsets.UTF_8).trim().trim('\u0000')
                if (text.isBlank()) return
                emit(address) {
                    when (ch.uuid) {
                        BleProtocol.CHAR_MODEL_NUMBER -> copy(model = text)
                        BleProtocol.CHAR_MANUFACTURER -> copy(model = text)
                        BleProtocol.CHAR_FIRMWARE -> copy(osVersion = "FW $text")
                        BleProtocol.CHAR_HARDWARE -> copy(osVersion = if (osVersion.startsWith("FW")) "$osVersion / HW $text" else "HW $text")
                        else -> this
                    }
                }
            }

            BleProtocol.CHAR_EVENT -> {
                val obj = runCatching { gson.fromJson(String(raw, Charsets.UTF_8), JsonObject::class.java) }
                    .getOrNull() ?: return
                val wifi = obj.get("wifi")
                val bt = obj.get("bt")
                if (wifi != null || bt != null) {
                    emit(address) {
                        copy(
                            wifiOn = wifi?.asBoolean ?: this.wifiOn,
                            btOn = bt?.asBoolean ?: this.btOn,
                            controllable = true
                        )
                    }
                }
                onReply?.invoke(address, obj)
            }
        }
    }

    private fun emit(id: String, transform: DeviceInfo.() -> DeviceInfo) {
        onDeviceUpdated?.invoke(DeviceInfo(id = id, transport = Transport.BLE).transform())
    }

    // ---------------- 对外接口 ----------------

    fun connect(device: DeviceInfo) {
        val existing = sessions[device.id]
        if (existing != null) {
            if (existing.ready) requestState(device.id) else Unit
            return
        }
        val target = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)
                .adapter?.getRemoteDevice(device.id)
        }.getOrNull() ?: return
        val gatt = runCatching {
            target.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull() ?: return
        sessions[device.id] = Session(gatt)
    }

    /**
     * 下发 JSON 指令。未就绪返回 false，交由上层排队；就绪则按 MTU 分片写入。
     * 分片协议：首字节 0x01=还有后续，0x00=最后一帧，其余为 UTF-8 片段。
     */
    @Deprecated("Deprecated in Java")
    fun sendCommand(id: String, json: String): Boolean {
        val s = sessions[id] ?: return false
        if (!s.ready) return false
        val control = s.gatt.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_CONTROL) ?: return false

        val bytes = json.toByteArray(Charsets.UTF_8)
        val chunkSize = (s.mtu - 3 - 1).coerceIn(4, 180)
        var offset = 0
        while (offset < bytes.size) {
            val end = minOf(offset + chunkSize, bytes.size)
            val last = end >= bytes.size
            val frame = ByteArray(1 + (end - offset))
            frame[0] = if (last) 0x00 else 0x01
            System.arraycopy(bytes, offset, frame, 1, end - offset)
            enqueue(id) { session ->
                val c = session.gatt.getService(BleProtocol.SERVICE_CUSTOM)
                    ?.getCharacteristic(BleProtocol.CHAR_CONTROL) ?: return@enqueue false
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                c.value = frame
                runCatching { session.gatt.writeCharacteristic(c) }.getOrDefault(false)
            }
            offset = end
        }
        return true
    }

    fun requestState(id: String) {
        sendCommand(id, """{"cmd":"query"}""")
    }

    /** 主动重读标准电量（用于定时刷新） */
    fun refreshBattery(id: String) {
        enqueue(id) { readChar(it, BleProtocol.SERVICE_BATTERY, BleProtocol.CHAR_BATTERY_LEVEL) }
    }

    fun disconnect(id: String) {
        sessions.remove(id)?.let {
            runCatching { it.gatt.disconnect(); it.gatt.close() }
        }
    }

    fun disconnectAll() {
        sessions.keys.toList().forEach { disconnect(it) }
    }
}
