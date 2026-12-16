package com.cloud123.app.data

import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.Locale

internal object OrganizeScanPolicy {
    private val videos = setOf("mkv", "mk3d", "mp4", "m4v", "avi", "mov", "qt", "rmvb", "rm", "wmv", "asf", "flv", "f4v", "webm", "mpeg", "mpg", "mpe", "m2v", "ts", "m2ts", "mts", "m2t", "tp", "trp", "rec", "3gp", "3g2", "ogv", "vob", "divx", "mxf", "wtv")
    fun video(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in videos
    fun excluded(name: String, ancestors: List<String>, config: OrganizePrefs.Config): Boolean =
        (ancestors + name).any { part -> config.excludeWords.any { it.isNotBlank() && part.contains(it.trim(), true) } }
    fun sample(name: String, ancestors: List<String>): Boolean = video(name) &&
        (ancestors + name).any { it.lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).any { token -> token == "sample" || token == "samples" } }
    fun dropped(file: PanFile, config: OrganizePrefs.Config): Boolean = !file.isFolder && !video(file.name) &&
        file.name.substringAfterLast('.', "").let { ext -> ext.isNotEmpty() && config.dropSuffixes.any { ext.equals(it.trim().trimStart('.'), true) } }
}

/** 只读预扫描：所有目录完整读取后才能展示清理清单，不在扫描阶段更改云端内容。 */
internal object OrganizeExtras {
    data class Snapshot(val companions: Map<String, List<PanFile>> = emptyMap(), val discarded: List<PanFile> = emptyList(), val skipped: Int = 0, val videos: List<PanFile> = emptyList())
    suspend fun scan(roots: List<PanFile>, config: OrganizePrefs.Config, list: suspend (String) -> List<PanFile>): Snapshot {
        val seen = mutableSetOf<String>()
        val output = mutableMapOf<String, MutableList<PanFile>>()
        val discarded = mutableListOf<PanFile>()
        val loose = mutableListOf<PanFile>()
        val videos = mutableListOf<PanFile>()
        var skipped = 0; var directories = 0
        suspend fun visit(file: PanFile, owners: List<String>, names: List<String>, depth: Int) {
            currentCoroutineContext().ensureActive()
            require(depth <= 32 && seen.size < 20_000 && seen.add(file.id)) { "整理预扫描超过数量/层级上限或存在重叠目录，请分批选择" }
            if (file.trashed || file.name.startsWith('.') || OrganizeScanPolicy.excluded(file.name, names, config) || OrganizeScanPolicy.sample(file.name, names)) { skipped++; return }
            if (file.isFolder) {
                require(!file.isSystem && ++directories <= 10_000) { "整理包含系统目录或目录数量超过上限" }
                for (child in list(file.id)) {
                    require(child.parentId == file.id) { "整理目录返回不属于当前父目录的文件，未完成扫描" }
                    visit(child, owners + file.id, names + file.name, depth + 1)
                }
            } else if (OrganizeScanPolicy.dropped(file, config)) discarded += file
            else if (OrganizeScanPolicy.video(file.name)) videos += file
            else {
                for (owner in owners) output.getOrPut(owner) { mutableListOf() }.add(file)
                if (depth == 0) loose += file
            }
        }
        for (root in roots) visit(root, emptyList(), emptyList(), 0)
        // 散落文件只关联本次实际扫描/选择到的旁挂，不枚举用户未选择的其他目录。
        val looseByParent = loose.groupBy { it.parentId }
        for (root in roots.filter { !it.isFolder && OrganizeScanPolicy.video(it.name) }) {
            output.getOrPut(root.id) { mutableListOf() }.addAll(looseByParent[root.parentId].orEmpty())
        }
        return Snapshot(output.mapValues { it.value.toList() }, discarded, skipped, videos)
    }
}

/** 附属文件只跟随唯一的同目录视频；同basename多容器或不明后缀不猜配。 */
internal object OrganizeCompanions {
    data class Video(val file: PanFile, val targetName: String, val season: Int = 0, val selected: Boolean = true)
    data class Target(val file: PanFile, val videoId: String, val targetName: String, val season: Int)
    private val extensions = setOf("srt", "ass", "ssa", "smi", "vtt", "sub", "idx", "sup", "lrc", "nfo", "jpg", "jpeg", "png", "webp")
    private val qualifiers = setOf("zh", "zhs", "zht", "chs", "cht", "chi", "zho", "zh-cn", "zh-tw", "zh-hans", "zh-hant", "en", "eng", "ja", "jpn", "ko", "kor", "fr", "fra", "de", "deu", "es", "spa", "ru", "rus", "forced", "sdh", "cc", "default", "简体", "繁体", "中字", "双语")
    private fun base(name: String) = name.substringBeforeLast('.', name)
    fun plan(videos: List<Video>, files: List<PanFile>): List<Target> {
        require(videos.size <= 20_000 && files.size <= 20_000)
        require(videos.map { it.file.id }.distinct().size == videos.size && files.map { it.id }.distinct().size == files.size) { "附属文件计划含重复来源，请重新扫描" }
        val byParent = videos.groupBy { it.file.parentId }.mapValues { (_, group) -> group.groupBy { base(it.file.name).lowercase(Locale.ROOT) } }
        return files.mapNotNull { file ->
            if (file.isFolder || file.name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in extensions) return@mapNotNull null
            val index = byParent[file.parentId] ?: return@mapNotNull null
            var end = file.name.lastIndexOf('.')
            while (end > 0) {
                val owners = index[file.name.substring(0, end).lowercase(Locale.ROOT)]
                if (owners != null) {
                    if (owners.size != 1) return@mapNotNull null
                    val suffix = file.name.substring(end)
                    val tags = suffix.drop(1).split('.').dropLast(1)
                    if (tags.any { it.lowercase(Locale.ROOT) !in qualifiers }) return@mapNotNull null
                    val video = owners.single()
                    if (!video.selected) return@mapNotNull null
                    return@mapNotNull Target(file, video.file.id, base(video.targetName) + suffix, video.season)
                }
                end = file.name.lastIndexOf('.', end - 1)
            }
            null
        }
    }
}
