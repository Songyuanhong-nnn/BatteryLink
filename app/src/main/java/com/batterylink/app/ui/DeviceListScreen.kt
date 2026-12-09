package com.batterylink.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.batterylink.app.BatteryLinkApp
import com.batterylink.app.R
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.Hop

/**
 * 设备主页：本机高亮卡片 + 拓扑条 + 列表/网格双视图。
 *
 * 布局优先级：本机在最上方并强对比着色；直连设备完整信息；中继设备只给
 * 名称/电量/上级来源，避免误导为直连。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceListScreen(
    modifier: Modifier = Modifier,
    query: String,
    onQueryChange: (String) -> Unit
) {
    val repo = BatteryLinkApp.instance.repository
    val devices by repo.devices.collectAsState()
    val running by repo.isRunning.collectAsState()
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("batterylink", 0) }
    var grid by remember { mutableStateOf(prefs.getBoolean("view_grid", false)) }
    var selectedId by remember { mutableStateOf<String?>(null) }

    val filtered = devices.filter {
        query.isBlank() ||
            it.displayName.contains(query, true) ||
            it.model.contains(query, true) ||
            it.id.contains(query, true)
    }
    val self = filtered.firstOrNull { it.isSelf }
    val others = filtered.filter { !it.isSelf }
    val direct = others.filter { it.hop == Hop.DIRECT }
    val relay = others.filter { it.hop == Hop.RELAY }

    Column(modifier.fillMaxSize()) {
        TopologyStrip(devices)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text("搜索名称 / 型号 / 设备号") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = {
                grid = !grid
                prefs.edit().putBoolean("view_grid", grid).apply()
            }) {
                Icon(if (grid) Icons.Default.ViewList else Icons.Default.GridView, contentDescription = "切换视图")
            }
            IconButton(onClick = { repo.refreshAll() }) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }

        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDot(running)
            Spacer(Modifier.width(6.dp))
            Text(
                if (running) "监听中 · ${others.count { it.isOnline }} 台在线" else "监听已停止",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (grid) "网格视图" else "列表视图",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (others.isEmpty() && self == null) {
            EmptyState()
            return@Column
        }

        Crossfade(targetState = grid, animationSpec = tween(280), label = "view") { useGrid ->
            if (useGrid) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    self?.let { s ->
                        item(span = { GridItemSpan(maxLineSpan) }, key = "self") {
                            SelfCard(s) { selectedId = it.id }
                        }
                    }
                    if (others.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "hint") { EmptyHint() }
                    }
                    if (direct.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "h-direct") {
                            SectionHeader("直连设备", direct.size)
                        }
                        items(direct, key = { it.id }) { d ->
                            DeviceGridCard(d) { selectedId = d.id }
                        }
                    }
                    if (relay.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "h-relay") {
                            SectionHeader("间接设备（经中继）", relay.size)
                        }
                        items(relay, key = { it.id }) { d ->
                            DeviceGridCard(d) { selectedId = d.id }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    self?.let { s ->
                        item(key = "self") { SelfCard(s) { selectedId = it.id } }
                    }
                    if (others.isEmpty()) {
                        item(key = "hint") { EmptyHint() }
                    }
                    if (direct.isNotEmpty()) {
                        item(key = "h-direct") { SectionHeader("直连设备", direct.size) }
                        items(direct, key = { it.id }) { d ->
                            DeviceRow(d) { selectedId = d.id }
                        }
                    }
                    if (relay.isNotEmpty()) {
                        item(key = "h-relay") { SectionHeader("间接设备（经中继）", relay.size) }
                        items(relay, key = { it.id }) { d ->
                            DeviceRow(d) { selectedId = d.id }
                        }
                    }
                    item(key = "footer") { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    val selected = devices.firstOrNull { it.id == selectedId } ?: self?.takeIf { selectedId == it.id }
    selected?.let { device ->
        DeviceDetailSheet(
            device = device,
            onDismiss = { selectedId = null }
        )
    }
}

@Composable
private fun TopologyStrip(devices: List<DeviceInfo>) {
    val direct = devices.count { it.hop == Hop.DIRECT && it.isOnline }
    val relay = devices.count { it.hop == Hop.RELAY && it.isOnline }
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopoNode("本机", MaterialTheme.colorScheme.primary, filled = true)
            TopoArrow()
            TopoNode("直连 $direct", MaterialTheme.colorScheme.secondary, filled = direct > 0)
            TopoArrow()
            TopoNode(
                "间接 $relay",
                MaterialTheme.colorScheme.tertiary.takeIf { relay > 0 } ?: Color(0xFF9E9E9E),
                filled = relay > 0
            )
            Spacer(Modifier.weight(1f))
            Text(
                "链路拓扑",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TopoNode(label: String, color: Color, filled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (filled) color else color.copy(alpha = 0.35f))
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal,
            color = if (filled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TopoArrow() {
    Icon(
        Icons.Outlined.ChevronRight,
        contentDescription = null,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .size(16.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun EmptyHint() {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.size(44.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text("暂未发现其他设备", style = MaterialTheme.typography.titleSmall)
                Text(
                    "保持对端 BatteryLink 运行，蓝牙可见或处于同一热点即可自动出现。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = CircleShape
        ) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun SelfCard(device: DeviceInfo, onClick: (DeviceInfo) -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable { onClick(device) },
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF0E7C74), Color(0xFF2BC0AE))
                    )
                )
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BatteryRing(
                    level = device.batteryLevel,
                    charging = device.isCharging,
                    size = 62.dp,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    textColor = Color.White,
                    stroke = 6.dp
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            device.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                "本机",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${device.model} · ${device.osVersion}",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SelfChip(
                            if (device.wifiOn) "WiFi 开" else "WiFi 关",
                            Icons.Default.Wifi
                        )
                        Spacer(Modifier.width(6.dp))
                        SelfChip(
                            if (device.btOn) "蓝牙开" else "蓝牙关",
                            Icons.Default.Bluetooth
                        )
                        Spacer(Modifier.width(6.dp))
                        SelfChip(if (device.isCharging) "充电中" else "未充电", Icons.Default.BatteryChargingFull)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelfChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Surface(color = Color.White.copy(alpha = 0.18f), shape = RoundedCornerShape(50)) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
            Text(text, color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DeviceRow(device: DeviceInfo, onClick: (DeviceInfo) -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable { onClick(device) }
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(deviceIcon(device.deviceType), null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(device.isOnline)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        device.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (device.isCharging) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.BatteryChargingFull,
                            contentDescription = "充电中",
                            tint = Color(0xFF25A16B),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    device.subtitle(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    AssistChip(
                        onClick = {},
                        label = { Text(transportLabel(device.transport)) },
                        leadingIcon = {
                            Icon(
                                if (device.transport == com.batterylink.app.model.Transport.BLE)
                                    Icons.Default.Bluetooth else Icons.Default.Lan,
                                null,
                                Modifier.size(13.dp)
                            )
                        }
                    )
                    if (device.paired) {
                        AssistChip(onClick = {}, label = { Text("已配对") })
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (device.batteryLevel >= 0) "${device.batteryLevel}%" else "--",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = batteryColor(device.batteryLevel)
                )
                if (device.controllable && device.hop == Hop.DIRECT) {
                    Text("可控", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun DeviceGridCard(device: DeviceInfo, onClick: (DeviceInfo) -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable { onClick(device) }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.TopEnd, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    Icon(
                        deviceIcon(device.deviceType),
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    StatusDot(device.isOnline)
                }
            }
            Spacer(Modifier.height(4.dp))
            BatteryRing(device.batteryLevel, device.isCharging, size = 66.dp, stroke = 6.dp)
            Spacer(Modifier.height(8.dp))
            Text(
                device.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                device.subtitle(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (device.isCharging) "充电中" else if (device.isOnline) "在线" else "离线",
                style = MaterialTheme.typography.labelSmall,
                color = if (device.isCharging) Color(0xFF25A16B)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.size(96.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text("暂未发现其他设备", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "确认对端已安装 BatteryLink 并开启监听，\n且蓝牙可见或处于同一热点 / 局域网。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
