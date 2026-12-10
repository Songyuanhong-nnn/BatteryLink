package com.batterylink.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop

/**
 * 设备详情：基础信息、别名、电量阈值、远程控制。
 * 间接（中继）设备只读，远程控制按钮置灰并说明原因。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceDetailSheet(
    device: DeviceInfo,
    onDismiss: () -> Unit
) {
    val repo = BatteryLinkApp.instance.repository
    val fresh = repo.device(device.id) ?: device
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var renaming by remember { mutableStateOf(false) }
    var confirmKill by remember { mutableStateOf(false) }
    var threshold by remember(fresh.id) { mutableFloatStateOf(fresh.threshold.toFloat()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // ---- 抬头 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(52.dp)
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                            RoundedCornerShape(16.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        deviceIcon(fresh.deviceType),
                        null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fresh.displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { renaming = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "重命名", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        fresh.subtitle(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                BatteryRing(
                    level = fresh.batteryLevel,
                    charging = fresh.isCharging,
                    size = 66.dp,
                    stroke = 6.dp
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(onClick = {}, label = { Text(hopLabel(fresh.hop)) })
                AssistChip(onClick = {}, label = { Text(transportLabel(fresh.transport)) })
                AssistChip(
                    onClick = {},
                    label = { Text(if (fresh.isCharging) "充电中" else "未充电") }
                )
                if (fresh.paired) AssistChip(onClick = {}, label = { Text("已配对") })
            }

            HorizontalDivider(Modifier.padding(vertical = 10.dp))

            // ---- 信息 ----
            IfoRow("型号", fresh.model)
            IfoRow("系统版本", fresh.osVersion)
            IfoRow("设备类型", fresh.deviceType.label)
            IfoRow("电量来源", fresh.batterySource.label)
            IfoRow("连接方式", fresh.transport.label)
            IfoRow("关系", if (fresh.isSelf) "本机" else if (fresh.isRelay) "经 ${fresh.parentName} 接入" else "直连")
            IfoRow("信号强度", if (fresh.rssi != 0) "${fresh.rssi} dBm" else "-")
            fresh.controlNote?.let { IfoRow("最近指令", it) }
            IfoRow("WiFi / 蓝牙", "${if (fresh.wifiOn) "开" else "关"} / ${if (fresh.btOn) "开" else "关"}")
            IfoRow("设备号", fresh.id.removePrefix("lan:").removePrefix("relay:"))
            IfoRow("最近上报", relativeTime(fresh.lastSeen))

            if (fresh.isRelay) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Text(
                        "该设备经 ${fresh.parentName}（${fresh.transport.label}链路）二次接入，仅同步基础电量与型号；\n" +
                            "如需控制或查看完整信息，请在上级设备上操作，或让其直接与本机连接。" +
                            if (fresh.batteryLevel < 0)
                                "\n\n当前电量未知：上级设备未上报该设备电量。手环/手表等私有协议设备通常只在厂商 App 内可见电量，第三方无法读取。"
                            else "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (fresh.batteryLevel < 0) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Text(
                        "未获取到电量。常见原因：\n" +
                            "· 对端为通用 BLE 外设，未暴露标准电池服务 0x180F（手环/耳机常见）\n" +
                            "· 设备已被厂商 App 独占连接，无法再建立 GATT 通道\n" +
                            "· 广播中未携带电量字段，且尚未完成一次 GATT 读取",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // ---- 电量提醒阈值 ----
            if (!fresh.isSelf) {
                Spacer(Modifier.height(12.dp))
                Text("电量提醒阈值：${threshold.toInt()}%", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = threshold,
                    onValueChange = { threshold = it },
                    onValueChangeFinished = { repo.setThreshold(fresh.id, threshold.toInt()) },
                    valueRange = 5f..60f,
                    steps = 10
                )
                Text(
                    "低于该值时弹窗并推送通知；回充超过阈值 +3% 后重置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---- 远程控制 ----
            if (!fresh.isSelf) {
                Spacer(Modifier.height(14.dp))
                Text("远程控制", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (fresh.hop == Hop.RELAY) "间接设备不支持直接下发指令"
                    else if (!fresh.trusted) "未配对：仅电量与状态可见，配对后可下发指令"
                    else "已授权：指令经 ${fresh.transport.label} 通道下发",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                val enabled = fresh.trusted && fresh.hop == Hop.DIRECT
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3
                ) {
                    ControlButton("刷新", Icons.Default.Refresh, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"refresh"}""")
                    }
                    ControlButton("WiFi 面板", Icons.Default.Wifi, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"wifi_panel"}""")
                    }
                    ControlButton("蓝牙面板", Icons.Default.Bluetooth, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"bt_panel"}""")
                    }
                    ControlButton("手电筒", Icons.Default.FlashlightOn, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"torch","on":true}""")
                    }
                    ControlButton("震动", Icons.Default.Vibration, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"vibrate","ms":600}""")
                    }
                    ControlButton("音量 +", Icons.Default.VolumeUp, enabled) {
                        repo.sendCommand(fresh.id, """{"cmd":"volume","up":true}""")
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { confirmKill = true },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.PowerSettingsNew,
                        null,
                        tint = if (enabled) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("关闭对端 BatteryLink", color = MaterialTheme.colorScheme.error)
                }

                Spacer(Modifier.height(8.dp))
                if (fresh.paired) {
                    OutlinedButton(
                        onClick = { repo.unpair(fresh.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("解除配对", color = MaterialTheme.colorScheme.error) }
                } else {
                    Button(
                        onClick = { repo.requestPair(fresh.id) },
                        enabled = !fresh.pairingPending,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (fresh.pairingPending) "等待对端授权…（可在对端直接点允许）" else "请求配对")
                    }
                }

                // 被控端入口：在本机屏幕上直接授权对方控制本机，不依赖网络握手
                Spacer(Modifier.height(6.dp))
                val granted = repo.hasGranted(fresh.id)
                TextButton(
                    onClick = {
                        if (granted) repo.revokeControl(fresh.id) else repo.grantControl(fresh.id)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (granted) "撤销「允许 ${fresh.displayName} 控制本机」"
                        else "允许 ${fresh.displayName} 控制本机（本机授权）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                Spacer(Modifier.height(12.dp))
                Text(
                    "本机设备号：${fresh.id}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { renaming = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("修改本机名称")
                }
            }
        }
    }

    if (renaming) {
        RenameDialog(
            initial = fresh.alias ?: fresh.displayName,
            onDismiss = { renaming = false },
            onConfirm = { name ->
                if (fresh.isSelf) repo.renameSelf(name) else repo.rename(fresh.id, name)
                renaming = false
            }
        )
    }

    if (confirmKill) {
        AlertDialog(
            onDismissRequest = { confirmKill = false },
            title = { Text("关闭对端程序？") },
            text = {
                Text("将向 ${fresh.displayName} 发送关闭指令：对端会停止监听服务并退出应用，需手动重新打开。此操作不可撤销。")
            },
            confirmButton = {
                TextButton(onClick = {
                    repo.sendCommand(fresh.id, """{"cmd":"stop_app"}""")
                    confirmKill = false
                }) { Text("确认关闭", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmKill = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ControlButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    FilledTonalButton(onClick = onClick, enabled = enabled) {
        Icon(icon, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun IfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(92.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun RenameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设备名称") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("自定义名称") }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

fun relativeTime(time: Long): String {
    if (time <= 0) return "-"
    val diff = (System.currentTimeMillis() - time) / 1000
    return when {
        diff < 5 -> "刚刚"
        diff < 60 -> "${diff} 秒前"
        diff < 3600 -> "${diff / 60} 分钟前"
        else -> "${diff / 3600} 小时前"
    }
}
