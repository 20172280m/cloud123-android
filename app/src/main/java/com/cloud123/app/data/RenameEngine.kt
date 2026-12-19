package com.cloud123.app.data

import android.icu.text.Transliterator
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 批量重命名规则类型：前 14 项对齐常见规则列表顺序，后 3 项为扩展整理规则。 */
enum class RenameRuleType(val label: String, val hint: String) {
    SETNAME("修改名称/添加序号", "统一改名，或追加递增序号"),
    REPLACE("查找替换", "常规/正则查找，支持作用范围与大小写"),
    SEPARATOR("添加分隔符", "在指定位置插入分隔符"),
    ADD("添加字符", "在指定位置插入文本"),
    DELETE("删除字符", "按八类字符或区间删除"),
    MOVE("移动字符", "把第 N 位字符移到第 M 位"),
    CASE("大小写转换", "小写 / 大写 / 词首大写 / 首字母大写"),
    CHSC("繁简体转换", "简转繁、繁转简"),
    IMAGE_META("添加图像参数", "按分辨率、拍摄日期、相机或 ISO 等命名"),
    AUDIO_META("添加音频参数", "按歌手、歌名、专辑、音轨号等标签命名"),
    MEDIA_META("提取媒体信息", "读取视频/音频/图像分辨率、编码、HDR、帧率、声道等实际参数命名"),
    WIDTH("全角半角转换", "全角转半角、半角转全角"),
    FOLDER("添加文件夹名", "把当前或上级目录名加到名称前后"),
    DATETIME("添加日期&时间", "按创建/修改/当前时间拼接"),
    CSV("基于 CSV 文件重命名", "导入 CSV 映射表批量匹配改名"),
    STRIP_AFFIX("去除共同前后缀", "按整批公共前后缀裁剪"),
    SPACE("空格整理", "去首尾 / 压缩 / 删除全部空格"),
    STRIP_RELEASE_GROUP("去除发布组", "去掉末尾 [组名] 或 -组名"),
}

@Serializable
data class RenameRule(
    val type: RenameRuleType,
    var enabled: Boolean = true,
    var findMode: String = "normal",
    var find: String = "",
    var replaceWith: String = "",
    var caseSensitive: Boolean = false,
    var firstOnly: Boolean = false,
    var replaceScope: String = "name",
    var replaceIncludeFiles: Boolean = true,
    var replaceIncludeFolders: Boolean = true,
    var textCase: String = "",
    var newName: String = "",
    var seqTarget: String = "new",
    var position: String = if (type in setOf(RenameRuleType.SETNAME, RenameRuleType.IMAGE_META, RenameRuleType.AUDIO_META, RenameRuleType.MEDIA_META)) "suffix" else "prefix",
    var start: Int = 1,
    var digits: Int = 2,
    var separator: String = when (type) {
        RenameRuleType.IMAGE_META -> "_"
        RenameRuleType.AUDIO_META -> " - "
        RenameRuleType.MEDIA_META -> "."
        else -> ""
    },
    var at: Int = 1,
    var text: String = "",
    var delLetters: Boolean = false,
    var delDigits: Boolean = false,
    var delSpecial: Boolean = false,
    var delNumbering: Boolean = false,
    var delPunct: Boolean = false,
    var delUnits: Boolean = false,
    var delArrows: Boolean = false,
    var delDrawing: Boolean = false,
    var delRange: Boolean = false,
    var delFrom: Int = 1,
    var delFromDir: String = "ltr",
    var delTo: Int = 1,
    var delToDir: String = "ltr",
    var caseMode: String = "lower",
    var chscMode: String = "t2s",
    var widthMode: String = "full2halfEn",
    var spaceMode: String = "trim",
    var dateSource: String = "created",
    var dateParts: MutableList<String> = mutableListOf("name"),
    var folderLevel: String = "parent",
    var moveStart: Int = 1,
    var moveTo: Int = 1,
    var stripPrefix: Boolean = true,
    var stripSuffix: Boolean = true,
    var syncCompanions: Boolean = false,
    var metaParts: MutableList<String> = when (type) {
        RenameRuleType.AUDIO_META -> mutableListOf("artist", "title")
        RenameRuleType.MEDIA_META -> mutableListOf("resolutionTag", "videoCodec", "hdr")
        else -> mutableListOf("resolution")
    },
    var metaMode: String = if (type == RenameRuleType.AUDIO_META) "replace" else "append",
    var csvRawText: String = "",
    var csvLabel: String = "",
    var csvMatchBy: String = "stem",
    var csvSkipHeader: Boolean = true,
    var csvOldCol: Int = 0,
    var csvNewCol: Int = 1,
)

fun RenameRule.deepCopy(): RenameRule = copy(
    dateParts = dateParts.toMutableList(),
    metaParts = metaParts.toMutableList(),
)

data class RenameFileMeta(
    val image: MediaMeta? = null,
    val audio: AudioTags? = null,
    val audioMeta: MediaMeta? = null,
    val media: MediaMeta? = null,
)

data class RenameItem(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val createdAt: Long,
    val modifiedAt: Long,
    val parentId: String = "",
)

data class RenamePreview(val id: String, val oldName: String, val newName: String) {
    val changed: Boolean get() = oldName != newName
}

object RenameEngine {
    private val releaseGroups = setOf(
        "HDSpace", "HDChina", "CHDBits", "HDHome", "HDTime", "HDSky", "PTHome", "MTeam",
        "TTG", "FRDS", "ADWeb", "audie", "BtsTV", "CatE1", "DSNY", "EPiC", "FLUX",
        "GPW", "HDATmos", "HDo", "HDZone", "i18n", "JOM", "KeepHD", "LiEARS", "MAZX",
        "NGB", "OURBJ", "OurTV", "PuTao", "SbZo", "SkNY", "TJUPT", "ToonsHub", "U2",
        "WiLDCAT", "Xeton", "YingHuaTuan", "Zhuque", "1024", "52HD", "BeiTai",
    )

    /** 依次应用规则，返回逐项预览；不改动服务端。 */
    fun plan(
        items: List<RenameItem>,
        rules: List<RenameRule>,
        keepExtension: Boolean,
        folderName: String,
        parentFolderName: String,
        metadata: Map<String, RenameFileMeta> = emptyMap(),
        checkActive: () -> Unit = {},
    ): List<RenamePreview> {
        if (items.isEmpty()) return emptyList()
        checkActive()
        require(items.all { it.name.length <= 4096 }) { "原文件名超过预览上限" }
        require(items.size <= 20_000 && rules.size <= 1000) { "重命名条目或规则超过上限" }
        val stems = items.map { if (keepExtension) split(it).first else it.name }.toMutableList()
        val extensions = items.map { if (keepExtension) split(it).second else "" }.toMutableList()
        for (rule in rules) {
            checkActive()
            if (!rule.enabled) continue
            require(listOf(rule.find, rule.replaceWith, rule.newName, rule.separator, rule.text, rule.csvLabel).all { it.length <= 4096 }) { "重命名规则文本过长" }
            if (rule.type == RenameRuleType.STRIP_AFFIX) {
                val current = items.mapIndexed { i, item -> item.copy(name = if (extensions[i].isEmpty()) stems[i] else "${stems[i]}.${extensions[i]}") }
                val outputs = RenameAffixes.apply(items, current.map { it.name }, rule, checkActive)
                outputs.forEachIndexed { i, name ->
                    val parts = if (keepExtension) split(items[i].copy(name = name)) else name to ""
                    stems[i] = parts.first; extensions[i] = parts.second
                }
                continue
            }
            val csvLookup = if (rule.type == RenameRuleType.CSV) CsvRenameParser.buildLookup(rule.csvRawText, rule) else null
            for (index in items.indices) {
                checkActive()
                if (rule.type == RenameRuleType.REPLACE) {
                    if (items[index].isFolder && !rule.replaceIncludeFolders) continue
                    if (!items[index].isFolder && !rule.replaceIncludeFiles) continue
                }
                if (rule.type == RenameRuleType.REPLACE) {
                    if (items[index].isFolder && rule.replaceScope == "extension") continue
                    val parts = if (!keepExtension && rule.replaceScope == "extension") split(items[index].copy(name = stems[index])) else stems[index] to extensions[index]
                    val updated = applyReplace(parts.first, parts.second, if (!keepExtension && rule.replaceScope != "extension") rule.copy(replaceScope = "full") else rule, fullAsStem = items[index].isFolder || !keepExtension)
                    if (items[index].isFolder) { stems[index] = updated.first + if (updated.second.isEmpty()) "" else ".${updated.second}" }
                    else if (keepExtension) { stems[index] = updated.first; extensions[index] = updated.second }
                    else stems[index] = updated.first + if (updated.second.isEmpty()) "" else ".${updated.second}"
                } else {
                    stems[index] = applyRule(
                        stems[index],
                        extensions[index],
                        index,
                        rule,
                        items[index],
                        folderName,
                        parentFolderName,
                        metadata[items[index].id],
                        csvLookup,
                        keepExtension,
                    )
                }
                require(stems[index].length <= 4096 && extensions[index].length <= 4096) { "规则生成的名称超过预览上限" }
            }
        }
        return items.mapIndexed { index, item ->
            val stem = stems[index].trim()
            val name = when {
                item.isFolder -> stem
                keepExtension && extensions[index].isNotEmpty() -> "$stem.${extensions[index]}"
                else -> stem
            }
            RenamePreview(item.id, item.name, name)
        }
    }

    private fun split(item: RenameItem): Pair<String, String> {
        if (item.isFolder) return item.name to ""
        val dot = item.name.lastIndexOf('.')
        if (dot <= 0 || dot == item.name.lastIndex) return item.name to ""
        return item.name.substring(0, dot) to item.name.substring(dot + 1)
    }

    private fun applyRule(
        stem: String,
        extension: String,
        index: Int,
        rule: RenameRule,
        item: RenameItem,
        folderName: String,
        parentFolderName: String,
        meta: RenameFileMeta?,
        csvLookup: CsvRenameParser.Lookup?,
        keepExtension: Boolean,
    ): String {
        return when (rule.type) {
            RenameRuleType.REPLACE -> applyReplace(stem, extension, rule).first
            RenameRuleType.FOLDER -> {
                val folder = (if (rule.folderLevel == "grandparent") parentFolderName else folderName).trim()
                if (folder.isEmpty()) stem
                else if (rule.position == "suffix") "$stem${rule.separator}$folder" else "$folder${rule.separator}$stem"
            }
            RenameRuleType.SETNAME -> {
                val seq = (rule.start.toLong() + index).toString().padStart(rule.digits.coerceIn(1, 5), '0')
                val base = if (rule.seqTarget == "existing") stem else rule.newName
                if (base.isEmpty()) seq else if (rule.position == "suffix") "$base${rule.separator}$seq" else "$seq${rule.separator}$base"
            }
            RenameRuleType.SEPARATOR -> insertAt(stem, rule.at, rule.separator)
            RenameRuleType.ADD -> insertAt(stem, rule.at, rule.text)
            RenameRuleType.DELETE -> deleteChars(stem, rule)
            RenameRuleType.MOVE -> moveChar(stem, rule.moveStart, rule.moveTo)
            RenameRuleType.CASE -> applyCase(stem, rule.caseMode)
            RenameRuleType.CHSC -> applyChsc(stem, rule.chscMode)
            RenameRuleType.WIDTH -> applyWidth(stem, rule.widthMode)
            RenameRuleType.DATETIME -> buildDate(stem, rule, item)
            RenameRuleType.IMAGE_META -> applyImageMeta(stem, rule, meta?.image)
            RenameRuleType.AUDIO_META -> applyAudioMeta(stem, rule, meta?.audio, meta?.audioMeta)
            RenameRuleType.MEDIA_META -> applyMediaMeta(stem, rule, meta?.media ?: meta?.image ?: meta?.audioMeta)
            RenameRuleType.CSV -> if (csvLookup == null) stem else CsvRenameParser.applyLookup(csvLookup, rule, item, stem, extension, index, keepExtension)
            RenameRuleType.SPACE -> when (rule.spaceMode) {
                "all" -> stem.replace(Regex("\\s"), "")
                "collapse" -> stem.replace(Regex("\\s+"), " ")
                else -> stem.trim()
            }
            RenameRuleType.STRIP_RELEASE_GROUP -> stripReleaseGroup(stem)
            else -> stem
        }
    }

    private fun joinMetaTokens(stem: String, tokens: List<String>, rule: RenameRule): String {
        val cleaned = tokens.map(::sanitizeMetaToken).filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return stem
        val payload = cleaned.joinToString(rule.separator)
        if (rule.metaMode == "replace") return payload
        return if (rule.position == "prefix") "$payload${rule.separator}$stem" else "$stem${rule.separator}$payload"
    }

    private fun applyImageMeta(stem: String, rule: RenameRule, image: MediaMeta?): String {
        if (image == null || image.kind != MediaMeta.Kind.IMAGE) return stem
        val dateCompact = image.capturedAt.take(10).replace("-", "")
        val timeCompact = image.capturedAt.drop(11).take(8).replace(":", "")
        val tokens = rule.metaParts.map { part ->
            when (part) {
                "resolution" -> if (image.width > 0 && image.height > 0) "${image.width}x${image.height}" else ""
                "width" -> if (image.width > 0) image.width.toString() else ""
                "height" -> if (image.height > 0) image.height.toString() else ""
                "capturedDate" -> dateCompact
                "capturedDateTime" -> if (dateCompact.isNotEmpty() && timeCompact.isNotEmpty()) "${dateCompact}_${timeCompact}" else dateCompact
                "camera" -> image.camera
                "lens" -> image.lens
                "focal" -> image.focalLength
                "aperture" -> image.aperture
                "exposure" -> image.exposure
                "iso" -> if (image.iso > 0) "ISO${image.iso}" else ""
                "format" -> image.container.uppercase(Locale.US)
                else -> ""
            }
        }
        return joinMetaTokens(stem, tokens, rule)
    }

    private fun applyAudioMeta(stem: String, rule: RenameRule, audio: AudioTags?, audioMeta: MediaMeta?): String {
        if (audio == null && audioMeta == null) return stem
        val tokens = rule.metaParts.map { part ->
            when (part) {
                "artist" -> audio?.artist.orEmpty()
                "title" -> audio?.title.orEmpty()
                "album" -> audio?.album.orEmpty()
                "albumArtist" -> audio?.albumArtist.orEmpty()
                "track" -> formatTrackNumber(audio?.track.orEmpty())
                "disc" -> formatTrackNumber(audio?.disc.orEmpty())
                "year" -> audio?.year.orEmpty()
                "genre" -> audio?.genre.orEmpty()
                "sampleRate" -> formatSampleRate(audioMeta?.sampleRate ?: 0)
                "codec" -> audioMeta?.audioCodec.orEmpty().uppercase(Locale.US)
                else -> ""
            }
        }
        return joinMetaTokens(stem, tokens, rule)
    }

    private fun applyMediaMeta(stem: String, rule: RenameRule, media: MediaMeta?): String {
        if (media == null) return stem
        val tokens = rule.metaParts.map { part ->
            when (part) {
                "resolutionTag" -> if (media.kind == MediaMeta.Kind.VIDEO) formatResolutionTag(media.width, media.height) else ""
                "resolution" -> if (media.width > 0 && media.height > 0) "${media.width}x${media.height}" else ""
                "videoCodec" -> media.videoCodec
                "hdr" -> media.hdr.takeUnless { it.equals("SDR", ignoreCase = true) }.orEmpty()
                "fps" -> formatFrameRate(media.frameRate)
                "audioCodec" -> formatAudioCodecOnly(media.audioCodec)
                "channels" -> formatChannels(media.channels, media.audioCodec)
                "sampleRate" -> formatSampleRate(media.sampleRate)
                "duration" -> formatMediaDuration(media.durationMs)
                "audioTracks" -> if (media.audioTracks > 0) "${media.audioTracks}音轨" else ""
                "subtitleTracks" -> if (media.subtitleTracks > 0) "${media.subtitleTracks}字幕" else ""
                "audioLang" -> formatTrackLanguages(media.tracks, subtitle = false)
                "subtitleLang" -> formatTrackLanguages(media.tracks, subtitle = true)
                "container" -> media.container.uppercase(Locale.US)
                "colorInfo" -> media.colorInfo.replace(Regex("\\s*·\\s*"), " ").trim()
                "capturedDate" -> media.capturedAt.take(10).replace("-", "")
                else -> ""
            }
        }
        return joinMetaTokens(stem, tokens, rule)
    }

    private fun formatResolutionTag(width: Int, height: Int): String {
        val longest = maxOf(width, height)
        if (longest <= 0) return ""
        return when {
            longest >= 7000 -> "4320p"
            longest >= 3000 -> "2160p"
            longest >= 2400 -> "1440p"
            longest >= 1800 -> "1080p"
            longest >= 1200 -> "720p"
            longest >= 900 -> "576p"
            longest >= 600 -> "480p"
            height > 0 -> "${height}p"
            else -> ""
        }
    }

    private fun formatFrameRate(fps: Float): String {
        if (fps <= 0f) return ""
        val text = String.format(Locale.US, "%.3f", fps).trimEnd('0').trimEnd('.')
        return if (text.isEmpty()) "" else "${text}fps"
    }

    private fun formatAudioCodecOnly(raw: String): String =
        raw.trim().replace(Regex("\\s+(1\\.0|2\\.0|4\\.0|5\\.1|7\\.1)$"), "")

    private fun formatChannels(channels: Int, audioCodec: String): String {
        val fromCount = when (channels) {
            1 -> "1.0"
            2 -> "2.0"
            4 -> "4.0"
            6 -> "5.1"
            8 -> "7.1"
            in 1..Int.MAX_VALUE -> "${channels}ch"
            else -> ""
        }
        if (fromCount.isNotEmpty()) return fromCount
        return Regex("\\s(1\\.0|2\\.0|4\\.0|5\\.1|7\\.1)$").find(audioCodec.trim())?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun formatMediaDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1000L
        if (totalSeconds <= 0L) return ""
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L -> String.format(Locale.US, "%dh%02dm", hours, minutes)
            minutes > 0L -> String.format(Locale.US, "%dm%02ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    private fun formatTrackLanguages(tracks: List<MediaTrack>, subtitle: Boolean): String =
        tracks.asSequence()
            .filter { it.subtitle == subtitle && it.language.isNotBlank() && it.language != "未标注" }
            .map { it.language.trim() }
            .distinct()
            .joinToString("+")

    private fun formatTrackNumber(raw: String): String {
        val head = raw.substringBefore('/').trim()
        if (head.isEmpty()) return ""
        return if (head.all { it.isDigit() } && head.length == 1) "0$head" else head
    }

    private fun formatSampleRate(hz: Int): String {
        if (hz <= 0) return ""
        return if (hz % 1000 == 0) "${hz / 1000}kHz" else String.format(Locale.US, "%.1fkHz", hz / 1000.0)
    }

    internal fun sanitizeMetaToken(raw: String): String =
        raw.trim()
            .replace("f/", "f", ignoreCase = true)
            .replace('/', '-')
            .replace('\\', '-')
            .replace(':', '-')
            .replace(Regex("[*?\"<>|\\p{Cntrl}]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun applyReplace(stem: String, extension: String, rule: RenameRule, fullAsStem: Boolean = false): Pair<String, String> {
        fun transform(text: String, hasFind: Boolean): String {
            var out = text
            if (hasFind && rule.find.isNotEmpty()) {
                out = if (rule.findMode == "regex") {
                    SafeRenameRegex.replace(text, rule.find, rule.replaceWith, rule.caseSensitive, rule.firstOnly)
                } else if (rule.firstOnly) {
                    text.replaceFirst(rule.find, rule.replaceWith, ignoreCase = !rule.caseSensitive)
                } else {
                    text.replace(rule.find, rule.replaceWith, ignoreCase = !rule.caseSensitive)
                }
            }
            return applyCase(out, rule.textCase)
        }
        return when (rule.replaceScope) {
            "extension" -> stem to transform(extension, true)
            "full" -> {
                val full = transform(if (extension.isEmpty()) stem else "$stem.$extension", true)
                val dot = full.lastIndexOf('.')
                if (fullAsStem || dot <= 0) full to "" else full.substring(0, dot) to full.substring(dot + 1)
            }
            else -> transform(stem, true) to extension
        }
    }

    private fun codepoints(text: String): MutableList<String> = text.codePoints().toArray().map { String(Character.toChars(it)) }.toMutableList()
    private fun insertAt(text: String, at: Int, insert: String): String {
        if (insert.isEmpty()) return text
        val chars = codepoints(text)
        chars.add((at.toLong() - 1).coerceIn(0, chars.size.toLong()).toInt(), insert)
        return chars.joinToString("")
    }

    private fun moveChar(text: String, from: Int, to: Int): String {
        val chars = codepoints(text)
        if (chars.isEmpty()) return text
        if (from.toLong() - 1 >= chars.size) return text
        val f = (from.toLong() - 1).coerceIn(0, chars.lastIndex.toLong()).toInt()
        val t = (to.toLong() - 1).coerceIn(0, chars.lastIndex.toLong()).toInt()
        val c = chars.removeAt(f); chars.add(t, c)
        return chars.joinToString("")
    }

    private fun applyCase(text: String, mode: String): String = when (mode) {
        "lower" -> text.lowercase(Locale.ROOT)
        "upper" -> text.uppercase(Locale.ROOT)
        "title" -> buildString {
            var capitalize = true
            text.forEach { c ->
                if (c.isLetterOrDigit()) {
                    append(if (capitalize) c.uppercaseChar() else c.lowercaseChar())
                    capitalize = false
                } else {
                    append(c)
                    capitalize = true
                }
            }
        }
        "first", "capitalized" -> if (text.isEmpty()) text else text.substring(0, 1).uppercase(Locale.ROOT) + text.substring(1)
        else -> text
    }

    private fun applyChsc(text: String, mode: String): String {
        // android.icu.text.Transliterator 自 API 29 才存在；低版本保持原文。
        if (android.os.Build.VERSION.SDK_INT < 29) return text
        val id = when (mode) {
            "s2tHk", "s2tTw", "s2t" -> "Hans-Hant"
            else -> "Hant-Hans"
        }
        return runCatching { Transliterator.getInstance(id).transliterate(text) }.getOrDefault(text)
    }

    private fun applyWidth(text: String, mode: String): String {
        val cjkHalf = mapOf('、' to ',', '。' to '.', '「' to '[', '」' to ']', '『' to '[', '』' to ']', '【' to '[', '】' to ']', '〈' to '<', '〉' to '>', '〔' to '[', '〕' to ']')
        val cjkFull = mapOf(',' to '，', '.' to '．', '(' to '（', ')' to '）', '[' to '［', ']' to '］', ':' to '：', ';' to '；', '?' to '？', '!' to '！')
        return text.map { c ->
            val enFull = c in 'Ａ'..'Ｚ' || c in 'ａ'..'ｚ' || c in '０'..'９'
            val enHalf = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9'
            when (mode) {
                "full2halfEn", "full2half" -> when { c == '　' -> ' '; enFull -> (c.code - 65248).toChar(); else -> c }
                "full2halfZh" -> when { c == '　' -> ' '; c.code in 65281..65374 && !enFull -> (c.code - 65248).toChar(); else -> cjkHalf[c] ?: c }
                "half2fullEn", "half2full" -> when { c == ' ' -> '　'; enHalf -> (c.code + 65248).toChar(); else -> c }
                "half2fullZh" -> cjkFull[c] ?: c
                else -> c
            }
        }.joinToString("")
    }

    private fun buildDate(stem: String, rule: RenameRule, item: RenameItem): String {
        val raw = when (rule.dateSource) {
            "now" -> System.currentTimeMillis()
            "modified" -> item.modifiedAt
            else -> item.createdAt
        }
        if (raw <= 0) return rule.dateParts.filter { it == "name" }.joinToString("") { stem }
        val date = Date(if (raw > 0) raw else 0L)
        val fmt = SimpleDateFormat("yyyy MM dd HH mm", Locale.US)
        val values = fmt.format(date).split(" ")
        val map = mapOf("year" to values[0], "month" to values[1], "day" to values[2], "hour" to values[3], "minute" to values[4])
        return buildString {
            rule.dateParts.forEach { part ->
                if (part == "name") append(stem) else append(map[part].orEmpty())
            }
        }
    }

    private fun deleteChars(text: String, rule: RenameRule): String {
        val filtered = codepoints(text).filter { char ->
            val c = char.codePointAt(0)
            when {
                rule.delLetters && (c in 65..90 || c in 97..122) -> false
                rule.delDigits && c in 48..57 -> false
                rule.delSpecial && char.length == 1 && char[0] in "@#$%^&*+=\\|~<>`" -> false
                rule.delPunct && char.length == 1 && char[0] in "-_.,:;!?/'\"()[]{}" -> false
                rule.delUnits && char.length == 1 && char[0] in "§©®°µ‰′″℃℉№™" -> false
                rule.delArrows && c in 0x2190..0x21ff -> false
                rule.delDrawing && c in 0x2500..0x259f -> false
                rule.delNumbering && (c in 0x2460..0x24ff || c in 0x2160..0x217f || c in 12881..12895 || c in 12977..12991) -> false
                else -> true
            }
        }.joinToString("")
        val found = if (rule.find.isEmpty()) filtered else if (rule.firstOnly) filtered.replaceFirst(rule.find, "") else filtered.replace(rule.find, "")
        if (!rule.delRange) return found
        val chars = codepoints(found)
        fun index(at: Int, direction: String): Int = (if (direction == "rtl") chars.size.toLong() - at.coerceAtLeast(1) else at.coerceAtLeast(1).toLong() - 1).coerceIn(0, chars.size.toLong()).toInt()
        val from = index(rule.delFrom, rule.delFromDir); val to = index(rule.delTo, rule.delToDir)
        if (from > to) return found
        return chars.filterIndexed { i, _ -> i !in from..to }.joinToString("")
    }

    private fun stripReleaseGroup(stem: String): String {
        val bracket = Regex("\\s*\\[([^\\]]{2,80})]\\s*$").find(stem)
        if (bracket != null) return stem.substring(0, bracket.range.first).trimEnd(' ', '.', '_', '-')
        val dash = stem.lastIndexOf('-')
        if (dash > 0) {
            val group = stem.substring(dash + 1).trim()
            if (group in releaseGroups || releaseGroups.any { it.equals(group, true) }) {
                return stem.substring(0, dash).trimEnd(' ', '.', '_', '-')
            }
        }
        return stem
    }

    fun validate(rule: RenameRule): String {
        if (rule.type == RenameRuleType.REPLACE && rule.findMode == "regex" && rule.find.isNotEmpty()) {
            runCatching { SafeRenameRegex.validate(rule.find) }.onFailure { return it.message ?: "正则表达式无效或不支持" }
        }
        if (rule.type == RenameRuleType.DELETE && rule.delRange && (rule.delFrom < 1 || rule.delTo < 1 || rule.delFromDir !in setOf("ltr", "rtl") || rule.delToDir !in setOf("ltr", "rtl"))) return "删除区间位置必须从 1 开始，方向无效"
        if (rule.type == RenameRuleType.SETNAME && (rule.start < 1 || rule.digits !in 1..5)) return "序号需从 1 开始，位数 1~5"
        if (rule.type == RenameRuleType.DATETIME && rule.dateParts.isEmpty()) return "至少保留一个名称组成"
        if (rule.type == RenameRuleType.MOVE && (rule.moveStart < 1 || rule.moveTo < 1)) return "移动位置必须从 1 开始"
        if ((rule.type == RenameRuleType.ADD || rule.type == RenameRuleType.SEPARATOR) && rule.at < 1) return "插入位置必须从 1 开始"
        if (rule.type == RenameRuleType.STRIP_AFFIX && !rule.stripPrefix && !rule.stripSuffix) return "至少选择去前缀或去后缀"
        if (rule.type in setOf(RenameRuleType.IMAGE_META, RenameRuleType.AUDIO_META, RenameRuleType.MEDIA_META) && rule.metaParts.isEmpty()) return "至少选择一项参数"
        if (rule.type == RenameRuleType.CSV) {
            if (rule.csvRawText.isBlank()) return "请先选择 CSV 文件"
            if (rule.csvRawText.length > CsvRenameParser.MAX_CSV_CHARS) return "CSV 文件过大，请控制在 512 KB 以内"
            runCatching { CsvRenameParser.parseRows(rule.csvRawText) }.onFailure { return it.message ?: "CSV 文件格式无效" }
        }
        return ""
    }
}
