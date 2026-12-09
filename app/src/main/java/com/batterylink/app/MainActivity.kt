package com.batterylink.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import com.batterylink.app.core.AlertCenter
import com.batterylink.app.service.MonitorService
import com.batterylink.app.ui.DeviceListScreen
import com.batterylink.app.ui.RulesScreen
import com.batterylink.app.ui.SettingsScreen
import com.batterylink.app.ui.SplashScreen
import com.batterylink.app.ui.theme.BatteryLinkTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.all { it }) ensureBluetoothEnabled()
        }

    private val requestBluetoothEnable =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            MonitorService.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BatteryLinkTheme {
                AppRoot(
                    onRequestIgnoreBattery = { requestIgnoreBatteryOptimizations() }
                )
            }
        }
        if (!hasAllPermissions()) {
            requestPermissions.launch(requiredPermissions())
        } else {
            ensureBluetoothEnabled()
        }
    }

    private fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.POST_NOTIFICATIONS
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT
        )
        else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private fun hasAllPermissions(): Boolean =
        requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun ensureBluetoothEnabled() {
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter?.isEnabled != true) {
            runCatching {
                requestBluetoothEnable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }.onFailure { MonitorService.start(this) }
        } else {
            MonitorService.start(this)
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

@Composable
private fun AppRoot(onRequestIgnoreBattery: () -> Unit) {
    val repo = BatteryLinkApp.instance.repository
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1250)
        showSplash = false
        // 启动后静默检查更新（24 小时一次）
        runCatching { repo.autoCheckUpdate() }
    }
    AnimatedContent(
        targetState = showSplash,
        transitionSpec = { fadeIn(tween(480)) togetherWith fadeOut(tween(320)) },
        label = "splash"
    ) { splash ->
        if (splash) {
            SplashScreen()
        } else {
            MainScaffold(onRequestIgnoreBattery)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(onRequestIgnoreBattery: () -> Unit) {
    val repo = BatteryLinkApp.instance.repository
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var alert by remember { mutableStateOf<AlertCenter.Alert?>(null) }
    val pairRequest by repo.pairRequest.collectAsState()

    LaunchedEffect(Unit) {
        repo.alerts.events.collect { alert = it }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (tab) {
                            0 -> "设备"
                            1 -> "程序块"
                            else -> "设置"
                        }
                    )
                },
                actions = {
                    if (tab == 0) {
                        IconButton(onClick = { repo.refreshAll() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Default.Devices, null) },
                    label = { Text("设备") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Default.AutoAwesome, null) },
                    label = { Text("程序块") }
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Default.Settings, null) },
                    label = { Text("设置") }
                )
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.padding(padding),
            transitionSpec = {
                (fadeIn(tween(220)) togetherWith fadeOut(tween(160)))
            },
            label = "tab"
        ) { current ->
            when (current) {
                0 -> DeviceListScreen(
                    modifier = Modifier,
                    query = query,
                    onQueryChange = { query = it }
                )
                1 -> RulesScreen(modifier = Modifier)
                else -> SettingsScreen(
                    modifier = Modifier,
                    onRequestIgnoreBattery = onRequestIgnoreBattery
                )
            }
        }
    }

    alert?.let { a ->
        AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text(a.title) },
            text = { Text(a.message) },
            confirmButton = {
                TextButton(onClick = { alert = null }) { Text("知道了") }
            }
        )
    }

    // 被匹配方确认：必须本人同意才建立信任，避免任意设备静默取得控制权
    pairRequest?.let { req ->
        AlertDialog(
            onDismissRequest = { repo.rejectPendingPair() },
            title = { Text("配对请求") },
            text = {
                Text(
                    "${req.name} 请求与你的设备配对，配对后可远程刷新状态、" +
                        "打开系统面板、开关手电筒、震动、调节音量，甚至关闭本应用。\n\n" +
                        "仅在确认对方身份后同意。拒绝不会泄露任何信息。"
                )
            },
            confirmButton = {
                TextButton(onClick = { repo.approvePendingPair() }) { Text("同意") }
            },
            dismissButton = {
                TextButton(onClick = { repo.rejectPendingPair() }) {
                    Text("拒绝", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}
