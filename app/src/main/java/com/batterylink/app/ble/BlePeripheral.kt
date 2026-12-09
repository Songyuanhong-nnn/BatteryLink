package com.batterylink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.os.ParcelUuid
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.core.DeviceMonitor
import com.batterylink.app.core.NodeIdentity
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.PeerSummary
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * BLE 外设角色：本机被其他设备发现与控制。
 *
 * 广播 10 字节 manufacturer data（含 nodeHash），GATT Server 暴露
 * META / STATUS / CONTROL / EVENT 四个特征值 + 标准电池服务。
 * 指令只走 CONTROL 写入，回执走 EVENT 通知。
 */
@SuppressLint("MissingPermission")
class BlePeripheral(
    private val context: Context,
    private val identity: NodeIdentity,
    private val peersProvider: () -> List<PeerSummary>
) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter get() = bluetoothManager.adapter
    private val advertiser: BluetoothLeAdvertiser? get() = adapter?.bluetoothLeAdvertiser
    private val gson = Gson()

    private var gattServer: BluetoothGattServer? = null
    private val notifyDevices = mutableSetOf<BluetoothDevice>()
    private var advertising = false

    var deviceType: DeviceType = DeviceMonitor.deviceType(context)

    /** 收到指令：fromAddress, 指令 JSON, 回执函数 */
    var onCommand: ((fromAddress: String, json: JsonObject, reply: (String) -> Unit) -> Unit)? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            advertising = false
        }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) notifyDevices.remove(device)
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = when (characteristic.uuid) {
                BleProtocol.CHAR_META -> metaJson().toByteArray(Charsets.UTF_8)
                BleProtocol.CHAR_STATUS -> currentStatus()
                BleProtocol.CHAR_BATTERY_LEVEL -> byteArrayOf(currentBattery().toByte())
                else -> ByteArray(0)
            }
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (characteristic.uuid == BleProtocol.CHAR_CONTROL && value != null && value.isNotEmpty()) {
                // 分片重组：首字节 0x01=续片，0x00=末片；直接以 '{' 开头视为单帧 JSON（兼容旧客户端）
                val json = reassembleControl(device.address, value)
                if (json != null) {
                    val from = device.address
                    onCommand?.invoke(from, json) { reply -> notifyEvent(device, reply) }
                }
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            val enabled = value?.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == true
            if (enabled) notifyDevices.add(device) else notifyDevices.remove(device)
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
        }
    }

    fun start(): Boolean {
        if (adapter?.isEnabled != true) return false
        return runCatching {
            openServer()
            startAdvertising()
            true
        }.getOrDefault(false)
    }

    private fun openServer() {
        if (gattServer != null) return
        gattServer = bluetoothManager.openGattServer(context, serverCallback) ?: return

        val custom = BluetoothGattService(
            BleProtocol.SERVICE_CUSTOM,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        custom.addCharacteristic(readNotify(BleProtocol.CHAR_META))
        custom.addCharacteristic(readNotify(BleProtocol.CHAR_STATUS))
        custom.addCharacteristic(
            BluetoothGattCharacteristic(
                BleProtocol.CHAR_CONTROL,
                BluetoothGattCharacteristic.PROPERTY_WRITE or
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )
        )
        custom.addCharacteristic(readNotify(BleProtocol.CHAR_EVENT))

        val battery = BluetoothGattService(
            BleProtocol.SERVICE_BATTERY,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        battery.addCharacteristic(readNotify(BleProtocol.CHAR_BATTERY_LEVEL))

        gattServer?.addService(custom)
        gattServer?.addService(battery)
    }

    private fun readNotify(uuid: java.util.UUID) = BluetoothGattCharacteristic(
        uuid,
        BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
        BluetoothGattCharacteristic.PERMISSION_READ
    ).apply { addDescriptor(cccd()) }

    private fun cccd() = BluetoothGattDescriptor(
        BleProtocol.uuid16(0x2902),
        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
    )

    private fun startAdvertising() {
        val adv = advertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(BleProtocol.SERVICE_CUSTOM))
            .addManufacturerData(
                BleProtocol.ADV_COMPANY_ID,
                BleProtocol.encodeAdv(
                    deviceType,
                    currentBattery(),
                    DeviceMonitor.isCharging(context),
                    false,
                    identity.hash
                )
            )
            .build()
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()
        adv.startAdvertising(settings, data, scanResponse, advertiseCallback)
        advertising = true
    }

    /** 电量/充电变化后刷新广播；同时推送状态通知 */
    fun refreshAdvertising() {
        if (!advertising) return
        runCatching {
            advertiser?.stopAdvertising(advertiseCallback)
            startAdvertising()
        }
        pushStatus()
    }

    fun pushStatus() {
        val ch = gattServer?.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_STATUS) ?: return
        val value = currentStatus()
        if (notifyDevices.isEmpty()) return
        notifyDevices.forEach { device ->
            runCatching {
                @Suppress("DEPRECATION")
                ch.value = value
                gattServer?.notifyCharacteristicChanged(device, ch, false)
            }
        }
    }

    private val controlBuffers = HashMap<String, java.io.ByteArrayOutputStream>()

    /** 返回完整 JSON 时触发；分片未收齐返回 null */
    private fun reassembleControl(address: String, value: ByteArray): JsonObject? {
        val first = value[0].toInt() and 0xFF
        val rawJson = first == '{'.code // 0x7B
        if (rawJson) {
            return runCatching {
                gson.fromJson(String(value, Charsets.UTF_8), JsonObject::class.java)
            }.getOrNull()
        }
        val buffer = controlBuffers.getOrPut(address) { java.io.ByteArrayOutputStream() }
        buffer.write(value, 1, value.size - 1)
        if (first == 0x01) return null          // 还有后续
        val text = buffer.toString("UTF-8")
        buffer.reset()
        controlBuffers.remove(address)
        return runCatching { gson.fromJson(text, JsonObject::class.java) }.getOrNull()
    }

    private fun notifyEvent(device: BluetoothDevice, json: String) {
        val ch = gattServer?.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_EVENT) ?: return
        runCatching {
            @Suppress("DEPRECATION")
            ch.value = json.toByteArray(Charsets.UTF_8)
            gattServer?.notifyCharacteristicChanged(device, ch, false)
        }
    }

    fun metaJson(): String {
        val obj = JsonObject().apply {
            addProperty("id", identity.nodeId)
            addProperty("h", identity.hash)
            addProperty("name", identity.alias ?: DeviceMonitor.displayName(context))
            addProperty("model", DeviceMonitor.modelName())
            addProperty("os", DeviceMonitor.osVersion())
            addProperty("type", deviceType.code)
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
        return obj.toString()
    }

    private fun currentBattery() = DeviceMonitor.readBatteryLevel(context).coerceIn(0, 100)

    private fun currentStatus() =
        BleProtocol.encodeStatus(currentBattery(), DeviceMonitor.isCharging(context), false)

    fun stop() {
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        advertising = false
        runCatching { gattServer?.close() }
        gattServer = null
        notifyDevices.clear()
    }
}
