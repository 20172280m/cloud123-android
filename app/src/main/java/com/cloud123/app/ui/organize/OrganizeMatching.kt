package com.cloud123.app.ui.organize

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
    if (availableSeasons.isEmpty()) return score
    val regularTargets = targetSeasons.filter { it > 0 }
    if (regularTargets.isEmpty()) return score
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
