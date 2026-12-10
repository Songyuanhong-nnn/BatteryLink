package com.batterylink.app.control

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.MainActivity
import com.batterylink.app.R
import com.batterylink.app.core.DeviceMonitor
import com.batterylink.app.core.KnownDeviceStore
import com.batterylink.app.core.NodeIdentity
import com.batterylink.app.model.RemoteState
import com.google.gson.JsonObject
import androidx.core.app.NotificationCompat

/**
 * 远程指令执行端（本机收到别的设备发来的指令时运行）。
 *
 * 能力边界（Android 平台限制，非实现取舍）：
 *  - Wi-Fi 开关：Android 10（API 29）起第三方应用无法直接开关 Wi-Fi，只能拉起系统面板
 *  - 蓝牙开关：Android 13（API 33）起 enable()/disable() 对普通应用无效，只能拉起系统面板
 *  - 手电筒：CameraManager.setTorchMode，无需 CAMERA 权限
 *  - 音量：adjustStreamVolume；静音/响铃模式需通知策略权限，故不用
 *  - 拉起界面：后台启动 Activity 受系统限制，失败时降级为高优先级通知
 */
class RemoteControl(
    private val context: Context,
    private val identity: NodeIdentity,
    private val store: KnownDeviceStore
) {

    /** 收到 stop_app 时由仓库回调：停服务 + 结束进程 */
    var onStopRequested: (() -> Unit)? = null

    /** 配对握手成功（对方已信任本机） */
    var onPeerTrusted: ((id: String, name: String) -> Unit)? = null

    /** 收到配对请求，交由 UI 让用户确认（不自动信任） */
    var onPairRequest: ((id: String, name: String, hash: Int, reply: (String) -> Unit) -> Unit)? = null

    /** 本机状态变化，通知 UI/上层 */
    var onNotice: ((String) -> Unit)? = null

    private val prefs = context.getSharedPreferences("batterylink", Context.MODE_PRIVATE)

    /** 被请求方确认同意后调用：建立信任并回 pair_ack */
    fun approvePair(id: String, name: String, hash: Int, reply: (String) -> Unit) {
        store.trust(id, hash, name)
        onPeerTrusted?.invoke(id, name)
        reply(
            JsonObject().apply {
                addProperty("cmd", "pair_ack")
                addProperty("id", identity.nodeId)
                addProperty("h", identity.hash)
                addProperty("name", identity.alias ?: DeviceMonitor.displayName(context))
            }.toString()
        )
    }

    fun rejectPair(id: String, reply: (String) -> Unit) {
        reply(error("用户已拒绝配对"))
        onNotice?.invoke("已拒绝 $id 的配对请求")
    }

    fun handle(fromId: String, json: JsonObject, reply: (String) -> Unit) {
        val cmd = json.get("cmd")?.asString ?: json.get("t")?.asString ?: return
        val peerHash = json.get("h")?.asInt ?: 0
        val trusted = store.isTrusted(fromId, peerHash) || prefs.getBoolean("open_control", false)

        when (cmd) {
            "pair_request" -> {
                val name = json.get("name")?.asString ?: fromId
                if (store.isTrusted(fromId, peerHash)) {
                    approvePair(fromId, name, peerHash, reply)
                } else {
                    onPairRequest?.invoke(fromId, name, peerHash, reply)
                }
            }
            "pair_ack" -> {
                store.trust(fromId, peerHash, json.get("name")?.asString ?: fromId)
                onPeerTrusted?.invoke(fromId, json.get("name")?.asString ?: fromId)
            }
            "query", "refresh" -> reply(stateJson(fromId).apply { addProperty("cmd", "state") }.toString())
            "stop_app" -> if (trusted) {
                reply(ack("stop_app"))
                onNotice?.invoke("已收到远程关闭指令")
                onStopRequested?.invoke()
            } else reply(error("未配对，已拒绝关闭指令"))
            "wifi" -> reply(toggleWifi(json.get("on")?.asBoolean ?: true))
            "wifi_panel" -> {
                if (trusted) openPanel(Intent(Settings.Panel.ACTION_WIFI, null), "WiFi 设置")
                reply(ack("wifi_panel"))
            }
            "bt_panel" -> {
                if (trusted) openPanel(bluetoothPanelIntent(), "蓝牙设置")
                reply(ack("bt_panel"))
            }
            "settings_panel" -> {
                if (trusted) openPanel(Intent(Settings.ACTION_SETTINGS), "系统设置")
                reply(ack("settings_panel"))
            }
            "torch" -> if (trusted) {
                val on = json.get("on")?.asBoolean ?: true
                reply(torch(on))
            } else reply(error("未配对"))
            "vibrate" -> if (trusted) {
                vibrate(json.get("ms")?.asLong ?: 400L)
                reply(ack("vibrate"))
            } else reply(error("未配对"))
            "volume" -> if (trusted) {
                reply(volume(json.get("up")?.asBoolean ?: true))
            } else reply(error("未配对"))
            "wake" -> if (trusted) {
                openPanel(Intent(context, MainActivity::class.java), "BatteryLink")
                reply(ack("wake"))
            } else reply(error("未配对"))
            "notify" -> if (trusted) {
                notifyRemote(json.get("text")?.asString ?: "来自其他设备的提醒")
                reply(ack("notify"))
            } else reply(error("未配对"))
            else -> reply(error("未知指令: $cmd"))
        }
    }

    fun stateJson(peerId: String? = null): JsonObject {
        val wifi = runCatching {
            (context.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        }.getOrDefault(false)
        val bt = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
                .adapter?.isEnabled == true
        }.getOrDefault(false)
        return JsonObject().apply {
            addProperty("id", identity.nodeId)
            addProperty("h", identity.hash)
            addProperty("name", identity.alias ?: DeviceMonitor.displayName(context))
            addProperty("model", DeviceMonitor.modelName())
            addProperty("type", DeviceMonitor.deviceType(context).code)
            addProperty("wifi", wifi)
            addProperty("bt", bt)
            addProperty("bat", DeviceMonitor.readBatteryLevel(context))
            addProperty("chg", DeviceMonitor.isCharging(context))
            // 关键：告诉发起方"本机是否已允许你控制"，取代单向的 pair_request/ack 握手
            if (peerId != null) {
                addProperty("trust", if (store.isTrusted(peerId, 0)) "yes" else "no")
            }
            addProperty("ts", System.currentTimeMillis())
        }
    }

    /** 被控端本地授权：在本机屏幕上直接允许某台设备控制本机，不依赖网络握手 */
    fun grant(peerId: String, peerHash: Int, peerName: String) {
        store.trust(peerId, peerHash, peerName)
        onNotice?.invoke("已允许 $peerName 控制本机")
    }

    fun revoke(peerId: String, peerHash: Int) {
        store.untrust(peerId, peerHash)
        onNotice?.invoke("已撤销对该设备的授权")
    }

    fun remoteState(): RemoteState = RemoteState(
        wifiOn = runCatching {
            (context.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        }.getOrDefault(false),
        btOn = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
                .adapter?.isEnabled == true
        }.getOrDefault(false),
        battery = DeviceMonitor.readBatteryLevel(context),
        charging = DeviceMonitor.isCharging(context)
    )

    // ---------------- 本地执行 ----------------

    @SuppressLint("MissingPermission")
    private fun toggleWifi(on: Boolean): String {
        val wm = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openPanel(Intent(Settings.Panel.ACTION_WIFI, null), "WiFi 设置")
            error("Android 10+ 禁止应用直接开关 WiFi，已打开对端 WiFi 面板")
        } else {
            @Suppress("DEPRECATION")
            val ok = runCatching {
                wm.isWifiEnabled = on
                wm.isWifiEnabled == on
            }.getOrDefault(false)
            if (ok) ack("wifi") else {
                openPanel(Intent(Settings.Panel.ACTION_WIFI, null), "WiFi 设置")
                error("WiFi 切换被系统拒绝，已打开面板")
            }
        }
    }

    private fun bluetoothPanelIntent(): Intent =
        Intent(Settings.ACTION_BLUETOOTH_SETTINGS)

    private fun openPanel(intent: Intent, label: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        if (!ok) {
            // 后台启动界面受限 → 降级为通知，用户点击后进入
            val pi = PendingIntent.getActivity(
                context, 10,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, BatteryLinkApp.CHANNEL_MONITOR)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("远程请求打开$label")
                .setContentText("点击打开")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .notify(2201, n)
            }
        }
    }

    private fun torch(on: Boolean): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = runCatching {
            cm.cameraIdList.firstOrNull { camId ->
                cm.getCameraCharacteristics(camId)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return error("对端没有可用闪光灯")
        return runCatching {
            cm.setTorchMode(id, on)
            ack(if (on) "torch_on" else "torch_off")
        }.getOrElse { error("手电筒切换失败: ${it.message}") }
    }

    @SuppressLint("MissingPermission")
    private fun vibrate(ms: Long) {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager)
                .defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        runCatching {
            v.vibrate(VibrationEffect.createOneShot(ms.coerceIn(50, 3000), 180))
        }
    }

    private fun volume(up: Boolean): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return runCatching {
            am.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
            ack(if (up) "volume_up" else "volume_down")
        }.getOrElse { error("音量调整失败") }
    }

    private fun notifyRemote(text: String) {
        val pi = PendingIntent.getActivity(
            context, 11,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, BatteryLinkApp.CHANNEL_ALERT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(2202, n)
        }
    }

    private fun ack(cmd: String): String =
        JsonObject().apply { addProperty("cmd", "ack"); addProperty("for", cmd) }.toString()

    private fun error(msg: String): String =
        JsonObject().apply { addProperty("cmd", "error"); addProperty("msg", msg) }.toString()
}
