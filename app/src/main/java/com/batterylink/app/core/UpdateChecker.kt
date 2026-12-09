package com.batterylink.app.core

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线更新检查：读取 GitHub Releases API 的最新 release，与本机 versionName 比较。
 *
 * 仓库可在设置页配置（owner/repo），默认指向本项目占位仓库；
 * 若仓库无 release 或网络失败，返回带错误信息的 Result，不抛异常。
 */
class UpdateChecker(private val context: Context) {

    data class UpdateInfo(
        val latestVersion: String,
        val tagName: String,
        val htmlUrl: String,
        val notes: String,
        val publishedAt: String,
        val hasUpdate: Boolean,
        val assetUrl: String? = null,
        val assetName: String? = null,
        val assetSize: Long = 0L
    )

    /** 默认指向本项目的发布仓库 */
    val defaultRepo: String = DEFAULT_REPO

    fun currentVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    }.getOrDefault("0")

    suspend fun check(repo: String): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val ownerRepo = repo.trim().removePrefix("https://github.com/")
                .removePrefix("http://github.com/").trimEnd('/')
            require(ownerRepo.count { it == '/' } == 1) { "仓库格式应为 owner/repo" }
            val conn = (URL("https://api.github.com/repos/$ownerRepo/releases/latest")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BatteryLink-Android")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("GitHub 返回 ${conn.responseCode}，仓库不存在或无 release")
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val obj = JsonParser.parseString(text).asJsonObject
                val tag = obj.get("tag_name")?.asString ?: ""
                val latest = tag.removePrefix("v").removePrefix("V")
                var assetUrl: String? = null
                var assetName: String? = null
                var assetSize = 0L
                obj.getAsJsonArray("assets")?.forEach { el ->
                    val a = el.asJsonObject
                    val name = a.get("name")?.asString ?: ""
                    if (assetUrl == null && name.endsWith(".apk", ignoreCase = true)) {
                        assetUrl = a.get("browser_download_url")?.asString
                        assetName = name
                        assetSize = a.get("size")?.asLong ?: 0L
                    }
                }
                UpdateInfo(
                    latestVersion = latest,
                    tagName = tag,
                    htmlUrl = obj.get("html_url")?.asString ?: "https://github.com/$ownerRepo/releases",
                    notes = obj.get("body")?.asString ?: "",
                    publishedAt = obj.get("published_at")?.asString ?: "",
                    hasUpdate = isNewer(latest, currentVersion()),
                    assetUrl = assetUrl,
                    assetName = assetName,
                    assetSize = assetSize
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    /** 语义化比较：1.2.10 > 1.2.9 */
    private fun isNewer(latest: String, current: String): Boolean {
        val a = latest.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val b = current.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** 把 release notes 的 Markdown 压成纯文本预览 */
    fun preview(notes: String, limit: Int = 260): String {
        val clean = notes.replace("\r", "")
            .lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.startsWith("|---") &&
                    !line.matches(Regex("^[-|:\\s]+$"))
            }
            .map { line ->
                line.replace(Regex("^#{1,6}\\s*"), "")
                    .replace("**", "")
                    .replace("`", "")
                    .removePrefix("|")
                    .removeSuffix("|")
                    .replace(" | ", " · ")
                    .trim()
            }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
        return if (clean.length <= limit) clean else clean.take(limit) + "…"
    }

    companion object {
        const val DEFAULT_REPO = "Songyuanhong-nnn/BatteryLink"
    }
}
