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
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.PeerSummary
import com.batterylink.app.model.Transport
import com.google.gson.Gson
import com.google.gson.JsonObject

/**
 * GATT Client：读取元数据 / 订阅状态通知 / 下发 JSON 指令。
 * 广播已经带电量，这里只处理"详细信息和远程控制"。
 */
@SuppressLint("MissingPermission")
class BleConnector(private val context: Context) {

    private val connections = HashMap<String, BluetoothGatt>()
    private val mtuMap = HashMap<String, Int>()
    private val gson = Gson()

    var onDeviceUpdated: ((DeviceInfo) -> Unit)? = null
    var onPeers: ((hostId: String, peers: List<PeerSummary>) -> Unit)? = null
    var onReply: ((fromId: String, json: JsonObject) -> Unit)? = null

    /** 服务发现完成、特征值已订阅 —— 此时才能安全下发指令 */
    var onReady: ((id: String) -> Unit)? = null

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val address = gatt.device?.address ?: return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    runCatching { gatt.requestMtu(185) }
                    gatt.discoverServices()
                    emit(address) { copy(connectionState = ConnectionState.CONNECTED) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connections.remove(address)?.close()
                    emit(address) { copy(connectionState = ConnectionState.LOST) }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val address = gatt.device?.address ?: return
            val svc = gatt.getService(BleProtocol.SERVICE_CUSTOM)
            if (svc != null) {
                svc.getCharacteristic(BleProtocol.CHAR_META)?.let { gatt.readCharacteristic(it) }
                svc.getCharacteristic(BleProtocol.CHAR_STATUS)?.let { subscribe(gatt, it) }
                svc.getCharacteristic(BleProtocol.CHAR_EVENT)?.let { subscribe(gatt, it) }
            }
            gatt.getService(BleProtocol.SERVICE_BATTERY)
                ?.getCharacteristic(BleProtocol.CHAR_BATTERY_LEVEL)
                ?.let { gatt.readCharacteristic(it) }
            emit(address) {
                copy(
                    connectionState = ConnectionState.CONNECTED,
                    hasStandardBatteryService = gatt.getService(BleProtocol.SERVICE_BATTERY) != null
                )
            }
            // 服务就绪后才允许下发排队指令
            onReady?.invoke(address)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val address = gatt.device?.address ?: return
            if (status == BluetoothGatt.GATT_SUCCESS) mtuMap[address] = mtu
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, characteristic.value ?: return)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, characteristic.value ?: return)
        }

        // Android 13+ 走带 value 参数的新重载
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleBytes(gatt.device?.address ?: return, characteristic, value)
        }
    }

    @Deprecated("Deprecated in Java")
    private fun subscribe(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        runCatching {
            gatt.setCharacteristicNotification(ch, true)
            ch.getDescriptor(BleProtocol.uuid16(0x2902))?.let { d ->
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                gatt.writeDescriptor(d)
            }
        }
    }

    private fun handleBytes(address: String, ch: BluetoothGattCharacteristic, raw: ByteArray) {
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
                val level = raw.firstOrNull()?.toInt()?.and(0xFF) ?: return
                emit(address) {
                    copy(
                        batteryLevel = level,
                        batterySource = BatterySource.GATT_BATTERY_SERVICE,
                        hasStandardBatteryService = true
                    )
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

    fun connect(device: DeviceInfo) {
        if (connections.containsKey(device.id)) {
            requestState(device.id)
            return
        }
        val target = runCatching {
            bluetoothManager()?.adapter?.getRemoteDevice(device.id)
        }.getOrNull() ?: return
        connections[device.id] = runCatching {
            target.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull() ?: return
    }

    /** 写控制点：{"cmd":"refresh"} 等 */
    @Deprecated("Deprecated in Java")
    fun sendCommand(id: String, json: String): Boolean {
        val gatt = connections[id] ?: return false
        val ch = gatt.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_CONTROL) ?: return false
        val bytes = json.toByteArray(Charsets.UTF_8)
        // 未协商 MTU 时默认 23，可用载荷仅 20 字节；超出会被系统静默截断
        val limit = (mtuMap[id] ?: 23) - 3
        if (bytes.size > limit) return false
        ch.value = bytes
        ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return runCatching { gatt.writeCharacteristic(ch) }.getOrDefault(false)
    }

    fun requestState(id: String) {
        sendCommand(id, """{"cmd":"query"}""")
    }

    fun disconnect(id: String) {
        connections.remove(id)?.let {
            runCatching { it.disconnect(); it.close() }
        }
    }

    fun disconnectAll() {
        connections.keys.toList().forEach { disconnect(it) }
    }

    private fun bluetoothManager() =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager)
}
