package com.quartz.remote.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val releaseNotes: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSizeBytes: Long
)

data class UpdateCheckResult(
    val success: Boolean,
    val updateAvailable: Boolean,
    val update: UpdateInfo?,
    val message: String
)

object GitHubUpdateService {
    const val CURRENT_VERSION = "0.2.0"
    const val DEFAULT_REPO = "Antahato/Quartz"

    fun isValidRepo(repo: String): Boolean {
        val t = repo.trim()
        val slash = t.indexOf('/')
        if (slash <= 0 || slash != t.lastIndexOf('/') || slash >= t.length - 1) return false
        return t.none { it.isWhitespace() }
    }

    fun isNewerVersion(remoteTag: String, localVersion: String = CURRENT_VERSION): Boolean {
        val r = parseSemVer(remoteTag) ?: return false
        val l = parseSemVer(localVersion) ?: return false
        if (r.major != l.major) return r.major > l.major
        if (r.minor != l.minor) return r.minor > l.minor
        if (r.patch != l.patch) return r.patch > l.patch
        if (l.preRelease && !r.preRelease) return true
        return false
    }

    private data class SemVer(val major: Int, val minor: Int, val patch: Int, val preRelease: Boolean)

    private fun parseSemVer(raw: String): SemVer? {
        var s = raw.trim()
        if (s.startsWith("v", ignoreCase = true)) s = s.substring(1)
        var pre = false
        val dash = s.indexOf('-')
        if (dash >= 0) {
            pre = true
            s = s.substring(0, dash)
        }
        val plus = s.indexOf('+')
        if (plus >= 0) s = s.substring(0, plus)
        val parts = s.split('.')
        if (parts.size !in 2..3) return null
        val maj = parts[0].toIntOrNull() ?: return null
        val min = parts[1].toIntOrNull() ?: return null
        val pat = if (parts.size == 3) (parts[2].toIntOrNull() ?: return null) else 0
        return SemVer(maj, min, pat, pre)
    }

    fun checkForUpdate(repo: String): UpdateCheckResult {
        if (!isValidRepo(repo)) {
            return UpdateCheckResult(false, false, null, "Укажите репозиторий в формате owner/repo")
        }

        val apiUrl = "https://api.github.com/repos/${repo.trim()}/releases/latest"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("User-Agent", "Quartz-Android/$CURRENT_VERSION")
                setRequestProperty("Accept", "application/vnd.github+json")
            }

            val code = conn.responseCode
            if (code == 404) {
                return UpdateCheckResult(false, false, null, "Репозиторий или релиз не найден (404)")
            }
            if (code == 403) {
                return UpdateCheckResult(false, false, null, "Превышен лимит GitHub API (403)")
            }
            if (code !in 200..299) {
                return UpdateCheckResult(false, false, null, "Ошибка GitHub API: HTTP $code")
            }

            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(bodyText)
            val tag = json.optString("tag_name", "")
            val notes = json.optString("body", "").trim()

            if (tag.isBlank()) {
                return UpdateCheckResult(false, false, null, "В релизе отсутствует tag_name")
            }

            if (!isNewerVersion(tag, CURRENT_VERSION)) {
                return UpdateCheckResult(true, false, null, "Установлена актуальная версия (v$CURRENT_VERSION)")
            }

            val assets = json.optJSONArray("assets")
            var apkName: String? = null
            var apkUrl: String? = null
            var apkSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name", "")
                    val url = a.optString("browser_download_url", "")
                    if (name.lowercase().endsWith(".apk") && url.startsWith("https://", ignoreCase = true)) {
                        apkName = name
                        apkUrl = url
                        apkSize = a.optLong("size", 0L)
                        break
                    }
                }
            }

            if (apkName == null || apkUrl == null) {
                return UpdateCheckResult(false, true, null, "Найдена версия $tag, но в релизе нет .apk файла")
            }

            val cleanVer = tag.trimStart('v', 'V')
            val info = UpdateInfo(CURRENT_VERSION, cleanVer, notes, apkName, apkUrl, apkSize)
            return UpdateCheckResult(true, true, info, "Доступно обновление v$cleanVer!")
        } catch (e: Exception) {
            return UpdateCheckResult(false, false, null, "Ошибка сети: ${e.message ?: "нет связи"}")
        } finally {
            conn?.disconnect()
        }
    }

    fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        if (!info.downloadUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Разрешены только HTTPS-ссылки")
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = File(info.assetName).name.ifBlank { "Quartz-update.apk" }
        val destFile = File(updatesDir, safeName)

        var currentUrl = info.downloadUrl
        var hops = 0
        var conn: HttpURLConnection? = null

        try {
            while (hops < 5) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 30000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Quartz-Android/$CURRENT_VERSION")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val next = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    if (!next.startsWith("https://", ignoreCase = true)) {
                        throw IllegalStateException("Небезопасный редирект")
                    }
                    currentUrl = next
                    hops++
                } else {
                    break
                }
            }

            val finalConn = conn ?: throw IllegalStateException("Нет соединения")
            if (finalConn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${finalConn.responseCode}")
            }

            val total = finalConn.contentLengthLong.takeIf { it > 0 } ?: info.assetSizeBytes
            finalConn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(32768)
                    var received = 0L
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        received += read
                        val pct = if (total > 0) ((received * 100L) / total).toInt().coerceIn(0, 100) else 0
                        onProgress(pct, received, total)
                    }
                }
            }
            return destFile
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Launches Android package installer for [apkFile].
     * Returns false if user must first grant "Install unknown apps" permission.
     */
    fun installApk(activity: Activity, apkFile: File): Boolean {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(permIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(installIntent)
        return true
    }
}
