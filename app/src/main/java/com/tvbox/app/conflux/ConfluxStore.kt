package com.tvbox.app.conflux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class ConfluxExtensionInfo(
    val index: Int,
    val type: String,
    val id: String = "",
    val title: String = "",
    val style: String? = null,
)

@Serializable
data class ConfluxPackage(
    val id: String,
    val title: String,
    val version: String = "",
    val icon: String? = null,
    val sourceUrl: String? = null,
    val network: List<String> = emptyList(),
    val extensions: List<ConfluxExtensionInfo> = emptyList(),
    val enabled: Boolean = true,
    val installedAt: Long = 0L,
) {
    val fileName: String get() = id.replace('.', '_').replace('/', '_') + ".js"
    val capabilityLabel: String
        get() = extensions.map { it.type }.distinct().joinToString(" / ")
    val canSearch: Boolean get() = extensions.any { it.type == "search" }
    val canList: Boolean get() = extensions.any { it.type == "list" }
    val canDetail: Boolean get() = extensions.any { it.type == "detail" }
    val canPlay: Boolean get() = extensions.any { it.type == "playback" }
}

/** Conflux 扩展包的安装、启用与脚本落盘。 */
class ConfluxStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("conflux_packages", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun packages(): List<ConfluxPackage> = runCatching {
        val raw = prefs.getString(KEY_PACKAGES, null)
        if (raw.isNullOrBlank()) emptyList() else json.decodeFromString<List<ConfluxPackage>>(raw)
    }.getOrDefault(emptyList())

    private fun save(items: List<ConfluxPackage>) {
        prefs.edit().putString(KEY_PACKAGES, json.encodeToString(items)).apply()
    }

    fun setEnabled(packageId: String, enabled: Boolean) {
        save(packages().map { if (it.id == packageId) it.copy(enabled = enabled) else it })
    }

    fun remove(packageId: String) {
        save(packages().filterNot { it.id == packageId })
        scriptFile(packageId).delete()
    }

    fun scriptFile(packageId: String): File =
        File(confluxDir(), packageId.replace('.', '_').replace('/', '_') + ".js")

    private fun confluxDir(): File = File(appContext.filesDir, "conflux").apply { mkdirs() }

    fun readScript(pkg: ConfluxPackage): String? =
        runCatching { scriptFile(pkg.id).takeIf { it.isFile }?.readText() }.getOrNull()

    /** 从订阅 JSON 文本安装；返回成功安装的数量，失败原因放 second。 */
    suspend fun installFromSubscriptionJson(
        raw: String,
        engine: ConfluxEngine,
        onProgress: (String) -> Unit = {},
    ): Pair<Int, String?> = withContext(Dispatchers.IO) {
        val root = runCatching { json.parseToJsonElement(raw.trimStart('\uFEFF')).jsonObject }.getOrNull()
            ?: return@withContext 0 to "订阅内容不是合法 JSON"
        val list = root["packages"]?.jsonArray ?: return@withContext 0 to "订阅里没有 packages 字段"
        if (list.isEmpty()) return@withContext 0 to "订阅里没有扩展包"
        val installed = packages().toMutableList()
        var success = 0
        var lastError: String? = null
        list.forEach { element ->
            val item = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
            val id = item.str("id") ?: return@forEach
            val title = item.str("title") ?: id
            val url = item.str("url") ?: return@forEach
            onProgress("正在下载 $title")
            val script = runCatching { download(url) }.getOrNull()
            if (script.isNullOrBlank()) {
                lastError = "$title 下载失败"
                return@forEach
            }
            val expectedMd5 = item.str("md5")
            if (!expectedMd5.isNullOrBlank() && !md5(script).equals(expectedMd5, ignoreCase = true)) {
                lastError = "$title 校验失败，已跳过"
                return@forEach
            }
            onProgress("正在解析 $title")
            val descriptor = engine.describe(script)
            if (descriptor == null) {
                lastError = "$title 不是 Conflux 扩展（没有 definePackage）"
                return@forEach
            }
            val pid = descriptor.str("id") ?: id
            val exts = descriptor["extensions"]?.jsonArray?.mapNotNull { ext ->
                runCatching {
                    val obj = ext.jsonObject
                    ConfluxExtensionInfo(
                        index = obj["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        type = obj.str("type").orEmpty(),
                        id = obj.str("id").orEmpty(),
                        title = obj.str("title").orEmpty(),
                        style = obj.str("style"),
                    )
                }.getOrNull()
            }.orEmpty()
            if (exts.isEmpty()) {
                lastError = "$title 没有可用的扩展"
                return@forEach
            }
            scriptFile(pid).writeText(script)
            val pkg = ConfluxPackage(
                id = pid,
                title = descriptor.str("title") ?: title,
                version = descriptor.str("version") ?: item.str("version").orEmpty(),
                icon = item.str("icon"),
                sourceUrl = url,
                network = descriptor["network"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty(),
                extensions = exts,
                enabled = installed.firstOrNull { it.id == pid }?.enabled ?: true,
                installedAt = System.currentTimeMillis(),
            )
            installed.removeAll { it.id == pid }
            installed.add(pkg)
            success += 1
        }
        save(installed)
        success to lastError
    }

    suspend fun installFromUrl(url: String, engine: ConfluxEngine, onProgress: (String) -> Unit): Pair<Int, String?> =
        withContext(Dispatchers.IO) {
            val raw = runCatching { download(url) }.getOrNull()
                ?: return@withContext 0 to "订阅地址打不开"
            installFromSubscriptionJson(raw, engine, onProgress)
        }

    private fun download(url: String): String {
        val request = Request.Builder().url(url).header("User-Agent", "HGTV/Conflux").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }

    private fun md5(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content.isNotBlank() }?.content

    private companion object {
        const val KEY_PACKAGES = "packages_v1"
    }
}

fun confluxLineId(packageId: String): String = "conflux:$packageId"

fun confluxLineName(pkg: ConfluxPackage): String = pkg.title
