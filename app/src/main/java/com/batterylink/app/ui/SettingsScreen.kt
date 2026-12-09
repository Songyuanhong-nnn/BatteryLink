package com.batterylink.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.core.BleProtocol
import com.batterylink.app.core.DeviceMonitor
import com.batterylink.app.model.ActionType
import com.batterylink.app.model.Hop
import com.batterylink.app.service.MonitorService
import com.batterylink.app.service.Schedule
import kotlinx.coroutines.launch

/**
 * 设置：本机身份、心跳（数值输入）、定时开关、在线更新、稳定性与安全。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onRequestIgnoreBattery: () -> Unit
) {
    val context = LocalContext.current
    val repo = BatteryLinkApp.instance.repository
    val devices by repo.devices.collectAsState()
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("batterylink", Context.MODE_PRIVATE) }

    var heartbeat by remember {
        mutableStateOf((prefs.getInt("heartbeat_s", 30)).toString())
    }
    var startOnBoot by remember { mutableStateOf(prefs.getBoolean("start_on_boot", false)) }
    var openControl by remember { mutableStateOf(prefs.getBoolean("open_control", false)) }
    var scheduleEnabled by remember { mutableStateOf(Schedule.isEnabled(context)) }
    var startMinute by remember { mutableStateOf(Schedule.startMinute(context)) }
    var stopMinute by remember { mutableStateOf(Schedule.stopMinute(context)) }
    var repoSlug by remember { mutableStateOf(repo.updateRepo()) }
    var checking by remember { mutableStateOf(false) }
    var updateTitle by remember { mutableStateOf<String?>(null) }
    var updateBody by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    var updateInfo by remember { mutableStateOf<com.batterylink.app.core.UpdateChecker.UpdateInfo?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadPercent by remember { mutableStateOf(0) }
    var downloadedFile by remember { mutableStateOf<java.io.File?>(null) }
    var renamingSelf by remember { mutableStateOf(false) }

    fun startDownload(info: com.batterylink.app.core.UpdateChecker.UpdateInfo) {
        val url = info.assetUrl ?: return
        if (!repo.apkUpdater.canInstall()) {
            repo.apkUpdater.openInstallPermissionSettings()
            repo.alerts.toast("请先允许 BatteryLink 安装未知应用，再返回点击下载")
            return
        }
        downloading = true
        downloadPercent = 0
        downloadedFile = null
        updateTitle = "正在下载 ${info.tagName}"
        updateBody = "安装包：${info.assetName ?: "app-release.apk"}"
        scope.launch {
            val result = repo.apkUpdater.download(
                url = url,
                fileName = info.assetName ?: "batterylink-${info.latestVersion}.apk"
            ) { percent, _, _ -> if (percent >= 0) downloadPercent = percent }
            downloading = false
            result.onSuccess { file ->
                downloadedFile = file
                updateTitle = "下载完成"
                updateBody = "已保存到应用目录，正在调起安装器…\n如未弹出，请点「立即安装」，或允许 BatteryLink 安装未知应用。"
                repo.apkUpdater.install(file).onFailure {
                    repo.alerts.toast("无法调起安装器：${it.message}")
                }
            }.onFailure {
                updateTitle = "下载失败"
                updateBody = it.message ?: "网络异常，请稍后重试"
            }
        }
    }

    val self = devices.firstOrNull { it.isSelf }
    val paired = devices.filter { it.paired && !it.isSelf }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- 本机 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("本机身份", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(6.dp))
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(50)) {
                        Text(
                            "主设备",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(self?.displayName ?: DeviceMonitor.displayName(context), fontWeight = FontWeight.SemiBold)
                Text("型号：${DeviceMonitor.modelName()}", style = MaterialTheme.typography.bodySmall)
                Text("系统：${DeviceMonitor.osVersion()}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "电量：${self?.batteryLevel ?: DeviceMonitor.readBatteryLevel(context)}% · " +
                        if (self?.isCharging == true) "充电中" else "未充电",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "设备号：${repo.identity.nodeId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("BatteryLink ID", repo.identity.nodeId))
                        repo.alerts.toast("设备号已复制")
                    }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.ContentCopy, "复制", modifier = Modifier.size(15.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { renamingSelf = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("修改本机名称")
                }
            }
        }

        // ---- 传输与功耗 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("传输与功耗", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = heartbeat,
                    onValueChange = { v ->
                        val digits = v.filter { it.isDigit() }.take(3)
                        heartbeat = digits
                        val sec = digits.toIntOrNull()
                        if (sec != null && sec in 5..600) {
                            BleProtocol.heartbeatIntervalMs = sec * 1000L
                            prefs.edit().putInt("heartbeat_s", sec).apply()
                        }
                    },
                    label = { Text("心跳间隔（秒，5–600）") },
                    supportingText = {
                        Text("数值越小上报越及时、耗电越高；状态变化仍会立即上报")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("开机自动运行")
                        Text(
                            "重启后自动拉起监听服务",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = startOnBoot, onCheckedChange = {
                        startOnBoot = it
                        prefs.edit().putBoolean("start_on_boot", it).apply()
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("开放控制（免配对）")
                        Text(
                            "默认关闭；开启后任何同网段设备都可下发指令",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = openControl, onCheckedChange = {
                        openControl = it
                        prefs.edit().putBoolean("open_control", it).apply()
                    })
                }
            }
        }

        // ---- 定时开关 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Schedule, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("定时开启 / 关闭", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = scheduleEnabled, onCheckedChange = {
                        scheduleEnabled = it
                        Schedule.save(context, it, startMinute, stopMinute)
                    })
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeField(
                        label = "每天开启",
                        minuteOfDay = startMinute,
                        modifier = Modifier.weight(1f)
                    ) { m ->
                        startMinute = m
                        Schedule.save(context, scheduleEnabled, m, stopMinute)
                    }
                    TimeField(
                        label = "每天关闭",
                        minuteOfDay = stopMinute,
                        modifier = Modifier.weight(1f)
                    ) { m ->
                        stopMinute = m
                        Schedule.save(context, scheduleEnabled, startMinute, m)
                    }
                }
                Text(
                    "到点自动启动或停止监听服务；重启后闹钟会自动恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- 在线更新 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SystemUpdate, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("在线更新", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "读取 GitHub Releases 最新版本，与本机 v${repo.updateChecker.currentVersion()} 比较。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = repoSlug,
                    onValueChange = {
                        repoSlug = it
                        prefs.edit().putString("update_repo", it).apply()
                    },
                    label = { Text("GitHub 仓库（owner/repo）") },
                    placeholder = { Text("例如 octocat/Hello-World") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = {
                        if (repoSlug.isBlank()) {
                            updateTitle = "未配置仓库"
                            updateBody = "请填写 GitHub 仓库（owner/repo）后再检查。"
                            updateUrl = null
                            return@FilledTonalButton
                        }
                        checking = true
                        scope.launch {
                            val result = repo.updateChecker.check(repoSlug)
                            checking = false
                            result.onSuccess { info ->
                                updateTitle = if (info.hasUpdate) "发现新版本 ${info.tagName}"
                                else "已是最新版本"
                                updateBody = buildString {
                                    append("当前版本：v${repo.updateChecker.currentVersion()}\n")
                                    append("最新版本：${info.tagName}\n")
                                    if (info.publishedAt.isNotBlank()) append("发布时间：${info.publishedAt}\n")
                                    if (info.notes.isNotBlank()) {
                                        append("\n更新说明：\n")
                                        append(repo.updateChecker.preview(info.notes))
                                    }
                                }
                                updateUrl = info.htmlUrl
                                updateInfo = info
                            }.onFailure {
                                updateTitle = "检查失败"
                                updateBody = it.message ?: "网络异常，请稍后重试"
                                updateUrl = null
                            }
                        }
                    },
                    enabled = !checking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (checking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("检查中…")
                    } else {
                        Text("检查更新")
                    }
                }

                val info = updateInfo
                if (info != null) {
                    Spacer(Modifier.height(8.dp))
                    if (info.hasUpdate) {
                        Button(
                            onClick = { startDownload(info) },
                            enabled = info.assetUrl != null && !downloading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (downloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("下载中 $downloadPercent%")
                            } else {
                                Text("下载并安装 ${info.tagName}")
                            }
                        }
                        if (info.assetUrl == null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "该 Release 未上传 APK 附件，可到 Releases 页手动下载。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            "已是最新版本 v${repo.updateChecker.currentVersion()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // ---- 稳定性 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BatterySaver, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("稳定性", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "厂商省电策略会杀掉后台扫描。建议把 BatteryLink 加入电池优化白名单，并在最近任务中锁定。",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRequestIgnoreBattery, modifier = Modifier.fillMaxWidth()) {
                    Text("申请忽略电池优化")
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { MonitorService.start(context); repo.alerts.toast("服务已重新启动") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("重新启动监听服务") }
            }
        }

        // ---- 已配对设备 ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("已配对设备（${paired.size}）", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                if (paired.isEmpty()) {
                    Text(
                        "在设备详情中点击“配对并授权控制”，对端确认后即可远程下发指令。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    paired.forEach { d ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(deviceIcon(d.deviceType), null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(d.displayName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (d.hop == Hop.RELAY) "间接" else "直连",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { repo.setPaired(d.id, false) }) {
                                Text("解除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }

        // ---- 备选通道 ----
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.RecordVoiceOver, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("备选通道", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "蓝牙不可用时：手机开热点 → 平板/电脑加入同网段；或直接处于同一 Wi-Fi。\n" +
                        "桌面端运行 companion/desktop_agent.py 上报电量；\n" +
                        "蓝牙与局域网同时在线时按设备指纹自动合并为一张卡片。",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    if (renamingSelf) {
        RenameDialog(
            initial = self?.alias ?: self?.displayName ?: DeviceMonitor.displayName(context),
            onDismiss = { renamingSelf = false },
            onConfirm = { name -> repo.renameSelf(name); renamingSelf = false }
        )
    }

    updateTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { if (!downloading) updateTitle = null },
            icon = {
                Icon(
                    when {
                        downloading || title.contains("下载") || title.startsWith("正在") ->
                            Icons.Default.SystemUpdate
                        title.contains("失败") || title.contains("未配置") -> Icons.Default.Error
                        else -> Icons.Default.CheckCircle
                    },
                    null
                )
            },
            title = { Text(title) },
            text = {
                Column {
                    Text(updateBody ?: "", style = MaterialTheme.typography.bodySmall)
                    if (downloading) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { downloadPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("$downloadPercent%", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                val info = updateInfo
                val done = downloadedFile
                if (done != null && !downloading) {
                    TextButton(onClick = {
                        repo.apkUpdater.install(done).onFailure {
                            repo.alerts.toast("无法调起安装器：${it.message}")
                        }
                    }) { Text("立即安装") }
                } else if (info != null && info.hasUpdate && info.assetUrl != null && !downloading) {
                    TextButton(onClick = { startDownload(info) }) { Text("下载并安装") }
                } else {
                    updateUrl?.let { url ->
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            updateTitle = null
                        }) { Text("打开 Releases") }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { updateTitle = null }, enabled = !downloading) { Text("关闭") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeField(
    label: String,
    minuteOfDay: Int,
    modifier: Modifier = Modifier,
    onPicked: (Int) -> Unit
) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = true }, modifier = modifier) {
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(
                "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
    if (show) {
        val state = rememberTimePickerState(
            initialHour = minuteOfDay / 60,
            initialMinute = minuteOfDay % 60,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("选择时间") },
            text = { TimeInput(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    onPicked(state.hour * 60 + state.minute)
                    show = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { show = false }) { Text("取消") }
            }
        )
    }
}
