package com.cloud123.app.ui.resource

import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtPluginEndpoint

internal enum class ExtListFilter(val label: String, val filterKey: String = label) {
    ALL("全部"), PLAYABLE("可播放"), SUB_PLAYABLE("中字可播放"), LTX("LTX破解可播放"),
    DOWNLOAD("含磁链", "可下载"), SUB("含字幕", "中字"), SOLO("单体影片"), PICTURES("含预览图"), TRAILER("含预览视频");

    fun matches(item: ExtCatalogItem) = when (this) {
        ALL -> true
        PLAYABLE -> item.playable
        SUB_PLAYABLE -> item.playable && item.hasSub
        LTX -> item.playable && item.isLtx
        DOWNLOAD -> item.hasMagnet
        SUB -> item.hasSub
        SOLO -> item.solo
        PICTURES -> item.hasPictures || item.sampleUrls.any { it.isNotBlank() && it != item.coverUrl }
        TRAILER -> item.hasTrailer
    }
}

internal enum class CatalogDuration(val label: String, private val range: IntRange) {
    ALL("全部", IntRange.EMPTY), SHORT("45分钟以内", 1..44), MEDIUM("45-90分钟", 45..89),
    FEATURE("90-120分钟", 90..119), LONG("120分钟以上", 120..Int.MAX_VALUE);

    fun matches(minutes: Int?) = this == ALL || (minutes != null && minutes in range)
}

// 只折叠标签词表中的字形差异，不对片名做模糊匹配。低版本系统也使用同一份映射。
private val tagForms = (
    "亂乱亞亚來来侶侣倫伦傭佣儀仪優优兒儿內内兩两別别劇剧動动務务員员問问喪丧單单國国圍围場场婦妇媽妈嬌娇學学宮宫實实寫写導导師师強强從从恥耻惡恶愛爱懸悬戀恋戰战戲戏戶户換换" +
    "擇择擬拟擾扰攝摄數数時时曬晒書书會会條条業业樂乐標标橫横檢检歷历殘残沒没溫温漢汉濕湿濫滥為为無无燭烛爛烂獨独獵猎環环畫画異异當当癡痴監监眾众碼码禮礼種种稱称窺窥簽签糞粪" +
    "紀纪約约紋纹純纯紹绍組组絕绝給给絲丝綁绑經经綜综緊紧編编縛缚職职脫脱腳脚腸肠臉脸艷艳豔艳莖茎蕩荡藝艺藥药蘿萝處处蠟蜡蠻蛮裝装褲裤褻亵襪袜視视親亲觀观觸触訪访語语誼谊調调" +
    "講讲謝谢識识護护變变貓猫賦赋賽赛車车軌轨輔辅輕轻輪轮轉转連连進进運运過过選选醫医釘钉鉤钩錄录鏡镜門门陰阴陽阳隊队險险隸隶雙双電电韓韩頂顶頸颈題题顏颜類类飛飞飲饮飾饰養养馬马騎骑騷骚驚惊體体鴨鸭・·"
).chunked(2).associate { it[0] to it[1] }

internal fun tagKey(raw: String): String {
    val label = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFKC).lowercase()
    return buildString { label.forEach { append(tagForms[it] ?: it) } }
}

internal const val MAX_CATALOG_TAGS = 5
internal fun catalogFilterYears(current: Int) = (current downTo 2001).toList()
private val leadingYear = Regex("""(?<!\d)((?:19|20)\d\d)(?!\d)(?:[-/.年](\d{1,2})(?!\d))?""")
private val trailingYear = Regex("""^(\d{1,2})[/.-]\d{1,2}[/.-]\d{4}$""")

internal data class CatalogFilters(
    val basic: ExtListFilter = ExtListFilter.ALL,
    val year: Int? = null,
    val topics: Set<String> = emptySet(),
    val month: Int? = null,
    val duration: CatalogDuration = CatalogDuration.ALL,
) {
    val isEmpty: Boolean get() = basic == ExtListFilter.ALL && year == null && topics.isEmpty() && month == null && duration == CatalogDuration.ALL
    private val conditions: List<String> get() = buildList {
        if (basic != ExtListFilter.ALL) add(basic.label)
        if (year != null) add(year.toString() + "年" + (month?.let { "${it}月" }.orEmpty()))
        else if (month != null) add(month.toString() + "月")
        if (duration != CatalogDuration.ALL) add(duration.label)
    }
    val summary: String get() = (conditions + topics).joinToString(" · ")
    val shortSummary: String get() {
        val entries = conditions.toMutableList()
        if (topics.isNotEmpty()) entries += if (topics.size == 1) topics.first() else topics.size.toString() + "个标签"
        return if (entries.size > 3) entries.take(2).joinToString(" · ") + " 等" + entries.size + "项"
            else entries.joinToString(" · ")
    }

    fun matches(item: ExtCatalogItem): Boolean {
        if (!basic.matches(item) || !duration.matches(item.durationMinutes)) return false
        if (year != null || month != null) {
            val date = leadingYear.find(item.date) ?: return false
            if (year != null && date.groupValues[1].toIntOrNull() != year) return false
            if (month != null) {
                val found = date.groupValues[2].toIntOrNull()
                    ?: trailingYear.matchEntire(item.date)?.groupValues?.get(1)?.toIntOrNull()
                if (month != found) return false
            }
        }
        return topics.isEmpty() || item.matchesPluginTags(topics)
    }

    val toolbarLabel: String get() = when {
        isEmpty -> "筛选"
        topics.size == 2 && conditions.isEmpty() -> summary
        else -> shortSummary
    }

    // 分别判断每个维度。仅部分标签能映射时，整组留在本地做交集，避免漏选。
    fun plan(endpoint: ExtPluginEndpoint?): CatalogFilterPlan {
        if (endpoint == null) return CatalogFilterPlan(local = this)
        val key = if ("{filter}" in endpoint.path) {
            listOf(basic.filterKey, basic.label).firstOrNull { !endpoint.filterMap[it].isNullOrBlank() }
                ?: if (endpoint.filterMap.isEmpty() && basic in listOf(ExtListFilter.ALL, ExtListFilter.DOWNLOAD, ExtListFilter.SUB)) basic.filterKey else ""
        } else ""
        val remoteYear = year?.takeIf { "{year}" in endpoint.path }
        val remoteMonth = month?.takeIf { "{month}" in endpoint.path }
        val ids = if ("{tags}" in endpoint.path) topics.map { label ->
            fun Map<String, String>.lookup() = get(label) ?: entries.firstOrNull { tagKey(it.key) == tagKey(label) }?.value
            endpoint.tagMap.lookup() ?: endpoint.tagGroups.values.firstNotNullOfOrNull { it.lookup() }.orEmpty()
        } else emptyList()
        val tags = if (ids.all { it.isNotBlank() }) ids.joinToString(",") else ""
        val remoteDuration = if (duration != CatalogDuration.ALL && "{duration}" in endpoint.path)
            endpoint.durationMap[duration.label].orEmpty() else ""
        return CatalogFilterPlan(key, remoteYear?.toString().orEmpty(), remoteMonth?.toString().orEmpty(), tags,
            duration = remoteDuration,
            local = copy(basic = if (key.isBlank()) basic else ExtListFilter.ALL,
                duration = if (remoteDuration.isEmpty()) duration else CatalogDuration.ALL,
                year = if (remoteYear == null) year else null,
                month = if (remoteMonth == null) month else null,
                topics = if (tags.isEmpty()) topics else emptySet()))
    }
}

internal data class CatalogFilterPlan(
    val filterKey: String = "", val year: String = "", val month: String = "", val tags: String = "",
    val duration: String = "",
    val local: CatalogFilters,
)

internal fun catalogTagGroups(
    endpoint: ExtPluginEndpoint?, items: List<ExtCatalogItem>, selected: Set<String>,
    includeDefaults: Boolean = true,
): Map<String, List<String>> {
    val groups = linkedMapOf<String, MutableSet<String>>()
    fun group(label: String) = groups.getOrPut(label) { linkedSetOf() }
    group("主题")
    val known = endpoint?.tagGroups.orEmpty()
    if (includeDefaults) catalogTagDefaults.keys.forEach { group(it) }
    for ((name, options) in known) group(name).addAll(options.keys)
    val claimed = known.values.flatMap { it.keys }.toSet()
    val knownTags = if (includeDefaults) catalogTagDefaults.values.flatten().toSet() else emptySet()
    val more = buildSet {
        addAll(endpoint?.tagMap.orEmpty().keys)
        for (item in items) addAll(if (includeDefaults) item.tags else item.pluginTags())
        addAll(selected)
        remove("全部")
        removeAll(claimed)
        removeAll(knownTags)
    }
    group("主题").addAll(more)
    if (includeDefaults) for ((name, options) in catalogTagDefaults) group(name).addAll(options - claimed)
    return groups.mapValues { it.value.toList() }.filterValues { it.isNotEmpty() }
}
