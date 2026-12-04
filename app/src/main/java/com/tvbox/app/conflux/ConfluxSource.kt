package com.tvbox.app.conflux

import com.tvbox.app.domain.ApiLine
import com.tvbox.app.domain.Category
import com.tvbox.app.domain.Movie
import com.tvbox.app.domain.PagedMovies
import com.tvbox.app.domain.PlayEpisode
import com.tvbox.app.domain.PlaySource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * 把 Conflux 扩展当成一路数据源接进 HGTV：
 * list → 首页和分类，search → 搜索，detail → 详情，playback → 播放地址（按集现取）。
 */
class ConfluxSource(
    private val store: ConfluxStore,
    private val engine: ConfluxEngine,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val refs = ConcurrentHashMap<Int, JsonObject>()
    private val resolvedUrl = ConcurrentHashMap<String, String>()
    private val tabRawIds = ConcurrentHashMap<Int, String>()

    fun handles(apiLineId: String): Boolean = apiLineId.startsWith(LINE_PREFIX)

    fun packages(): List<ConfluxPackage> = store.packages()

    fun fetchText(url: String): String = store.fetchText(url)

    suspend fun installJson(raw: String, onProgress: (String) -> Unit = {}): Pair<Int, String?> =
        store.installFromSubscriptionJson(raw, engine, onProgress)

    suspend fun installUrl(url: String, onProgress: (String) -> Unit = {}): Pair<Int, String?> =
        store.installFromUrl(url, engine, onProgress)

    fun setPackageEnabled(packageId: String, enabled: Boolean) = store.setEnabled(packageId, enabled)

    fun removePackage(packageId: String) = store.remove(packageId)

    fun apiLines(): List<ApiLine> = store.packages()
        .filter { it.enabled && (it.canList || it.canSearch) }
        .map { pkg -> ApiLine(confluxLineId(pkg.id), pkg.title, listOf("conflux://${pkg.id}")) }

    fun packageFor(apiLineId: String): ConfluxPackage? =
        store.packages().firstOrNull { confluxLineId(it.id) == apiLineId }

    private val categoryCache = ConcurrentHashMap<String, Pair<Long, List<Category>>>()
    private val listRefCache = ConcurrentHashMap<String, Pair<String, String>>()

    /**
     * 列表/分类必须用包自己声明的 ref，写死别的值脚本会直接 return {items:[]}。
     * 老版本装上的包没有这个字段，就现场解析一次补上。
     */
    private suspend fun listRefFor(pkg: ConfluxPackage, script: String): Pair<String, String> {
        pkg.listRefId?.let { return pkg.listRefSource to it }
        listRefCache[pkg.id]?.let { return it }
        val widgets = engine.describe(script)
            ?.get("extensions")?.jsonArrayOrNull()
            ?.mapNotNull { it.jsonObjectOrNull() }
            ?.filter { it.str("type") == "widget" }
            .orEmpty()
        fun refOf(obj: JsonObject?): JsonObject? = obj?.get("ref")?.jsonObjectOrNull()
        val chosen = widgets.firstOrNull { it.str("headerIntent") == "list" && refOf(it)?.str("id") != null }
            ?: widgets.firstOrNull { refOf(it)?.str("id") != null }
        val ref = refOf(chosen)
        val pair = (ref?.str("source") ?: "custom") to (ref?.str("id") ?: "hgtv-home")
        listRefCache[pkg.id] = pair
        return pair
    }

    private suspend fun homeRef(pkg: ConfluxPackage, script: String): JsonObject {
        val (source, id) = listRefFor(pkg, script)
        return buildJsonObject {
            put("source", source)
            put("id", id)
        }
    }

    suspend fun categories(apiLineId: String): List<Category> {
        val cached = categoryCache[apiLineId]
        if (cached != null && System.currentTimeMillis() - cached.first < 10 * 60_000L) return cached.second
        val loaded = loadCategories(apiLineId)
        if (loaded.isNotEmpty()) categoryCache[apiLineId] = System.currentTimeMillis() to loaded
        return loaded
    }

    private suspend fun loadCategories(apiLineId: String): List<Category> {
        val pkg = packageFor(apiLineId) ?: return emptyList()
        val listExt = pkg.extensions.firstOrNull { it.type == "list" } ?: return emptyList()
        val script = store.readScript(pkg) ?: return emptyList()
        val ref = homeRef(pkg, script)
        val result = engine.invoke(
            packageId = pkg.id,
            script = script,
            extensionIndex = listExt.index,
            method = "tabs",
            input = buildJsonObject {
                put("ref", ref)
                put("params", JsonObject(emptyMap()))
            },
        )?.jsonObjectOrNull() ?: return emptyList()
        val tabs = result["tabs"]?.jsonArrayOrNull() ?: return emptyList()
        return tabs.mapNotNull { element ->
            val obj = element.jsonObjectOrNull() ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            val rawId = obj.str("id") ?: title
            val categoryId = stableId("$apiLineId|tab|$rawId")
            tabRawIds[categoryId] = rawId
            Category(id = categoryId, parentId = 0, name = title)
        }
    }

    suspend fun movies(
        apiLineId: String,
        page: Int,
        typeId: Int?,
        keyword: String?,
    ): PagedMovies {
        val line = ApiLine(apiLineId, packageFor(apiLineId)?.title.orEmpty(), emptyList())
        val pkg = packageFor(apiLineId) ?: throw IllegalStateException("扩展已删除")
        val script = store.readScript(pkg) ?: throw IllegalStateException("扩展脚本丢失，请重新安装")
        val categories = runCatching { categories(apiLineId) }.getOrDefault(emptyList())
        val requestedPage = page.coerceAtLeast(1)
        val normalizedKeyword = keyword?.trim().orEmpty()

        val pageElement: JsonElement? = if (requestedPage > 1) {
            buildJsonObject { put("type", "page"); put("page", requestedPage) }
        } else null

        if (normalizedKeyword.isNotEmpty()) {
            val searchExt = pkg.extensions.firstOrNull { it.type == "search" }
                ?: throw IllegalStateException("这个扩展不支持搜索")
            val input = buildJsonObject {
                put("query", normalizedKeyword)
                put("params", JsonObject(emptyMap()))
                pageElement?.let { put("page", it) }
            }
            val value = engine.invoke(pkg.id, script, searchExt.index, "search", input)
            return toPagedMovies(line, pkg, value, requestedPage, categories, requestedPage > 1)
        }

        val listExt = pkg.extensions.firstOrNull { it.type == "list" }
            ?: throw IllegalStateException("这个扩展没有列表能力")
        val tabId = typeId?.let { tabRawIds[it] ?: categories.firstOrNull { c -> c.id == it }?.name }
        val input = buildJsonObject {
            put("ref", homeRef(pkg, script))
            put("params", JsonObject(emptyMap()))
            tabId?.let { put("tab", it) }
            pageElement?.let { put("page", it) }
        }
        val value = engine.invoke(pkg.id, script, listExt.index, "load", input)
        return toPagedMovies(line, pkg, value, requestedPage, categories, requestedPage > 1)
    }

    suspend fun detail(apiLineId: String, movieId: Int): Movie? {
        val pkg = packageFor(apiLineId) ?: return null
        val script = store.readScript(pkg) ?: return null
        val ext = pkg.extensions.firstOrNull { it.type == "detail" } ?: return null
        val ref = refs[movieId] ?: return null
        val value = engine.invoke(
            packageId = pkg.id,
            script = script,
            extensionIndex = ext.index,
            method = "load",
            input = buildJsonObject { put("ref", ref) },
        )?.jsonObjectOrNull() ?: return null
        return value.toMovie(pkg, apiLineId, ref, movieId)
    }

    /** 取某一集的播放地址；detail 里没有直链时再问 playback。 */
    suspend fun resolveEpisode(apiLineId: String, movie: Movie, episodeIndex: Int): String? {
        val pkg = packageFor(apiLineId) ?: return null
        val script = store.readScript(pkg) ?: return null
        val episode = movie.playSources.firstOrNull()?.episodes?.getOrNull(episodeIndex)
        if (episode != null && episode.url.isNotBlank()) return episode.url
        val key = "${movie.id}#$episodeIndex"
        resolvedUrl[key]?.let { return it }
        val ext = pkg.extensions.firstOrNull { it.type == "playback" } ?: return null
        val ref = refs[movie.id] ?: return null
        val input = buildJsonObject {
            put("ref", ref)
            put("episode", episodeIndex + 1)
            put("season", 1)
        }
        val value = engine.invoke(pkg.id, script, ext.index, "sources", input)?.jsonArrayOrNull() ?: return null
        val url = value.asSequence()
            .mapNotNull { it.jsonObjectOrNull() }
            .mapNotNull { it.str("url")?.takeIf { text -> text.startsWith("http") } }
            .firstOrNull()
        if (!url.isNullOrBlank()) resolvedUrl[key] = url
        return url
    }

    private fun toPagedMovies(
        line: ApiLine,
        pkg: ConfluxPackage,
        value: JsonElement?,
        page: Int,
        categories: List<Category>,
        hasPrevious: Boolean,
    ): PagedMovies {
        val obj = value?.jsonObjectOrNull()
        val items = obj?.get("items")?.jsonArrayOrNull().orEmpty()
        val movies = items.mapNotNull { element ->
            val item = element.jsonObjectOrNull() ?: return@mapNotNull null
            item.toMovie(pkg, line.id, item["ref"]?.jsonObjectOrNull(), null)
        }
        val next = obj?.get("next")
        val hasNext = next != null && next.toString() != "null"
        val pageCount = if (hasNext) page + 1 else page
        return PagedMovies(
            page = page,
            pageCount = pageCount.coerceAtLeast(1),
            total = if (hasNext) 0 else (page - 1) * 24 + movies.size,
            apiLine = line,
            categories = categories,
            movies = movies,
        )
    }

    private fun JsonObject.toMovie(
        pkg: ConfluxPackage,
        apiLineId: String,
        ref: JsonObject?,
        forcedId: Int?,
    ): Movie {
        val actualRef = ref ?: this["ref"]?.jsonObjectOrNull()
        val id = forcedId ?: stableId("$apiLineId|${actualRef?.toString().orEmpty()}|${str("title").orEmpty()}")
        if (actualRef != null) refs[id] = actualRef
        val images = this["images"]?.jsonObjectOrNull()
        val poster = images?.str("poster") ?: str("poster") ?: images?.str("cover")
            ?: images?.str("backdrop") ?: str("cover") ?: ""
        val episodes = this["episodes"]?.jsonArrayOrNull().orEmpty().mapIndexed { index, element ->
            val ep = element.jsonObjectOrNull() ?: JsonObject(emptyMap())
            val title = ep.str("title")
                ?: "第${ep["episode"]?.jsonPrimitive?.content ?: (index + 1)}集"
            val url = ep.str("video_url") ?: ep.str("url") ?: ep.str("play_url") ?: ""
            PlayEpisode(title = title, url = url)
        }
        val playSources = listOf(
            PlaySource(
                name = pkg.title,
                episodes = episodes.ifEmpty { listOf(PlayEpisode(title = "正片", url = "")) },
                lineId = confluxLineId(pkg.id),
                lineName = pkg.title,
                sourceName = pkg.title,
                movieId = id,
            ),
        )
        return Movie(
            id = id,
            apiLineId = apiLineId,
            apiLineName = pkg.title,
            name = str("title").orEmpty().ifBlank { "未命名" },
            typeId = 0,
            typeName = pkg.title,
            posterUrl = poster,
            remarks = str("subtitle").orEmpty(),
            year = str("releaseDate").orEmpty().take(4),
            area = "",
            language = "",
            actor = "",
            director = "",
            duration = "",
            description = str("overview") ?: str("description") ?: "",
            playSources = playSources,
        )
    }

    private fun JsonElement.jsonObjectOrNull(): JsonObject? = runCatching { jsonObject }.getOrNull()
    private fun JsonElement.jsonArrayOrNull(): JsonArray? = runCatching { jsonArray }.getOrNull()
    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

    private companion object {
        const val LINE_PREFIX = "conflux:"

        fun stableId(text: String): Int = text.hashCode() and 0x7fffffff
    }
}
