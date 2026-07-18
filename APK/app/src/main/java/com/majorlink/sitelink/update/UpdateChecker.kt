package com.majorlink.sitelink.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.majorlink.sitelink.BuildConfig
import com.majorlink.sitelink.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * GitHub Releases 기반 인앱 업데이트.
 *
 * 1) version.json (raw) 우선 확인
 * 2) 없으면 GitHub Releases API 사용
 *
 * GitHub Secrets 로 서명키를 넣고 Actions 가 Release 를 만들면
 * 앱이 새 versionCode 를 감지해 APK 를 받아 설치합니다 (재설치 불필요 흐름).
 */
class UpdateChecker(
    private val context: Context,
    private val owner: String = BuildConfig.GITHUB_OWNER,
    private val repo: String = BuildConfig.GITHUB_REPO
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val userAgent = "SiteLink-Android/${BuildConfig.VERSION_NAME}"

    suspend fun checkForUpdate(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            if (owner.contains("YOUR_") || repo.contains("YOUR_")) {
                return@runCatching null
            }
            checkVersionJson() ?: checkGitHubRelease()
        }
    }

    private fun checkVersionJson(): AppUpdateInfo? {
        val url =
            "https://raw.githubusercontent.com/$owner/$repo/main/version.json"
        val body = getString(url) ?: return null
        val json = JSONObject(body)
        val code = json.optInt("versionCode", 0)
        val name = json.optString("versionName", "")
        var apkUrl = json.optString("apkUrl", "").trim()
        val notes = json.optString("releaseNotes", "")
        if (code <= 0) return null
        // apkUrl 이 비어 있으면 릴리즈 태그 규칙으로 추정
        if (apkUrl.isBlank() && name.isNotBlank()) {
            apkUrl =
                "https://github.com/$owner/$repo/releases/download/v$name/SiteLink-v$name.apk"
        }
        if (apkUrl.isBlank()) return null
        val info = AppUpdateInfo(code, name.ifBlank { code.toString() }, apkUrl, notes)
        return if (info.isNewerThan(BuildConfig.VERSION_CODE)) info else null
    }

    private fun checkGitHubRelease(): AppUpdateInfo? {
        val api = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val body = getString(api) ?: return null
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "").removePrefix("v")
        val notes = json.optString("body", "")
        val assets = json.optJSONArray("assets") ?: return null

        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val name = asset.optString("name", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url", "")
                break
            }
        }
        if (apkUrl.isBlank()) return null

        // tag 예: 1.0.1 또는 1.0.1+3 (name+code)
        val versionCode = parseVersionCode(tag, json)
        val versionName = tag.substringBefore("+").ifBlank { tag }
        val info = AppUpdateInfo(versionCode, versionName, apkUrl, notes)
        return if (info.isNewerThan(BuildConfig.VERSION_CODE)) info else null
    }

    private fun parseVersionCode(tag: String, releaseJson: JSONObject): Int {
        // 1.0.1+12 형태
        if (tag.contains("+")) {
            tag.substringAfter("+").toIntOrNull()?.let { return it }
        }
        // body 에 VERSION_CODE:12
        val body = releaseJson.optString("body", "")
        Regex("""VERSION_CODE\s*[:=]\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.let { return it }

        // versionName 기반 추정: 1.2.3 -> 10203
        val parts = tag.substringBefore("+").split(".")
        if (parts.size >= 2) {
            val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
            return major * 10000 + minor * 100 + patch
        }
        return 0
    }

    private fun getString(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/vnd.github+json, application/json, text/plain")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadApk(
        apkUrl: String,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", userAgent)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("다운로드 실패 HTTP ${response.code}")
                val body = response.body ?: error("빈 파일")
                val total = body.contentLength().coerceAtLeast(0)
                val outFile = File(context.cacheDir, "sitelink-update.apk")
                if (outFile.exists()) outFile.delete()

                body.byteStream().use { input ->
                    outFile.outputStream().use { output ->
                        val buffer = ByteArray(8 * 1024)
                        var readTotal = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            readTotal += read
                            if (total > 0) {
                                onProgress(readTotal.toFloat() / total.toFloat())
                            }
                        }
                        output.flush()
                    }
                }
                if (outFile.length() < 1024) error("APK 파일이 너무 작습니다")
                outFile
            }
        }
    }

    fun installApk(file: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    /** 시스템 패키지 인스톨러 세션 (선택) */
    fun installWithSession(file: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            installApk(file)
            return
        }
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("sitelink.apk", 0, file.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, InstallResultReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(callback.intentSender)
            }
        } catch (_: Exception) {
            installApk(file)
        }
    }
}
