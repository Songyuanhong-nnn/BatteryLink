package com.batterylink.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.batterylink.app.R
import kotlinx.coroutines.launch

/**
 * 启动页：Logo 弹性入场 + 呼吸光环 + 链路点依次点亮。
 */
@Composable
fun SplashScreen() {
    val logoScale = remember { Animatable(0.55f) }
    val logoAlpha = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val dot = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
        }
        launch { logoAlpha.animateTo(1f, tween(500)) }
        launch { ring.animateTo(1f, tween(1600, easing = LinearEasing)) }
        launch {
            kotlinx.coroutines.delay(280)
            textAlpha.animateTo(1f, tween(600))
        }
        launch {
            kotlinx.coroutines.delay(420)
            dot.animateTo(1f, tween(500))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF062B2A), Color(0xFF0E7C74), Color(0xFF1FB5A4))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(320.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            for (i in 0..2) {
                val phase = (ring.value - i * 0.22f).coerceIn(0f, 1f)
                if (phase <= 0f) continue
                drawCircle(
                    color = Color.White.copy(alpha = (1f - phase) * 0.28f),
                    radius = size.minDimension * (0.18f + phase * 0.32f),
                    center = center,
                    style = Stroke(width = 2.5f + phase * 3f)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = "BatteryLink",
                modifier = Modifier
                    .size(132.dp)
                    .graphicsLayer {
                        scaleX = logoScale.value
                        scaleY = logoScale.value
                        alpha = logoAlpha.value
                    }
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "BatteryLink",
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.alpha(textAlpha.value)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "跨设备电量 · 状态 · 远程控制",
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(textAlpha.value)
            )
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                repeat(3) { i ->
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                Color.White.copy(
                                    alpha = if (dot.value > i * 0.25f) 0.9f else 0.25f
                                )
                            )
                    )
                }
            }
        }
    }
}
