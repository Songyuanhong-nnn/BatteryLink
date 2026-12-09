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

    /** 分片重组缓冲：客户端按 MTU 分片写入，收到可解析的完整 JSON 才执行 */
    private val rxBuffers = HashMap<String, StringBuilder>()
    /** 最近一次回执，供未订阅通知的客户端直接读取 */
    private val lastEvent = HashMap<String, String>()

    /** 广播启动失败时上报（例如数据超长、权限缺失），避免静默失败 */
    var onAdvertisingFailed: ((reason: String) -> Unit)? = null

    var deviceType: DeviceType = DeviceMonitor.deviceType(context)

    /** 收到指令：fromAddress, 指令 JSON, 回执函数 */
    var onCommand: ((fromAddress: String, json: JsonObject, reply: (String) -> Unit) -> Unit)? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            advertising = false
            onAdvertisingFailed?.invoke(
                when (errorCode) {
                    ADVERTISE_FAILED_DATA_TOO_LARGE -> "广播数据超长（$errorCode）"
                    ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "广播实例已达上限（$errorCode）"
                    ADVERTISE_FAILED_ALREADY_STARTED -> "广播已在运行（$errorCode）"
                    ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "设备不支持 BLE 广播（$errorCode）"
                    ADVERTISE_FAILED_INTERNAL_ERROR -> "蓝牙栈内部错误（$errorCode）"
                    else -> "广播启动失败（$errorCode）"
                }
            )
        }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                notifyDevices.remove(device)
                rxBuffers.remove(device.address)
            }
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
                BleProtocol.CHAR_EVENT -> (lastEvent[device.address] ?: "{}").toByteArray(Charsets.UTF_8)
                BleProtocol.CHAR_MODEL_NUMBER -> DeviceMonitor.modelName().toByteArray(Charsets.UTF_8)
                BleProtocol.CHAR_FIRMWARE -> DeviceMonitor.osVersion().toByteArray(Charsets.UTF_8)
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
            if (characteristic.uuid == BleProtocol.CHAR_CONTROL && value != null) {
                val assembled = appendChunk(device.address, value)
                val json = assembled?.let { text ->
                    runCatching {
                        gson.fromJson(text, JsonObject::class.java)
                    }.getOrNull()
                }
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

    /** 蓝牙关闭再打开后重新挂载 GATT Server 与广播 */
    fun restart() {
        runCatching { gattServer?.close() }
        gattServer = null
        notifyDevices.clear()
        rxBuffers.clear()
        start()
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

        // 标准设备信息服务：对端可直接读到型号与固件，不依赖自定义协议
        val deviceInfo = BluetoothGattService(
            BleProtocol.SERVICE_DEVICE_INFO,
            BluetoothGattService.SERVICE_TYPE_PRIMARY
        )
        deviceInfo.addCharacteristic(readOnly(BleProtocol.CHAR_MODEL_NUMBER))
        deviceInfo.addCharacteristic(readOnly(BleProtocol.CHAR_FIRMWARE))

        gattServer?.addService(custom)
        gattServer?.addService(battery)
        gattServer?.addService(deviceInfo)
    }

    private fun readOnly(uuid: java.util.UUID) = BluetoothGattCharacteristic(
        uuid,
        BluetoothGattCharacteristic.PROPERTY_READ,
        BluetoothGattCharacteristic.PERMISSION_READ
    )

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

    private fun notifyEvent(device: BluetoothDevice, json: String) {
        lastEvent[device.address] = json
        val ch = gattServer?.getService(BleProtocol.SERVICE_CUSTOM)
            ?.getCharacteristic(BleProtocol.CHAR_EVENT) ?: return
        runCatching {
            @Suppress("DEPRECATION")
            ch.value = json.toByteArray(Charsets.UTF_8)
            gattServer?.notifyCharacteristicChanged(device, ch, false)
        }
    }

    /**
     * 分片重组：客户端按 MTU 分片写入同一特征值。
     * 以"能否解析为完整 JSON"作为边界，避免引入额外帧头。
     */
    private fun appendChunk(address: String, chunk: ByteArray): String? {
        val sb = rxBuffers.getOrPut(address) { StringBuilder() }
        sb.append(String(chunk, Charsets.UTF_8))
        if (sb.length > MAX_COMMAND_CHARS) {
            rxBuffers.remove(address)
            return null
        }
        val text = sb.toString().trim()
        val complete = runCatching { gson.fromJson(text, JsonObject::class.java) }.isSuccess
        if (complete) rxBuffers.remove(address)
        return if (complete) text else null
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
        rxBuffers.clear()
        lastEvent.clear()
    }

    private companion object {
        const val MAX_COMMAND_CHARS = 4096
    }
}
