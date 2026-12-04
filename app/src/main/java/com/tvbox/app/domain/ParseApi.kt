package com.tvbox.app.domain

import kotlinx.serialization.Serializable
import java.net.URLEncoder

/**
 * 一条“解析”接口：把视频网站的播放页地址丢给它，换回可直连的 m3u8/mp4。
 * endpoint 里可用 {url} 占位，或直接以 ?url= 结尾；两者都没有时自动补 ?url={url}。
 */
@Serializable
data class ParseApi(
    val id: String,
    val name: String,
    val endpoint: String,
    val builtin: Boolean = false,
) {
    fun requestUrl(pageUrl: String): String = buildParseRequestUrl(endpoint, pageUrl)
}

fun buildParseRequestUrl(endpoint: String, pageUrl: String): String {
    val encoded = URLEncoder.encode(pageUrl, "UTF-8")
    val base = endpoint.trim()
    return when {
        base.contains("{url}") -> base.replace("{url}", encoded)
        base.endsWith("url=") || base.contains("url=") -> base + encoded
        base.contains("?") -> "$base&url=$encoded"
        else -> "$base?url=$encoded"
    }
}

/** 用户可输入的接口地址规整：只接受 http/https，缺 url 参数时补上。 */
fun normalizeParseEndpoint(raw: String): String? {
    var value = raw.trim()
    if (value.isEmpty()) return null
    if (!value.startsWith("http://") && !value.startsWith("https://")) return null
    if (!value.contains("{url}") && !value.contains("url=")) {
        value = if (value.contains("?")) "$value&url={url}" else "$value?url={url}"
    }
    return value
}
