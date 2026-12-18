package com.cloud123.app.ui.organize

import com.cloud123.app.data.TmdbApi

/** Narrow TMDB seam so matching and type routing can be exercised without network access. */
internal interface OrganizeTmdbLookup {
    suspend fun search(query: String, year: String?, mediaType: String, language: String): List<TmdbApi.Match>
    suspend fun details(id: Int, mediaType: String): TmdbApi.Details
}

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
    return if (availableSeasons.isEmpty() || regularTargets.any { it !in availableSeasons }) {
        (score - 0.30).coerceAtLeast(0.0)
    } else score
}

/** Conservative auto-selection gate. Ambiguous or unverified results remain available for manual review. */
internal fun canAutoSelectOrganizeMatch(
    score: Double,
    runnerUpScore: Double?,
    expectedType: String?,
    resultType: String,
    queryYear: String,
    resultYear: String,
    primaryTitleExact: Boolean,
    seasonVerified: Boolean,
    detailsVerified: Boolean,
): Boolean {
    if (!detailsVerified || expectedType.isNullOrBlank() || expectedType != resultType || score < 0.72) return false
    if (runnerUpScore != null && score - runnerUpScore < 0.08) return false
    val yearConflict = queryYear.isNotBlank() && resultYear.isNotBlank() && queryYear != resultYear
    if (yearConflict && !seasonVerified) return false
    val yearVerified = queryYear.isNotBlank() && queryYear == resultYear
    if (!primaryTitleExact && !yearVerified && !seasonVerified) return false
    return true
}

internal fun isPrimaryOrganizeTitleExact(query: String, primaryTitles: List<String>): Boolean =
    query.isNotBlank() && primaryTitles.any { it.isNotBlank() && normalize(it) == normalize(query) }

internal fun isTrustedOrganizeDirectoryMatch(
    score: Double,
    primaryTitleExact: Boolean,
    detailsVerified: Boolean,
): Boolean = score >= 0.98 && primaryTitleExact && detailsVerified

internal fun <T, C, V> isOrganizePlanSnapshotCurrent(
    generationAtStart: Long,
    currentGeneration: Long,
    sourceItems: List<T>,
    currentItems: List<T>,
    sourceConfig: C,
    currentConfig: C,
    sourceVideos: List<V>,
    currentVideos: List<V>,
    plannedSize: Int,
): Boolean = generationAtStart == currentGeneration && sourceItems == currentItems &&
    sourceConfig == currentConfig && sourceVideos == currentVideos && plannedSize == currentItems.size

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

internal fun inheritEpisodeTitle(fileTitle: String, parentTitle: String): String =
    if (isEpisodeOnlyTitle(fileTitle) && parentTitle.isNotBlank() && !isWeakMediaDirectory(parentTitle)) parentTitle else fileTitle

internal fun isSafeBulkOrganizeCandidate(tmdbId: Int, mediaType: String, status: String): Boolean =
    tmdbId > 0 && mediaType in setOf("movie", "tv") && status in setOf(
        "已匹配", "已按 TMDB 命名", "手动修改", "手动修改（单文件）",
    )

internal fun splitOrganizeCandidateKey(sourceKey: String, fileId: String): String =
    "$sourceKey:split:$fileId"
