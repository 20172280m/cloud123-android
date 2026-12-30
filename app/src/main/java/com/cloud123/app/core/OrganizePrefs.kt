package com.cloud123.app.core

import android.content.Context
import com.cloud123.app.BuildConfig

/** 媒体整理配置：TMDB、命名与识别规则跨云盘共用；媒体库根目录按各云盘账号独立存储。 */
object OrganizePrefs {
    private const val PREFS = "cloud123_organize_prefs"
    private const val SHARED_PREFS = "cloud123_shared_organize_prefs"
    private const val KEY_SHARED_MIGRATED = "__shared_migrated"
    private const val KEY_API = "tmdb_api_key"
    private const val KEY_API_EXPLICIT = "tmdb_api_key_explicit"
    private const val KEY_TMDB_BASE = "tmdb_base_url"
    private const val KEY_ROOT_ID = "library_root_id"
    private const val KEY_ROOT_NAME = "library_root_name"
    private const val KEY_ARCHIVE = "archive_mode"
    private const val KEY_COLLECTION = "collection_folder"
    private const val KEY_SEASON = "season_folder"
    private const val KEY_EXCLUDE_WORDS = "clean_exclude_words"
    private const val KEY_DROP_SUFFIXES = "clean_drop_suffixes"
    private const val KEY_CLEANUP_SOURCE = "clean_cleanup_source"
    private const val KEY_WORD_RULES = "recognition_word_rules"
    private const val KEY_WORD_MODE = "recognition_word_mode"
    private const val KEY_SPECIAL_GROUPS = "recognition_special_groups"
    private const val KEY_SPECIAL_KINDS = "recognition_special_kinds"
    private const val KEY_FIXED_MAPPINGS = "recognition_fixed_mappings"
    private const val KEY_NAMING_RULES = "naming_rules"
    private const val KEY_CUSTOMIZATION = "naming_customization"
    private const val KEY_CATEGORY_RULES = "recognition_category_rules"
    private val ACCOUNT_KEYS = setOf(KEY_ROOT_ID, KEY_ROOT_NAME)

    data class Config(
        val apiKey: String,
        val rootId: String,
        val rootName: String,
        /** 整理时移动到媒体库分类目录；关闭时只原地改名。 */
        val archiveMode: Boolean = false,
        /** 命中 TMDB 合集时插入合集目录层。 */
        val collectionFolder: Boolean = false,
        /** 剧集按 Season N 分子目录。 */
        val seasonFolder: Boolean = true,
        /** 名字带这些词的文件/文件夹整个跳过。 */
        val excludeWords: List<String> = emptyList(),
        /** 这些后缀的小文件整理时移入回收站。 */
        val dropSuffixes: List<String> = DEFAULT_DROP_SUFFIXES,
        /** 搬空的源目录自动进回收站。 */
        val cleanupSourceFolders: Boolean = true,
        /** 识别词：`原词 => 新词` 替换；单独一个词表示屏蔽。 */
        val wordRules: List<String> = DEFAULT_WORD_RULES,
        /** 已有安装保留文本替换；新配置及鸿蒙导入显式标识规则语法。 */
        val wordRuleMode: String = RecognitionWords.HARMONY,
        /** 特殊发布组：`组名\u001F备注`，整词精确匹配。 */
        val specialGroups: List<String> = DEFAULT_SPECIAL_GROUPS,
        /** 特别篇关键词：`类型\u001F触发词\u001F触发词…`，一行一类。 */
        val specialKinds: List<String> = DEFAULT_SPECIAL_KINDS,
        /** 固定映射：`分组键\u001F分组名\u001F标准写法\u001F别名,别名…`，一行一条。 */
        val fixedMappings: List<String> = DEFAULT_FIXED_MAPPINGS,
        /** 命名规则：`规则类型\u001F字段\u001F字段…`，字段顺序即输出顺序。 */
        val namingRules: List<String> = DEFAULT_NAMING_RULES,
        val customizationText: String = "",
        /** 二级分类：`media\u001F分类名\u001F字段=值;字段=值`，最后一条无条件为兜底。 */
        val categoryRules: List<String> = DEFAULT_CATEGORY_RULES,
        /** TMDB 自定义替代源地址，空为官方域名。 */
        val tmdbBaseUrl: String = "",
    ) {
        val ready: Boolean get() = apiKey.isNotBlank() && rootId.isNotBlank()
        val rootLabel: String get() = when {
            rootId.isBlank() -> "未选择"
            rootId == "0" -> "我的云盘"
            else -> "我的云盘 / ${rootName.ifBlank { rootId }}"
        }
    }

    private fun sharedPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(SHARED_PREFS, Context.MODE_PRIVATE)

    private fun accountPrefs(context: Context, account: String) =
        AccountStorage.preferences(context, PREFS, account)

    private fun ensureSharedMigrated(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences) {
        if (shared.getBoolean(KEY_SHARED_MIGRATED, false)) return
        val legacy = scoped.all.filterKeys { it !in ACCOUNT_KEYS }
        if (legacy.isEmpty()) return
        val editor = shared.edit()
        for ((key, value) in legacy) {
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.mapNotNull { it as? String }.toSet())
            }
        }
        editor.putBoolean(KEY_SHARED_MIGRATED, true).commit()
    }

    fun load(context: Context, account: String = AccountStorage.namespace): Config =
        load(sharedPrefs(context), accountPrefs(context, account))

    internal fun load(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences): Config {
        ensureSharedMigrated(shared, scoped)
        val stored = shared.getString(KEY_API, "").orEmpty()
        // 老安装没有 explicit 标记：空值视为未配置，直接落到内置 Key；用户主动清空并保存后不再回填。
        val explicit = shared.getBoolean(KEY_API_EXPLICIT, false)
        val apiKey = if (!explicit && stored.isBlank()) BuildConfig.TMDB_API_KEY else stored
        val config = Config(
            apiKey = apiKey,
            rootId = scoped.getString(KEY_ROOT_ID, "").orEmpty(),
            rootName = scoped.getString(KEY_ROOT_NAME, "").orEmpty(),
            archiveMode = shared.getBoolean(KEY_ARCHIVE, false),
            collectionFolder = shared.getBoolean(KEY_COLLECTION, false),
            seasonFolder = shared.getBoolean(KEY_SEASON, true),
            excludeWords = splitList(shared.getString(KEY_EXCLUDE_WORDS, "")),
            dropSuffixes = shared.getString(KEY_DROP_SUFFIXES, null)?.let(::splitList) ?: DEFAULT_DROP_SUFFIXES,
            cleanupSourceFolders = shared.getBoolean(KEY_CLEANUP_SOURCE, true),
            wordRules = shared.getString(KEY_WORD_RULES, null)?.let(::splitList) ?: DEFAULT_WORD_RULES,
            wordRuleMode = shared.getString(KEY_WORD_MODE, null) ?: if (shared.contains(KEY_WORD_RULES)) RecognitionWords.LITERAL else RecognitionWords.HARMONY,
            specialGroups = shared.getString(KEY_SPECIAL_GROUPS, null)?.let(::splitList) ?: DEFAULT_SPECIAL_GROUPS,
            specialKinds = shared.getString(KEY_SPECIAL_KINDS, null)?.let(::splitList) ?: DEFAULT_SPECIAL_KINDS,
            fixedMappings = shared.getString(KEY_FIXED_MAPPINGS, null)?.let(::splitList) ?: DEFAULT_FIXED_MAPPINGS,
            namingRules = shared.getString(KEY_NAMING_RULES, null)?.let(::splitList) ?: DEFAULT_NAMING_RULES,
            customizationText = shared.getString(KEY_CUSTOMIZATION, "").orEmpty(),
            categoryRules = shared.getString(KEY_CATEGORY_RULES, null)?.let(::splitList) ?: DEFAULT_CATEGORY_RULES,
            tmdbBaseUrl = shared.getString(KEY_TMDB_BASE, "").orEmpty(),
        )
        com.cloud123.app.data.TmdbApi.customBase = config.tmdbBaseUrl
        return config
    }

    fun save(context: Context, config: Config, account: String = AccountStorage.namespace) =
        save(sharedPrefs(context), accountPrefs(context, account), config)

    internal fun save(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences, config: Config) {
        com.cloud123.app.data.TmdbApi.customBase = config.tmdbBaseUrl
        OrganizeNaming.validate(config.namingRules, config.customizationText)
        RecognitionWords.validate(config.wordRules, config.wordRuleMode)
        OrganizeCategories.validate(config.categoryRules)
        val savedRoot = scoped.edit()
            .putString(KEY_ROOT_ID, config.rootId)
            .putString(KEY_ROOT_NAME, config.rootName)
            .commit()
        check(savedRoot) { "媒体库目录设置保存失败，请检查设备存储" }
        val savedShared = shared.edit()
            .putBoolean(KEY_SHARED_MIGRATED, true)
            .putString(KEY_API, config.apiKey.trim())
            .putString(KEY_TMDB_BASE, config.tmdbBaseUrl.trim())
            .putBoolean(KEY_API_EXPLICIT, true)
            .putBoolean(KEY_ARCHIVE, config.archiveMode)
            .putBoolean(KEY_COLLECTION, config.collectionFolder)
            .putBoolean(KEY_SEASON, config.seasonFolder)
            .putString(KEY_EXCLUDE_WORDS, config.excludeWords.joinToString("\n"))
            .putString(KEY_DROP_SUFFIXES, config.dropSuffixes.joinToString("\n"))
            .putBoolean(KEY_CLEANUP_SOURCE, config.cleanupSourceFolders)
            .putString(KEY_WORD_RULES, config.wordRules.joinToString("\n"))
            .putString(KEY_WORD_MODE, config.wordRuleMode)
            .putString(KEY_SPECIAL_GROUPS, config.specialGroups.joinToString("\n"))
            .putString(KEY_SPECIAL_KINDS, config.specialKinds.joinToString("\n"))
            .putString(KEY_FIXED_MAPPINGS, config.fixedMappings.joinToString("\n"))
            .putString(KEY_NAMING_RULES, config.namingRules.joinToString("\n"))
            .putString(KEY_CUSTOMIZATION, config.customizationText)
            .putString(KEY_CATEGORY_RULES, config.categoryRules.joinToString("\n"))
            .commit()
        check(savedShared) { "整理设置保存失败，请检查设备存储" }
    }

    internal fun snapshot(context: Context, account: String, scopedOnly: Boolean = false): Map<String, Any?> =
        snapshot(sharedPrefs(context), accountPrefs(context, account), scopedOnly)

    internal fun snapshot(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        scopedOnly: Boolean = false,
    ): Map<String, Any?> {
        ensureSharedMigrated(shared, scoped)
        val merged = linkedMapOf<String, Any?>()
        if (!scopedOnly) {
            shared.all.forEach { (key, value) ->
                if (key != KEY_SHARED_MIGRATED) merged[key] = if (value is Set<*>) value.toSet() else value
            }
        }
        scoped.all.forEach { (key, value) ->
            if (key in ACCOUNT_KEYS) merged[key] = if (value is Set<*>) value.toSet() else value
        }
        return merged
    }

    internal fun restoreBackup(context: Context, values: Map<String, Any?>, account: String, scopedOnly: Boolean = false) =
        restoreBackup(sharedPrefs(context), accountPrefs(context, account), values, scopedOnly)

    internal fun restoreBackup(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        values: Map<String, Any?>,
        scopedOnly: Boolean = false,
    ) {
        val scopedEditor = scoped.edit().clear()
        val hasSharedValues = !scopedOnly && values.keys.any { it !in ACCOUNT_KEYS }
        val sharedEditor = if (!scopedOnly) shared.edit().clear() else null
        for ((key, value) in values) {
            val target = if (key in ACCOUNT_KEYS) scopedEditor else (sharedEditor ?: continue)
            when (value) {
                null -> target.remove(key)
                is String -> target.putString(key, value)
                is Boolean -> target.putBoolean(key, value)
                is Int -> target.putInt(key, value)
                is Long -> target.putLong(key, value)
                is Float -> target.putFloat(key, value)
                is Double -> target.putFloat(key, value.toFloat())
                is Set<*> -> target.putStringSet(key, value.map { it as String }.toSet())
                else -> error("不允许的备份数据类型")
            }
        }
        check(scopedEditor.commit()) { "写入 $PREFS 失败，请检查可用空间" }
        if (sharedEditor != null) {
            if (hasSharedValues) sharedEditor.putBoolean(KEY_SHARED_MIGRATED, true)
            check(sharedEditor.commit()) { "写入共享整理设置失败，请检查可用空间" }
            com.cloud123.app.data.TmdbApi.customBase = (values[KEY_TMDB_BASE] as? String).orEmpty()
        }
    }

    private fun splitList(raw: String?): List<String> =
        raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    val DEFAULT_DROP_SUFFIXES = listOf("ass", "srt", "ssa", "sub", "vtt", "nfo", "jpg", "jpeg", "png", "webp")

    val DEFAULT_SPECIAL_GROUPS = listOf(
        "Mo Cuishle\u001F含空格的默认发布组，必须整串匹配",
        "7³ACG@OurBits\u001F含上标字符与 @，普通分词会把 7 / ACG / OurBits 拆开",
    )

    val DEFAULT_SPECIAL_KINDS = listOf(
        specialKind("先导片", "先导", "导赏", "导览", "先行", "序篇", "序章", "预热", "尝鲜", "抢先", "抢鲜", "预告", "片花", "Trailer", "Teaser", "Preview", "Sneak Peek", "Promo", "PV"),
        specialKind("番外衍生", "番外", "衍生", "Side Story", "Spin Off", "Spinoff"),
        specialKind("加更", "加更", "加料", "独家加更", "Plus", "Extra"),
        specialKind("彩蛋福利", "福利局", "惊喜局", "彩蛋", "会员 彩蛋", "VIP Bonus", "VIP Bonus Scene", "Bonus"),
        specialKind("超前企划", "超前营业", "超前聚会", "超前企划", "First Look"),
        specialKind("会员专享", "会员版", "会员加长", "会员专享", "大会员", "VIP", "SVIP", "专享版", "独享版", "Member Only", "Members Only"),
        specialKind("幕后花絮", "幕后", "花絮", "制作特辑", "探班", "备采", "采访", "彩排", "Behind The Scenes", "Behind Scenes", "Making Of"),
        specialKind("纯享直拍", "纯享", "单人直拍", "多机位", "练习室版", "Fancam", "Fan Cam", "Focus"),
        specialKind("直播演出", "直播", "演唱会", "见面会", "发布会", "Live", "Live Show", "Live Stream"),
        specialKind("陪看复盘", "陪看", "聊天室", "看片会", "复盘", "Reaction", "Watch Along"),
        specialKind("日记Vlog", "PD Vlog", "Vlog", "日记", "手记"),
        specialKind("收官重聚", "收官", "庆功宴", "重聚", "售后", "After Show", "Aftershow", "After Party", "Afterparty", "Reunion"),
        specialKind("回顾前情", "回顾", "前情提要", "Recap", "Digest"),
        specialKind("特辑", "特辑", "特别", "Special Program", "SP", "Special", "OVA", "OAD", "Featurette", "Featurettes", "Extras"),
        specialKind("好友记", "好友记", "Old Friend", "Old Friends"),
        specialKind("加码放送", "加码放送", "Special Extra"),
        specialKind("未播删减", "未播", "未公开", "正片未播", "删减片段", "Deleted Scene", "Deleted Scenes", "Outtake", "Blooper", "Bloopers"),
    )

    private fun specialKind(kind: String, vararg keywords: String): String =
        (listOf(kind) + keywords).joinToString("\u001F")

    val DEFAULT_CATEGORY_RULES = listOf(
        "movie\u001F演唱会\u001Fgenre_ids=10402",
        "movie\u001F电影",
        "tv\u001F儿童\u001Fgenre_ids=10762",
        "tv\u001F纪录片\u001Fgenre_ids=99",
        "tv\u001F动漫\u001Fgenre_ids=16",
        "tv\u001F综艺\u001Fgenre_ids=10764,10767",
        "tv\u001F剧集",
    )

    val DEFAULT_NAMING_RULES = listOf(
        namingRule("movie", "enTitle", "year", "videoFormat", "webSource", "resourceType", "effect", "fps", "videoBit", "videoCodec", "audioCodec", "releaseGroup"),
        namingRule("tv", "enTitle", "year", "seasonEpisode", "videoFormat", "webSource", "resourceType", "effect", "fps", "videoBit", "videoCodec", "audioCodec", "releaseGroup"),
        namingRule("folder", "title", "year", "tmdbId"),
        namingRule("season", "season"),
    )

    private fun namingRule(kind: String, vararg fields: String): String =
        (listOf(kind) + fields).joinToString("\u001F")

    val DEFAULT_FIXED_MAPPINGS = listOf(
        "videoFormat画质8K4320p,8K",
        "mediaSource平台片源iQIYIiQIYI",
        "videoFormat画质2160p2160p,4K,UHD,Ultra HD",
        "videoFormat画质1440p1440p,2560p",
        "videoFormat画质2K2K,QHD,2048p",
        "videoFormat画质1080p1080p,FHD",
        "videoFormat画质1080i1080i",
        "videoFormat画质720p720p",
        "videoFormat画质576p576p",
        "videoFormat画质540p540p",
        "videoFormat画质480p480p",
        "videoFormat画质360p360p",
        "mediaSource平台片源AMZNAMZN,Amazon,Prime",
        "mediaSource平台片源NFNF,Netflix",
        "mediaSource平台片源ATVPATVP,Apple TV+,Apple TV",
        "mediaSource平台片源iTunesiT,iTunes",
        "mediaSource平台片源FriDayFriDay,Friday影音",
        "mediaSource平台片源DSNPDSNP,Disney+,Disney Plus",
        "mediaSource平台片源HuluHulu",
        "mediaSource平台片源HMAXHMAX,MAX",
        "mediaSource平台片源HBOHBOGO,HBO",
        "mediaSource平台片源CRCR,Crunchyroll",
        "mediaSource平台片源IQIQ",
        "mediaSource平台片源WeTVWeTV,Tencent,TXTV",
        "mediaSource平台片源BilibiliBilibili,Bili",
        "mediaSource平台片源BGBG,B-Global",
        "mediaSource平台片源YOUKUYOUKU,YK",
        "mediaSource平台片源MGTVMGTV",
        "mediaSource平台片源ABMAABEMA,ABMA",
        "mediaSource平台片源ADNADN",
        "mediaSource平台片源AT-XAT-X",
        "mediaSource平台片源BahaBaha",
        "mediaSource平台片源FODFOD",
        "mediaSource平台片源KKTVKKTV",
        "mediaSource平台片源FUNiFUNi,Funimation",
        "mediaSource平台片源HIDIHIDI,HIDIVE",
        "mediaSource平台片源UNXTUNXT,U-Next",
        "mediaSource平台片源VIUVIU",
        "mediaSource平台片源LINETVLINETV",
        "mediaSource平台片源HamiHami,HamiVideo",
        "mediaSource平台片源MWMW",
        "mediaSource平台片源CPPCPP,CATCHPLAY",
        "mediaSource平台片源MyTVSupermyTV SUPER,myTVSUPER,MyTVSuper",
        "mediaSource平台片源TVINGTVING",
        "mediaSource平台片源WavveWavve",
        "mediaSource平台片源YouTubeYT,YouTube",
        "resourceType资源类型UHD BluRay RemuxUHD BluRay Remux,Ultra HD Blu Ray Remux",
        "resourceType资源类型BluRay RemuxBluRay Remux,Blu Ray Remux,BD Remux",
        "resourceType资源类型UHD BluRayUHD BluRay,UHD Blu Ray,Ultra HD Blu Ray",
        "resourceType资源类型RemuxRemux",
        "resourceType资源类型BluRayBluRay,Blu Ray,BD",
        "resourceType资源类型WEB-DLWEB-DL,WEB DL",
        "resourceType资源类型WEBRipWEBRip,WEB Rip",
        "resourceType资源类型UHDTVUHDTV",
        "resourceType资源类型HDTVHDTV,PDTV",
        "resourceType资源类型DVDRipDVDRip,DVDR",
        "resourceType资源类型WEBMuxWEBMux,WEBMUX",
        "resourceType资源类型BDRipBDRip,BRRip",
        "resourceType资源类型HDRipHDRip",
        "resourceType资源类型HDTCHDTC",
        "resourceType资源类型CAMCAM",
        "resourceType资源类型TSTS",
        "dolbyVision杜比视界DV.P8.4DV P8.4,DoVi P8.4,Dolby Vision P8.4",
        "dolbyVision杜比视界DV.P8.2DV P8.2,DoVi P8.2,Dolby Vision P8.2",
        "dolbyVision杜比视界DV.P8.1DV P8.1,DoVi P8.1,Dolby Vision P8.1",
        "dolbyVision杜比视界DV.P8DV P8,DoVi P8,Dolby Vision P8",
        "dolbyVision杜比视界DV.P7DV P7,DoVi P7,Dolby Vision P7",
        "dolbyVision杜比视界DV.P5DV P5,DoVi P5,Dolby Vision P5",
        "dolbyVision杜比视界DVDoVi,Dolby Vision,DV",
        "dynamicRange动态范围HDR10+HDR10+,HDR 10+",
        "dynamicRange动态范围HDR10HDR10,HDR 10,HDR10P",
        "dynamicRange动态范围HDR.VividHDR Vivid,HDR.Vivid,HDRVivid,Vivid",
        "dynamicRange动态范围HDRHDR,sHDR",
        "dynamicRange动态范围HLGHLG",
        "highQuality高规格HQHQ,HIGH QUALITY",
        "highQuality高规格EDREDR,VIVID SDR",
        "highQuality高规格MAXPLUSMAXPLUS,MAX PLUS,MAX-PLUS",
        "videoCodec视频编码AV1AV1",
        "videoCodec视频编码AVS3AVS3",
        "videoCodec视频编码AVS2AVS2",
        "videoCodec视频编码AVS+AVS+",
        "videoCodec视频编码HEVCHEVC",
        "videoCodec视频编码H265H265,H.265,X265,X.265",
        "videoCodec视频编码AVCAVC",
        "videoCodec视频编码H264H264,H.264,X264,X.264",
        "videoCodec视频编码MPEG-2MPEG-2,MPEG2",
        "videoCodec视频编码VC-1VC-1,VC1",
        "videoCodec视频编码ProResProRes,PRORES",
        "audioCodec音频编码TrueHDTrueHD,MLP",
        "audioCodec音频编码DTS.HD.MADTS-HD MA,DTS HD MA",
        "audioCodec音频编码DTS.HD.HRADTS-HD HRA,DTS HD HRA",
        "audioCodec音频编码DTS.XDTS-X,DTS X",
        "audioCodec音频编码DTSDTS",
        "audioCodec音频编码DDPEAC3",
        "audioCodec音频编码DDPDDP",
        "audioCodec音频编码DDPDD+",
        "audioCodec音频编码DDDD",
        "audioCodec音频编码DDAC3",
        "audioCodec音频编码FLACFLAC",
        "audioCodec音频编码AACAAC",
        "audioCodec音频编码LPCMLPCM",
        "audioCodec音频编码LPCMPCM",
        "audioCodec音频编码OpusOpus",
        "audioCodec音频编码AV3AAV3A",
        "originalEdition地区版 / 版本CCCriterion Collection,Criterion,CC",
        "originalEdition地区版 / 版本Director's CutDirector's Cut,Directors Cut,DC",
        "originalEdition地区版 / 版本ExtendedExtended Cut,Extended Edition,Extended",
        "originalEdition地区版 / 版本Final CutFinal Cut",
        "originalEdition地区版 / 版本Special EditionSpecial Edition",
        "originalEdition地区版 / 版本Limited EditionLimited Edition",
        "originalEdition地区版 / 版本TheatricalTheatrical Cut,Theatrical Edition,Theatrical",
        "originalEdition地区版 / 版本UnratedUnrated",
        "originalEdition地区版 / 版本Open MatteOpen Matte",
        "originalEdition地区版 / 版本IMAXIMAX Enhanced,IMAX",
        "originalEdition地区版 / 版本HybridHybrid",
        "originalEdition地区版 / 版本RemasteredRemastered,Restored",
        "originalEdition地区版 / 版本Anniversary EditionAnniversary Edition",
        "originalEdition地区版 / 版本Collector's EditionCollector's Edition,Collectors Edition",
        "originalEdition地区版 / 版本Ultimate EditionUltimate Edition",
        "originalEdition地区版 / 版本PROPERPROPER",
        "originalEdition地区版 / 版本REPACKREPACK",
        "originalEdition地区版 / 版本RERIPRERIP",
        "originalEdition地区版 / 版本GERGER,DEU",
        "originalEdition地区版 / 版本JPNJPN",
        "originalEdition地区版 / 版本USAUSA",
        "originalEdition地区版 / 版本FRAFRA,FRE",
        "originalEdition地区版 / 版本ITAITA",
        "originalEdition地区版 / 版本ESPESP,SPA",
        "originalEdition地区版 / 版本KORKOR",
        "originalEdition地区版 / 版本HKHK,HKG",
        "originalEdition地区版 / 版本TWTW,TWN",
        "originalEdition地区版 / 版本SGPSGP,SG",
        "originalEdition地区版 / 版本UKUK,GBR",
        "originalEdition地区版 / 版本EUREUR",
        "originalEdition地区版 / 版本CANCAN",
        "originalEdition地区版 / 版本AUSAUS",
        "originalEdition地区版 / 版本NLDNLD,DUT",
        "originalEdition地区版 / 版本SWESWE",
        "originalEdition地区版 / 版本NORNOR",
        "originalEdition地区版 / 版本FINFIN",
        "originalEdition地区版 / 版本DNKDNK,DAN",
        "originalEdition地区版 / 版本POLPOL",
        "originalEdition地区版 / 版本RUSRUS",
        "originalEdition地区版 / 版本CHNCHN",
        "originalEdition地区版 / 版本THATHA",
        "originalEdition地区版 / 版本INDIND",
        "originalEdition地区版 / 版本MEXMEX",
        "originalEdition地区版 / 版本BRABRA",
    )

    val DEFAULT_WORD_RULES = listOf(
        "GPTHD => OurTV",
        "SeeWEB => OurTV",
        "DreamHD => CHDWEB",
        "BlackTV => CHDWEB",
        "ColorTV => HHWEB",
        "ColorWEB => HHWEB",
        "Xiaomi => HDCTV",
        "Huawei => PTerWEB",
        "Momoweb => PTerWEB",
        "DDHDTV$ => QHStudio",
        "Xunlei => QHStudio",
        "NukeHD => QHStudio",
        "TagWeb => LeagueWEB",
        "ZeroTV => ADWeb",
        "ZerTV => ADWeb",
        "BitsTV => cXcY@FRDS",
        "ALT => BeiTai",
        "BATWEB => HHWEB",
        "ParkTV => HDSWEB",
        "MarryTV => HHWEB",
        "ParkHD => HDSWEB",
        "QuickIO => ADE",
        "DeePTV => ADWeb",
    )
}
