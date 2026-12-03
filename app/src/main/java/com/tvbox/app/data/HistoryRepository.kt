package com.tvbox.app.data

import android.content.Context
import com.tvbox.app.domain.WatchHistoryItem
import com.tvbox.app.domain.isBlockedContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface HistoryRepository {
    suspend fun getHistory(): List<WatchHistoryItem>
    suspend fun saveProgress(item: WatchHistoryItem): List<WatchHistoryItem>
    suspend fun clearHistory(): List<WatchHistoryItem>
}

/**
 * 观看历史只保存在内存里：进程退出即清空，不写任何本地文件，
 * 同时清掉旧版本可能残留的历史文件。
 */
class SharedHistoryRepository(context: Context) : HistoryRepository {
    private val prefs = context.applicationContext.getSharedPreferences("watch_history", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val items = mutableListOf<WatchHistoryItem>()

    init {
        runCatching { prefs.edit().clear().apply() }
    }

    override suspend fun getHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock { items.toList().sortedByDescending { it.updatedAtEpochMs } }
    }

    override suspend fun saveProgress(item: WatchHistoryItem): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updatedItem = item.copy(updatedAtEpochMs = System.currentTimeMillis())
            items.removeAll { it.apiLineId == item.apiLineId && it.movieId == item.movieId }
            items.add(0, updatedItem)
            while (items.size > MAX_HISTORY_ITEMS) items.removeAt(items.lastIndex)
            items.toList()
        }
    }

    override suspend fun clearHistory(): List<WatchHistoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            items.clear()
            emptyList()
        }
    }

    private companion object {
        const val MAX_HISTORY_ITEMS = 100
    }
}
