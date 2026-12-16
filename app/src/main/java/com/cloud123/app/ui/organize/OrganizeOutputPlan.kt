package com.cloud123.app.ui.organize

import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.core.OrganizeVariants
import com.cloud123.app.core.sanitizeMediaName
import com.cloud123.app.data.OrganizeCompanions
import com.cloud123.app.model.PanFile

/** 与执行共用归档路径，跨组重名只有在实际落到同一目录时才添加有证据的版本标签。 */
internal fun organizeMediaPath(item: OrganizeCandidate, config: OrganizePrefs.Config): String =
    if (item.isRoot) "id:${config.rootId}" else buildList {
        add("id:${config.rootId}")
        if (config.rootName !in ORGANIZE_CATEGORIES) add(sanitizeMediaName(organizeCategory(config, item)))
        if (config.collectionFolder && item.collectionName.isNotBlank()) add(sanitizeMediaName(item.collectionName))
        add(sanitizeMediaName(organizeFolderName(item, config)))
    }.joinToString("/")

internal fun applyOutputPlans(items: List<OrganizeCandidate>, config: OrganizePrefs.Config,
    videosInScope: List<PanFile> = emptyList()): List<OrganizeCandidate> {
    require(items.size <= 20_000) { "整理条目超过上限" }
    val planned = items.map { applyOutputNames(it, config) }.toMutableList()
    data class Ref(val group: Int, val kind: Int, val index: Int, val file: PanFile, val season: Int, val target: OrganizeVariants.Target)
    val refs = mutableListOf<Ref>()
    for ((group, item) in planned.withIndex()) {
        if (!item.selected || item.tmdbId <= 0) continue
        val mediaPath = organizeMediaPath(item, config)
        fun add(file: PanFile, kind: Int, index: Int, name: String, collision: String = name, season: Int = 0) {
            val parent = if (!config.archiveMode) "id:${file.parentId}" else mediaPath +
                (if (item.episodes.isNotEmpty() && config.seasonFolder) "/${sanitizeMediaName(organizeSeasonName(item, season, config))}" else "")
            refs += Ref(group, kind, index, file, season, OrganizeVariants.Target(file.name, name, collision, parent, item.year,
                special = item.episodes.isNotEmpty() && season == 0))
        }
        when {
            item.episodes.isNotEmpty() -> item.episodes.forEachIndexed { index, episode ->
                if (episode.selected) add(episode.file, 2, index, episode.outputTemplate, episode.proposed(item.title), episode.season)
            }
            item.file.isFolder && item.mediaType != "tv" -> item.innerVideos.forEachIndexed { index, file -> add(file, 1, index, item.innerOutputs.getOrNull(index).orEmpty()) }
            item.file.isFolder -> Unit
            else -> add(item.file, 0, 0, item.outputName)
        }
    }
    require(refs.size <= 20_000 && refs.map { it.file.id }.distinct().size == refs.size) { "整理计划包含重复来源或超过上限，请重新扫描" }
    val names = OrganizeVariants.resolve(refs.map { it.target })
    // Group updates avoid copying a large episode list once per row.
    for ((group, indices) in refs.indices.groupBy { refs[it].group }) {
        val item = planned[group]
        val byKind = indices.groupBy { refs[it].kind }
        val episodeNames = byKind[2].orEmpty().associate { refs[it].index to names[it] }
        val innerNames = byKind[1].orEmpty().associate { refs[it].index to names[it] }
        val episodes = item.episodes.mapIndexed { index, episode -> episodeNames[index]?.let { episode.copy(outputTemplate = it) } ?: episode }
        planned[group] = item.copy(
            outputName = byKind[0]?.singleOrNull()?.let { names[it] }
                ?: episodes.firstOrNull { it.file.id == item.file.id }?.proposed(item.title) ?: item.outputName,
            episodes = episodes,
            innerOutputs = item.innerOutputs.mapIndexed { index, name -> innerNames[index] ?: name },
            innerVideoOutput = innerNames[0] ?: item.innerVideoOutput,
        )
    }
    // Include all known videos, even unselected/unidentified ones, so a second same-basename
    // video cannot silently lose its subtitle to the selected container/variant.
    val videos = linkedMapOf<String, OrganizeCompanions.Video>()
    for (file in videosInScope) videos[file.id] = OrganizeCompanions.Video(file, file.name, selected = false)
    for (item in planned) {
        val files = if (item.episodes.isNotEmpty()) item.episodes.map { it.file }
            else if (item.file.isFolder) item.innerVideos else listOf(item.file)
        for (file in files) videos.putIfAbsent(file.id, OrganizeCompanions.Video(file, file.name, selected = false))
    }
    val ownerGroups = mutableMapOf<String, Int>()
    for (ref in refs) {
        val item = planned[ref.group]
        val name = when (ref.kind) { 2 -> item.episodes[ref.index].proposed(item.title); 1 -> item.innerOutputs[ref.index]; else -> item.outputName }
        videos[ref.file.id] = OrganizeCompanions.Video(ref.file, name, ref.season, selected = name.isNotBlank())
        ownerGroups[ref.file.id] = ref.group
    }
    val companions = planned.flatMap { it.companionFiles }.distinctBy { it.id }
    val targets = OrganizeCompanions.plan(videos.values.toList(), companions).groupBy { ownerGroups.getValue(it.videoId) }
    return planned.mapIndexed { group, item -> item.copy(companionTargets = targets[group].orEmpty()) }
}
