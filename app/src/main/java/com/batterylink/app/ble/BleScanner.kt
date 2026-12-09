package com.batterylink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.model.BatterySource
import com.batterylink.app.model.ConnectionState
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.Hop
import com.batterylink.app.model.Transport
import java.util.concurrent.ConcurrentHashMap

/**
 * BLE 扫描器：只解析带 BatteryLink manufacturer data 的广播帧。
 * 广播即含电量，无需连接；间歇扫描由 DeviceRepository 调度。
 */
class BleScanner(private val context: Context) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter get() = bluetoothManager.adapter
    private val scanner get() = adapter?.bluetoothLeScanner

    private val seen = ConcurrentHashMap<String, Long>()
    var onDeviceFound: ((DeviceInfo) -> Unit)? = null

    private val callback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        @SuppressLint("MissingPermission")
        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleResult(it) }
        }

        override fun onScanFailed(errorCode: Int) = Unit
    }

    @SuppressLint("MissingPermission")
    private fun handleResult(result: ScanResult) {
        val record = result.scanRecord ?: return
        val address = result.device?.address ?: return
        val now = System.currentTimeMillis()

        val payload = record.manufacturerSpecificData
            ?.get(BleProtocol.ADV_COMPANY_ID)
            ?.let { BleProtocol.decodeAdv(it) }

        // 非 BatteryLink 广播：仅当同时暴露标准 Battery Service(0x180F) 且有名称时才纳入，
        // 避免蓝牙耳机、打印机等泛 BLE 设备刷屏
        val hasStdBattery = record.serviceUuids?.any { it.uuid == BleProtocol.SERVICE_BATTERY } == true
        if (payload == null && (!hasStdBattery || record.deviceName == null)) return

        seen[address] = now

        if (payload != null) {
            onDeviceFound?.invoke(
                DeviceInfo(
                    id = address,
                    name = record.deviceName ?: result.device?.name ?: address,
                    model = "BLE",
                    osVersion = "-",
                    deviceType = payload.deviceType,
                    transport = Transport.BLE,
                    batteryLevel = payload.batteryLevel,
                    isCharging = payload.isCharging,
                    powerSave = payload.powerSave,
                    connectionState = ConnectionState.DISCOVERED,
                    rssi = result.rssi,
                    lastSeen = now,
                    hop = Hop.DIRECT,
                    nodeHash = payload.nodeHash,
                    batterySource = BatterySource.ADVERTISEMENT,
                    hasStandardBatteryService = hasStdBattery
                )
            )
        } else {
            // 通用 BLE 外设（可能包含手环/手表）：先占位，连上后读 0x2A19
            onDeviceFound?.invoke(
                DeviceInfo(
                    id = address,
                    name = record.deviceName ?: result.device?.name ?: address,
                    model = "BLE 外设",
                    osVersion = "-",
                    deviceType = DeviceType.UNKNOWN,
                    transport = Transport.BLE,
                    batteryLevel = -1,
                    connectionState = ConnectionState.DISCOVERED,
                    rssi = result.rssi,
                    lastSeen = now,
                    hop = Hop.DIRECT,
                    batterySource = BatterySource.UNKNOWN,
                    hasStandardBatteryService = true
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val s = scanner ?: return false
        if (adapter?.isEnabled != true) return false
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(BleProtocol.SERVICE_CUSTOM))
            .build()
        val batteryFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(BleProtocol.SERVICE_BATTERY))
            .build()
        val loose = ScanFilter.Builder().build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setReportDelay(0)
            .build()
        return try {
            s.startScan(listOf(filter, batteryFilter, loose), settings, callback)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { scanner?.stopScan(callback) }
    }
}
