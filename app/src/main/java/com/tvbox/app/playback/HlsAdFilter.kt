package com.tvbox.app.playback

import java.net.URI
import java.util.Locale

/**
 * 采集站的中插广告不是加密的，而是把「另一部片子的切片」拼进正片 playlist：
 *
 *   #EXTINF:4.00,
 *   /20261003/84_9109598f/2000k/hls/751808405d7000000.ts   ← 另一个日期目录、另一个剧 ID
 *
 * 正片是相对文件名（1997dd84dca000123.ts），广告是绝对路径且目录完全不同，并且前后各有一条
 * #EXT-X-DISCONTINUITY。所以只要「被 discontinuity 夹住 + 目录不同 + 段数和时长像一条贴片」
 * 这三条同时成立，就按广告整段删掉，播放器根本不知道它存在，进度条和续播位置都不会乱。
 */
object HlsAdFilter {

    private const val MIN_SEGMENTS = 2
    private const val MAX_SEGMENTS = 40
    private const val MIN_SECONDS = 5.0
    private const val MAX_SECONDS = 120.0

    data class Result(
        val text: String,
        val blocks: Int,
        val seconds: Double,
    ) {
        val changed: Boolean get() = blocks > 0
    }

    private data class Segment(
        val extinfIndex: Int,
        val uriIndex: Int,
        val duration: Double,
        val uri: String,
    )

    fun filter(text: String, playlistUri: String, enabled: Boolean = true): Result {
        if (!enabled) return Result(text, 0, 0.0)
        // 直播流分段会滚动，删段会导致时间轴错乱，一律不碰。
        if (!text.contains("#EXT-X-ENDLIST")) return Result(text, 0, 0.0)
        if (!text.contains("#EXTINF")) return Result(text, 0, 0.0)

        val newline = if (text.contains("\r\n")) "\r\n" else "\n"
        val lines = text.split("\n")
        val content = lines.map { it.trimEnd('\r') }

        val baseDir = directoryOf(playlistUri) ?: return Result(text, 0, 0.0)
        val segments = ArrayList<Segment>()
        val breaks = ArrayList<Int>()
        var pendingExtinfIndex = -1
        var pendingDuration = 0.0

        content.forEachIndexed { index, raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> {
                    pendingExtinfIndex = index
                    pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                }
                line.equals("#EXT-X-DISCONTINUITY", ignoreCase = true) -> breaks += segments.size
                line.isEmpty() || line.startsWith("#") -> Unit
                pendingExtinfIndex >= 0 -> {
                    segments += Segment(pendingExtinfIndex, index, pendingDuration, line)
                    pendingExtinfIndex = -1
                }
            }
        }
        if (segments.isEmpty()) return Result(text, 0, 0.0)

        // 按 discontinuity 把分片切成组；一组要么是正片的一段，要么是一条贴片。
        val groups = ArrayList<IntRange>()
        var start = 0
        breaks.sorted().forEach { cut ->
            if (cut > start) groups += start until cut
            start = cut
        }
        if (start < segments.size) groups += start until segments.size

        val removeLines = HashSet<Int>()
        var blocks = 0
        var seconds = 0.0

        groups.forEach { range ->
            if (range.count() !in MIN_SEGMENTS..MAX_SEGMENTS) return@forEach
            val slice = range.map { segments[it] }
            val total = slice.sumOf { it.duration }
            if (total < MIN_SECONDS || total > MAX_SECONDS) return@forEach
            // 这一组的分片是否都指向另一个目录（正片是相对路径，解析后必然同目录）。
            val foreign = slice.count { seg -> directoryOf(resolve(playlistUri, seg.uri))?.let { it != baseDir } ?: false }
            if (foreign * 10 < slice.size * 8) return@forEach
            slice.forEach { seg ->
                removeLines += seg.extinfIndex
                removeLines += seg.uriIndex
            }
            blocks += 1
            seconds += total
        }

        if (removeLines.isEmpty()) return Result(text, 0, 0.0)
        val kept = StringBuilder()
        content.forEachIndexed { index, line ->
            if (index !in removeLines) kept.append(line).append(newline)
        }
        return Result(kept.toString(), blocks, seconds)
    }

    private fun resolve(base: String, ref: String): String =
        runCatching { URI(base).resolve(ref.trim()).toString() }.getOrElse { ref }

    private fun directoryOf(url: String): String? = runCatching {
        val path = URI(url).path ?: return null
        path.substringBeforeLast('/', "")
    }.getOrNull()

    fun describe(blocks: Int, seconds: Double): String {
        if (blocks <= 0) return ""
        val text = if (seconds >= 1) "${seconds.toInt()} 秒" else String.format(Locale.US, "%.0f 秒", seconds)
        return "已屏蔽 $blocks 条广告（$text）"
    }
}
