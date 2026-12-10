package com.calwidget.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.calwidget.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val build: Int,
    val version: String,
    val notes: String,
    val androidUrl: String,
    val androidSha256: String?,
)

object AppUpdater {
    private const val ALLOWED_URL_PREFIX = "https://github.com/kimver2/cal-widget/releases/download/"

    private fun openConnectionFollowingRedirects(
        urlStr: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        acceptHeader: String? = null,
    ): HttpURLConnection {
        var currentUrl = urlStr
        repeat(5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                useCaches = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", "CalWidget-Android-Updater")
                if (acceptHeader != null) {
                    setRequestProperty("Accept", acceptHeader)
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank() || !location.startsWith("https://")) {
                    error("유효하지 않은 리다이렉트 URL입니다.")
                }
                currentUrl = location
            } else {
                return conn
            }
        }
        error("리다이렉트가 너무 많습니다.")
    }

    suspend fun checkForUpdate(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConnectionFollowingRedirects(
                urlStr = BuildConfig.UPDATE_MANIFEST_URL,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 10_000,
                acceptHeader = "application/json",
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("업데이트 확인 실패 (HTTP $code)")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                val remoteBuild = json.optInt("build", 0)
                if (remoteBuild <= BuildConfig.APP_BUILD_NUMBER) {
                    return@runCatching null
                }
                val androidUrl = json.optString("android_url", "")
                if (!androidUrl.startsWith(ALLOWED_URL_PREFIX)) {
                    error("허용되지 않은 업데이트 다운로드 URL입니다.")
                }
                val sha = json.optString("android_sha256", "").takeIf { it.isNotBlank() }
                UpdateInfo(
                    build = remoteBuild,
                    version = json.optString("version", "0.1.$remoteBuild"),
                    notes = json.optString("notes", ""),
                    androidUrl = androidUrl,
                    androidSha256 = sha,
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            if (!info.androidUrl.startsWith(ALLOWED_URL_PREFIX)) {
                error("허용되지 않은 업데이트 URL입니다.")
            }

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.name != "calwidget-${info.build}.apk") {
                    old.delete()
                }
            }

            val targetFile = File(updatesDir, "calwidget-${info.build}.apk")
            val tempFile = File(updatesDir, "calwidget-${info.build}.apk.part")
            tempFile.delete()

            val conn = openConnectionFollowingRedirects(
                urlStr = info.androidUrl,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 60_000,
            )

            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    error("APK 다운로드 실패 (HTTP $code)")
                }
                val totalBytes = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) {
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded < 1024L * 1024L) {
                    tempFile.delete()
                    error("다운로드된 APK 파일 크기가 올바르지 않습니다.")
                }

                val expectedSha = info.androidSha256?.trim()?.lowercase()
                if (!expectedSha.isNullOrEmpty()) {
                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (actualSha != expectedSha) {
                        tempFile.delete()
                        error("APK 무결성(SHA-256) 검증에 실패했습니다.")
                    }
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                withContext(Dispatchers.Main) {
                    onProgress(100)
                }
                targetFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
