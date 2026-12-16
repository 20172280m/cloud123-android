package com.cloud123.app.core

/**
 * 整理季策略纯逻辑（对齐鸿蒙 `organize/SeasonStrategy.ets` 与 `SeatAllocator.ets`）。
 *
 * 支持：
 * - 默认：不动季集；
 * - 单季顺序拆多季：文件集号当全作累计集数，按分季结构反查目标季集；
 * - 单季跳序拆多季：只按累计集数改季号，尽量保留原集号；撞号才顺延；
 * - 多季合并一季：按结构把 SxxEyy 换算成全作累计集数后并进目标季。
 *
 * 座位规则与鸿蒙一致：一段多集文件必须完整落在同一季内，跨季时整段后移，
 * 撞号顺延；旁挂字幕按原始 SxxEyy 继承主文件的目标季集。
 */
enum class SeasonStrategyKind(val label: String) {
    Default("默认策略：恢复识别季集"),
    SplitSequential("拆分：单季顺序拆多季"),
    SplitKeep("拆分：单季跳序拆多季（只改季号）"),
    Merge("合并：多季合并一季"),
}

data class SeasonCapacity(
    val season: Int,
    val count: Int,
    val name: String = "",
    val date: String = "",
)

data class SeasonStructure(
    val source: String,
    val sourceLabel: String,
    val seasons: List<SeasonCapacity>,
    val incomplete: Boolean = false,
    val name: String = "",
    val detail: String = "",
) {
    val usable: Boolean get() = seasons.any { it.season > 0 && it.count > 0 }
}

data class StrategyEpisode(
    val id: String,
    val season: Int,
    val episode: Int,
    val span: Int = 1,
    val name: String = "",
    /** 原始 SxxEyy 文本（如 S01E01），用于旁挂文件继承表。 */
    val originalText: String = "",
    /** 文件名里的播出日期（yyyy-MM-dd）；综艺按日期对集时用。 */
    val airDate: String = "",
)

data class StrategyAssignment(
    val season: Int,
    val episode: Int,
    val reason: String,
    /** 多集文件结束集；0 表示单集。 */
    val endEpisode: Int = 0,
)

data class StrategyPlan(
    val assignments: Map<String, StrategyAssignment>,
    val warnings: List<String> = emptyList(),
    /** 原始 SxxEyy → 策略目标；旁挂字幕/NFO 等非视频文件按此继承。 */
    val inherit: Map<String, StrategyAssignment> = emptyMap(),
)

/** 远端/用户输入都要有界，避免累计集数溢出或巨型 span 导致座位遍历失控。 */
private fun invalidStrategyInput(episodes: List<StrategyEpisode>, structure: SeasonStructure, target: Int = 0, start: Int = 0, seasonOffset: Int = 0, episodeOffset: Int = 0): String? {
    if (episodes.size > 20_000 || episodes.map { it.id }.toSet().size != episodes.size || episodes.any { it.id.isBlank() || it.season !in 0..100_000 || it.episode !in 0..1_000_000 || it.span !in 1..1000 }) return "季集输入含重复ID、无效编号或超过数量上限，未应用策略"
    if (structure.seasons.size > 1000 || structure.seasons.any { it.season !in 0..100_000 || it.count !in 0..100_000 } || structure.seasons.map { it.season }.toSet().size != structure.seasons.size || structure.seasons.sumOf { it.count.toLong() } > 100_000) return "分季数据无效或累计集数超过100000，未应用策略"
    if (target !in 0..100_000 || start !in 0..1_000_000 || seasonOffset !in -1_000_000..1_000_000 || episodeOffset !in -1_000_000..1_000_000 || episodes.sumOf { it.span.toLong() } > 100_000) return "季集偏移或累计跨度超过支持上限，未应用策略"
    return null
}

private data class Bound(val season: Int, val from: Int, val to: Int, val count: Int)

private fun boundsOf(structure: SeasonStructure): List<Bound> {
    val result = mutableListOf<Bound>()
    var total = 0
    structure.seasons.sortedBy { it.season }.forEach { capacity ->
        if (capacity.season > 0 && capacity.count > 0) {
            result += Bound(capacity.season, total + 1, total + capacity.count, capacity.count)
            total += capacity.count
        }
    }
    return result
}

private fun reasonOf(kind: SeasonStrategyKind) = "策略：${kind.label.removePrefix("默认策略（").removeSuffix("）")}"

private fun pad2(value: Int): String = value.toString().padStart(2, '0')

/** 真实分季结构座位：座位是累计绝对集号，一段区间不能跨季。 */
private class SeasonSeatAllocator(private val bounds: List<Bound>) {
    private val occupied = mutableSetOf<Int>()

    fun hasCollision(absolute: Int, span: Int): Boolean =
        (absolute until absolute + span).any { it in occupied }

    /** 精确入座：越界、跨季或已占用都返回 null。 */
    fun trySeat(absolute: Int, span: Int): StrategyAssignment? {
        val bound = bounds.firstOrNull { absolute in it.from..it.to } ?: return null
        if (absolute + span - 1 > bound.to || hasCollision(absolute, span)) return null
        (absolute until absolute + span).forEach { occupied += it }
        val episode = absolute - bound.from + 1
        return StrategyAssignment(bound.season, episode, "", if (span > 1) episode + span - 1 else 0)
    }

    /** 从 absolute 起找第一段整季可用的空位；当前季放不下时从下一季开头继续找。 */
    fun seatFrom(absolute: Int, span: Int): StrategyAssignment? {
        val requested = absolute.coerceAtLeast(1)
        for (bound in bounds) {
            if (bound.to < requested) continue
            var candidate = maxOf(requested, bound.from)
            while (candidate + span - 1 <= bound.to) {
                if (!hasCollision(candidate, span)) {
                    (candidate until candidate + span).forEach { occupied += it }
                    val episode = candidate - bound.from + 1
                    return StrategyAssignment(bound.season, episode, "", if (span > 1) episode + span - 1 else 0)
                }
                candidate += 1
            }
        }
        return null
    }

    /** 最后一季内从 1 起找空位；允许超出该季集数，调用方给溢出提示。 */
    fun overflowSeat(span: Int): StrategyAssignment {
        val bound = bounds.last()
        var candidate = 1
        while (hasCollision(bound.from + candidate - 1, span)) candidate += 1
        val absolute = bound.from + candidate - 1
        (absolute until absolute + span).forEach { occupied += it }
        return StrategyAssignment(bound.season, candidate, "", if (span > 1) candidate + span - 1 else 0)
    }
}

/** 单一目标季内的集号座位：只处理重复顺延，不限制季容量。 */
private class EpisodeSeatAllocator {
    private val occupied = mutableSetOf<Int>()

    fun trySeat(episode: Int, span: Int): Boolean {
        if (episode < 1 || hasCollision(episode, span)) return false
        mark(episode, span)
        return true
    }

    fun seatFrom(episode: Int, span: Int): Int {
        var start = episode.coerceAtLeast(1)
        while (hasCollision(start, span)) start += 1
        mark(start, span)
        return start
    }

    private fun hasCollision(episode: Int, span: Int): Boolean =
        (episode until episode + span).any { it in occupied }

    private fun mark(episode: Int, span: Int) {
        (episode until episode + span).forEach { occupied += it }
    }
}

fun planSeasonStrategy(
    kind: SeasonStrategyKind,
    episodes: List<StrategyEpisode>,
    structure: SeasonStructure,
    targetSeason: Int = 0,
    episodeStart: Int = 0,
    seasonOffset: Int = 0,
    episodeOffset: Int = 0,
): StrategyPlan {
    if (kind == SeasonStrategyKind.Default || episodes.isEmpty()) return StrategyPlan(emptyMap())
    invalidStrategyInput(episodes, structure, targetSeason, episodeStart, seasonOffset, episodeOffset)?.let { return StrategyPlan(emptyMap(), listOf(it)) }
    val bounds = boundsOf(structure)
    if (bounds.isEmpty()) {
        if (kind == SeasonStrategyKind.Merge) return manualEpisodePlan(episodes, targetSeason.takeIf { it > 0 }
            ?: episodes.map { it.season }.filter { it > 0 }.minOrNull() ?: 1, episodeStart.takeIf { it > 0 } ?: 1, seasonOffset, episodeOffset)
        return StrategyPlan(emptyMap(), listOf("未读取到真实分季数据，无法执行季策略"))
    }
    val items = episodes
        .filter { it.season != 0 || it.episode > 0 || it.airDate.isNotBlank() || parseEpisodeAirDate(it.name) != null }
        .sortedWith(compareBy({ it.season }, { if (it.episode > 0) it.episode else Int.MAX_VALUE }, { it.name }))
    if (items.isEmpty()) return StrategyPlan(emptyMap())

    val reason = reasonOf(kind)
    val warnings = mutableListOf<String>()
    if (kind == SeasonStrategyKind.Merge && episodeStart > 0) warnings += "已有真实分季结构，合并按累计集号保留位置；起始集号仅用于无分季数据的顺序合并"
    fun warnOnce(message: String) {
        if (message !in warnings) warnings += message
    }

    if (structure.incomplete) {
        warnOnce("分季数据里最新一期集数未知（可能连载中），策略只覆盖已知的集数")
    }

    val assignments = linkedMapOf<String, StrategyAssignment>()
    val total = bounds.last().to

    when (kind) {
        SeasonStrategyKind.SplitSequential -> {
            if (bounds.size == 1) {
                return StrategyPlan(
                    emptyMap(),
                    listOf(splitSingleWarning(structure, bounds.first())),
                )
            }
            val seats = SeasonSeatAllocator(bounds)
            var cursor = 0
            items.forEach { item ->
                val span = item.span.coerceAtLeast(1)
                val episode = item.episode.takeIf { it > 0 } ?: 0
                val own = if (item.season > 0) bounds.firstOrNull { it.season == item.season } else null
                if (episode > 0 && own != null && episode <= own.count) {
                    val absolute = own.from + episode - 1
                    val exact = seats.trySeat(absolute, span)
                    if (exact != null) {
                        assignments[item.id] = exact.copy(reason = reason)
                        cursor = maxOf(cursor, absolute + span - 1)
                        return@forEach
                    }
                    if (seats.hasCollision(absolute, span)) {
                        warnOnce("集号存在重复（S${pad2(item.season)}E${pad2(episode)}），重复文件已顺延编号，请核对结果")
                        val moved = seats.seatFrom(cursor + 1, span)
                        if (moved == null) {
                            warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                            assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                        } else {
                            assignments[item.id] = moved.copy(reason = reason)
                        }
                        cursor = maxOf(cursor, assignments.getValue(item.id).let { absoluteOf(it, bounds) + span - 1 })
                        return@forEach
                    }
                    val moved = seats.seatFrom(absolute, span)
                    if (moved == null) {
                        warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                        assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                    } else {
                        assignments[item.id] = moved.copy(reason = reason)
                    }
                    cursor = maxOf(cursor, assignments.getValue(item.id).let { absoluteOf(it, bounds) + span - 1 })
                    return@forEach
                }
                if (episode > 0 && episode <= total) {
                    val exact = seats.trySeat(episode, span)
                    if (exact != null) {
                        assignments[item.id] = exact.copy(reason = reason)
                        cursor = maxOf(cursor, episode + span - 1)
                        return@forEach
                    }
                    if (seats.hasCollision(episode, span)) {
                        warnOnce("集号存在重复（E${pad2(episode)}），重复文件已顺延编号，请核对结果")
                        val moved = seats.seatFrom(cursor + 1, span)
                        if (moved == null) {
                            warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                            assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                        } else {
                            assignments[item.id] = moved.copy(reason = reason)
                        }
                        cursor = maxOf(cursor, assignments.getValue(item.id).let { absoluteOf(it, bounds) + span - 1 })
                        return@forEach
                    }
                    val moved = seats.seatFrom(episode, span)
                    if (moved == null) {
                        warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                        assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                    } else {
                        assignments[item.id] = moved.copy(reason = reason)
                    }
                    cursor = maxOf(cursor, assignments.getValue(item.id).let { absoluteOf(it, bounds) + span - 1 })
                    return@forEach
                }
                if (episode > 0) {
                    warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                    assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                } else {
                    val moved = seats.seatFrom(cursor + 1, span)
                    if (moved == null) {
                        warnOnce("文件超出总集数（$total 集），超出部分已顺延到最后一季")
                        assignments[item.id] = seats.overflowSeat(span).copy(reason = reason)
                    } else {
                        assignments[item.id] = moved.copy(reason = reason)
                    }
                }
                cursor = maxOf(cursor, assignments.getValue(item.id).let { absoluteOf(it, bounds) + span - 1 })
            }
        }

        SeasonStrategyKind.SplitKeep -> {
            val seatsBySeason = mutableMapOf<Int, EpisodeSeatAllocator>()
            var beyond = 0
            var duplicated = false
            items.forEach { item ->
                val episode = item.episode.takeIf { it > 0 } ?: return@forEach
                val span = item.span.coerceAtLeast(1)
                val bound = bounds.firstOrNull { episode in it.from..it.to }
                if (bound == null) beyond += 1
                val season = bound?.season ?: bounds.last().season
                val seats = seatsBySeason.getOrPut(season) { EpisodeSeatAllocator() }
                var target = episode
                if (!seats.trySeat(target, span)) {
                    duplicated = true
                    target = seats.seatFrom(target + 1, span)
                }
                assignments[item.id] = StrategyAssignment(
                    season = season,
                    episode = target,
                    reason = reason,
                    endEpisode = if (span > 1) target + span - 1 else 0,
                )
            }
            if (beyond > 0) warnOnce("$beyond 个文件超出总集数（$total 集），已保留在最后一季")
            if (duplicated) warnOnce("集号存在重复，重复文件已顺延编号，请核对结果（文件可能不是绝对集数编号）")
            if (structure.source == "bangumi" || structure.source == "curetmdb") {
                warnOnce("该分季数据按期重新编号，跳序拆分只改季号不改集号，结果可能对不上；建议改用「单季顺序拆多季」")
            }
        }

        SeasonStrategyKind.Merge -> {
            val base = if (targetSeason > 0) targetSeason else bounds.first().season
            val seats = EpisodeSeatAllocator()
            var cursor = 0
            items.forEach { item ->
                val span = item.span.coerceAtLeast(1)
                val episode = item.episode.takeIf { it > 0 } ?: 0
                val own = if (item.season > 0) bounds.firstOrNull { it.season == item.season } else null
                var absolute: Int? = null
                if (episode > 0 && own != null && episode <= own.count) {
                    absolute = own.from + episode - 1
                } else if (episode > 0 && bounds.size == 1 && episode <= total) {
                    absolute = episode
                }
                if (absolute != null) {
                    if (seats.trySeat(absolute, span)) {
                        assignments[item.id] = StrategyAssignment(
                            base, absolute, reason, if (span > 1) absolute + span - 1 else 0,
                        )
                        cursor = maxOf(cursor, absolute + span - 1)
                    } else {
                        warnOnce("集号存在重复，重复文件已顺延编号，请核对结果")
                        val target = seats.seatFrom(cursor + 1, span)
                        assignments[item.id] = StrategyAssignment(
                            base, target, reason, if (span > 1) target + span - 1 else 0,
                        )
                        cursor = maxOf(cursor, target + span - 1)
                    }
                    return@forEach
                }
                if (episode > 0 && own != null) {
                    warnOnce("有文件的集号超出分季数据里对应期的集数，这些文件已按顺序排到已入座位置之后，请核对")
                } else if (episode > 0) {
                    warnOnce("有文件的季号不在分季数据里，已按顺序排到已入座位置之后，请核对")
                }
                val target = seats.seatFrom(cursor + 1, span)
                assignments[item.id] = StrategyAssignment(
                    base, target, reason, if (span > 1) target + span - 1 else 0,
                )
                cursor = maxOf(cursor, target + span - 1)
            }
        }

        SeasonStrategyKind.Default -> Unit
    }

    // 偏移在策略分配后统一生效；季号最低到 0（特别季），集号最低到 1。
    val shifted = assignments.mapValues { (_, value) ->
        value.copy(
            season = (value.season + seasonOffset).coerceAtLeast(0),
            episode = (value.episode + episodeOffset).coerceAtLeast(1),
            endEpisode = if (value.endEpisode > 0) (value.endEpisode + episodeOffset).coerceAtLeast(1) else 0,
        )
    }

    // 旁挂文件继承：原始 SxxEyy → 目标；多集文件逐集展开。
    val inherit = linkedMapOf<String, StrategyAssignment>()
    items.forEach { item ->
        val match = shifted[item.id] ?: return@forEach
        if (item.originalText.isNotBlank()) inherit[item.originalText.uppercase()] = match
        val start = item.episode
        val span = item.span.coerceAtLeast(1)
        if (start > 0 && span > 1) {
            for (offset in 0 until span) {
                inherit["S${pad2(item.season)}E${pad2(start + offset)}"] = match.copy(
                    episode = match.episode + offset,
                    endEpisode = 0,
                )
            }
        }
    }

    return StrategyPlan(shifted, warnings.distinct(), inherit)
}

private fun splitSingleWarning(structure: SeasonStructure, only: Bound): String =
    "${structure.sourceLabel}里该作品只有一季（S${only.season} 共 ${only.count} 集），无需拆分；" +
        "要把多季并成一季请改用「合并」"

private fun absoluteOf(assignment: StrategyAssignment, bounds: List<Bound>): Int {
    val bound = bounds.firstOrNull { it.season == assignment.season } ?: return 0
    return bound.from + assignment.episode - 1
}

/** 显式人工编号：多集文件消耗实际跨度，不能用文件下标造成相邻编号重叠。 */
fun manualEpisodePlan(episodes: List<StrategyEpisode>, targetSeason: Int, start: Int, seasonOffset: Int = 0, episodeOffset: Int = 0): StrategyPlan {
    invalidStrategyInput(episodes, SeasonStructure("manual", "手工编号", emptyList()), targetSeason, start, seasonOffset, episodeOffset)?.let { return StrategyPlan(emptyMap(), listOf(it)) }
    var cursor = start.coerceAtLeast(1)
    val assignments = linkedMapOf<String, StrategyAssignment>()
    for (item in episodes) {
        val season = ((if (targetSeason > 0) targetSeason else item.season) + seasonOffset).coerceAtLeast(0)
        val base = if (start > 0) cursor else item.episode.coerceAtLeast(1)
        val episode = (base + episodeOffset).coerceAtLeast(1)
        assignments[item.id] = StrategyAssignment(season, episode, "手工顺序编号", if (item.span > 1) episode + item.span - 1 else 0)
        if (start > 0) cursor += item.span
    }
    return StrategyPlan(assignments)
}

/** 方便 UI 直接构造 TMDB 官方季结构。 */
fun structureFromTmdb(
    seasons: List<com.cloud123.app.data.TmdbApi.Season>,
    title: String = "",
): SeasonStructure = SeasonStructure(
    source = "tmdb",
    sourceLabel = "TMDB 官方分季",
    name = title,
    detail = "TMDB 官方季集数据",
    seasons = seasons
        .filter { it.number > 0 && it.episodeCount > 0 }
        .sortedBy { it.number }
        .map { SeasonCapacity(it.number, it.episodeCount, it.name, it.airDate) },
)

private val AIR_DATE_PATTERNS = listOf(
    Regex("""(?<!\d)((?:19|20)\d{2})[.\-_/年](\d{1,2})[.\-_/月](\d{1,2})日?(?!\d)"""),
    Regex("""(?<!\d)((?:19|20)\d{2})(\d{2})(\d{2})(?!\d)"""),
)

/** 从文件名提取播出日期，返回 yyyy-MM-dd；识别不到返回 null。 */
fun parseEpisodeAirDate(raw: String): String? {
    AIR_DATE_PATTERNS.forEach { pattern ->
        val match = pattern.find(raw) ?: return@forEach
        val year = match.groupValues[1].toIntOrNull() ?: return@forEach
        val month = match.groupValues[2].toIntOrNull() ?: return@forEach
        val day = match.groupValues[3].toIntOrNull() ?: return@forEach
        if (month !in 1..12 || day !in 1..31) return@forEach
        val date = runCatching { java.time.LocalDate.of(year, month, day) }.getOrNull() ?: return@forEach
        return date.toString()
    }
    return null
}

data class NamedSeasonShift(val from: Int, val to: Int)

private val NAMED_SEASON_REGEX = Regex("""(?:第\s*)?([一二三四五六七八九十百零〇两0-9]+)\s*季""")

/** 「第N季」里的中文/阿拉伯数字；识别不了返回 null。 */
private fun seasonMarkerNumber(raw: String): Int? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    if (text.all(Char::isDigit)) return text.toIntOrNull()
    var total = 0
    var current = 0
    text.forEach { ch ->
        when (ch) {
            '一' -> current = 1
            '二', '两' -> current = 2
            '三' -> current = 3
            '四' -> current = 4
            '五' -> current = 5
            '六' -> current = 6
            '七' -> current = 7
            '八' -> current = 8
            '九' -> current = 9
            '零', '〇' -> current = 0
            '十' -> {
                total += (if (current == 0) 1 else current) * 10
                current = 0
            }
            '百' -> {
                total += (if (current == 0) 1 else current) * 100
                current = 0
            }
            else -> return null
        }
    }
    return (total + current).takeIf { it > 0 }
}

private fun namedSeasonMarkers(name: String): Set<Int> =
    NAMED_SEASON_REGEX.findAll(name).mapNotNull { seasonMarkerNumber(it.groupValues[1]) }.toSet()

/**
 * 命名季重映射五条件（对齐鸿蒙 `detectSeasonShift`）：
 * 全部显式季集文件共享唯一记号季、共享唯一「第N季」标记、标记≠记号、
 * TMDB 实际列出该季、文件名年份与该季首播年差 ≤1 至少命中一条。
 */
fun detectNamedSeasonShift(
    episodes: List<StrategyEpisode>,
    structure: SeasonStructure,
): NamedSeasonShift? {
    val explicit = episodes.filter { it.season > 0 && it.episode > 0 }
    if (explicit.isEmpty()) return null
    val tokenSeasons = explicit.map { it.season }.toSet()
    if (tokenSeasons.size != 1) return null
    val markers = explicit.flatMap { namedSeasonMarkers(it.name) }.toSet()
    if (markers.size != 1) return null
    val from = tokenSeasons.first()
    val to = markers.first()
    if (to <= 0 || to == from) return null
    val season = structure.seasons.firstOrNull { it.season == to } ?: return null
    val airYear = season.date.take(4).toIntOrNull()
    val years = explicit.mapNotNull {
        Regex("""(?<!\d)((?:19|20)\d{2})(?!\d)""").find(it.name)?.groupValues?.get(1)?.toIntOrNull()
    }
    if (airYear != null && years.isNotEmpty() && years.none { kotlin.math.abs(it - airYear) <= 1 }) {
        return null
    }
    return NamedSeasonShift(from, to)
}

/**
 * TMDB 校准：按官方分季清单把每个文件的季集“定底稿”。
 * 已带 SxxEyy 且在官方对应季范围内的文件保持原集号；超出范围 / 未识别季号的文件
 * 按当前顺序排到目标季的空位，并给出未匹配提示。它不改变策略，只重排季集。
 */
fun calibrateToStructure(
    episodes: List<StrategyEpisode>,
    structure: SeasonStructure,
    targetSeason: Int = 0,
    airDateEpisodes: Map<String, Pair<Int, Int>> = emptyMap(),
): StrategyPlan {
    if (episodes.isEmpty()) return StrategyPlan(emptyMap())
    invalidStrategyInput(episodes, structure, targetSeason)?.let { return StrategyPlan(emptyMap(), listOf(it)) }
    if (airDateEpisodes.size > 100_000 || airDateEpisodes.values.any { (season, episode) -> season !in 0..100_000 || episode !in 1..1_000_000 }) return StrategyPlan(emptyMap(), listOf("播出日期季集映射无效，未应用校准"))
    val bounds = boundsOf(structure)
    if (bounds.isEmpty()) {
        return StrategyPlan(emptyMap(), listOf("未读取到真实分季数据，无法执行 TMDB 校准"))
    }
    // 发布组按「年份季」编号时，文件名里的 SxxEyy 记号和「第N季」可能不是 TMDB 的绝对季。
    // 五条件全部通过才换算，避免把正常的 S01 误升到别的季。
    val namedShift = detectNamedSeasonShift(episodes, structure)
    val effective = if (namedShift == null) episodes else episodes.map { item ->
        val explicit = item.originalText.isNotBlank() ||
            Regex("""(?i)S\d{1,2}\s*E\d{1,3}""").containsMatchIn(item.name)
        if (explicit && item.season == namedShift.from && item.season > 0) {
            item.copy(season = namedShift.to)
        } else {
            item
        }
    }
    val items = effective
        .filter { it.season != 0 || it.episode > 0 || it.airDate.isNotBlank() || parseEpisodeAirDate(it.name) != null }
        .sortedWith(compareBy({ it.season }, { if (it.episode > 0) it.episode else Int.MAX_VALUE }, { it.name }))
    if (items.isEmpty()) return StrategyPlan(emptyMap())

    val seats = mutableMapOf<Int, EpisodeSeatAllocator>()
    val assignments = linkedMapOf<String, StrategyAssignment>()
    val warnings = mutableListOf<String>()
    if (namedShift != null) {
        warnings += "命名季重映射：S${namedShift.from} → S${namedShift.to}（依据「第${namedShift.to}季」与首播年）"
    }
    var unmatched = 0
    val defaultSeason = when {
        targetSeason > 0 -> targetSeason
        namedShift != null -> namedShift.to
        else -> bounds.first().season
    }
    var cursor = 1

    fun nextIn(season: Int, span: Int): Int {
        val allocator = seats.getOrPut(season) { EpisodeSeatAllocator() }
        val target = allocator.seatFrom(cursor, span)
        cursor = maxOf(cursor, target + span)
        return target
    }

    items.forEach { item ->
        val span = item.span.coerceAtLeast(1)
        val dated = (item.airDate.ifBlank { parseEpisodeAirDate(item.name) ?: "" })
            .let { airDateEpisodes[it] }
        if (dated != null && targetSeason <= 0) {
            val (datedSeason, datedEpisode) = dated
            val allocator = seats.getOrPut(datedSeason) { EpisodeSeatAllocator() }
            if (allocator.trySeat(datedEpisode, span)) {
                assignments[item.id] = StrategyAssignment(
                    datedSeason, datedEpisode, "TMDB 校准（播出日期）",
                    if (span > 1) datedEpisode + span - 1 else 0,
                )
                cursor = maxOf(cursor, datedEpisode + span)
                return@forEach
            }
            unmatched += 1
        }
        val bound = bounds.firstOrNull { it.season == item.season }
        val keep = bound != null && item.episode in 1..bound.count
        val isSpecial = item.season == 0
        val season = when {
            targetSeason > 0 -> targetSeason
            // 特典没有 TMDB S00 分季清单时也必须留在 S00，不能按默认季误升到正片季。
            isSpecial -> 0
            keep -> item.season
            bound != null -> item.season
            else -> defaultSeason
        }
        val allocator = seats.getOrPut(season) { EpisodeSeatAllocator() }
        var episode = if (keep && season == item.season) item.episode else 0
        if (episode > 0 && allocator.trySeat(episode, span)) {
            assignments[item.id] = StrategyAssignment(
                season, episode, "TMDB 校准", if (span > 1) episode + span - 1 else 0,
            )
            cursor = maxOf(cursor, episode + span)
            return@forEach
        }
        if (!keep || episode > 0) unmatched += 1
        episode = nextIn(season, span)
        assignments[item.id] = StrategyAssignment(
            season, episode, "TMDB 校准", if (span > 1) episode + span - 1 else 0,
        )
    }
    if (unmatched > 0) {
        warnings += "$unmatched 个文件未对上官方季集，已按顺序排入空位，请核对"
    }
    if (structure.incomplete) {
        warnings += "分季数据里最新一期集数未知（可能连载中），校准只覆盖已知集数"
    }

    val inherit = linkedMapOf<String, StrategyAssignment>()
    items.forEach { item ->
        val match = assignments[item.id] ?: return@forEach
        if (item.originalText.isNotBlank()) inherit[item.originalText.uppercase()] = match
        if (item.episode > 0 && item.span > 1) {
            for (offset in 0 until item.span) {
                inherit["S${pad2(item.season)}E${pad2(item.episode + offset)}"] = match.copy(
                    episode = match.episode + offset,
                    endEpisode = 0,
                )
            }
        }
    }
    return StrategyPlan(assignments, warnings, inherit)
}
