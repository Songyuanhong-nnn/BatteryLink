package com.batterylink.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E7C74),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEEE9),
    onPrimaryContainer = Color(0xFF04302D),
    secondary = Color(0xFF2BC0AE),
    onSecondary = Color(0xFF053433),
    secondaryContainer = Color(0xFFD6F5F0),
    onSecondaryContainer = Color(0xFF0A3B38),
    tertiary = Color(0xFFB07A0E),
    background = Color(0xFFF4FBFA),
    surface = Color(0xFFF4FBFA),
    surfaceVariant = Color(0xFFE2EFED),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6FD8CD),
    onPrimary = Color(0xFF003733),
    primaryContainer = Color(0xFF0C4B47),
    onPrimaryContainer = Color(0xFFB8F2EB),
    secondary = Color(0xFF4FD3C0),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF14524B),
    onSecondaryContainer = Color(0xFFCFF6EF),
    tertiary = Color(0xFFE8C06A),
    background = Color(0xFF081413),
    surface = Color(0xFF0B1A19),
    surfaceVariant = Color(0xFF16302E),
    error = Color(0xFFF2B8B5)
)

@Composable
fun BatteryLinkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography(),
        content = content
    )
}
