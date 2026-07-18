package com.majorlink.sitelink.data

import android.content.Context
import com.majorlink.sitelink.BuildConfig

/**
 * 메이저링크 원본 사이트 주소 저장.
 * 도메인이 바뀌면 설정에서 새 URL 을 넣고 저장하면 이후 목록 수집에 사용됩니다.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSourceUrl(): String {
        val saved = prefs.getString(KEY_SOURCE_URL, null)?.trim().orEmpty()
        return if (saved.isBlank()) DEFAULT_SOURCE_URL else normalizeUrl(saved)
    }

    fun setSourceUrl(url: String) {
        prefs.edit().putString(KEY_SOURCE_URL, normalizeUrl(url)).apply()
    }

    fun resetSourceUrl() {
        prefs.edit().remove(KEY_SOURCE_URL).apply()
    }

    fun isUsingCustomUrl(): Boolean {
        val saved = prefs.getString(KEY_SOURCE_URL, null)?.trim().orEmpty()
        return saved.isNotBlank() && normalizeUrl(saved) != DEFAULT_SOURCE_URL
    }

    companion object {
        private const val PREFS_NAME = "sitelink_settings"
        private const val KEY_SOURCE_URL = "source_url"
        val DEFAULT_SOURCE_URL: String = BuildConfig.SOURCE_URL

        fun normalizeUrl(raw: String): String {
            var u = raw.trim()
            if (u.isEmpty()) return DEFAULT_SOURCE_URL
            // 스킴 없으면 https 붙임
            if (!u.startsWith("http://", ignoreCase = true) &&
                !u.startsWith("https://", ignoreCase = true)
            ) {
                u = "https://$u"
            }
            // 끝 슬래시 제거 (루트 제외 유지하되 일관성)
            if (u.endsWith("/") && u.count { it == '/' } > 2) {
                u = u.trimEnd('/')
            }
            return u
        }

        fun isValidUrl(raw: String): Boolean {
            val u = normalizeUrl(raw)
            return try {
                val uri = java.net.URI(u)
                val scheme = uri.scheme?.lowercase()
                (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
            } catch (_: Exception) {
                false
            }
        }
    }
}
