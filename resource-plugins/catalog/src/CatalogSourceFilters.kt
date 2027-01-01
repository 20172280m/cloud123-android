package com.cloud123.app.ui.resource

import com.cloud123.app.AppGraph
import com.cloud123.app.data.ExtCatalogPage
import com.cloud123.app.data.ExtCatalogPeriod
import com.cloud123.app.data.ExtCatalogSort
import com.cloud123.app.data.ExtCatalogTab
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.data.ExtPluginMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import com.cloud123.app.data.ExtSourcePlugin
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.jsoup.Jsoup

internal fun webTagPath(section: String): String? = when (section) {
    "censored" -> "/tags"
    "uncensored", "anime", "western", "fc2" -> "/tags/$section"
    else -> null
}

internal data class FilterSource(val path: String, val type: String? = null)

// 只替换已知的普通列表协议，尊重自定义源显式配置的筛选占位符。
internal fun ExtSourcePlugin.filterSource(section: String): FilterSource? {
    val latest = endpoints.latest ?: return null
    if ("{tags}" in latest.path) return null
    val key = section.ifBlank { latest.defaults["section"].orEmpty() }.ifBlank { sections.firstOrNull()?.value.orEmpty() }
    return when {
        id == "javdb-html" && mode == ExtPluginMode.HTML ->
            webTagPath(key)?.let { FilterSource("$it?c10=1") }
        id == "javdb-api" && mode == ExtPluginMode.JSON && key in setOf("0", "1", "2", "3", "4") ->
            FilterSource("/api/v2/tags?type=$key", key)
        else -> null
    }
}

internal suspend fun FilterSource.directory(plugin: ExtSourcePlugin, client: OkHttpClient = AppGraph.http) = withContext(Dispatchers.IO) {
    val response = ExtSourcePluginEngine.loadTagDirectory(plugin, path, client)
    if (type != null) parseApiDirectory(response.body, type) else {
        check(response.finalUrl.toHttpUrl().encodedPath.trimEnd('/') == path.substringBefore('?')) { "站源未返回当前分区的标签目录" }
        parseWebDirectory(response.body, response.finalUrl)
    }
}

internal data class SourceQuery(val path: String, val filterBy: String, val local: CatalogFilters) {
    suspend fun fetch(plugin: ExtSourcePlugin, page: Int, sort: String, client: OkHttpClient = AppGraph.http): ExtCatalogPage {
        val latest = requireNotNull(plugin.endpoints.latest)
        val template = if (plugin.mode == ExtPluginMode.JSON) {
            "$path?filter_by={tagQuery}&sort_by={sort}&order_by=desc&page={page}&limit={limit}"
        } else {
            path + (if ('?' in path) "&" else "?") + (if (sort == "magnet") "vst={sort}&" else "") + "page={page}"
        }
        val endpoint = latest.copy(path = template, itemsPath = latest.itemsPath.ifBlank { "data.movies" })
        val source = plugin.copy(endpoints = plugin.endpoints.copy(latest = endpoint))
        return ExtSourcePluginEngine.fetchList(source, ExtCatalogTab.DISCOVER, ExtCatalogSort.DEFAULT, ExtCatalogPeriod.DAY,
            "", page, sortKey = sort, client = client, tagQuery = filterBy)
    }
}
private val webBasic = mapOf(ExtListFilter.DOWNLOAD to "1", ExtListFilter.SUB to "2", ExtListFilter.PICTURES to "3",
    ExtListFilter.SOLO to "4", ExtListFilter.TRAILER to "5", ExtListFilter.PLAYABLE to "6",
    ExtListFilter.SUB_PLAYABLE to "7", ExtListFilter.LTX to "8")
private val apiBasic = mapOf(ExtListFilter.PLAYABLE to "p", ExtListFilter.DOWNLOAD to "m", ExtListFilter.SUB to "c",
    ExtListFilter.SOLO to "s", ExtListFilter.PICTURES to "i", ExtListFilter.TRAILER to "v", ExtListFilter.SUB_PLAYABLE to "p,c")
private val validId = Regex("[A-Za-z0-9_.-]+")
private val groupKey = Regex("c[0-8]")
private val goTo = Regex("""(?:window\.)?location\.href\s*=\s*['"]([^'"]+)['"]\s*;?""")
private val digits = Regex("""\d+""")
private fun displayLabel(text: String) = text.trim().trimEnd(':', '：').let { if (it.any { c -> c in 'A'..'Z' }) it else tagKey(it) }

internal class SourceDirectory(private val path: String, private val type: String? = null) {
    private val options = linkedMapOf<String, MutableList<String>>()
    val groups: Map<String, List<String>> get() = options
    private val tags = mutableMapOf<String, Pair<String, String>>()
    private val months = mutableMapOf<Int, String>()
    private val durations = mutableMapOf<CatalogDuration, String>()

    fun add(group: String, key: String, name: String, id: String) {
        if (!validId.matches(id) || id == "null" || name.isBlank() || name == "全部") return
        val label = displayLabel(name)
        when (key) {
            "year", "main", "c10", "c11" -> return
            "month" -> (digits.find(label)?.value?.toIntOrNull() ?: id.toIntOrNull())?.let { months[it] = id }
            "duration", "c9" -> {
                val bounds = digits.findAll(label).map { it.value }.toList()
                CatalogDuration.entries.firstOrNull { option -> option != CatalogDuration.ALL &&
                    digits.findAll(option.label).map { it.value }.toList() == bounds }?.let { durations[it] = id }
            }
            else -> {
                if (tagKey(label) in tags) return
                tags[tagKey(label)] = key to id
                options.getOrPut(displayLabel(group).ifBlank { "主题" }) { mutableListOf() }.add(label)
            }
        }
    }

    fun checked() = apply { require(tags.isNotEmpty()) { "站源未返回可用标签，请检查登录状态或刷新重试" } }

    fun request(filters: CatalogFilters): SourceQuery {
        val chosen = filters.topics.map { requireNotNull(tags[tagKey(it)]) { "当前分区没有「$it」，请重新选择标签" } }
        val duration = durations[filters.duration]
        val month = months[filters.month]
        val local = CatalogFilters(month = if (month == null) filters.month else null,
            duration = if (duration == null) filters.duration else CatalogDuration.ALL,
            basic = if (type != null && filters.basic == ExtListFilter.LTX) filters.basic else ExtListFilter.ALL)
        if (type != null) {
            val ids = chosen.map { it.second }.distinct().sorted().joinToString(",")
            val filter = listOf(type, "t", apiBasic[filters.basic].orEmpty(), ids,
                filters.year?.toString().orEmpty(), duration.orEmpty(), month.orEmpty()).joinToString(":")
            return SourceQuery("/api/v1/movies/tags", filter, local)
        }
        val params = chosen.groupBy({ it.first }, { it.second }).toSortedMap().map { (key, ids) ->
            key + "=" + ids.distinct().sorted().joinToString(",")
        }.toMutableList()
        duration?.let { params += "c9=$it" }
        webBasic[filters.basic]?.let { params += "c10=$it" }
        filters.year?.let { params += "c11=$it" }
        return SourceQuery(if (params.isEmpty()) path else path + "?" + params.joinToString("&"), "", local)
    }
}

internal fun parseWebDirectory(html: String, pageUrl: String): SourceDirectory {
    val base = pageUrl.toHttpUrl()
    val path = base.encodedPath.trimEnd('/')
    val result = SourceDirectory(path)
    for (block in Jsoup.parse(html, pageUrl).select("#tags .tag-category")) {
        val group = block.selectFirst("strong")?.text().orEmpty()
        for (tag in block.select(".tag_labels .tag")) {
            // 只提取静态地址，不执行脚本。目录默认勾选的 c10=1 不属于用户选择。
            val link = tag.attr("href").trim().ifBlank {
                val handler = tag.selectFirst("button[onclick]")?.attr("onclick").orEmpty().trim()
                goTo.matchEntire(handler)?.groupValues?.get(1).orEmpty()
            }
            val url = base.resolve(link) ?: continue
            if (url.scheme != base.scheme || url.host != base.host || url.port != base.port || url.encodedPath.trimEnd('/') != path) continue
            val key = url.queryParameterNames.singleOrNull { it == "c9" || groupKey.matches(it) } ?: continue
            val id = url.queryParameter(key) ?: continue
            result.add(group, key, tag.text(), id)
        }
    }
    return result.checked()
}

internal fun parseApiDirectory(json: String, type: String): SourceDirectory {
    val result = SourceDirectory("/api/v1/movies/tags", type)
    val groups = JSONObject(json).optJSONObject("data")?.optJSONArray("tags")
    for (index in 0 until (groups?.length() ?: 0)) {
        val group = groups?.optJSONObject(index) ?: continue
        val tags = group.optJSONArray("tags") ?: continue
        for (i in 0 until tags.length()) {
            val tag = tags.optJSONObject(i) ?: continue
            result.add(group.optString("category"), group.optString("category_id"), tag.optString("name"), tag.optString("id"))
        }
    }
    return result.checked()
}
