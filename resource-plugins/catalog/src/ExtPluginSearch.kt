package com.cloud123.app.data

import java.net.URI
import org.jsoup.Jsoup

internal val ExtSearchScope.isDirectory: Boolean
    get() = this in setOf(ExtSearchScope.MAKER, ExtSearchScope.DIRECTOR, ExtSearchScope.SERIES,
        ExtSearchScope.CODE, ExtSearchScope.LIST)

internal fun catalogScopes(html: Boolean) = buildList {
    add(ExtSearchScope.MAGNETS)
    add(ExtSearchScope.MOVIES)
    add(ExtSearchScope.ACTORS)
    if (html) addAll(ExtSearchScope.entries.filter { it.isDirectory })
    add(ExtSearchScope.DOWNLOAD)
    add(ExtSearchScope.SUBTITLED)
}

// 保留插件原有的查询、分页和自定义参数，只替换网页明确支持的分类和排序字段。
internal fun catalogSearchPath(template: String, scope: ExtSearchScope, sort: ExtCatalogSort): String {
    val type = when (scope) {
        ExtSearchScope.MOVIES -> "all"
        ExtSearchScope.ACTORS -> "actor"
        ExtSearchScope.MAGNETS -> "download"
        else -> scope.id
    }
    val order = if (sort == ExtCatalogSort.NEWEST) "1" else "0"
    val original = template.substringBefore('#')
    val path = original.substringBefore('?')
    val filterTemplate = "{scope}" in original
    if (!filterTemplate && !path.endsWith("/search") && !original.contains("?f=") && !original.contains("&f=")) return template
    val params = original.substringAfter('?', "").split('&').filter { it.isNotBlank() }.toMutableList()
    fun put(key: String, value: String) {
        val index = params.indexOfFirst { it.substringBefore('=') == key }
        if (index < 0) params.add("$key=$value") else params[index] = "$key=$value"
    }
    if (!filterTemplate) put("f", type)
    if (path.endsWith("/search") || params.any { it.startsWith("sb=") }) put("sb", order)
    return (path + "?" + params.joinToString("&")).replace("{scope}", type)
}

internal fun extractCatalogDirectories(html: String, pageUrl: String, scope: ExtSearchScope, page: Int): ExtCatalogPage {
    val section = when (scope) {
        ExtSearchScope.MAKER -> "makers"
        ExtSearchScope.DIRECTOR -> "directors"
        ExtSearchScope.SERIES -> "series"
        ExtSearchScope.CODE -> "video_codes"
        ExtSearchScope.LIST -> "lists"
        else -> error("此分类不属于实体搜索")
    }
    val doc = Jsoup.parse(html, pageUrl)
    val origin = URI(pageUrl)
    val rows = doc.select("a[href]").mapNotNull { link ->
        if (link.closest("header, footer, .navbar, .pagination, .tabs, .menu, .breadcrumb") != null) return@mapNotNull null
        val url = runCatching { origin.resolve(link.attr("href")) }.getOrNull() ?: return@mapNotNull null
        if (url.scheme != origin.scheme || url.rawAuthority != origin.rawAuthority) return@mapNotNull null
        val parts = url.path.trim('/').split('/')
        if (parts.size != 2 || parts.first() != section || parts.last() in setOf("censored", "uncensored", "western", "anime", "fc2")) return@mapNotNull null
        val name = link.attr("title").trim().ifBlank { link.selectFirst("strong, .title")?.text().orEmpty() }
            .ifBlank { link.text().trim() }.ifBlank { link.selectFirst("img")?.attr("alt").orEmpty() }
        if (name.isBlank()) return@mapNotNull null
        ExtCatalogCollection(scope.label, name.take(150), url.toString())
    }.distinctBy { it.url.substringBefore('?') }
    val more = doc.select("a[rel=next], a.pagination-next[href]").any { !it.hasClass("is-disabled") }
    return ExtCatalogPage(emptyList(), page, more, pageUrl, collections = rows)
}
