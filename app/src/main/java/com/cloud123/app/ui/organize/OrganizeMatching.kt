package com.cloud123.app.ui.organize

import com.cloud123.app.data.TmdbApi

internal interface OrganizeTmdbLookup {
    suspend fun search(query: String, year: String?, mediaType: String, language: String): List<TmdbApi.Match>
    suspend fun details(id: Int, mediaType: String): TmdbApi.Details
}

internal const val ORGANIZE_AUTO_SELECT_THRESHOLD = 0.72
internal const val ORGANIZE_MATCH_SCORE_MARGIN = 0.08
internal const val ORGANIZE_DIRECTORY_TITLE_THRESHOLD = 0.98

internal fun isOrganizeScanGenerationCurrent(currentGeneration: Int, expectedGeneration: Int): Boolean =
    currentGeneration == expectedGeneration

internal fun isOrganizeManualReloadCurrent(
    currentScanGeneration: Int,
    expectedScanGeneration: Int,
    currentRequestId: Int?,
    expectedRequestId: Int,
): Boolean = currentScanGeneration == expectedScanGeneration && currentRequestId == expectedRequestId

private val ORGANIZE_NATURAL_NAME_PARTS = Regex("\\d+|\\D+")

internal fun compareOrganizeFileNamesNaturally(left: String, right: String): Int {
    val leftParts = ORGANIZE_NATURAL_NAME_PARTS.findAll(left).map { it.value }.toList()
    val rightParts = ORGANIZE_NATURAL_NAME_PARTS.findAll(right).map { it.value }.toList()
    for (index in 0 until minOf(leftParts.size, rightParts.size)) {
        val leftPart = leftParts[index]
        val rightPart = rightParts[index]
        val bothNumeric = leftPart.firstOrNull()?.isDigit() == true && rightPart.firstOrNull()?.isDigit() == true
        val compared = if (bothNumeric) {
            val normalizedLeft = leftPart.trimStart('0').ifEmpty { "0" }
            val normalizedRight = rightPart.trimStart('0').ifEmpty { "0" }
            normalizedLeft.length.compareTo(normalizedRight.length).takeIf { it != 0 }
                ?: normalizedLeft.compareTo(normalizedRight).takeIf { it != 0 }
                ?: leftPart.length.compareTo(rightPart.length)
        } else {
            leftPart.compareTo(rightPart, ignoreCase = true)
        }
        if (compared != 0) return compared
    }
    return leftParts.size.compareTo(rightParts.size)
}

internal fun mergeOrganizeRecognizedOrder(naturalOrder: List<String>, recognizedOrder: List<String>): List<String> {
    val recognizedIds = recognizedOrder.toSet()
    var nextRecognizedIndex = 0
    return naturalOrder.map { id ->
        if (id in recognizedIds && nextRecognizedIndex < recognizedOrder.size) {
            recognizedOrder[nextRecognizedIndex++]
        } else {
            id
        }
    }
}

internal fun shouldReloadManualFolderEpisodes(
    isFolder: Boolean,
    hasEpisodes: Boolean,
    seasonText: String,
    startText: String,
): Boolean = isFolder && !hasEpisodes && (seasonText.isNotBlank() || startText.isNotBlank())

internal fun organizeSearchTypes(expectedType: String?, preferredType: String? = null): List<String> =
    when (expectedType) {
        "movie", "tv" -> listOfNotNull(expectedType)
        else -> if (preferredType == "movie") listOf("movie", "tv") else listOf("tv", "movie")
    }

internal fun organizeMatchConfirmationReason(
    expectedType: String?,
    score: Double,
    exactTitleMatch: Boolean,
    queryYear: String,
    resultYear: String,
    secondScore: Double?,
    detailsAvailable: Boolean,
): String? = when {
    expectedType == null -> "类型待确认"
    !detailsAvailable -> "详情不可用"
    score < ORGANIZE_AUTO_SELECT_THRESHOLD -> "低置信度"
    queryYear.isNotBlank() && resultYear.isNotBlank() && queryYear != resultYear -> "年份冲突"
    !exactTitleMatch -> "非精确匹配"
    secondScore != null && score - secondScore < ORGANIZE_MATCH_SCORE_MARGIN -> "候选分差不足"
    else -> null
}

internal fun hasExactOrganizeTitleMatch(query: String, titles: List<String>): Boolean {
    val normalizedQuery = normalize(query)
    if (normalizedQuery.isEmpty()) return false
    return titles.any { title ->
        val normalizedTitle = normalize(title)
        normalizedTitle == normalizedQuery ||
            // 罗马字标题常带助词尾巴：文件名 Fumetsu no Anata，TMDB 别名
            // Fumetsu no Anata e。仅容忍末尾补 e，不把 Alien 与 Aliens 当作同名。
            normalizedTitle.length == normalizedQuery.length + 1 &&
            normalizedTitle.startsWith(normalizedQuery) && normalizedTitle.last() == 'e'
    }
}

internal fun isBulkOrganizeSelectionEligible(tmdbId: Int, needsConfirmation: Boolean, score: Double): Boolean =
    tmdbId > 0 && !needsConfirmation && score >= ORGANIZE_AUTO_SELECT_THRESHOLD

internal fun isLowConfidenceOrganizeMatch(tmdbId: Int, score: Double): Boolean =
    tmdbId > 0 && score > 0.0 && score < ORGANIZE_AUTO_SELECT_THRESHOLD

internal fun chooseValidatedExistingOrganizeType(
    scoredTypes: List<Pair<String, Double>>,
    expectedType: String?,
): String? {
    val candidates = if (expectedType == null) scoredTypes else scoredTypes.filter { it.first == expectedType }
    val ordered = candidates.sortedByDescending { it.second }
    val best = ordered.firstOrNull() ?: return null
    if (best.second < ORGANIZE_DIRECTORY_TITLE_THRESHOLD) return null
    val second = ordered.getOrNull(1)
    if (expectedType == null && second != null && best.second - second.second < ORGANIZE_MATCH_SCORE_MARGIN) return null
    return best.first
}

internal fun <T, C> organizeSnapshotMatches(
    currentItems: List<T>,
    snapshotItems: List<T>,
    currentConfig: C,
    snapshotConfig: C,
): Boolean = currentItems.size == snapshotItems.size &&
    currentItems.indices.all { currentItems[it] == snapshotItems[it] } &&
    currentConfig == snapshotConfig

internal fun inheritOrganizeTitle(
    title: String,
    year: String,
    parentTitle: String,
    parentYear: String,
): Pair<String, String> {
    return (if (isWeakOrganizeTitle(title)) parentTitle else title) to year.ifBlank { parentYear }
}

internal fun isWeakOrganizeTitle(title: String): Boolean {
    val normalizedTitle = normalize(title)
    return title.isBlank() || normalizedTitle.isNotEmpty() && normalizedTitle.all(Char::isDigit) ||
        title.isNotBlank() && isWeakMediaDirectory(title)
}

internal fun inferTvFromBareEpisodes(
    bareEpisodeCount: Int,
    hasTrustedTitleFolder: Boolean,
    forceMovie: Boolean,
): Boolean = !forceMovie && hasTrustedTitleFolder && bareEpisodeCount >= 2

/** Score every known TMDB title, including translations and aliases, with one shared rule. */
internal fun scoreOrganizeCandidate(
    query: String,
    queryYear: String,
    resultYear: String,
    requestedType: String?,
    resultType: String,
    titles: List<String>,
): Double = titles.asSequence()
    .filter(String::isNotBlank)
    .map { title -> similarity(query, title, "", queryYear, resultYear, requestedType, resultType) }
    .maxOrNull() ?: 0.0

/** Missing seasons are a strong warning. Specials (S00) do not participate in the season check. */
internal fun penalizeMissingTargetSeasons(
    score: Double,
    targetSeasons: Set<Int>,
    availableSeasons: Set<Int>,
): Double {
    val regularTargets = targetSeasons.filter { it > 0 }
    if (regularTargets.isEmpty()) return score
    if (availableSeasons.isEmpty()) return (score - 0.30).coerceAtLeast(0.0)
    return if (regularTargets.any { it !in availableSeasons }) (score - 0.30).coerceAtLeast(0.0) else score
}

internal fun organizeMediaGroupKey(parentId: String, fileId: String, title: String, year: String): String =
    if (title.isBlank() || isWeakMediaDirectory(title)) "$parentId|file:$fileId"
    else "$parentId|${normalize(title)}|${year.trim()}"

internal fun <T> groupOrganizeMediaFiles(
    files: List<T>,
    parentId: (T) -> String,
    fileId: (T) -> String,
    title: (T) -> String,
    year: (T) -> String,
): List<List<T>> = files.groupBy { file ->
    organizeMediaGroupKey(parentId(file), fileId(file), title(file), year(file))
}.values.toList()

internal fun hasTvEpisodeMajority(videoCount: Int, explicitEpisodeCount: Int): Boolean =
    videoCount > 0 && explicitEpisodeCount * 2 >= videoCount
