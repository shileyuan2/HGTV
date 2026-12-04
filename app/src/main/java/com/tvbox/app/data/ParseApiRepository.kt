package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.ParseApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface ParseApiRepository {
    suspend fun list(): List<ParseApi>
    suspend fun add(name: String, endpoint: String): List<ParseApi>
    suspend fun remove(id: String): List<ParseApi>
}

class DefaultParseApiRepositoryPlaceholder : ParseApiRepository {
    override suspend fun list(): List<ParseApi> = BuiltinParseApis
    override suspend fun add(name: String, endpoint: String): List<ParseApi> = BuiltinParseApis
    override suspend fun remove(id: String): List<ParseApi> = BuiltinParseApis
}

internal val BuiltinParseApis: List<ParseApi> = listOf(
    ParseApi(
        id = "builtin-huangguo",
        name = "黄果解析（自建 Worker）",
        endpoint = "https://huangguo-parser.13681235735.workers.dev/?url={url}",
        builtin = true,
    ),
    ParseApi(
        id = "builtin-xmflv",
        name = "新木解析",
        endpoint = "https://jx.xmflv.com/?url={url}",
        builtin = true,
    ),
    ParseApi(
        id = "builtin-2sy",
        name = "2sy 解析",
        endpoint = "https://jx.2sy.net/?url={url}",
        builtin = true,
    ),
)

class SharedParseApiRepository(context: Context) : ParseApiRepository {
    private val prefs =
        context.applicationContext.getSharedPreferences("parse_apis", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun list(): List<ParseApi> = withContext(Dispatchers.IO) {
        BuiltinParseApis + readCustom()
    }

    override suspend fun add(name: String, endpoint: String): List<ParseApi> = withContext(Dispatchers.IO) {
        val existing = readCustom()
        // 同地址不重复添加，避免列表里堆一排在电视上也分不清。
        if (existing.any { it.endpoint.equals(endpoint, ignoreCase = true) }) {
            return@withContext BuiltinParseApis + existing
        }
        val item = ParseApi(
            id = "custom-${System.currentTimeMillis()}",
            name = name,
            endpoint = endpoint,
        )
        val next = existing + item
        writeCustom(next)
        BuiltinParseApis + next
    }

    override suspend fun remove(id: String): List<ParseApi> = withContext(Dispatchers.IO) {
        val next = readCustom().filterNot { it.id == id }
        writeCustom(next)
        BuiltinParseApis + next
    }

    private fun readCustom(): List<ParseApi> {
        val raw = prefs.getString(KEY_CUSTOM, "[]").orEmpty()
        return runCatching {
            json.decodeFromString<List<ParseApi>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun writeCustom(items: List<ParseApi>) {
        prefs.edit().putString(KEY_CUSTOM, json.encodeToString(items)).apply()
    }

    private companion object {
        const val KEY_CUSTOM = "custom_parse_apis"
    }
}
