package com.cloud123.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.core.EmbyCredentialStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Emby 片库本地索引与详情查重缓存管理器：
 * - 负责本机磁盘缓存（emby_library_index.json）的读取与全量同步；
 * - 提供 O(1) 内存检索供资源库海报墙（光影阁 / 观影）瞬时展示「在库」角标；
 * - 提供短周期详情查重缓存（5 分钟），避免反复切换详情页重复请求 Emby。
 */
object EmbyLibraryManager {
    private const val INDEX_FILE_NAME = "emby_library_index.json"
    private const val DETAIL_CACHE_TTL_MS = 5 * 60 * 1000L
    private const val AUTO_SYNC_STALE_MS = 6 * 60 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile
    private var snapshot: IndexSnapshot = IndexSnapshot.EMPTY

    @Volatile
    private var diskLoaded: Boolean = false

    private val detailCache = ConcurrentHashMap<String, Pair<Long, EmbyLookupResult>>()

    var indexVersion by mutableIntStateOf(0)
        private set

    var syncing by mutableStateOf(false)
        private set

    var syncError by mutableStateOf("")
        private set

    private data class IndexSnapshot(
        val entries: List<EmbyIndexEntry>,
        val byTmdbMovie: Map<String, EmbyIndexEntry>,
        val byTmdbSeries: Map<String, EmbyIndexEntry>,
        val byTmdbAny: Map<String, EmbyIndexEntry>,
        val byImdb: Map<String, EmbyIndexEntry>,
        val byTitle: Map<String, List<EmbyIndexEntry>>,
    ) {
        companion object {
            val EMPTY = IndexSnapshot(emptyList(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

            fun build(entries: List<EmbyIndexEntry>): IndexSnapshot {
                val tmdbMovie = HashMap<String, EmbyIndexEntry>(entries.size)
                val tmdbSeries = HashMap<String, EmbyIndexEntry>(entries.size)
                val tmdbAny = HashMap<String, EmbyIndexEntry>(entries.size)
                val imdbMap = HashMap<String, EmbyIndexEntry>(entries.size)
                val titleMap = HashMap<String, MutableList<EmbyIndexEntry>>(entries.size)

                for (entry in entries) {
                    val tmdb = EmbyApi.normalizeTmdbId(entry.tmdbId)
                    if (tmdb.isNotBlank()) {
                        if (entry.isMovie) tmdbMovie.putIfAbsent(tmdb, entry)
                        else if (entry.isSeries) tmdbSeries.putIfAbsent(tmdb, entry)
                        tmdbAny.putIfAbsent(tmdb, entry)
                    }
                    val imdb = EmbyApi.normalizeImdbId(entry.imdbId)
                    if (imdb.isNotBlank()) {
                        imdbMap.putIfAbsent(imdb, entry)
                    }
                    val keys = listOf(entry.name, entry.originalTitle)
                        .map { EmbyApi.normalizeTitle(it) }
                        .filter { it.isNotBlank() }
                        .distinct()
                    for (k in keys) {
                        titleMap.getOrPut(k) { mutableListOf() }.add(entry)
                    }
                }
                return IndexSnapshot(entries, tmdbMovie, tmdbSeries, tmdbAny, imdbMap, titleMap)
            }
        }
    }

    /** 加载本机索引缓存；若已配置 Emby 且从未同步或缓存已过期，则自动在后台静默刷新一次。 */
    fun ensureLoaded(context: Context) {
        val appCtx = context.applicationContext
        if (!EmbyCredentialStore.isConfigured()) return
        scope.launch {
            if (!diskLoaded) {
                val loaded = runCatching { readIndexFromDisk(appCtx) }.getOrDefault(emptyList())
                if (loaded.isNotEmpty()) {
                    applySnapshot(loaded)
                }
                diskLoaded = true
            }
            val meta = EmbyCredentialStore.loadSyncMeta()
            val stale = meta.lastSyncAtMs <= 0L || (System.currentTimeMillis() - meta.lastSyncAtMs > AUTO_SYNC_STALE_MS)
            if (snapshot.entries.isEmpty() || stale) {
                runCatching { syncIndex(appCtx) }
            }
        }
    }

    /** 主动同步 Emby 全库电影与剧集索引并落盘。 */
    suspend fun syncIndex(context: Context): Result<List<EmbyIndexEntry>> {
        val appCtx = context.applicationContext
        val config = EmbyCredentialStore.loadConfig()
            ?: return Result.failure(IllegalStateException("尚未配置 Emby 服务器"))

        return syncMutex.withLock {
            withContext(Dispatchers.Main) {
                syncing = true
                syncError = ""
            }
            try {
                val entries = EmbyApi.fetchLibraryIndex(config)
                withContext(Dispatchers.IO) {
                    writeIndexToDisk(appCtx, entries)
                }
                diskLoaded = true
                applySnapshot(entries)
                detailCache.clear()
                val movies = entries.count { it.isMovie }
                val series = entries.count { it.isSeries }
                withContext(Dispatchers.Main) {
                    EmbyCredentialStore.updateSyncMeta(System.currentTimeMillis(), movies, series)
                    syncing = false
                    syncError = ""
                }
                Result.success(entries)
            } catch (cancel: CancellationException) {
                withContext(Dispatchers.Main) { syncing = false }
                throw cancel
            } catch (err: Exception) {
                val msg = err.message ?: "同步 Emby 片库失败"
                withContext(Dispatchers.Main) {
                    syncing = false
                    syncError = msg
                }
                Result.failure(err)
            }
        }
    }

    /** O(1) 内存匹配：用于资源库海报墙瞬时判断是否在 Emby 片库中。 */
    fun findInIndex(
        tmdbId: String = "",
        imdbId: String = "",
        title: String = "",
        originalTitle: String = "",
        year: Int = 0,
        mediaType: String = "",
    ): EmbyIndexEntry? {
        val snap = snapshot
        if (snap.entries.isEmpty()) return null

        val cleanTmdb = EmbyApi.normalizeTmdbId(tmdbId)
        if (cleanTmdb.isNotBlank()) {
            val hit = when (mediaType.trim().lowercase()) {
                "movie" -> snap.byTmdbMovie[cleanTmdb]
                "tv", "series", "anime" -> snap.byTmdbSeries[cleanTmdb]
                else -> snap.byTmdbAny[cleanTmdb]
            }
            if (hit != null) return hit
        }

        val cleanImdb = EmbyApi.normalizeImdbId(imdbId)
        if (cleanImdb.isNotBlank()) {
            val hit = snap.byImdb[cleanImdb]
            if (hit != null && EmbyApi.isCompatibleMediaType(hit.type, mediaType)) return hit
        }

        val candidates = listOf(title, originalTitle)
            .map { EmbyApi.normalizeTitle(it) }
            .filter { it.isNotBlank() }
            .distinct()
        for (key in candidates) {
            val list = snap.byTitle[key] ?: continue
            val matched = list.firstOrNull { entry ->
                EmbyApi.isCompatibleMediaType(entry.type, mediaType) &&
                    (year <= 0 || entry.year <= 0 || abs(entry.year - year) <= 1)
            }
            if (matched != null) return matched
        }
        return null
    }

    /** 详情页实时版本查重（带 5 分钟短缓存，支持手动强刷）。 */
    suspend fun lookupDetail(query: EmbyQuery, forceRefresh: Boolean = false): EmbyLookupResult {
        val config = EmbyCredentialStore.loadConfig() ?: return EmbyLookupResult.NotConfigured
        val key = query.cacheKey()
        if (!forceRefresh) {
            val cached = detailCache[key]
            if (cached != null && System.currentTimeMillis() - cached.first < DETAIL_CACHE_TTL_MS) {
                return cached.second
            }
        }
        val result = try {
            EmbyApi.lookupMedia(config, query)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            EmbyLookupResult.Error(err.message ?: "Emby 查询失败")
        }
        if (result !is EmbyLookupResult.Error) {
            detailCache[key] = System.currentTimeMillis() to result
        }
        return result
    }

    /** 清除内存与磁盘上的 Emby 索引和详情缓存。 */
    fun clearCache(context: Context) {
        snapshot = IndexSnapshot.EMPTY
        diskLoaded = false
        detailCache.clear()
        runCatching { File(context.applicationContext.filesDir, INDEX_FILE_NAME).delete() }
        syncError = ""
        indexVersion += 1
    }

    /** 仅供离线预览/单元测试注入临时索引快照。 */
    internal fun replaceIndexForPreview(entries: List<EmbyIndexEntry>) {
        snapshot = IndexSnapshot.build(entries)
        diskLoaded = true
        indexVersion += 1
    }

    private suspend fun applySnapshot(entries: List<EmbyIndexEntry>) {
        val next = IndexSnapshot.build(entries)
        snapshot = next
        withContext(Dispatchers.Main) {
            indexVersion += 1
        }
    }

    private fun readIndexFromDisk(context: Context): List<EmbyIndexEntry> {
        val file = File(context.filesDir, INDEX_FILE_NAME)
        if (!file.exists()) return emptyList()
        return decodeIndexJson(file.readText(Charsets.UTF_8))
    }

    private fun writeIndexToDisk(context: Context, entries: List<EmbyIndexEntry>) {
        val file = File(context.filesDir, INDEX_FILE_NAME)
        val tmp = File(context.filesDir, "$INDEX_FILE_NAME.tmp")
        tmp.writeText(encodeIndexJson(entries), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(encodeIndexJson(entries), Charsets.UTF_8)
            tmp.delete()
        }
    }

    internal fun encodeIndexJson(entries: List<EmbyIndexEntry>): String =
        buildJsonArray {
            entries.forEach { e ->
                add(
                    buildJsonObject {
                        put("id", e.id)
                        put("t", e.type)
                        put("n", e.name)
                        if (e.originalTitle.isNotBlank()) put("o", e.originalTitle)
                        if (e.year > 0) put("y", e.year)
                        if (e.tmdbId.isNotBlank()) put("tm", e.tmdbId)
                        if (e.imdbId.isNotBlank()) put("im", e.imdbId)
                    },
                )
            }
        }.toString()

    internal fun decodeIndexJson(raw: String): List<EmbyIndexEntry> {
        val arr = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val name = (obj["n"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            EmbyIndexEntry(
                id = id,
                type = (obj["t"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "Movie" },
                name = name,
                originalTitle = (obj["o"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                year = (obj["y"] as? JsonPrimitive)?.intOrNull ?: 0,
                tmdbId = (obj["tm"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                imdbId = (obj["im"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            )
        }
    }
}
