package com.tvbox.app.data

import com.tvbox.app.domain.buildParseRequestUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 解析接口调用：请求 ?url=<播放页>，从返回的 JSON / HTML / 纯文本里捞出第一条 m3u8 或 mp4。
 * 解析站五花八门，没有统一协议，这里只做“尽力抽取”：JSON 字段优先，其次全文本正则。
 */
object VideoParser {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 12; MI TV) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val playableRegex = Regex(
        """https?://[^"'\s<>\\]+?(?:\.m3u8|\.mp4)(?:[^"'\s<>\\]*)""",
        RegexOption.IGNORE_CASE,
    )

    private val jsonFieldRegex = Regex(
        """"(?:url|playurl|playUrl|m3u8|data|src)"\s*:\s*"([^"]+)"""",
        RegexOption.IGNORE_CASE,
    )

    suspend fun resolve(endpoint: String, pageUrl: String): String = withContext(Dispatchers.IO) {
        val requestUrl = buildParseRequestUrl(endpoint, pageUrl)
        val request = Request.Builder()
            .url(requestUrl)
            .header("User-Agent", BROWSER_UA)
            .header("Referer", pageUrl)
            .header("Accept", "application/json, text/html, */*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("解析接口返回 HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("解析接口没有返回内容")
            extractPlayable(body)
                ?: throw IOException("解析接口没有返回可播放地址，换一条解析试试")
        }
    }

    private fun extractPlayable(body: String): String? {
        val normalized = body.replace("\\/", "/")

        // 1) JSON 里常见的 url / playurl / data 字段
        jsonFieldRegex.findAll(normalized).forEach { match ->
            val value = match.groupValues[1].trim()
            if (looksPlayable(value)) return value
        }

        // 2) 页面里的直链（m3u8 / mp4），含查询参数
        playableRegex.find(normalized)?.let { return it.value }

        return null
    }

    private fun looksPlayable(value: String): Boolean {
        if (!value.startsWith("http", ignoreCase = true)) return false
        return value.contains(".m3u8", ignoreCase = true) ||
            value.contains(".mp4", ignoreCase = true)
    }
}
