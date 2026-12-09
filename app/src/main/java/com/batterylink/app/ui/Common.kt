package com.batterylink.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.TabletMac
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.batterylink.app.model.DeviceInfo
import com.batterylink.app.model.DeviceType
import com.batterylink.app.model.Hop
import com.batterylink.app.model.Transport

fun deviceIcon(type: DeviceType): ImageVector = when (type) {
    DeviceType.PHONE -> Icons.Filled.PhoneAndroid
    DeviceType.TABLET -> Icons.Filled.TabletMac
    DeviceType.LAPTOP, DeviceType.DESKTOP -> Icons.Filled.Computer
    DeviceType.BAND, DeviceType.WATCH -> Icons.Outlined.Watch
    DeviceType.UNKNOWN -> Icons.Filled.PhoneAndroid
}

fun batteryColor(level: Int): Color = when {
    level < 0 -> Color(0xFF8A8A8A)
    level <= 15 -> Color(0xFFD33A2C)
    level <= 30 -> Color(0xFFE0A020)
    else -> Color(0xFF16805F)
}

fun transportLabel(t: Transport): String = when (t) {
    Transport.BLE -> "蓝牙"
    Transport.LAN -> "局域网"
    Transport.LOCAL -> "本机"
}

fun hopLabel(hop: Hop): String = hop.label

/** 环形电量指示（带过渡动画，避免数字跳动） */
@Composable
fun BatteryRing(
    level: Int,
    charging: Boolean,
    size: Dp = 52.dp,
    stroke: Dp = 5.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val target = if (level < 0) 0f else level / 100f
    val progress by animateFloatAsState(target, tween(700), label = "battery")
    val color = batteryColor(level)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val inset = stroke.toPx() / 2f
            drawArc(
                color = trackColor,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                style = Stroke(width = stroke.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - stroke.toPx(), this.size.height - stroke.toPx())
            )
            drawArc(
                color = color,
                startAngle = 135f,
                sweepAngle = 270f * progress,
                useCenter = false,
                style = Stroke(width = stroke.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
                topLeft = Offset(inset, inset),
                size = Size(this.size.width - stroke.toPx(), this.size.height - stroke.toPx())
            )
        }
        Text(
            text = if (level >= 0) "$level" else "--",
            color = textColor,
            fontSize = (size.value * 0.26f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(size * 0.66f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (charging) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.3f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    androidx.compose.material.icons.Icons.Filled.BatteryChargingFull,
                    contentDescription = "充电中",
                    tint = color,
                    modifier = Modifier.size(size * 0.22f)
                )
            }
        }
    }
}

/** 小圆点状态 */
@Composable
fun StatusDot(online: Boolean) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (online) Color(0xFF25A16B) else Color(0xFF9E9E9E))
    )
}

/** 设备副标题：类型 · 传输 · 关系 */
fun DeviceInfo.subtitle(): String {
    val hops = when {
        isSelf -> "本机"
        isRelay -> "经 ${parentName ?: "中继"} 接入"
        else -> transportLabel(transport) + "直连"
    }
    return "${deviceType.label} · $hops"
}
