package com.majorlink.sitelink.model

data class SiteLink(
    val name: String,
    val url: String,
    val rank: Int = 0
) {
    val isAvailable: Boolean
        get() = name.isNotBlank()
                && !name.contains("준비중")
                && url.isNotBlank()
                && url != "/"
                && !url.equals("#", ignoreCase = true)
}

data class LinkCategory(
    val title: String,
    val sites: List<SiteLink>
)

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String = ""
) {
    fun isNewerThan(currentCode: Int): Boolean = versionCode > currentCode
}
