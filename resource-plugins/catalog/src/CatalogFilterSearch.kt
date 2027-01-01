package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogDetail
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogPage
import com.cloud123.app.data.catalogDurationMinutes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

private const val PAGE_LIMIT = 3
private const val DETAIL_LIMIT = 12
private val badges = setOf("字幕", "有资源", "高清", "4k", "ltx", "新种", "可播放", "含预览图", "含预览视频",
    "含磁链", "含磁鏈", "含中字", "中字", "hd", "dl", "可下载", "可下載", "今日新種", "昨日新種")

private fun ExtCatalogItem.hasTopics() = !badgesOnly && tags.any { it.isNotBlank() && tagKey(it) !in badges }

internal data class CatalogRoute(val url: String, val applied: Set<String>)

// 一批可能停在页内，未检查的卡片须排在下一页之前。只在整批成功后发布游标。
internal data class CatalogCursor(
    val page: Int,
    val tail: ExtCatalogPage?,
    val route: CatalogRoute?,
    val lastKeys: Set<String>,
    val inspected: Int,
    val unknown: Int,
)
internal data class CatalogBatch(val page: ExtCatalogPage, val cursor: CatalogCursor)

internal class CatalogFilterCache {
    private val entries = LinkedHashMap<String, ExtCatalogItem>(64, 0.75f, true)
    fun get(item: ExtCatalogItem) = entries[item.storageKey]
    fun put(item: ExtCatalogItem) {
        entries[item.storageKey] = item
        if (entries.size > 256) entries.remove(entries.keys.first())
    }
}

private fun String.path() = substringBefore('?').trimEnd('/')
private fun String.params() = substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("page=") }.toSet()
private fun String.keeps(other: String) = path() == other.path() && params().containsAll(other.params())

// 只沿站点给出的标签链接查询。追加条件必须保留先前的选择，否则余下标签仍由详情核对。
private suspend fun narrowByLinks(
    base: ExtCatalogPage, section: String, topics: Set<String>, fetch: suspend (String, Int) -> ExtCatalogPage,
): Pair<ExtCatalogPage, CatalogRoute?> {
    fun isDirectory(url: String): Boolean {
        val last = url.path().substringAfterLast('/')
        return last == section || (last in setOf("tags", "genres", "genre") && section in setOf("", "censored"))
    }
    val entry = base.topicLinks.filter { isDirectory(it.url) && it.url.params().isEmpty() }
        .maxByOrNull { it.url.path().substringAfterLast('/') == section }
    var current = base
    var route: CatalogRoute? = null
    var opened = false
    while (true) {
        val prior = route
        val link = current.topicLinks.firstOrNull { link ->
            val url = link.url
            val label = tagKey(link.label)
            val eligible = isDirectory(url) && url.params().isNotEmpty() &&
                (prior == null || url.keeps(prior.url) && url.params() != prior.url.params())
            eligible && topics.any { tagKey(it) == label && it !in prior?.applied.orEmpty() }
        }
        if (link == null) {
            if (opened || prior != null || entry == null) break
            opened = true
            current = fetch(entry.url, 1)
            continue
        }
        val candidate = fetch(link.url, 1)
        if (!candidate.pageUrl.keeps(link.url)) break
        val topic = topics.first { tagKey(it) == tagKey(link.label) && it !in prior?.applied.orEmpty() }
        route = CatalogRoute(link.url, prior?.applied.orEmpty() + topic)
        current = candidate
    }
    return if (route == null) base to null else current to route
}

private fun ExtCatalogItem.withMetadata(detail: ExtCatalogDetail): ExtCatalogItem {
    val other = detail.item
    val labels = (tags + detail.tags + detail.tagLinks.keys + other.tags).distinct()
    return copy(tags = labels, badgesOnly = badgesOnly && detail.tags.isEmpty() && detail.tagLinks.isEmpty(),
        durationMinutes = durationMinutes ?: other.durationMinutes ?: detail.metaPairs.firstOrNull {
            it.first in listOf("時長", "时长", "Duration")
        }?.second?.let(::catalogDurationMinutes),
        solo = solo || other.solo || labels.any { tagKey(it) in setOf("单体作品", "单体影片") },
        hasPictures = hasPictures || other.hasPictures || other.stillUrls.isNotEmpty(),
        hasTrailer = hasTrailer || other.hasTrailer, playable = playable || other.playable,
        hasMagnet = hasMagnet || other.hasMagnet, hasSub = hasSub || other.hasSub,
        isLtx = isLtx || other.isLtx, is4k = is4k || other.is4k, isHd = isHd || other.isHd)
}

internal suspend fun searchCatalog(
    local: CatalogFilters, cursor: CatalogCursor? = null, section: String = "", cache: CatalogFilterCache,
    list: suspend (Int) -> ExtCatalogPage,
    tagPage: (suspend (String, Int) -> ExtCatalogPage)? = null,
    detail: (suspend (ExtCatalogItem) -> ExtCatalogDetail)? = null,
): CatalogBatch {
    var route = cursor?.route
    var lastKeys = cursor?.lastKeys.orEmpty()
    var inspected = cursor?.inspected ?: 0
    var unknown = cursor?.unknown ?: 0
    var number = cursor?.page ?: 0
    var tail = cursor?.tail
    var budget = DETAIL_LIMIT
    val dates = CatalogFilters(year = local.year, month = local.month)
    for (step in 1..PAGE_LIMIT) {
        coroutineContext.ensureActive()
        val res = tail ?: run {
            number++
            val direct = route
            val page = if (direct == null) list(number) else {
                val result = checkNotNull(tagPage)(direct.url, number)
                check(result.pageUrl.keeps(direct.url)) { "来源未保留筛选条件，请刷新重试" }
                result
            }
            if (number == 1 && tagPage != null && local.topics.isNotEmpty()) {
                val (filtered, target) = narrowByLinks(page, section, local.topics, tagPage)
                route = target
                filtered
            } else page
        }
        val keys = res.items.mapTo(linkedSetOf()) { it.storageKey }
        val repeated = tail == null && lastKeys.isNotEmpty() && keys == lastKeys
        if (tail == null) lastKeys = keys
        val check = local.copy(topics = local.topics - route?.applied.orEmpty())
        val hits = mutableListOf<ExtCatalogItem>()
        val rows = if (repeated) emptyList() else res.items.distinctBy { it.storageKey }.filter(dates::matches)
        var offset = 0
        while (offset < rows.size) {
            coroutineContext.ensureActive()
            val batch = mutableListOf<Pair<ExtCatalogItem, Boolean>>()
            while (batch.size < 2 && offset < rows.size) {
                val row = rows[offset]
                val cached = cache.get(row)
                val need = cached == null && detail != null && !check.matches(row) &&
                    ((check.topics.isNotEmpty() && !row.hasTopics() && !row.matchesPluginTags(check.topics)) ||
                    (check.duration != CatalogDuration.ALL && row.durationMinutes == null))
                if (need && budget == 0) break
                if (need) budget--
                batch += (cached ?: row) to need
                offset++
            }
            if (batch.isEmpty()) break
            val checked = if (batch.none { it.second }) batch.map { it.first } else coroutineScope {
                batch.map { (row, need) -> async {
                    if (!need) row else row.withMetadata(checkNotNull(detail)(row)).also(cache::put)
                } }.awaitAll()
            }
            for (row in checked) {
                inspected++
                if (check.matches(row)) hits += row
                else if (check.topics.isNotEmpty() && !row.hasTopics() && !row.matchesPluginTags(check.topics)) unknown++
            }
            // 已经有一屏可展示的结果时先返回，未核对的部分留在游标内。
            if (hits.size >= 4 && budget < DETAIL_LIMIT) break
        }
        tail = if (offset < rows.size) res.copy(items = rows.drop(offset)) else null
        val hasNext = tail != null || (res.hasNext && !repeated)
        if (hits.isNotEmpty() || !hasNext || step == PAGE_LIMIT || budget == 0) {
            return CatalogBatch(res.copy(items = hits, hasNext = hasNext),
                CatalogCursor(number, tail, route, lastKeys, inspected, unknown))
        }
    }
    error("超出筛选范围")
}
