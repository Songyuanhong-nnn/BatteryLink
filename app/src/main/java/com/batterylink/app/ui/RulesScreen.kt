package com.batterylink.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.model.ActionType
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop
import com.batterylink.app.model.Rule
import com.batterylink.app.model.TriggerType

/**
 * 程序块模式：条件 → 动作。
 * 规则持久化在本机，由 RuleEngine 在设备状态变化与每分钟 tick 上评估。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesScreen(modifier: Modifier = Modifier) {
    val repo = BatteryLinkApp.instance.repository
    val rules by repo.ruleEngine.rules.collectAsState()
    val devices by repo.devices.collectAsState()
    var editing by remember { mutableStateOf<Rule?>(null) }
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("新建规则") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                top = padding.calculateTopPadding() + 8.dp, bottom = 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Row(Modifier.padding(12.dp)) {
                        Icon(Icons.Default.Info, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "条件满足时自动执行动作，例如：平板电量低于 20% → 弹窗提醒并让对端震动；\n每天 08:00 → 打开对端 WiFi 面板。冷却 5 分钟，避免反复触发。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (rules.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 60.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("还没有规则", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点击右下角“新建规则”，把手动操作变成自动流程块。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(rules, key = { it.id }) { rule ->
                val target = devices.firstOrNull { it.id == rule.targetId }
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    rule.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(6.dp))
                                if (!rule.enabled) {
                                    AssistChip(onClick = {}, label = { Text("已暂停") })
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                rule.describe(target?.displayName ?: "（目标设备）"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "→ ${rule.action.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { repo.ruleEngine.toggle(rule.id, it) }
                        )
                        IconButton(onClick = { repo.ruleEngine.delete(rule.id) }) {
                            Icon(Icons.Default.Delete, "删除", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (creating || editing != null) {
        RuleEditorDialog(
            initial = editing,
            devices = devices.filter { !it.isSelf && it.hop == Hop.DIRECT },
            onDismiss = { creating = false; editing = null },
            onSave = { rule ->
                if (editing == null) repo.ruleEngine.add(rule) else repo.ruleEngine.update(rule)
                creating = false
                editing = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(
    initial: Rule?,
    devices: List<DeviceInfo>,
    onDismiss: () -> Unit,
    onSave: (Rule) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "新规则") }
    var trigger by remember { mutableStateOf(initial?.trigger ?: TriggerType.BATTERY_BELOW) }
    var action by remember { mutableStateOf(initial?.action ?: ActionType.NOTIFY) }
    var targetId by remember { mutableStateOf(initial?.targetId ?: devices.firstOrNull()?.id ?: "") }
    var threshold by remember { mutableStateOf((initial?.threshold ?: 20).toString()) }
    var hour by remember { mutableStateOf("%02d".format((initial?.minuteOfDay ?: 480) / 60)) }
    var minute by remember { mutableStateOf("%02d".format((initial?.minuteOfDay ?: 480) % 60)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建规则" else "编辑规则") },
        text = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))

                Text("目标设备", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    devices.forEach { d ->
                        FilterChip(
                            selected = targetId == d.id,
                            onClick = { targetId = d.id },
                            label = { Text(d.displayName) }
                        )
                    }
                    if (devices.isEmpty()) {
                        Text(
                            "暂无直连设备，先完成发现与配对",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("触发条件", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TriggerType.entries.forEach { t ->
                        FilterChip(
                            selected = trigger == t,
                            onClick = { trigger = t },
                            label = { Text(t.label) }
                        )
                    }
                }

                when (trigger) {
                    TriggerType.BATTERY_BELOW -> OutlinedTextField(
                        value = threshold,
                        onValueChange = { v -> threshold = v.filter { it.isDigit() }.take(2) },
                        label = { Text("阈值（%）") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                    TriggerType.TIME_OF_DAY -> Row(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = hour,
                            onValueChange = { v -> hour = v.filter { it.isDigit() }.take(2) },
                            label = { Text("时") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = minute,
                            onValueChange = { v -> minute = v.filter { it.isDigit() }.take(2) },
                            label = { Text("分") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    else -> Unit
                }

                Spacer(Modifier.height(10.dp))
                Text("执行动作", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ActionType.entries.forEach { a ->
                        FilterChip(
                            selected = action == a,
                            onClick = { action = a },
                            label = { Text(a.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minuteOfDay = ((hour.toIntOrNull() ?: 8).coerceIn(0, 23)) * 60 +
                    (minute.toIntOrNull() ?: 0).coerceIn(0, 59)
                onSave(
                    (initial ?: Rule(id = "", name = name)).copy(
                        name = name.ifBlank { "未命名规则" },
                        trigger = trigger,
                        action = action,
                        targetId = targetId,
                        threshold = threshold.toIntOrNull()?.coerceIn(5, 99) ?: 20,
                        minuteOfDay = minuteOfDay,
                        actionTargetId = targetId
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
