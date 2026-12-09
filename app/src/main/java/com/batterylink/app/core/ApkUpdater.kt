package com.batterylink.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用内更新：下载 release 附件 APK → FileProvider 授权 → 拉起系统安装器。
 *
 * 约束：
 *  - 需要 REQUEST_INSTALL_PACKAGES；Android 8+ 还需用户允许"未知来源"，未开启时引导到设置页
 *  - 覆盖安装要求签名一致：本项目 release 使用 keystore/batterylink.jks，请妥善保管
 */
class ApkUpdater(private val context: Context) {

    fun updatesDir(): File {
        val dir = context.getExternalFilesDir("updates") ?: File(context.filesDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun download(
        url: String,
        fileName: String,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = File(updatesDir(), fileName.ifBlank { "batterylink-update.apk" })
            if (target.exists() && target.length() > 0) target.delete()

            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BatteryLink-Android")
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                if (conn.responseCode !in 200..299) error("下载失败 HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
                var downloaded = 0L
                conn.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val percent = if (total > 0) ((downloaded * 100) / total).toInt() else -1
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent, downloaded, total)
                            }
                        }
                        out.flush()
                    }
                }
                if (target.length() <= 0) error("下载内容为空")
                if (total > 0 && target.length() != total) error("下载不完整（${target.length()}/$total 字节）")
                target
            } finally {
                conn.disconnect()
            }
        }
    }

    /** 是否允许安装未知来源 */
    fun canInstall(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true

    /** 跳转"安装未知应用"授权页 */
    fun openInstallPermissionSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(file: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
