package com.majorlink.sitelink.data

import com.majorlink.sitelink.BuildConfig
import com.majorlink.sitelink.model.LinkCategory
import com.majorlink.sitelink.model.SiteLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

class LinkRepository {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val knownCategories = listOf(
        "카지노사이트", "토토사이트", "무료웹툰", "무료드라마", "오피사이트",
        "보증업체", "후방주의", "해외성인", "성인숏폼", "성인화보",
        "성인방송", "AI성인", "커플템", "스포츠중계", "인기커뮤니티",
        "AI 도구", "유틸/도구", "환급금", "보조금", "재테크",
        "해외직구", "심리", "미팅/연애", "구인/구직", "한인교민",
        "뷰티", "낚시", "프라모델/피규어", "골프", "맛집", "와인",
        "신발", "헬스", "식물", "호텔카지노"
    )

    suspend fun fetchCategories(sourceUrl: String): Result<List<LinkCategory>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = SettingsStore.normalizeUrl(sourceUrl)
                val html = downloadHtml(url)
                val parsed = parseCategories(html, url)
                parsed.ifEmpty { fallbackCategories(url) }
            }
        }

    private fun downloadHtml(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string() ?: error("빈 응답")
        }
    }

    fun parseCategories(html: String, baseUrl: String = BuildConfig.SOURCE_URL): List<LinkCategory> {
        val doc = Jsoup.parse(html, baseUrl)
        val result = linkedMapOf<String, MutableList<SiteLink>>()

        // 전략 A: rank 이미지 근처 링크를 카테고리 제목과 매칭
        parseByRankBlocks(doc, result, baseUrl)

        // 전략 B: 카테고리 텍스트 기준으로 섹션 슬라이스
        if (result.values.sumOf { it.size } < 10) {
            parseByTextSections(html, result, baseUrl)
        }

        // 전략 C: 상단 배너 추천
        val banners = parseBannerLinks(doc)
        if (banners.isNotEmpty()) {
            result.putIfAbsent("추천 링크", banners.toMutableList())
        }

        // 전략 D: 그래도 부족하면 외부 링크 전부
        if (result.isEmpty()) {
            val all = doc.select("a[href]").mapNotNull { a ->
                val name = cleanName(a)
                val url = cleanUrl(a.attr("abs:href").ifBlank { a.attr("href") })
                if (name.isBlank() || !isValidExternalUrl(url, baseUrl)) null
                else SiteLink(name, url)
            }.distinctBy { it.name to it.url }
            if (all.isNotEmpty()) result["전체 링크"] = all.toMutableList()
        }

        return result.map { (title, sites) ->
            LinkCategory(
                title = title,
                sites = sites
                    .filter { it.isAvailable }
                    .distinctBy { it.name.lowercase() to it.url.lowercase() }
            )
        }.filter { it.sites.isNotEmpty() }
    }

    private fun parseByRankBlocks(
        doc: org.jsoup.nodes.Document,
        out: MutableMap<String, MutableList<SiteLink>>,
        baseUrl: String
    ) {
        // rank_N.png 를 포함한 a 태그 수집 후, 앞쪽 텍스트에서 카테고리 추론
        val rankAnchors = doc.select("a[href]").filter { a ->
            a.select("img[src*=rank_]").isNotEmpty() ||
                a.html().contains("rank_", ignoreCase = true) ||
                a.attr("href").startsWith("http")
        }

        // 페이지를 순회하며 카테고리 헤더 등장 시 현재 카테고리 전환
        var currentCategory: String? = null
        val body = doc.body() ?: return
        walk(body) { el ->
            val text = el.ownText().trim().ifBlank { el.text().trim() }
            // 짧은 텍스트 노드가 카테고리 제목인 경우
            if (text in knownCategories && el.children().size <= 2) {
                currentCategory = text
                out.putIfAbsent(text, mutableListOf())
            }

            if (el.tagName() == "a") {
                val href = cleanUrl(el.attr("abs:href").ifBlank { el.attr("href") })
                val name = cleanName(el)
                val hasRank = el.select("img[src*=rank_]").isNotEmpty() ||
                    el.html().contains("rank_")
                if (hasRank && name.isNotBlank() && isValidExternalUrl(href, baseUrl)) {
                    val cat = currentCategory ?: "기타"
                    val list = out.getOrPut(cat) { mutableListOf() }
                    val rank = extractRank(el) ?: (list.size + 1)
                    if (list.none { it.name.equals(name, true) }) {
                        list += SiteLink(name, href, rank)
                    }
                }
            }
            true
        }

        // rank 전용 링크가 카테고리 없이 모였다면 근처 헤딩 재스캔
        if (out.isEmpty() && rankAnchors.isNotEmpty()) {
            parseByTextSections(doc.html(), out, baseUrl)
        }
    }

    private fun walk(root: Element, visitor: (Element) -> Boolean) {
        if (!visitor(root)) return
        for (child in root.children()) {
            walk(child, visitor)
        }
    }

    private fun parseByTextSections(
        html: String,
        out: MutableMap<String, MutableList<SiteLink>>,
        baseUrl: String
    ) {
        for (i in knownCategories.indices) {
            val title = knownCategories[i]
            val start = html.indexOf(title)
            if (start < 0) continue
            val endCandidates = knownCategories.drop(i + 1).mapNotNull { next ->
                val idx = html.indexOf(next, start + title.length)
                if (idx > start) idx else null
            }
            val end = endCandidates.minOrNull() ?: (start + 6000).coerceAtMost(html.length)
            val section = html.substring(start, end)
            val frag = Jsoup.parseBodyFragment(section, baseUrl)
            val links = mutableListOf<SiteLink>()
            var rank = 0
            for (a in frag.select("a[href]")) {
                val name = cleanName(a)
                val url = cleanUrl(a.attr("abs:href").ifBlank { a.attr("href") })
                if (name.isBlank() || name == title) continue
                if (name.contains("준비중")) continue
                if (!isValidExternalUrl(url, baseUrl)) continue
                rank++
                links += SiteLink(name, url, rank)
                if (rank >= 15) break
            }
            if (links.isNotEmpty()) {
                val existing = out.getOrPut(title) { mutableListOf() }
                for (link in links) {
                    if (existing.none { it.name.equals(link.name, true) }) {
                        existing += link
                    }
                }
            }
        }
    }

    private fun parseBannerLinks(doc: org.jsoup.nodes.Document): List<SiteLink> {
        val list = mutableListOf<SiteLink>()
        doc.select("a[href] img[alt]").forEachIndexed { index, img ->
            val a = img.closest("a") ?: return@forEachIndexed
            val name = img.attr("alt").trim().ifBlank { a.attr("title") }.trim()
            val url = cleanUrl(a.attr("abs:href").ifBlank { a.attr("href") })
            if (name.isBlank() || name.contains("배너") || name.contains("문의")) return@forEachIndexed
            if (!isValidExternalUrl(url, doc.baseUri())) return@forEachIndexed
            list += SiteLink(name, url, index + 1)
        }
        return list.distinctBy { it.name to it.url }.take(40)
    }

    private fun cleanName(a: Element): String {
        val title = a.attr("title").trim()
        val own = a.ownText().trim()
        val text = a.text().trim()
        val raw = when {
            title.isNotBlank() && !title.contains("http") -> title
            own.isNotBlank() -> own
            else -> text
        }
        return raw
            .replace(Regex("""^\d+\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun extractRank(a: Element): Int? {
        val src = a.select("img[src*=rank_]").attr("src")
        val m = Regex("""rank_(\d+)""", RegexOption.IGNORE_CASE).find(src)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun cleanUrl(raw: String): String {
        var u = raw.trim()
        u = u.removePrefix("<").removeSuffix(">")
        u = u.trim()
        u = u.replace(Regex("""^https?://\s+(https?://)""", RegexOption.IGNORE_CASE), "$1")
        // 공백 제거 (깨진 URL)
        if (u.contains("://")) {
            val scheme = u.substringBefore("://")
            val rest = u.substringAfter("://").replace(" ", "")
            u = "$scheme://$rest"
        }
        return u.trim()
    }

    private fun isValidExternalUrl(url: String, baseUrl: String = ""): Boolean {
        if (url.isBlank() || url == "/" || url == "#") return false
        if (url.startsWith("javascript:", ignoreCase = true)) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        // 원본(모음) 사이트 내부 링크 제외
        val baseHost = try {
            java.net.URI(baseUrl).host?.lowercase()?.removePrefix("www.")
        } catch (_: Exception) {
            null
        }
        if (!baseHost.isNullOrBlank() && lower.contains(baseHost)) {
            if (lower.contains("/view/") ||
                lower.contains("/uploads/") ||
                lower.matches(Regex("""https?://(www\.)?${Regex.escape(baseHost)}/?"""))
            ) return false
        }
        if (lower.contains("majorlink2.com")) {
            if (lower.contains("/view/") ||
                lower.contains("/uploads/") ||
                lower.matches(Regex("""https?://(www\.)?majorlink2\.com/?"""))
            ) return false
        }
        return true
    }

    private fun fallbackCategories(sourceUrl: String): List<LinkCategory> = listOf(
        LinkCategory(
            "안내",
            listOf(SiteLink("원본 사이트 열기", sourceUrl, 1))
        )
    )
}
