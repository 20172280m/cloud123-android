package com.cloud123.app.ui.organize

import top.yukonga.miuix.kmp.basic.Badge
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceIcon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.FolderFill
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Tv
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.MediaNameFields
import com.cloud123.app.core.OrganizeHistoryStore
import com.cloud123.app.core.buildMediaFileName
import com.cloud123.app.core.composeEpisodeTitle
import com.cloud123.app.core.hasVcbSpecialTag
import com.cloud123.app.core.namingFieldEnabled
import com.cloud123.app.core.parseTechnicalFields
import com.cloud123.app.core.parseEpisodeAirDate
import com.cloud123.app.core.specialKindOf
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.core.SeasonStrategyKind
import com.cloud123.app.core.StrategyEpisode
import com.cloud123.app.core.calibrateToStructure
import com.cloud123.app.core.detectNamedSeasonShift
import com.cloud123.app.core.planSeasonStrategy
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaMetaRepository
import com.cloud123.app.data.TmdbApi
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import coil.compose.AsyncImage
import com.cloud123.app.data.PosterCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * 媒体整理：TMDB 匹配媒体库文件夹，生成 `标题 (年份) {tmdb-编号}` 标准名。
 * 扫描预览后逐项改名或归档；旁挂仅跟随唯一视频，后缀清理须另行明确确认。
 */
@Composable
fun OrganizeScreen(
    onClose: () -> Unit,
    onFinished: () -> Unit = {},
    settingsMode: Boolean = false,
    restoreMode: Boolean = false,
    initialEntries: List<PanFile> = emptyList(),
) {
    val context = LocalContext.current
    val account = remember { com.cloud123.app.core.AccountStorage.namespace }
    val screenToken = remember { AppGraph.auth.currentTokenOrNull() }
    if (screenToken == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(OrganizePrefs.load(context)) }
    var apiDraft by remember { mutableStateOf(config.apiKey) }
    var tmdbBaseDraft by remember { mutableStateOf(config.tmdbBaseUrl) }
    var expandedApi by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf("") }
    var testOk by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var scanGeneration by remember { mutableStateOf(0) }
    var manualEpisodeReloadSequence by remember { mutableStateOf(0) }
    var manualEpisodeReloadRequests by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var confidenceFilter by remember { mutableStateOf("全部") }
    var scanned by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<OrganizeCandidate>() }
    var executing by remember { mutableStateOf(false) }
    var preparingExecution by remember { mutableStateOf(false) }
    var executeIndex by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf("") }
    var pickerOpen by remember { mutableStateOf(false) }
    var wallOpen by remember { mutableStateOf(false) }
    var detailIndex by remember { mutableStateOf<Int?>(null) }
    /** 搜索改判后自增，强制详情页本地字段按新元数据重置一次。 */
    var detailVersion by remember { mutableStateOf(0) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editingEpisode by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var episodePicker by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // TMDB 纠错搜索：整页盖在整理页上，结果直接替换当前候选，再重算命名。
    var searchIndex by remember { mutableStateOf<Int?>(null) }
    /** 非空表示单文件改判：只重建这一个文件，并从原组拆出。 */
    var searchFileId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchType by remember { mutableStateOf("movie") }
    var searchBusy by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<TmdbApi.Match>>(emptyList()) }
    var searchError by remember { mutableStateOf("") }
    var strategyBusy by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(OrganizeHistoryStore.load(context, account)) }
    var restoringId by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf<OrganizeHistoryStore.Record?>(null) }
    var settingsEditor by remember { mutableStateOf("") }
    var extras by remember { mutableStateOf(com.cloud123.app.data.OrganizeExtras.Snapshot()) }
    var scannedPolicy by remember { mutableStateOf<OrganizePrefs.Config?>(null) }
    var cleanDiscarded by remember { mutableStateOf(false) }
    var pendingExecution by remember { mutableStateOf<(() -> Unit)?>(null) }
    var discardConfirmation by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var showDiscardFiles by remember { mutableStateOf(false) }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2200)
            toast = ""
        }
    }

    LaunchedEffect(items.toList(), config, scanning, executing, preparingExecution, extras.videos) {
        if (!scanning && !executing && !preparingExecution && items.isNotEmpty()) {
            val source = items.toList()
            val sourceConfig = config
            val sourceVideos = extras.videos.toList()
            organizeAttempt {
                withContext(Dispatchers.Default) { applyOutputPlans(source, sourceConfig, sourceVideos) }
            }.onSuccess { planned ->
                if (organizeSnapshotMatches(items.toList(), source, config, sourceConfig) &&
                    extras.videos.toList() == sourceVideos && planned.size == source.size
                ) {
                    Snapshot.withMutableSnapshot {
                        items.indices.forEach { index -> if (items[index] != planned[index]) items[index] = planned[index] }
                    }
                }
            }.onFailure { toast = it.message ?: "整理计划无法生成，请重新扫描" }
        }
    }

    fun persist(newConfig: OrganizePrefs.Config): Boolean = try {
        AppGraph.auth.ensureCurrent(screenToken)
        OrganizePrefs.save(context, newConfig)
        config = newConfig
        true
    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
    catch (error: Exception) {
        toast = error.message ?: "整理设置保存失败"
        android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_LONG).show()
        false
    }

    fun runTest(key: String) {
        testing = true
        testMessage = ""
        scope.launch {
            val ok = organizeAttempt { AppGraph.tmdb.testKey(key) }.getOrDefault(false)
            testing = false
            testOk = ok
            testMessage = if (ok) "连接成功，Key 可用" else "Key 无效或网络不可用"
        }
    }

    /** 搜索页统一入口：打开页面预填后自动查一轮，切类型时也按当前词重查。 */
    fun runSearch(raw: String, type: String) {
        val q = raw.trim()
        if (q.isEmpty() || searchBusy) return
        searchBusy = true
        searchError = ""
        scope.launch {
            organizeAttempt {
                if (q.all(Char::isDigit) && q.length >= 2) {
                    val detail = AppGraph.tmdb.details(config.apiKey, q.toInt(), type)
                    listOf(
                        TmdbApi.Match(
                            id = detail.id,
                            title = detail.title,
                            originalTitle = detail.originalTitle,
                            year = detail.year,
                            mediaType = detail.mediaType,
                            popularity = 0.0,
                            posterPath = detail.posterPath,
                            genreIds = detail.genreIds,
                            originalLanguage = detail.originalLanguage,
                            originCountry = detail.originCountries,
                        ),
                    )
                } else {
                    AppGraph.tmdb.search(config.apiKey, q, null, type)
                }
            }
                .onSuccess { searchResults = it }
                .onFailure { searchError = it.message ?: "搜索失败" }
            searchBusy = false
        }
    }

    // 打开搜索页（整组或单文件）时自动按预填词查一轮，和鸿蒙「点纠错直接出候选」一致。
    LaunchedEffect(searchIndex, searchFileId, searchType) {
        if (searchIndex != null && searchResults.isEmpty() && searchQuery.isNotBlank()) {
            runSearch(searchQuery, searchType)
        }
    }

    fun scan() {
        if (scanning || executing || preparingExecution || !config.ready) return
        scanGeneration += 1
        val generation = scanGeneration
        val scanConfig = config
        val currentConfig = { config }
        val config = scanConfig
        scanning = true
        scanned = true
        confidenceFilter = "全部"
        extras = com.cloud123.app.data.OrganizeExtras.Snapshot()
        scannedPolicy = null
        cleanDiscarded = false
        items.clear()
        manualEpisodeReloadRequests = emptyMap()
        scanJob = scope.launch {
            suspend fun ensureCurrentScan() {
                if (!isOrganizeScanGenerationCurrent(scanGeneration, generation)) {
                    throw kotlinx.coroutines.CancellationException()
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
            }
            try {
                ensureCurrentScan()
                AppGraph.auth.ensureCurrent(screenToken)
                suspend fun scanList(id: String): List<PanFile> {
                    ensureCurrentScan()
                    AppGraph.auth.ensureCurrent(screenToken)
                    return listAllFiles(id).also {
                        ensureCurrentScan()
                        AppGraph.auth.ensureCurrent(screenToken)
                    }
                }
                suspend fun appendVideoCandidates(
                    videos: List<PanFile>,
                    forceTv: Boolean = false,
                    forceMovie: Boolean = false,
                    companionFiles: List<PanFile> = emptyList(),
                    knownEpisodes: List<OrganizeEpisode> = emptyList(),
                    parentTitle: String = "",
                    parentYear: String = "",
                ) {
                    data class ParsedVideo(
                        val file: PanFile,
                        val query: String,
                        val year: String,
                        val episode: OrganizeEpisode?,
                        val explicitEpisode: Boolean,
                    )
                    val knownById = knownEpisodes.associateBy { it.file.id }
                    val parsed = videos.map { video ->
                        val recognized = recognizedFileName(video.name, config)
                        val (parsedTitle, parsedYear) = parseMediaName(
                            video.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode,
                        )
                        val (query, year) = inheritOrganizeTitle(parsedTitle, parsedYear, parentTitle, parentYear)
                        val marker = parseOrganizeEpisodeMarker(recognized, 1, config.specialKinds)
                        val marked = parseEpisode(recognized, 1)
                        val episode = knownById[video.id] ?: marker?.let {
                            OrganizeEpisode(video, it.season, it.episode, span = it.span, specialKind = it.specialKind)
                        }
                        ParsedVideo(video, query, year, episode, marked != null && parseBareEpisodeNumber(recognized) == null)
                    }
                    val groups = groupOrganizeMediaFiles(
                        parsed,
                        parentId = { it.file.parentId },
                        fileId = { it.file.id },
                        title = { it.query },
                        year = { it.year },
                    )
                    for (group in groups) {
                        val first = group.first()
                        val query = group.firstNotNullOfOrNull { it.query.takeIf(String::isNotBlank) }.orEmpty()
                        val year = group.firstNotNullOfOrNull { it.year.takeIf(String::isNotBlank) }.orEmpty()
                        val explicitEpisodeCount = group.count { it.explicitEpisode }
                        val episodeMajority = hasTvEpisodeMajority(group.size, explicitEpisodeCount)
                        val anime = forceTv || group.any { looksLikeAnime(it.file.name) }
                        val bareEpisodesInTrustedParent = inferTvFromBareEpisodes(
                            bareEpisodeCount = group.count { parseBareEpisodeNumber(recognizedFileName(it.file.name, config)) != null },
                            hasTrustedTitleFolder = !isWeakOrganizeTitle(parentTitle),
                            forceMovie = forceMovie,
                        )
                        val groupTv = !forceMovie && (anime || episodeMajority || group.any { looksLikeTv(it.file.name) } || group.any { it.episode?.season == 0 } || bareEpisodesInTrustedParent)
                        val typeKnown = groupTv || forceMovie
                        val groupEpisodes = group.mapNotNull { it.episode }
                        val expectedType = when {
                            forceMovie -> "movie"
                            groupTv -> "tv"
                            else -> null
                        }
                        val result = if (query.isBlank()) null else organizeAttempt {
                            matchTmdb(
                                config.apiKey,
                                if (groupTv) cleanTvQuery(query) else query,
                                year,
                                config.collectionFolder,
                                expectedType = expectedType,
                                preferredType = if (groupTv) "tv" else "movie",
                                targetSeasons = groupEpisodes.map { it.season }.filter { it > 0 }.toSet(),
                            )
                        }.getOrNull()
                        val canBundleEpisodes = groupTv && groupEpisodes.isNotEmpty() &&
                            groupEpisodes.size * 2 >= group.size
                        val bundledFiles = if (canBundleEpisodes) group.filter { it.episode != null } else emptyList()
                        val bundledIds = bundledFiles.mapTo(mutableSetOf()) { it.file.id }

                        suspend fun addCandidate(
                            files: List<ParsedVideo>,
                            episodesForCandidate: List<OrganizeEpisode>,
                            canAutoSelect: Boolean,
                        ) {
                            ensureCurrentScan()
                            if (files.isEmpty()) return
                            val firstFile = files.first().file
                            var episodes = episodesForCandidate
                            if (episodes.isNotEmpty() && result?.mediaType == "tv" &&
                                namingFieldEnabled("tv", "episodeTitle", config.namingRules)
                            ) episodes = loadEpisodeTitles(config.apiKey, result.id, episodes)
                            ensureCurrentScan()
                            items.add(
                                OrganizeCandidate(
                                    file = firstFile,
                                    title = result?.title ?: query.ifBlank { firstFile.name },
                                    englishTitle = result?.englishTitle.orEmpty(),
                                    year = result?.year?.ifBlank { year } ?: year,
                                    tmdbId = result?.id ?: 0,
                                    mediaType = result?.mediaType ?: if (groupTv) "tv" else "",
                                    score = result?.score ?: 0.0,
                                    posterPath = result?.posterPath.orEmpty(),
                                    collectionName = result?.collectionName.orEmpty(),
                                    genreIds = result?.genreIds.orEmpty(),
                                    originalLanguage = result?.originalLanguage.orEmpty(),
                                    originCountries = result?.originCountries.orEmpty(),
                                    productionCountries = result?.productionCountries.orEmpty(),
                                    seasonCounts = result?.seasonCounts.orEmpty(),
                                    seasonDates = result?.seasonDates.orEmpty(),
                                    status = when {
                                        result == null -> "未匹配，按文件名识别"
                                        !canAutoSelect -> "分集或类型信息不足，待确认"
                                        !typeKnown -> "类型待确认，手动选择"
                                        result.confirmationReason.isNotBlank() -> "${result.confirmationReason}，待确认"
                                        result.score >= ORGANIZE_AUTO_SELECT_THRESHOLD -> "已匹配"
                                        else -> "低置信度，待确认"
                                    },
                                    selected = canAutoSelect && typeKnown && result?.autoSelectable == true,
                                    needsConfirmation = result != null && (
                                        !canAutoSelect || !typeKnown || !result.autoSelectable ||
                                            result.score < ORGANIZE_AUTO_SELECT_THRESHOLD
                                        ),
                                    episodes = episodes,
                                    companionFiles = companionFiles,
                                    innerVideo = firstFile,
                                    innerVideos = files.map { it.file },
                                ),
                            )
                        }

                        if (canBundleEpisodes) {
                            addCandidate(bundledFiles, bundledFiles.mapNotNull { it.episode }, canAutoSelect = true)
                        }
                        group.filterNot { it.file.id in bundledIds }.forEach { item ->
                            // A TV/anime file without a reliable season and episode stays visible for manual correction.
                            addCandidate(listOf(item), emptyList(), canAutoSelect = !groupTv)
                        }
                    }
                }
                val categoryNames = setOf(
                    "电影", "剧集", "电视剧", "动漫", "综艺", "纪录片", "演唱会", "儿童", "其他",
                    "movie", "movies", "tv", "series", "anime",
                )
                fun isCategoryName(name: String): Boolean = name.lowercase(java.util.Locale.ROOT) in categoryNames
                val (rootParentTitle, rootParentYear) = parseMediaName(
                    config.rootName, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode,
                ).takeUnless { isCategoryName(config.rootName) || isWeakMediaDirectory(config.rootName) } ?: ("" to "")
                fun eligible(file: PanFile): Boolean = !file.trashed && !file.isSystem && !file.name.startsWith(".") &&
                    !com.cloud123.app.data.OrganizeScanPolicy.excluded(file.name, emptyList(), config) &&
                    !com.cloud123.app.data.OrganizeScanPolicy.sample(file.name, emptyList())
                fun usable(file: PanFile): Boolean = eligible(file) && (file.isFolder || isVideoFile(file.name))
                // 旁挂和后缀清理只扫描此次选定范围；此处不做任何云端写入。
                val rawRoots = (if (initialEntries.isNotEmpty()) initialEntries else scanList(config.rootId)).filter(::eligible)
                val rootEntries = rawRoots.filter(::usable)
                // 鸿蒙扫描会递归进入分类目录；根选「媒体库」时，把分类下第一层媒体文件夹展开。
                val entries = mutableListOf<PanFile>()
                val categoryByEntryId = mutableMapOf<String, String>()
                rootEntries.forEach { entry ->
                    if (entry.isFolder && (entry.name in categoryNames || isWeakMediaDirectory(entry.name))) {
                        val children = scanList(entry.id)
                        children.filter(::usable).forEach { child ->
                            entries += child
                            categoryByEntryId[child.id] = entry.name
                        }
                    } else {
                        entries += entry
                    }
                }
                // 根直接选到单部剧/单个媒体文件夹时，不能把 Season 1 当成剧名去匹配；
                // 用根目录自身合成一个条目，再递归读取分集。
                val rootBareEpisodeCount = rootEntries.count {
                    !it.isFolder && isVideoFile(it.name) && parseBareEpisodeNumber(recognizedFileName(it.name, config)) != null
                }
                val rootTrustedTitle = rootParentTitle.isNotBlank()
                val rootMovieCategory = config.rootName.lowercase(java.util.Locale.ROOT) in setOf("电影", "movie", "movies")
                val rootBareEpisodesOnly = rootEntries.isNotEmpty() && rootBareEpisodeCount == rootEntries.size
                val rootIsShow = config.rootId != "0" && initialEntries.isEmpty() && (
                    rootEntries.any { it.isFolder && seasonOfFolder(recognizedFileName(it.name, config)) != null } ||
                        (rootEntries.isNotEmpty() && rootEntries.all {
                            !it.isFolder && parseEpisode(recognizedFileName(it.name, config), 1) != null &&
                                parseBareEpisodeNumber(recognizedFileName(it.name, config)) == null
                        }) ||
                        (rootBareEpisodesOnly && inferTvFromBareEpisodes(rootBareEpisodeCount, rootTrustedTitle, rootMovieCategory))
                )
                // 根直接选到电影文件夹时，列表返回的是文件夹里的视频；合成根目录自身，
                // 否则会拿视频文件名去匹配 TMDB，标题和年份都会跑偏。
                val rootIsMovieFolder = config.rootId != "0" && initialEntries.isEmpty() && rootEntries.isNotEmpty() &&
                    !isCategoryName(config.rootName) &&
                    seasonOfFolder(recognizedFileName(config.rootName, config)) == null &&
                    rootEntries.all { !it.isFolder && isVideoFile(it.name) } &&
                    !rootIsShow && rootEntries.none {
                        parseEpisode(recognizedFileName(it.name, config), 1) != null &&
                            parseBareEpisodeNumber(recognizedFileName(it.name, config)) == null
                    }
                if (rootIsShow || rootIsMovieFolder) {
                    entries.clear()
                    val root = AppGraph.files.info(config.rootId) ?: error("无法读取整理根目录，请重试")
                    ensureCurrentScan()
                    require(root.isFolder && !root.trashed) { "整理根目录不可用" }
                    entries += root
                } else {
                    // 混放容器若只有多个标题/年份子目录，先拆成独立组，避免整个容器被当成第一部片。
                    val expanded = mutableListOf<PanFile>()
                    entries.toList().forEach { entry ->
                        if (!entry.isFolder) {
                            expanded += entry
                            return@forEach
                        }
                        val children = scanList(entry.id).filter(::usable)
                        val childFolders = children.filter { it.isFolder }
                        val directVideos = children.any { !it.isFolder && isVideoFile(it.name) }
                        val childKeys = childFolders.mapNotNull { child ->
                            val (title, year) = parseMediaName(
                                child.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode,
                            )
                            title.takeIf { it.isNotBlank() && !isWeakMediaDirectory(it) }
                                ?.let { "${normalize(it)}|$year" }
                        }.distinct()
                        val allSeasonFolders = childFolders.isNotEmpty() && childFolders.all {
                            seasonOfFolder(recognizedFileName(it.name, config)) != null
                        }
                        if (!directVideos && childFolders.size >= 2 && childKeys.size >= 2 && !allSeasonFolders) {
                            childFolders.forEach { child ->
                                expanded += child
                                categoryByEntryId[child.id] = categoryByEntryId[entry.id].orEmpty()
                            }
                        } else {
                            expanded += entry
                        }
                    }
                    entries.clear()
                    entries += expanded
                }
                val scannedExtras = com.cloud123.app.data.OrganizeExtras.scan(
                    if (rootIsShow || rootIsMovieFolder) entries.toList() else rawRoots, config,
                ) { id -> scanList(id) }
                ensureCurrentScan()
                extras = scannedExtras
                if (entries.isEmpty()) {
                    scannedPolicy = config
                    progress = if (extras.discarded.isNotEmpty()) "没有媒体条目；可检查下方后缀清理预览" else "媒体库里没有可整理的文件夹或视频"
                    return@launch
                }
                fun directVideoGroupKey(file: PanFile): String {
                    val (parsedTitle, parsedYear) = parseMediaName(
                        file.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode,
                    )
                    val (title, year) = inheritOrganizeTitle(parsedTitle, parsedYear, rootParentTitle, rootParentYear)
                    return organizeMediaGroupKey(file.parentId, file.id, title, year)
                }
                val directVideoGroups = entries.filter { !it.isFolder && isVideoFile(it.name) }.groupBy(::directVideoGroupKey)
                val processedDirectVideoGroups = mutableSetOf<String>()
                entries.forEachIndexed { index, entry ->
                    ensureCurrentScan()
                    // 空目录没有可整理的内容，跳过；否则归档后残留的空壳会被再次识别。
                    val folderChildren = if (entry.isFolder) scanList(entry.id) else emptyList()
                    if (entry.isFolder && folderChildren.isEmpty()) return@forEachIndexed
                    if (!entry.isFolder && isVideoFile(entry.name)) {
                        val key = directVideoGroupKey(entry)
                        if (processedDirectVideoGroups.add(key)) {
                            val group = directVideoGroups[key].orEmpty()
                            val category = (categoryByEntryId[entry.id] ?: config.rootName.takeIf(::isCategoryName))
                                .orEmpty().lowercase(java.util.Locale.ROOT)
                            val companions = group.flatMap { extras.companions[it.id].orEmpty() }.distinctBy { it.id }
                            appendVideoCandidates(
                                group,
                                forceTv = category in setOf("动漫", "anime", "剧集", "电视剧", "tv", "series"),
                                forceMovie = category in setOf("电影", "movie", "movies"),
                                companionFiles = companions,
                                parentTitle = rootParentTitle,
                                parentYear = rootParentYear,
                            )
                            progress = "正在识别 ${index + 1}/${entries.size}"
                        }
                        return@forEachIndexed
                    }
                    val folderVideos = folderChildren.filter { !it.isFolder && isVideoFile(it.name) &&
                        !com.cloud123.app.data.OrganizeScanPolicy.excluded(it.name, listOf(entry.name), config) &&
                        !com.cloud123.app.data.OrganizeScanPolicy.sample(it.name, listOf(entry.name)) }
                    val folderVideo = folderVideos.firstOrNull()
                    val (directoryQuery, directoryYear) = parseMediaName(entry.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode)
                    val weakDirectory = isWeakMediaDirectory(entry.name)
                    val existingId = parseTmdbId(entry.name)
                    val recognizedEntry = recognizedFileName(entry.name, config)
                    val singleEpisode = if (!entry.isFolder && parseBareEpisodeNumber(recognizedEntry) == null) {
                        parseEpisode(recognizedEntry, 1)?.let { (season, episode) ->
                        OrganizeEpisode(entry, season, episode, span = parseEpisodeSpan(recognizedEntry))
                        }
                    } else null
                    val explicitTv = looksLikeTv(recognizedEntry) || singleEpisode != null
                    // 有 TMDB 编号不代表是剧集：电影文件夹也带编号。只有文件名/Season 子目录/
                    // 分集文件明确像剧集时才递归取集，避免把电影文件夹当剧集扫一遍。
                    val hasSeasonDir = folderChildren.any { it.isFolder && seasonOfFolder(recognizedFileName(it.name, config)) != null }
                    val explicitEpisodeCount = folderVideos.count {
                        val name = recognizedFileName(it.name, config)
                        parseEpisode(name, 1) != null && parseBareEpisodeNumber(name) == null
                    }
                    val episodeMajority = hasTvEpisodeMajority(folderVideos.size, explicitEpisodeCount)
                    val hasSpecialEpisode = folderVideos.any {
                        parseOrganizeEpisodeMarker(recognizedFileName(it.name, config), 1, config.specialKinds)?.season == 0
                    }
                    val categoryName = categoryByEntryId[entry.id] ?: config.rootName.takeIf(::isCategoryName).orEmpty()
                    val animeCategory = categoryName.equals("动漫", ignoreCase = true) || categoryName.equals("anime", ignoreCase = true)
                    val tvCategory = categoryName.lowercase(java.util.Locale.ROOT) in setOf("剧集", "电视剧", "tv", "series")
                    val movieCategory = categoryName.lowercase(java.util.Locale.ROOT) in setOf("电影", "movie", "movies")
                    val bareEpisodeCount = folderVideos.count {
                        parseBareEpisodeNumber(recognizedFileName(it.name, config)) != null
                    }
                    val bareEpisodesInTitleFolder = entry.isFolder && inferTvFromBareEpisodes(
                        bareEpisodeCount = bareEpisodeCount,
                        hasTrustedTitleFolder = !weakDirectory || !isWeakOrganizeTitle(rootParentTitle),
                        forceMovie = movieCategory,
                    )
                    val tvFolder = entry.isFolder && !movieCategory && (
                        explicitTv || hasSeasonDir || episodeMajority || hasSpecialEpisode || bareEpisodesInTitleFolder
                        )
                    val animeFolder = animeCategory || looksLikeAnime(entry.name) ||
                        (entry.isFolder && folderVideos.isNotEmpty() && folderVideos.all { looksLikeAnime(it.name) })
                    // 未知目录按一个作品容器搜索 TMDB 综合类型；只有明确电影分类才锁定电影。
                    val forceTv = !movieCategory && (explicitTv || tvFolder || animeFolder || tvCategory)
                    val forceMovie = movieCategory
                    val typeKnown = forceTv || forceMovie
                    // Generic category/season folders are containers, never useful titles.
                    // A directory is trusted only if a title-like TMDB result validates it below.
                    val query = if (entry.isFolder && (weakDirectory || animeFolder)) {
                        folderVideos.firstNotNullOfOrNull { video ->
                            parseMediaName(video.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode)
                                .first.takeIf { it.isNotBlank() && !isWeakMediaDirectory(it) }
                        }.orEmpty().ifBlank {
                            // 动漫文件夹里是裸集号文件时视频标题为空，回退到文件夹自身标题，不能丢弃目录。
                            directoryQuery.takeUnless { weakDirectory }.orEmpty().ifBlank { rootParentTitle }
                        }
                    } else directoryQuery
                    val year = if (entry.isFolder && (weakDirectory || animeFolder)) {
                        folderVideos.firstNotNullOfOrNull { video ->
                            parseMediaName(video.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode).second
                                .takeIf(String::isNotBlank)
                        }.orEmpty().ifBlank { directoryYear.ifBlank { rootParentYear } }
                    } else directoryYear
                    val parentTitle = if (isWeakOrganizeTitle(query)) rootParentTitle else query
                    val parentYear = year.ifBlank { rootParentYear }
                    val collectedFolderVideos = mutableListOf<PanFile>()
                    val folderEpisodes = if (entry.isFolder && forceTv) {
                        loadEpisodes(entry.id, entry.name, config, collectedFolderVideos)
                    } else listOfNotNull(singleEpisode)
                    suspend fun resolveSplitVideos(): List<PanFile> {
                        val extraVideos = if (!forceTv && folderChildren.any { it.isFolder }) {
                            loadFolderVideos(entry.id, entry.name, config)
                        } else {
                            emptyList()
                        }
                        ensureCurrentScan()
                        return (collectedFolderVideos + folderEpisodes.map { it.file } + folderVideos + extraVideos)
                            .distinctBy { it.id }
                    }
                    ensureCurrentScan()
                    val hintedExistingType = when {
                        forceMovie -> "movie"
                        forceTv -> "tv"
                        else -> ""
                    }
                    var existingType = hintedExistingType
                    var existingDetails: TmdbApi.Details? = null
                    var existingTypeScore = 0.0
                    var existingSecondTypeScore: Double? = null
                    if (existingId > 0) {
                        val typesToCheck = if (hintedExistingType.isNotBlank()) listOf(hintedExistingType) else listOf("tv", "movie")
                        val detailsByType = mutableListOf<Pair<String, TmdbApi.Details>>()
                        for (candidateType in typesToCheck) {
                            ensureCurrentScan()
                            val detail = organizeAttempt {
                                AppGraph.tmdb.details(config.apiKey, existingId, candidateType, includeAlternativeTitles = true)
                            }.getOrNull()
                            ensureCurrentScan()
                            if (detail != null) {
                                detailsByType += candidateType to detail
                            }
                        }
                        val scoredExistingTypes = detailsByType.mapNotNull { (candidateType, detail) ->
                            val detailType = detail.mediaType.ifBlank { candidateType }
                            val score = scoreOrganizeCandidate(
                                query = query,
                                queryYear = year,
                                resultYear = detail.year,
                                requestedType = hintedExistingType.takeIf(String::isNotBlank),
                                resultType = detailType,
                                titles = listOf(detail.title, detail.originalTitle, detail.englishTitle) + detail.alternativeTitles,
                            )
                            if (hintedExistingType.isNotBlank() && score < ORGANIZE_DIRECTORY_TITLE_THRESHOLD) null
                            else Triple(candidateType, detail, score)
                        }.sortedByDescending { it.third }
                        val selectedExistingType = chooseValidatedExistingOrganizeType(
                            scoredExistingTypes.map { it.first to it.third },
                            hintedExistingType.takeIf(String::isNotBlank),
                        )
                        val bestExistingType = scoredExistingTypes.firstOrNull { it.first == selectedExistingType }
                        existingSecondTypeScore = scoredExistingTypes.getOrNull(1)?.third
                        if (bestExistingType != null) {
                            existingType = bestExistingType.second.mediaType.ifBlank { bestExistingType.first }
                            existingDetails = bestExistingType.second
                            existingTypeScore = bestExistingType.third
                        }
                    }
                    val directoryDetails = existingDetails
                    val directoryTitleValidated = existingId > 0 && directoryDetails != null && query.isNotBlank() &&
                        existingTypeScore >= ORGANIZE_DIRECTORY_TITLE_THRESHOLD &&
                        (hintedExistingType.isNotBlank() || existingSecondTypeScore == null ||
                            existingTypeScore - existingSecondTypeScore >= ORGANIZE_MATCH_SCORE_MARGIN) &&
                        scoreOrganizeCandidate(
                            query = query,
                            queryYear = year,
                            resultYear = directoryDetails.year,
                            requestedType = hintedExistingType.takeIf(String::isNotBlank),
                            resultType = existingType,
                            titles = listOf(directoryDetails.title, directoryDetails.originalTitle, directoryDetails.englishTitle) + directoryDetails.alternativeTitles,
                        ) >= ORGANIZE_DIRECTORY_TITLE_THRESHOLD
                    if (existingId > 0 && !directoryTitleValidated && entry.isFolder) {
                        // A directory TMDB tag that fails exact title validation is not authoritative.
                        // Split its videos into normal candidates so sequels and mixed folders survive.
                        val splitVideos = resolveSplitVideos()
                        if (splitVideos.isNotEmpty()) {
                            appendVideoCandidates(
                                splitVideos,
                                forceTv = forceTv,
                                forceMovie = forceMovie,
                                companionFiles = extras.companions[entry.id].orEmpty(),
                                knownEpisodes = folderEpisodes,
                                parentTitle = parentTitle,
                                parentYear = parentYear,
                            )
                            progress = "正在识别 ${index + 1}/${entries.size}"
                            return@forEachIndexed
                        }
                    }
                    if (existingId > 0 && directoryTitleValidated) {
                        val existingCollection = if (config.collectionFolder) existingDetails?.collectionName.orEmpty() else ""
                        val existingEpisodes = if (existingType == "tv" &&
                            namingFieldEnabled("tv", "episodeTitle", config.namingRules)
                        ) {
                            loadEpisodeTitles(config.apiKey, existingId, folderEpisodes)
                        } else folderEpisodes
                        ensureCurrentScan()
                        items.add(
                            OrganizeCandidate(
                                file = entry,
                                title = query.ifBlank { entry.name },
                                englishTitle = existingDetails?.englishTitle.orEmpty(),
                                year = year,
                                tmdbId = existingId,
                                mediaType = existingType,
                                status = "已按 TMDB 命名",
                                selected = false,
                                episodes = existingEpisodes,
                                seasonCounts = existingDetails?.seasons
                                    ?.associate { it.number to it.episodeCount }.orEmpty(),
                                seasonDates = existingDetails?.seasons
                                    ?.associate { it.number to it.airDate }.orEmpty(),
                                innerVideo = folderVideo,
                                innerVideos = folderVideos,
                                collectionName = existingCollection,
                                genreIds = existingDetails?.genreIds.orEmpty(),
                                originalLanguage = existingDetails?.originalLanguage.orEmpty(),
                                originCountries = existingDetails?.originCountries.orEmpty(),
                                productionCountries = existingDetails?.productionCountries.orEmpty(),
                            ),
                        )
                        progress = "正在识别 ${index + 1}/${entries.size}"
                        return@forEachIndexed
                    }
                    items.add(
                        OrganizeCandidate(
                            file = entry,
                            title = query.ifBlank { entry.name },
                            year = year,
                            mediaType = when { forceTv -> "tv"; forceMovie -> "movie"; else -> "" },
                            status = "识别中…",
                            episodes = folderEpisodes,
                        ),
                    )
                    val match = if (query.isBlank()) Result.success(null) else organizeAttempt {
                        matchTmdb(
                            config.apiKey, if (tvFolder) cleanTvQuery(query) else query, year,
                            config.collectionFolder,
                            expectedType = when { forceMovie -> "movie"; forceTv -> "tv"; else -> null },
                            preferredType = if (forceTv) "tv" else "movie",
                            targetSeasons = folderEpisodes.map { it.season }.filter { it > 0 }.toSet(),
                        )
                    }
                    ensureCurrentScan()
                    val matchedDirectory = match.getOrNull()
                    val matchedDirectoryExactly = matchedDirectory != null &&
                        matchedDirectory.score >= ORGANIZE_DIRECTORY_TITLE_THRESHOLD &&
                        matchedDirectory.detailsAvailable && matchedDirectory.exactTitleMatch
                    if (entry.isFolder && !matchedDirectoryExactly) {
                        // Trust a directory as one title only after an exact TMDB title check.
                        // Otherwise identify its video files separately.
                        val splitVideos = resolveSplitVideos()
                        if (splitVideos.isNotEmpty()) {
                            items.removeAt(items.lastIndex)
                            appendVideoCandidates(
                                splitVideos,
                                forceTv = forceTv,
                                forceMovie = forceMovie,
                                companionFiles = extras.companions[entry.id].orEmpty(),
                                knownEpisodes = folderEpisodes,
                                parentTitle = parentTitle,
                                parentYear = parentYear,
                            )
                            progress = "正在识别 ${index + 1}/${entries.size}"
                            return@forEachIndexed
                        }
                    }
                    val current = items.last()
                    items[items.lastIndex] = if (match.isSuccess) {
                        val m = match.getOrNull()
                        if (m == null) current.copy(status = "未匹配", selected = false)
                        else {
                            var episodes = if (entry.isFolder && (m.mediaType == "tv" || tvFolder)) {
                                if (folderEpisodes.isNotEmpty()) folderEpisodes
                                else loadEpisodes(entry.id, entry.name, config)
                            } else if (m.mediaType == "tv") listOfNotNull(singleEpisode) else emptyList()
                            if (episodes.isNotEmpty() && m.mediaType == "tv" &&
                                namingFieldEnabled("tv", "episodeTitle", config.namingRules)
                            ) {
                                episodes = loadEpisodeTitles(config.apiKey, m.id, episodes)
                            }
                            current.copy(
                                title = m.title,
                                englishTitle = m.englishTitle,
                                year = m.year.ifBlank { year },
                                tmdbId = m.id,
                                mediaType = m.mediaType,
                                score = m.score,
                                posterPath = m.posterPath,
                                collectionName = m.collectionName,
                                genreIds = m.genreIds,
                                originalLanguage = m.originalLanguage,
                                originCountries = m.originCountries,
                                productionCountries = m.productionCountries,
                                seasonCounts = m.seasonCounts,
                                seasonDates = m.seasonDates,
                                status = when {
                                    !typeKnown -> "类型待确认，手动选择"
                                    m.confirmationReason.isNotBlank() -> "${m.confirmationReason}，待确认"
                                    else -> "已匹配"
                                },
                                selected = typeKnown && m.autoSelectable,
                                needsConfirmation = !typeKnown || !m.autoSelectable,
                                episodes = episodes,
                                innerVideo = folderVideo,
                                innerVideos = folderVideos,
                            )
                        }
                    } else {
                        current.copy(status = match.exceptionOrNull()?.message ?: "匹配失败", selected = false)
                    }
                    progress = "正在识别 ${index + 1}/${entries.size}"
                }
                val planSource = items.toList()
                val planVideos = extras.videos.toList()
                val scanCandidates = planSource.map { item -> item.copy(
                    companionFiles = item.companionFiles.ifEmpty { extras.companions[item.file.id].orEmpty() },
                    isRoot = item.file.id == config.rootId,
                ) }
                val planned = withContext(Dispatchers.Default) {
                    applyOutputPlans(scanCandidates, config, planVideos)
                }
                ensureCurrentScan()
                if (!organizeSnapshotMatches(items.toList(), planSource, currentConfig(), scanConfig) ||
                    extras.videos.toList() != planVideos || planned.size != planSource.size
                ) {
                    scannedPolicy = null
                    progress = "扫描结果或设置已变化，请重新扫描"
                    return@launch
                }
                Snapshot.withMutableSnapshot {
                    items.indices.forEach { index -> items[index] = planned[index] }
                }
                scannedPolicy = config
                progress = ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (isOrganizeScanGenerationCurrent(scanGeneration, generation)) progress = "扫描已取消"
                throw e
            } catch (e: Exception) {
                if (isOrganizeScanGenerationCurrent(scanGeneration, generation)) progress = e.message ?: "扫描失败"
            } finally {
                if (isOrganizeScanGenerationCurrent(scanGeneration, generation)) scanning = false
            }
        }
    }

    fun cancelScan() {
        if (!scanning) return
        scanGeneration += 1
        scanJob?.cancel()
        items.clear()
        extras = com.cloud123.app.data.OrganizeExtras.Snapshot()
        scannedPolicy = null
        cleanDiscarded = false
        scanned = false
        progress = "扫描已取消"
        scanning = false
    }

    fun execute(preparedPlan: List<OrganizeCandidate>? = null) {
        val executionConfig = config
        val config = executionConfig
        val chosen = try { (preparedPlan ?: applyOutputPlans(items.toList(), config, extras.videos)).filter { it.selected && it.tmdbId > 0 && (it.episodes.isEmpty() || it.episodes.any { episode -> episode.selected }) } }
            catch (error: Exception) { toast = error.message ?: "命名预览失败"; return }
        if (executing || scanning || strategyBusy || searchBusy) return
        val scannedConfig = scannedPolicy
        if (scannedConfig == null || scannedConfig.rootId != config.rootId ||
            scannedConfig.excludeWords != config.excludeWords || scannedConfig.dropSuffixes != config.dropSuffixes ||
            scannedConfig.wordRules != config.wordRules || scannedConfig.wordRuleMode != config.wordRuleMode ||
            scannedConfig.specialKinds != config.specialKinds || scannedConfig.fixedMappings != config.fixedMappings ||
            scannedConfig.specialGroups != config.specialGroups) { toast = "请先完成扫描；来源、清理或识别规则变更后需重新扫描"; return }
        val drops = if (cleanDiscarded) extras.discarded.toList() else emptyList()
        if (chosen.isEmpty() && drops.isEmpty()) return
        try {
            com.cloud123.app.core.OrganizeNaming.validate(config.namingRules, config.customizationText)
            com.cloud123.app.core.RecognitionWords.validate(config.wordRules, config.wordRuleMode)
            com.cloud123.app.core.OrganizeCategories.validate(config.categoryRules)
            for (item in chosen) {
                fun checkName(name: String) = com.cloud123.app.core.OrganizeNaming.requireOutput(sanitize(name))
                if (config.archiveMode && !item.isRoot || item.file.isFolder && item.episodes.isEmpty()) checkName(organizeFolderName(item, config))
                if (!item.file.isFolder && item.episodes.isEmpty()) checkName(item.outputName)
                item.innerOutputs.forEach(::checkName)
                item.companionTargets.forEach { checkName(it.targetName) }
                for (episode in item.episodes.filter { it.selected }) {
                    checkName(episode.proposed(item.title))
                    if (config.archiveMode && config.seasonFolder) checkName(organizeSeasonName(item, episode.season, config))
                }
            }
        } catch (error: Exception) { toast = error.message ?: "命名规则无效"; return }
        val targetOwners = mutableMapOf<Pair<String, String>, String>()
        fun reserveTarget(parent: String, name: String, id: String): Boolean {
            val key = parent to sanitize(name).lowercase(java.util.Locale.ROOT)
            val previous = targetOwners.putIfAbsent(key, id)
            return previous == null || previous == id
        }
        for (item in chosen) {
            val mediaPath = organizeMediaPath(item, config)
            val targets = mutableListOf<Triple<String, String, String>>()
            if (item.file.isFolder && item.episodes.isEmpty()) {
                val folderParent = if (config.archiveMode && !item.isRoot) {
                    mediaPath.substringBeforeLast('/')
                } else {
                    "id:${item.file.parentId}"
                }
                targets += Triple(folderParent, organizeFolderName(item, config), item.file.id)
            }
            if (!item.file.isFolder && item.episodes.isEmpty()) targets += Triple(if (config.archiveMode) mediaPath else "id:${item.file.parentId}", item.outputName, item.file.id)
            if (item.mediaType != "tv") item.innerVideos.forEachIndexed { i, video ->
                val name = item.innerOutputs.getOrNull(i) ?: return@forEachIndexed
                targets += Triple(if (config.archiveMode) mediaPath else "id:${video.parentId}", name, video.id)
            }
            item.episodes.filter { it.selected }.forEach { episode ->
                val parent = if (!config.archiveMode) "id:${episode.file.parentId}" else mediaPath + (if (config.seasonFolder) "/${sanitize(organizeSeasonName(item, episode.season, config))}" else "")
                targets += Triple(parent, episode.proposed(item.title), episode.file.id)
            }
            item.companionTargets.forEach { companion ->
                val parent = if (!config.archiveMode) "id:${companion.file.parentId}" else
                    mediaPath + (if (item.episodes.isNotEmpty() && config.seasonFolder) "/${sanitize(organizeSeasonName(item, companion.season, config))}" else "")
                targets += Triple(parent, companion.targetName, companion.file.id)
            }
            if (targets.any { (parent, name, id) -> !reserveTarget(parent, name, id) }) {
                toast = "整理计划中仍有同名目标，无法可靠区分版本；请修改字段或逐项取消后重试"
                return
            }
        }
        val operationIds = chosen.flatMap { item ->
            listOf(item.file.id) + item.episodes.filter { it.selected }.map { it.file.id } +
                item.innerVideos.map { it.id } + listOfNotNull(item.innerVideo?.id) + item.companionTargets.map { it.file.id }
        }.toSet() + drops.map { it.id }
        val possibleCleanupFolders = if (config.cleanupSourceFolders) (chosen.flatMap { item ->
            listOf(item.file.parentId) + item.episodes.filter { it.selected }.map { it.file.parentId } +
                item.innerVideos.map { it.parentId } + item.companionTargets.map { it.file.parentId }
        } + drops.map { it.parentId }).filter { it != "0" && it != config.rootId }.toSet() else emptySet()
        if ((operationIds + possibleCleanupFolders).size > 2000) { toast = "本批超过2000项还原记录上限，请分批整理"; return }
        val startExecution: () -> Unit = {
        AppGraph.auth.ensureCurrent(screenToken)
        executing = true
        executeIndex = 0
        scope.launch {
            var ok = 0
            var failed = 0
            var unchanged = 0
            var moved = 0
            var action = 0
            var discardedCount = 0
            val rows = mutableListOf<OrganizeHistoryStore.Row>()
            val first = chosen.firstOrNull() ?: OrganizeCandidate(drops.first(), "后缀清理", year = "")
            val recordId = "${System.currentTimeMillis()}-${first.file.id}"
            val recordTime = System.currentTimeMillis()
            fun journal(row: OrganizeHistoryStore.Row) {
                AppGraph.auth.ensureCurrent(screenToken)
                val previous = rows.firstOrNull { it.fileId == row.fileId }
                rows.removeAll { it.fileId == row.fileId }
                rows.add(if (previous == null) row else row.copy(
                    originalName = previous.originalName, sourceParentId = previous.sourceParentId,
                    sourceChain = previous.sourceChain,
                ))
                // 请求前后均可回写；预期状态先落盘，取消/响应丢失后仍能按云端事实还原。
                OrganizeHistoryStore.append(context, OrganizeHistoryStore.Record(
                    recordId, first.file.id, first.file.name, first.title, recordTime, rows.toList(),
                    TmdbApi.posterUrl(first.posterPath), first.mediaType,
                ), account)
            }

            // 归档执行用的目录索引：只缓存本轮出现过的父目录，避免每个文件都重新列目录。
            val childCache = mutableMapOf<String, List<PanFile>>()
            val occupied = mutableMapOf<String, MutableSet<String>>()
            val folderCache = mutableMapOf<String, String>()
            val sourceParents = mutableSetOf<String>()
            val sourceFolders = mutableMapOf<String, Pair<PanFile, List<String>>>()

            suspend fun children(parentId: String): List<PanFile> {
                childCache[parentId]?.let { return it }
                val all = AppGraph.files.listAll(parentId)
                childCache[parentId] = all
                occupied.getOrPut(parentId) { all.map { it.name }.toMutableSet() }
                return all
            }

            suspend fun ensureFolder(parentId: String, name: String): String {
                val key = "$parentId/$name"
                folderCache[key]?.let { return it }
                val safe = sanitize(name)
                com.cloud123.app.core.OrganizeNaming.requireOutput(safe)
                val matching = children(parentId).filter { it.name == safe }
                require(matching.size <= 1 && matching.none { !it.isFolder }) { "归档路径存在同名冲突：$safe" }
                val existing = matching.singleOrNull()
                if (existing != null) {
                    folderCache["$parentId/$safe"] = existing.id
                    return existing.id
                }
                AppGraph.auth.ensureCurrent(screenToken)
                val id = AppGraph.files.mkdir(parentId, safe)
                folderCache["$parentId/$safe"] = id
                folderCache[key] = id
                childCache.remove(parentId)
                occupied.getOrPut(parentId) { mutableSetOf() }.add(safe)
                return id
            }

            suspend fun nameTaken(parentId: String, name: String): Boolean {
                children(parentId)
                return occupied[parentId]?.contains(name) == true
            }

            suspend fun ensurePath(parentId: String, segments: List<String>): String {
                var current = parentId
                segments.forEach { segment -> current = ensureFolder(current, segment) }
                return current
            }

            val moveGateway = com.cloud123.app.data.OrganizeRestore.gateway(AppGraph.files)
            val renameGateway = com.cloud123.app.data.RenameOperations.gateway(AppGraph.files)
            suspend fun captureSourceFolder(parent: String) {
                if (!config.cleanupSourceFolders || parent == "0" || parent == config.rootId || parent in sourceFolders) return
                val folder = moveGateway.info(parent) ?: error("原目录无法确认，未开始操作")
                require(folder.isFolder && !folder.trashed && !folder.isSystem) { "原目录不可用，未开始操作" }
                val chain = com.cloud123.app.data.OrganizeRestore.sourceChain(folder.parentId, AppGraph.files)
                sourceFolders[parent] = folder to chain
            }
            suspend fun moveAndRename(
                file: PanFile, targetParentId: String, targetName: String,
            ): Boolean = organizeAttempt {
                captureSourceFolder(file.parentId)
                val chain = if (file.parentId != targetParentId) com.cloud123.app.data.OrganizeRestore.sourceChain(file.parentId, AppGraph.files) else emptyList()
                val changed = com.cloud123.app.data.OrganizeMove.apply(file, targetParentId, targetName, moveGateway, chain, ::journal)
                if (changed && file.parentId != targetParentId) moved++
                occupied.getOrPut(targetParentId) { mutableSetOf() }.add(targetName)
                true
            }.getOrDefault(false).also {
                childCache.remove(file.parentId); childCache.remove(targetParentId)
            }

            suspend fun renameJournaled(file: PanFile, target: String) {
                com.cloud123.app.data.RenameOperations.apply(
                    com.cloud123.app.data.RenameHistoryItem(file.id, file.name, target, file.parentId), renameGateway,
                ) { journal(OrganizeHistoryStore.Row(file.id, file.name, target, file.isFolder, file.parentId, file.parentId)) }
                childCache.remove(file.parentId)
            }

            suspend fun followCompanions(item: OrganizeCandidate, videoId: String, parent: String, videoName: String) {
                val related = item.companionTargets.filter { it.videoId == videoId }
                if (related.isEmpty()) return
                val owner = moveGateway.info(videoId) ?: error("视频结果未确认，未继续处理附属文件")
                require(!owner.trashed && owner.parentId == parent && owner.name == videoName) { "视频已被移动或改名，未继续处理附属文件" }
                for (companion in related) {
                    action++; executeIndex = action; sourceParents += companion.file.parentId
                    if (companion.file.parentId == parent && companion.file.name == companion.targetName) unchanged++
                    else if (moveAndRename(companion.file, parent, companion.targetName)) ok++ else failed++
                }
            }

            suspend fun renameInnerVideo(item: OrganizeCandidate) {
                if (item.mediaType == "tv") return
                val videos = item.innerVideos.ifEmpty { listOfNotNull(item.innerVideo) }
                if (videos.isEmpty()) return
                val outputs = if (item.innerOutputs.size == videos.size) {
                    item.innerOutputs
                } else {
                    listOf(item.innerVideoOutput) + List((videos.size - 1).coerceAtLeast(0)) { "" }
                }
                videos.forEachIndexed { index, video ->
                    val rawTarget = outputs.getOrNull(index).orEmpty()
                    if (rawTarget.isBlank()) return@forEachIndexed
                    val target = sanitize(rawTarget)
                    action += 1
                    executeIndex = action
                    sourceParents += video.parentId
                    if (target == video.name) {
                        unchanged += 1
                        followCompanions(item, video.id, video.parentId, target)
                        return@forEachIndexed
                    }
                    if (nameTaken(video.parentId, target)) {
                        failed += 1
                        return@forEachIndexed
                    }
                    organizeAttempt { renameJournaled(video, target) }
                        .onSuccess {
                            ok += 1
                            journal(OrganizeHistoryStore.Row(video.id, video.name, target, false, video.parentId, video.parentId))
                            followCompanions(item, video.id, video.parentId, target)
                        }
                        .onFailure { failed += 1 }
                }
            }

            suspend fun archiveItem(item: OrganizeCandidate) {
                if (item.file.isFolder && !item.isRoot && item.episodes.isEmpty()) {
                    com.cloud123.app.data.FolderMoveGuard.check(item.file.id, config.rootId, moveGateway::info)
                }
                val category = organizeCategory(config, item)
                val segments = mutableListOf<String>()
                if (config.rootName !in ORGANIZE_CATEGORIES) segments += category
                if (config.collectionFolder && item.collectionName.isNotBlank()) {
                    segments += sanitize(item.collectionName)
                }
                val mediaFolder = sanitize(organizeFolderName(item, config))
                val selectedEpisodes = item.episodes.filter { it.selected }
                // 剧集全部取消勾选时视为不整理，不能把整个文件夹搬走。
                if (item.episodes.isNotEmpty() && selectedEpisodes.isEmpty()) return

                // 文件夹（电影合集 / 未解析出集数的剧集）整目录归档；单文件直接进媒体文件夹。
                if (item.episodes.isEmpty()) {
                    action += 1
                    executeIndex = action
                    sourceParents += item.file.parentId
                    if (item.file.isFolder) {
                        // 根直接选到电影文件夹时，不能把根再嵌进它自己；只在本来的父目录里改名。
                        val rootInfo = if (item.isRoot) organizeAttempt { AppGraph.files.info(item.file.id) }.getOrNull() else null
                        val parentId = if (item.isRoot) rootInfo?.parentId.orEmpty() else ensurePath(config.rootId, segments)
                        var folderReady = true
                        if (item.file.name == mediaFolder && (item.isRoot || item.file.parentId == parentId)) {
                            unchanged += 1
                        } else if (parentId.isNotBlank() && nameTaken(parentId, mediaFolder)) {
                            failed += 1
                            folderReady = false
                        } else if (item.isRoot && parentId.isBlank()) {
                            // 父目录未知时至少原地改名，绝不移动。
                            organizeAttempt { renameJournaled(item.file, mediaFolder) }
                                .onSuccess {
                                    ok += 1
                                    journal(OrganizeHistoryStore.Row(item.file.id, item.file.name, mediaFolder, true, item.file.parentId, item.file.parentId))
                                }
                                .onFailure {
                                    failed += 1
                                    folderReady = false
                                }
                        } else if (item.isRoot) {
                            organizeAttempt { renameJournaled(item.file, mediaFolder) }
                                .onSuccess {
                                    ok += 1
                                    journal(OrganizeHistoryStore.Row(item.file.id, item.file.name, mediaFolder, true, item.file.parentId, item.file.parentId))
                                }
                                .onFailure {
                                    failed += 1
                                    folderReady = false
                                }
                        } else if (moveAndRename(item.file, parentId, mediaFolder)) {
                            ok += 1
                        } else {
                            failed += 1
                            folderReady = false
                        }
                        if (folderReady) renameInnerVideo(item)
                    } else {
                        val folderId = ensurePath(config.rootId, segments + mediaFolder)
                        val target = sanitize(item.proposed)
                        if (item.file.parentId == folderId && item.file.name == target) {
                            unchanged += 1
                            followCompanions(item, item.file.id, folderId, target)
                        } else if (nameTaken(folderId, target)) {
                            failed += 1
                        } else if (moveAndRename(item.file, folderId, target)) {
                            ok += 1
                            followCompanions(item, item.file.id, folderId, target)
                        } else {
                            failed += 1
                        }
                    }
                    return
                }

                // 根就是这部剧：只在根下建季目录/改名，不能把根再嵌进新的剧名目录。
                val showFolderId = if (item.isRoot) config.rootId
                else ensurePath(config.rootId, segments + mediaFolder)
                selectedEpisodes.groupBy { it.season }.toSortedMap().forEach { (season, episodes) ->
                    val seasonFolderId = if (config.seasonFolder) {
                        ensureFolder(showFolderId, organizeSeasonName(item, season, config))
                    } else showFolderId
                    episodes.sortedBy { it.episode }.forEach { episode ->
                        action += 1
                        executeIndex = action
                        sourceParents += episode.file.parentId
                        val target = sanitize(episode.proposed(item.title))
                        if (episode.file.parentId == seasonFolderId && episode.file.name == target) {
                            unchanged += 1
                            followCompanions(item, episode.file.id, seasonFolderId, target)
                        } else if (nameTaken(seasonFolderId, target)) {
                            failed += 1
                        } else if (moveAndRename(episode.file, seasonFolderId, target)) {
                            ok += 1
                            followCompanions(item, episode.file.id, seasonFolderId, target)
                        } else {
                            failed += 1
                        }
                    }
                }
            }

            try {
            for (file in drops) {
                AppGraph.auth.ensureCurrent(screenToken)
                captureSourceFolder(file.parentId)
                val chain = com.cloud123.app.data.OrganizeRestore.sourceChain(file.parentId, AppGraph.files)
                com.cloud123.app.data.OrganizeDiscard.apply(file, chain, moveGateway::info,
                    { id -> AppGraph.auth.ensureCurrent(screenToken); AppGraph.files.trash(id) }, ::journal)
                discardedCount++; sourceParents += file.parentId
            }
            chosen.forEach { item ->
                AppGraph.auth.ensureCurrent(screenToken)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (config.archiveMode) {
                    organizeAttempt { archiveItem(item) }.onFailure { failed += 1 }
                } else {
                    if (item.episodes.isNotEmpty() && item.episodes.none { it.selected }) return@forEach
                    if (item.file.isFolder || item.episodes.isEmpty()) {
                        action += 1
                        executeIndex = action
                        val folderTarget = sanitize(item.proposed)
                        var folderReady = true
                        if (folderTarget == item.file.name) {
                            unchanged += 1
                        } else {
                            organizeAttempt { renameJournaled(item.file, folderTarget) }
                                .onSuccess {
                                    ok += 1
                                    journal(OrganizeHistoryStore.Row(item.file.id, item.file.name, folderTarget, item.file.isFolder, item.file.parentId, item.file.parentId))
                                }
                                .onFailure {
                                    failed += 1
                                    folderReady = false
                                }
                        }
                        if (folderReady) {
                            renameInnerVideo(item)
                            if (!item.file.isFolder) followCompanions(item, item.file.id, item.file.parentId, folderTarget)
                        }
                    }
                    item.episodes.filter { it.selected }.forEach { episode ->
                        action += 1
                        executeIndex = action
                        val target = sanitize(episode.proposed(item.title))
                        if (target == episode.file.name) {
                            unchanged += 1
                            followCompanions(item, episode.file.id, episode.file.parentId, target)
                        } else {
                            organizeAttempt { renameJournaled(episode.file, target) }
                                .onSuccess {
                                    ok += 1
                                    journal(OrganizeHistoryStore.Row(episode.file.id, episode.file.name, target, false, episode.file.parentId, episode.file.parentId))
                                    followCompanions(item, episode.file.id, episode.file.parentId, target)
                                }
                                .onFailure { failed += 1 }
                        }
                    }
                }
            }
            if (config.cleanupSourceFolders) {
                for (parent in sourceParents) {
                    val (folder, chain) = sourceFolders[parent] ?: continue
                    organizeAttempt {
                        val current = moveGateway.info(parent) ?: error("清理前原目录已不存在")
                        require(current.id == folder.id && current.name == folder.name && current.parentId == folder.parentId &&
                            current.isFolder && !current.trashed && !current.isSystem) { "原目录已变化，未清理" }
                        if (moveGateway.list(parent).isEmpty()) {
                            journal(OrganizeHistoryStore.Row(folder.id, folder.name, folder.name, true, folder.parentId, folder.parentId, chain))
                            AppGraph.auth.ensureCurrent(screenToken)
                            AppGraph.files.trash(parent)
                        }
                    }.onFailure { failed++ }
                }
            }
            if (rows.isNotEmpty()) {
                OrganizeHistoryStore.append(
                    context,
                    OrganizeHistoryStore.Record(
                        id = recordId,
                        folderId = first.file.id,
                        folderName = first.file.name,
                        title = first.title,
                        createdAt = recordTime,
                        rows = rows,
                        posterUrl = TmdbApi.posterUrl(first.posterPath),
                        mediaType = first.mediaType,
                    ), account,
                )
                history = OrganizeHistoryStore.load(context, account)
            }
            executing = false
            toast = when {
                chosen.isEmpty() && discardedCount > 0 -> "后缀清理完成"
                failed == 0 && ok == 0 -> if (config.archiveMode) "全部已在目标目录，无需整理" else "全部已符合标准名，无需整理"
                failed == 0 && moved > 0 -> "已归档 $moved 个文件" + if (unchanged > 0) "，$unchanged 个已就位" else ""
                failed == 0 -> "已整理 $ok 个文件" + if (unchanged > 0) "，$unchanged 个已是标准名" else ""
                ok == 0 -> "整理失败：$failed 个文件"
                else -> "完成 $ok 个文件，失败 $failed 个"
            }
            if (discardedCount > 0) toast += "；已将 $discardedCount 个明确后缀文件移入回收站"
            if (ok > 0 || discardedCount > 0) {
                delay(700)
                onFinished()
            }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { toast = "整理中断：${error.message}；已保存记录保留，请先核对云端" }
            finally {
                scannedPolicy = null
                cleanDiscarded = false
                history = OrganizeHistoryStore.load(context, account)
                executing = false
            }
        }
        }
        if (drops.isNotEmpty()) {
            discardConfirmation = drops
            pendingExecution = startExecution
        } else startExecution()
    }

    fun prepareAndExecute() {
        if (preparingExecution || executing || scanning || strategyBusy || searchBusy) return
        preparingExecution = true
        val source = items.toList()
        val sourceConfig = config
        val sourceVideos = extras.videos.toList()
        scope.launch {
            try {
                val planned = withContext(Dispatchers.Default) {
                    applyOutputPlans(source, sourceConfig, sourceVideos)
                }
                if (!organizeSnapshotMatches(items.toList(), source, config, sourceConfig) ||
                    extras.videos.toList() != sourceVideos || planned.size != source.size
                ) {
                    toast = "识别结果或设置已变化，请重试"
                    return@launch
                }
                execute(planned)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                toast = error.message ?: "整理计划无法生成，请重新扫描"
            } finally {
                preparingExecution = false
            }
        }
    }

    fun saveCandidate(
        index: Int,
        title: String,
        year: String,
        tmdbId: String,
        seasonText: String,
        startText: String,
    ) {
        val item = items.getOrNull(index) ?: return
        val targetFile = item.file
        val sourceConfig = config
        val cleanId = tmdbId.toIntOrNull() ?: 0
        val seasonNo = seasonText.toIntOrNull()?.coerceIn(1, 99) ?: 1
        val startNo = startText.toIntOrNull()?.coerceIn(1, 999) ?: 1
        // 识别时没取到分集（例如季目录没认出来）时，手动填季号/起始集要能救回来：
        // 重新递归读这个文件夹里的视频，按识别集号排序后从起始集依次编号。
        if (shouldReloadManualFolderEpisodes(item.file.isFolder, item.episodes.isNotEmpty(), seasonText, startText)) {
            val generation = scanGeneration
            val candidateSnapshot = item
            manualEpisodeReloadSequence += 1
            val requestId = manualEpisodeReloadSequence
            manualEpisodeReloadRequests = manualEpisodeReloadRequests + (targetFile.id to requestId)
            scope.launch {
                try {
                    val videos = mutableListOf<PanFile>()
                    val loadedResult = organizeAttempt { loadEpisodes(targetFile.id, targetFile.name, sourceConfig, videos) }
                    if (!isOrganizeManualReloadCurrent(
                            scanGeneration,
                            generation,
                            manualEpisodeReloadRequests[targetFile.id],
                            requestId,
                        )
                    ) return@launch
                    val currentIndex = items.indexOfFirst { it.file.id == targetFile.id }
                    if (currentIndex < 0) return@launch
                    if (items[currentIndex] != candidateSnapshot) return@launch
                    val loaded = loadedResult.getOrNull()
                    if (loaded == null) {
                        toast = loadedResult.exceptionOrNull()?.message ?: "读取剧集文件失败"
                        return@launch
                    }
                    if (videos.isEmpty()) {
                        toast = "这个文件夹里没找到视频文件"
                        return@launch
                    }
                    val recognizedById = loaded.associateBy { it.file.id }
                    val fullyRecognized = videos.size == recognizedById.size && videos.all { it.id in recognizedById }
                    val naturalOrder = videos.sortedWith { left, right -> compareOrganizeFileNamesNaturally(left.name, right.name) }
                    val recognizedOrder = loaded.sortedWith(compareBy({ it.season }, { it.episode }, { it.file.name }))
                        .map { it.file.id }
                    val orderedIds = mergeOrganizeRecognizedOrder(naturalOrder.map { it.id }, recognizedOrder)
                    val videosById = videos.associateBy { it.id }
                    val ordered = orderedIds.map { videosById.getValue(it) }
                    val plan = com.cloud123.app.core.manualEpisodePlan(
                        ordered.map { file ->
                            val recognized = recognizedById[file.id]
                            StrategyEpisode(
                                file.id,
                                recognized?.season ?: seasonNo,
                                recognized?.episode ?: startNo,
                                span = recognized?.span ?: 1,
                            )
                        },
                        seasonNo,
                        startNo,
                    )
                    if (plan.assignments.size != ordered.size) {
                        toast = plan.warnings.firstOrNull() ?: "手工季集输入无效"
                        return@launch
                    }
                    val eps = ordered.map { file ->
                        val assignment = plan.assignments.getValue(file.id)
                        recognizedById[file.id]?.copy(
                            season = assignment.season,
                            episode = assignment.episode,
                        ) ?: OrganizeEpisode(file, assignment.season, assignment.episode)
                    }
                    val current = items[currentIndex]
                    val sameTmdbId = cleanId == current.tmdbId
                    val orderedInnerVideos = eps.map { it.file }
                    items[currentIndex] = applyOutputNames(
                        current.copy(
                            title = title.trim(),
                            englishTitle = if (sameTmdbId) current.englishTitle else "",
                            year = year.trim(),
                            tmdbId = cleanId,
                            mediaType = "tv",
                            score = if (cleanId > 0) 1.0 else current.score,
                            posterPath = if (sameTmdbId) current.posterPath else "",
                            seasonCounts = if (sameTmdbId) current.seasonCounts else emptyMap(),
                            seasonDates = if (sameTmdbId) current.seasonDates else emptyMap(),
                            collectionName = if (sameTmdbId) current.collectionName else "",
                            genreIds = if (sameTmdbId) current.genreIds else "",
                            originalLanguage = if (sameTmdbId) current.originalLanguage else "",
                            originCountries = if (sameTmdbId) current.originCountries else "",
                            productionCountries = if (sameTmdbId) current.productionCountries else "",
                            status = "手动修改",
                            selected = cleanId > 0,
                            needsConfirmation = false,
                            episodes = eps,
                            innerVideos = orderedInnerVideos,
                        ),
                        sourceConfig,
                    )
                    val orderSource = if (fullyRecognized) "识别集号顺序" else "文件名顺序（含未识别文件）"
                    toast = "已读到 ${eps.size} 个视频，按${orderSource}从第 $seasonNo 季第 $startNo 集起编号"
                } finally {
                    if (manualEpisodeReloadRequests[targetFile.id] == requestId) {
                        manualEpisodeReloadRequests = manualEpisodeReloadRequests - targetFile.id
                    }
                }
            }
            return
        }
        // 只改标题 / 年份时保留识别出的多季结构；只有季号或起始集被改动才整体重排。
        val first = item.episodes.firstOrNull()
        val episodeNumberChanged = first != null &&
            (first.season != seasonNo || first.episode != startNo)
        val eps = if (episodeNumberChanged) {
            val plan = com.cloud123.app.core.manualEpisodePlan(
                item.episodes.map { StrategyEpisode(it.file.id, it.season, it.episode, span = it.span) }, seasonNo, startNo,
            )
            if (plan.assignments.size != item.episodes.size) {
                toast = plan.warnings.firstOrNull() ?: "手工季集输入无效"
                return
            }
            item.episodes.map { ep -> plan.assignments.getValue(ep.file.id).let { ep.copy(season = it.season, episode = it.episode) } }
        } else item.episodes
        // 手动改季号/起始集会整体重排，原季策略的分配已失效，必须清掉策略标记。
        val manualReset = episodeNumberChanged && item.strategyKind != SeasonStrategyKind.Default.name
        val type = when {
            eps.isNotEmpty() -> "tv"
            item.mediaType == "tv" -> "tv"
            cleanId > 0 -> "movie"
            else -> item.mediaType
        }
        val sameTmdbId = cleanId == item.tmdbId
        items[index] = applyOutputNames(
            item.copy(
                title = title.trim(),
                englishTitle = if (sameTmdbId) item.englishTitle else "",
                year = year.trim(),
                tmdbId = cleanId,
                mediaType = type,
                score = if (cleanId > 0) 1.0 else item.score,
                posterPath = if (sameTmdbId) item.posterPath else "",
                seasonCounts = if (sameTmdbId) item.seasonCounts else emptyMap(),
                seasonDates = if (sameTmdbId) item.seasonDates else emptyMap(),
                collectionName = if (sameTmdbId) item.collectionName else "",
                genreIds = if (sameTmdbId) item.genreIds else "",
                originalLanguage = if (sameTmdbId) item.originalLanguage else "",
                originCountries = if (sameTmdbId) item.originCountries else "",
                productionCountries = if (sameTmdbId) item.productionCountries else "",
                status = if (cleanId > 0) "手动修改" else item.status,
                selected = cleanId > 0,
                needsConfirmation = false,
                episodes = eps,
                strategyKind = if (manualReset) SeasonStrategyKind.Default.name else item.strategyKind,
                strategyLabel = if (manualReset) "" else item.strategyLabel,
                targetSeason = if (manualReset) 0 else item.targetSeason,
                episodeStart = if (manualReset) 0 else item.episodeStart,
                seasonOffset = if (manualReset) 0 else item.seasonOffset,
                episodeOffset = if (manualReset) 0 else item.episodeOffset,
                strategyWarnings = if (manualReset) emptyList() else item.strategyWarnings,
            ),
            config,
        )
    }

    suspend fun restoreOne(
        record: OrganizeHistoryStore.Record,
        selectedRows: List<OrganizeHistoryStore.Row>,
        blockedFiles: MutableSet<String> = mutableSetOf(),
    ): IntArray {
        AppGraph.auth.ensureCurrent(screenToken)
        val restoreGateway = com.cloud123.app.data.OrganizeRestore.gateway(AppGraph.files)
        var ok = 0
        var failed = 0
        var skipped = 0
        val pending = selectedRows.map { it.fileId }.toMutableSet()
        fun saveRemaining() {
            val selectedIds = selectedRows.map { it.fileId }.toSet()
            val currentRecord = OrganizeHistoryStore.load(context, account).firstOrNull { it.id == record.id } ?: record
            val kept = currentRecord.rows.filter { it.fileId !in selectedIds || it.fileId in pending }
            if (kept.isEmpty()) OrganizeHistoryStore.remove(context, record.id, account)
            else OrganizeHistoryStore.replaceRows(context, record.id, kept, account)
        }
        try {
            selectedRows.asReversed().forEach { row ->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (row.fileId in blockedFiles) { skipped++; return@forEach }
                organizeAttempt { com.cloud123.app.data.OrganizeRestore.restore(row, restoreGateway) { updated ->
                    val current = OrganizeHistoryStore.load(context, account).firstOrNull { it.id == record.id } ?: record
                    OrganizeHistoryStore.replaceRows(context, record.id, current.rows.map { if (it.fileId == updated.fileId) updated else it }, account)
                } }
                    .onSuccess { state ->
                        when (state) {
                            com.cloud123.app.data.OrganizeRestore.State.CHANGED -> { skipped++; blockedFiles += row.fileId } // 保留已变化项目，旧批次也不覆盖
                            else -> { ok++; pending.remove(row.fileId); saveRemaining() }
                        }
                    }.onFailure { failed++; blockedFiles += row.fileId }
            }
        } finally { saveRemaining() }
        return intArrayOf(ok, failed, skipped)
    }

    fun restore(record: OrganizeHistoryStore.Record, onlyRows: List<OrganizeHistoryStore.Row>? = null) {
        if (restoringId != null) return
        val selectedRows = onlyRows ?: record.rows
        if (selectedRows.isEmpty()) return
        restoringId = record.id
        scope.launch {
            val result = try { restoreOne(record, selectedRows) } finally { restoringId = null }
            history = OrganizeHistoryStore.load(context, account)
            restoringId = null
            val ok = result[0]
            val failed = result[1]
            val skipped = result[2]
            toast = when {
                ok == 0 && failed > 0 -> "还原失败：$failed 个文件"
                failed > 0 -> "已还原 $ok 个，失败 $failed 个"
                skipped > 0 -> "已还原 $ok 个，$skipped 个已被改名跳过"
                else -> "已还原 $ok 个文件"
            }
            if (ok > 0 && !restoreMode) {
                delay(700)
                scan()
            }
        }
    }

    fun restoreMany(records: List<OrganizeHistoryStore.Record>) {
        if (restoringId != null || records.isEmpty()) return
        restoringId = records.first().id
        scope.launch {
            var ok = 0
            var failed = 0
            var skipped = 0
            val blockedFiles = mutableSetOf<String>()
            try {
                records.sortedByDescending { it.updatedAt }.forEach { record ->
                    restoringId = record.id
                    val result = restoreOne(record, record.rows, blockedFiles)
                    ok += result[0]; failed += result[1]; skipped += result[2]
                }
            } finally { restoringId = null }
            history = OrganizeHistoryStore.load(context, account)
            restoringId = null
            toast = when {
                ok == 0 && failed > 0 -> "还原失败：$failed 个文件"
                failed > 0 -> "已还原 $ok 个，失败 $failed 个"
                skipped > 0 -> "已还原 $ok 个，$skipped 个已被改名跳过"
                else -> "已还原 $ok 个文件"
            }
            if (ok > 0 && !restoreMode) {
                delay(700)
                scan()
            }
        }
    }

    if (pendingExecution != null) OverlayDialog(
        show = true,
        title = "确认移入回收站？",
        onDismissRequest = { pendingExecution = null; discardConfirmation = emptyList() },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                Column {
                    Text("本次将移入回收站 ${discardConfirmation.size} 个后缀命中文件，并执行已选整理计划。不是永久删除；每项先保存还原记录。请确认清理预览属于本次范围。")
                    discardConfirmation.take(8).forEach { Text(it.name, fontSize = FontSize.caption) }
                    if (discardConfirmation.size > 8) Text("还有 ${discardConfirmation.size - 8} 项，请先在页面展开完整清单核对。", fontSize = FontSize.caption)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    TextButton(modifier = Modifier.fillMaxWidth(), 
                        text = "取消",
                        onClick = { pendingExecution = null; discardConfirmation = emptyList() },
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
                Box(Modifier.weight(1f)) {
                    TextButton(modifier = Modifier.fillMaxWidth(), 
                        text = "确认本次清理并整理",
                        onClick = {
                        val action = pendingExecution
                        pendingExecution = null; discardConfirmation = emptyList()
                        action?.invoke()
                    },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }
    }

    // 让选择器独占屏幕与返回事件，避免触摸空白处时操作到底下的整理页。
    if (pickerOpen) {
        OrganizeFolderPicker(
            selectedId = config.rootId,
            onClose = { pickerOpen = false },
            onPick = { id, name ->
                val changed = id != config.rootId
                if (persist(config.copy(rootId = id, rootName = name))) {
                    pickerOpen = false
                    if (changed) {
                        if (AppGraph.mediaLibraryScan.state.value.scanning) AppGraph.mediaLibraryScan.cancel()
                        // 根目录是媒体库索引的身份；换根时只清本机海报索引，绝不删除云盘文件。
                        AppGraph.mediaLibraryStore.clear()
                        items.clear()
                        scanned = false
                        scannedPolicy = null
                        cleanDiscarded = false
                        extras = com.cloud123.app.data.OrganizeExtras.Snapshot()
                    }
                }
            },
        )
        return
    }
    BackHandler(enabled = historyOpen) { historyOpen = false }
    if (settingsMode) {
        if (settingsEditor == "words") {
            OrganizeWordRulesScreen(
                lines = config.wordRules,
                mode = config.wordRuleMode,
                onBack = { settingsEditor = "" },
                onSave = { lines, mode ->
                    if (!persist(config.copy(wordRules = lines, wordRuleMode = mode))) return@OrganizeWordRulesScreen
                    settingsEditor = ""
                    toast = "识别词已保存"
                },
            )
            return
        }
        if (settingsEditor == "categories") {
            OrganizeCategoryRulesScreen(
                entries = config.categoryRules,
                onBack = { settingsEditor = "" },
                onSave = { categories ->
                    if (!persist(config.copy(categoryRules = categories))) return@OrganizeCategoryRulesScreen
                    settingsEditor = ""
                    toast = "二级分类已保存（${categories.size} 条）"
                },
            )
            return
        }
        if (settingsEditor == "naming") {
            OrganizeNamingRulesScreen(
                entries = config.namingRules,
                customizationText = config.customizationText,
                onBack = { settingsEditor = "" },
                onSave = { rules, custom ->
                    if (!persist(config.copy(namingRules = rules, customizationText = custom))) return@OrganizeNamingRulesScreen
                    settingsEditor = ""
                    toast = "命名规则已保存"
                },
            )
            return
        }
        if (settingsEditor == "fixed") {
            OrganizeFixedMappingsScreen(
                entries = config.fixedMappings,
                onBack = { settingsEditor = "" },
                onSave = { mappings ->
                    if (!persist(config.copy(fixedMappings = mappings))) return@OrganizeFixedMappingsScreen
                    settingsEditor = ""
                    toast = "固定映射已保存（${mappings.size} 条）"
                },
            )
            return
        }
        if (settingsEditor == "kinds") {
            OrganizeSpecialKindsScreen(
                entries = config.specialKinds,
                onBack = { settingsEditor = "" },
                onSave = { kinds ->
                    if (!persist(config.copy(specialKinds = kinds))) return@OrganizeSpecialKindsScreen
                    settingsEditor = ""
                    toast = "特别篇关键词已保存（${kinds.size} 类）"
                },
            )
            return
        }
        if (settingsEditor == "groups") {
            OrganizeSpecialGroupsScreen(
                entries = config.specialGroups,
                onBack = { settingsEditor = "" },
                onSave = { groups ->
                    if (!persist(config.copy(specialGroups = groups))) return@OrganizeSpecialGroupsScreen
                    settingsEditor = ""
                    toast = "特殊发布组已保存（${groups.size} 条）"
                },
            )
            return
        }
        if (settingsEditor == "cleanup") {
            OrganizeCleanupRulesScreen(
                config = config,
                onBack = { settingsEditor = "" },
                onSave = { excludeWords, suffixes, cleanupSourceFolders ->
                    if (!persist(
                        config.copy(
                            excludeWords = excludeWords,
                            dropSuffixes = suffixes,
                            cleanupSourceFolders = cleanupSourceFolders,
                        ),
                    )) return@OrganizeCleanupRulesScreen
                    settingsEditor = ""
                    toast = "清理规则已保存"
                },
            )
            return
        }
        OrganizeSettingsOverview(
            config = config,
            apiDraft = apiDraft,
            onApiDraftChange = { apiDraft = it; testMessage = "" },
            tmdbBaseDraft = tmdbBaseDraft,
            onTmdbBaseDraftChange = { tmdbBaseDraft = it; testMessage = "" },
            onClearTmdbBase = {
                tmdbBaseDraft = ""
                if (persist(config.copy(tmdbBaseUrl = ""))) {
                    testOk = true
                    testMessage = "已清空替代源"
                }
            },
            testing = testing,
            testMessage = testMessage,
            testOk = testOk,
            onTest = { runTest(apiDraft) },
            onSave = {
                if (!persist(config.copy(apiKey = apiDraft.trim(), tmdbBaseUrl = tmdbBaseDraft.trim()))) return@OrganizeSettingsOverview
                testOk = true
                testMessage = "已保存"
            },
            onPickRoot = { pickerOpen = true },
            onToggleCollection = { enabled ->
                if (!persist(config.copy(collectionFolder = enabled))) return@OrganizeSettingsOverview
                items.clear()
                scanned = false
            },
            onRestoreDefaults = {
                if (!persist(OrganizePrefs.Config(apiKey = config.apiKey, rootId = config.rootId, rootName = config.rootName))) return@OrganizeSettingsOverview
                toast = "已恢复内置默认规则"
            },
            onOpenCleanup = { settingsEditor = "cleanup" },
            onOpenWordRules = { settingsEditor = "words" },
            onOpenSpecialGroups = { settingsEditor = "groups" },
            onOpenSpecialKinds = { settingsEditor = "kinds" },
            onOpenFixedMappings = { settingsEditor = "fixed" },
            onOpenNaming = { settingsEditor = "naming" },
            onOpenCategories = { settingsEditor = "categories" },
            onInfo = { toast = it },
            onClose = onClose,
            toastMessage = toast,
        )
        return
    }

    if (restoreMode) {
        OrganizeRestoreScreen(
            records = history,
            restoringId = restoringId,
            onClose = onClose,
            onRestore = { record, rows -> restore(record, rows) },
            onRestoreMany = { restoreMany(it) },
            onDelete = { record ->
                OrganizeHistoryStore.remove(context, record.id, account)
                history = OrganizeHistoryStore.load(context, account)
                toast = "已删除整理记录"
            },
            onOpenSettings = onFinished,
            toastMessage = toast,
        )
        return
    }

    BackHandler(enabled = !historyOpen) { if (!preparingExecution) onClose() }

    val visibleCandidates by remember(items, confidenceFilter) {
        derivedStateOf {
            items.mapIndexedNotNull { index, candidate ->
                val visible = when (confidenceFilter) {
                    "待确认" -> candidate.tmdbId > 0 && candidate.needsConfirmation
                    "低置信度" -> isLowConfidenceOrganizeMatch(candidate.tmdbId, candidate.score)
                    "未匹配" -> candidate.tmdbId <= 0
                    else -> true
                }
                if (visible) index to candidate else null
            }
        }
    }
    data class SelectionSummary(
        val selectedFiles: Int,
        val selectedGroups: Int,
        val selectedCandidates: Int,
        val selectableCandidates: Int,
        val bulkSelectableCandidates: Int,
        val allSelected: Boolean,
    )
    val selectionSummary by remember(items, cleanDiscarded, extras.discarded.size) {
        derivedStateOf {
            var selectedFiles = if (cleanDiscarded) extras.discarded.size else 0
            var selectedGroups = 0
            var selectedCandidates = 0
            var selectedBulkCandidates = 0
            var bulkSelectableCandidates = 0
            items.forEach { item ->
                if (item.tmdbId > 0) {
                    if (item.selected) {
                        selectedGroups++
                        selectedFiles += (if (item.episodes.isNotEmpty()) item.episodes.count { it.selected }
                            else 1 + item.innerVideos.size) + item.companionTargets.size
                    }
                    if (isBulkOrganizeSelectionEligible(item.tmdbId, item.needsConfirmation, item.score)) {
                        bulkSelectableCandidates++
                        if (item.selected) {
                            selectedBulkCandidates++
                            selectedCandidates++
                        }
                    }
                }
            }
            SelectionSummary(
                selectedFiles = selectedFiles,
                selectedGroups = selectedGroups,
                selectedCandidates = selectedCandidates,
                selectableCandidates = bulkSelectableCandidates,
                bulkSelectableCandidates = bulkSelectableCandidates,
                allSelected = bulkSelectableCandidates > 0 && selectedBulkCandidates == bulkSelectableCandidates,
            )
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "整理预览",
            onBack = onClose,
            actions = {
                TextButton(
                    text = if (history.isEmpty()) "记录" else "记录 ${history.size}",
                    onClick = { history = OrganizeHistoryStore.load(context, account); historyOpen = true },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs)) {
                Text("TMDB 匹配 · 标准命名", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }

            if (!config.ready) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)
                            .clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MiuixSymbols.error1,
                            null,
                            modifier = Modifier.size(24.dp),
                            tint = MiuixTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("还不能开始整理", fontSize = FontSize.sub, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.error)
                            Spacer(Modifier.height(2.dp))
                            Text("先选择媒体库目录，才能开始整理", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        TextButton(
                            text = "去选择",
                            onClick = { pickerOpen = true },
                            enabled = !scanning && !executing && !strategyBusy,
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                        )
                    }
                    SettingsCard("媒体库") {
                        ArrowPreference(
                            title = "媒体库根目录",
                            summary = config.rootLabel,
                            startAction = { SettingsIcon(MiuixIcons.Symbol.FolderFill) },
                            onClick = { pickerOpen = true },
                            enabled = !scanning && !executing && !strategyBusy,
                        )
                    }
                    SettingsCard("识别与匹配") {
                        BasicComponent(
                            title = "TMDB API Key",
                            summary = if (config.apiKey.isBlank()) "未填写，仅按文件名整理" else "已保存 · 点击修改",
                            startAction = { SettingsIcon(MiuixIcons.Symbol.Ai) },
                            endActions = { Icon(if (expandedApi) MiuixSymbols.expandLess else MiuixSymbols.expandMore1, null) },
                            onClick = { expandedApi = !expandedApi },
                        )
                        if (expandedApi) {
                            Column(Modifier.padding(horizontal = Space.md)) {
                            OrganizeTextField(apiDraft, { apiDraft = it; testMessage = "" }, "粘贴 TMDB v3 API Key", KeyboardType.Password, password = true)
                            Spacer(Modifier.height(Space.sm))
                            OrganizeTextField(tmdbBaseDraft, { tmdbBaseDraft = it; testMessage = "" }, "TMDB 替代源地址（可选，如 https://example.com/3）", KeyboardType.Uri)
                            Spacer(Modifier.height(Space.sm))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    text = if (testing) "检测中…" else "测试连接",
                                    onClick = { runTest(apiDraft) },
                                    enabled = !testing,
                                    colors = ButtonDefaults.textButtonColors(
                                        color = Color.Transparent,
                                        textColor = MiuixTheme.colorScheme.primary,
                                        disabledColor = Color.Transparent,
                                    ),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                                    minWidth = 0.dp,
                                    minHeight = 34.dp,
                                )
                                Spacer(Modifier.weight(1f))
                                TextButton(
                                    text = "保存",
                                    onClick = {
                                        if (!persist(config.copy(apiKey = apiDraft.trim(), tmdbBaseUrl = tmdbBaseDraft.trim()))) return@TextButton
                                        testOk = true
                                        testMessage = "已保存"
                                    },
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    insideMargin = PaddingValues(horizontal = Space.lg, vertical = 8.dp),
                                    minWidth = 0.dp,
                                )
                            }
                            }
                        }
                        if (testMessage.isNotEmpty()) {
                            Text(testMessage, fontSize = FontSize.caption, color = if (testOk) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs))
                        }
                    }
                    Text(
                        "命名规则：{标题} ({年份}) {tmdb-编号}，整理前可逐项预览。",
                        fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.sm),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    // The action summary is a fixed sibling below this list, not an overlay: keep only a small scroll tail
                    // so the last candidate isn't hidden while avoiding a blank screen-sized gap before that summary.
                    contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.sm, bottom = Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    item { SmallTitle(text = "媒体库", modifier = Modifier.offset(x = -Space.md).padding(top = Space.xs)) }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            ArrowPreference(
                                title = "媒体库根目录",
                                summary = config.rootLabel,
                                startAction = { SettingsIcon(MiuixIcons.Symbol.FolderFill) },
                                endActions = { Text("更改", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { pickerOpen = true },
                                enabled = !scanning && !executing && !strategyBusy,
                            )
                        }
                    }
                    item { SmallTitle(text = "识别与匹配", modifier = Modifier.offset(x = -Space.md).padding(top = Space.xs)) }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            BasicComponent(
                                title = "TMDB API Key",
                                summary = if (config.apiKey.isBlank()) "未填写" else "已配置 · 点击展开",
                                startAction = { SettingsIcon(MiuixIcons.Symbol.Ai) },
                                endActions = { Icon(if (expandedApi) MiuixSymbols.expandLess else MiuixSymbols.expandMore1, null) },
                                onClick = { expandedApi = !expandedApi },
                            )
                            if (expandedApi) {
                                Column(Modifier.padding(horizontal = Space.md)) {
                                OrganizeTextField(apiDraft, { apiDraft = it; testMessage = "" }, "粘贴 TMDB v3 API Key", KeyboardType.Password, password = true)
                                Spacer(Modifier.height(Space.sm))
                                OrganizeTextField(tmdbBaseDraft, { tmdbBaseDraft = it; testMessage = "" }, "TMDB 替代源地址（可选，如 https://example.com/3）", KeyboardType.Uri)
                                if (tmdbBaseDraft.isNotEmpty() || config.tmdbBaseUrl.isNotEmpty()) {
                                    TextButton(
                                        text = "清空替代源",
                                        onClick = {
                                            tmdbBaseDraft = ""
                                            if (persist(config.copy(tmdbBaseUrl = ""))) {
                                                testOk = true
                                                testMessage = "已清空替代源"
                                            }
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.error,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
                                        minWidth = 0.dp,
                                        minHeight = 30.dp,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        text = if (testing) "检测中…" else "测试连接",
                                        onClick = { runTest(apiDraft) },
                                        enabled = !testing,
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.primary,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 8.dp),
                                        minWidth = 0.dp,
                                        minHeight = 34.dp,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        text = "保存",
                                        onClick = {
                                            if (!persist(config.copy(apiKey = apiDraft.trim(), tmdbBaseUrl = tmdbBaseDraft.trim()))) return@TextButton
                                            testOk = true
                                            testMessage = "已保存"
                                        },
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        insideMargin = PaddingValues(horizontal = Space.lg, vertical = 8.dp),
                                        minWidth = 0.dp,
                                    )
                                }
                                if (testMessage.isNotEmpty()) {
                                    Text(testMessage, fontSize = FontSize.caption, color = if (testOk) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error)
                                }
                                Spacer(Modifier.height(Space.xs))
                                }
                            }
                        }
                    }
                    item { SmallTitle(text = "归档目录", modifier = Modifier.offset(x = -Space.md).padding(top = Space.xs)) }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "开启后按分类 / 合集 / Season 建立目录并移动文件；关闭则只原地改名。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(horizontal = Space.md).padding(top = Space.sm),
                            )
                            ArchiveSwitchRow(
                                title = "移动到媒体库分类目录",
                                subtitle = if (config.rootName in ORGANIZE_CATEGORIES) {
                                    "根目录已是「${config.rootName}」，直接在其下建片名目录"
                                } else "电影 / 剧集分类由媒体类型决定",
                                checked = config.archiveMode,
                                onChecked = { persist(config.copy(archiveMode = it)) },
                            )

                            ArchiveSwitchRow(
                                title = "按 TMDB 合集建目录",
                                subtitle = "如「速度与激情合集」下再放单部电影",
                                checked = config.collectionFolder,
                                enabled = config.archiveMode,
                                onChecked = {
                                    if (!persist(config.copy(collectionFolder = it))) return@ArchiveSwitchRow
                                    // 合集名来自 TMDB 详情，切换后旧结果没有合集信息，必须重扫。
                                    items.clear()
                                    scanned = false
                                },
                            )

                            ArchiveSwitchRow(
                                title = "剧集按 Season 分目录",
                                subtitle = "每季一个 Season N 子目录",
                                checked = config.seasonFolder,
                                enabled = config.archiveMode,
                                onChecked = { persist(config.copy(seasonFolder = it)) },
                            )
                            if (config.archiveMode) {
                                Text(
                                    text = if (config.rootName in ORGANIZE_CATEGORIES) {
                                        "目标：${config.rootName} / [合集] / 片名 (年份) {tmdb-编号}" +
                                            if (config.seasonFolder) " / Season N" else ""
                                    } else {
                                        "目标：${config.rootName} / 电影或剧集 / [合集] / 片名 (年份) {tmdb-编号}" +
                                            if (config.seasonFolder) " / Season N" else ""
                                    },
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(horizontal = Space.md).padding(bottom = Space.sm),
                                )
                            }
                        }
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            BasicComponent(
                                title = when {
                                    scanning -> progress.ifEmpty { "正在扫描…" }
                                    scanned -> "已识别 ${items.count { it.tmdbId > 0 }}/${items.size} 项"
                                    else -> "扫描媒体库"
                                },
                                summary = if (scanning) "逐个查询 TMDB，请稍候" else if (config.archiveMode) "匹配影片，并按分类 / 合集 / 季归档" else "按文件夹名匹配影片，生成标准名称",
                                startAction = { SettingsIcon(MiuixIcons.Symbol.Ai) },
                                endActions = {
                                TextButton(
                                    text = if (scanning) "取消扫描" else if (scanned) "重新扫描" else "开始扫描",
                                    onClick = { if (scanning) cancelScan() else scan() },
                                    enabled = !executing,
                                    colors = ButtonDefaults.textButtonColors(
                                        color = Color.Transparent,
                                        textColor = MiuixTheme.colorScheme.primary,
                                        disabledColor = Color.Transparent,
                                    ),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                                    minWidth = 0.dp,
                                    minHeight = 34.dp,
                                )
                                },
                            )
                        }
                    }
                    if (scanned) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = Space.sm, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "识别结果", fontSize = FontSize.body, fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f),
                                )
                                if (items.isNotEmpty()) {
                                    TextButton(
                                        text = "海报墙",
                                        onClick = { wallOpen = true },
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.primary,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 4.dp),
                                        minWidth = 0.dp,
                                        minHeight = 34.dp,
                                    )
                                }
                            }
                        }
                        item {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                listOf("全部", "待确认", "低置信度", "未匹配").forEach { option ->
                                    TextButton(
                                        text = option,
                                        onClick = { confidenceFilter = option },
                                        colors = if (confidenceFilter == option) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 5.dp),
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                val filteredSelectable = visibleCandidates.filter {
                                    isBulkOrganizeSelectionEligible(it.second.tmdbId, it.second.needsConfirmation, it.second.score)
                                }
                                val filteredAllSelected = filteredSelectable.isNotEmpty() && filteredSelectable.all { it.second.selected }
                                TextButton(
                                    text = if (filteredAllSelected) "取消当前筛选" else "全选当前筛选",
                                    onClick = {
                                        Snapshot.withMutableSnapshot {
                                            filteredSelectable.forEach { (index, candidate) ->
                                                items[index] = candidate.copy(selected = !filteredAllSelected)
                                            }
                                        }
                                    },
                                    enabled = !executing && !preparingExecution && !scanning && filteredSelectable.isNotEmpty(),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 5.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                )
                            }
                        }
                        if (items.isEmpty() && !scanning) {
                            item {
                                Text(
                                    "没有扫描到条目", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(vertical = Space.lg),
                                )
                            }
                        }
                        if (extras.discarded.isNotEmpty()) {
                            item {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MiuixTheme.colorScheme.surface).padding(Space.md)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("后缀清理预览 · ${extras.discarded.size} 个文件", color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body)
                                            Text("默认不清理。仅确认后移入回收站，保留还原记录；此清单独立于媒体勾选。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
                                        }
                                        SelectionCheck(
                                            selected = cleanDiscarded,
                                            enabled = !scanning && !executing,
                                            onClick = { cleanDiscarded = !cleanDiscarded },
                                        )
                                    }
                                    TextButton(
                                        text = "${if (showDiscardFiles) "收起" else "查看全部清单"} · 跳过 ${extras.skipped} 项",
                                        onClick = { showDiscardFiles = !showDiscardFiles },
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.primary,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(vertical = Space.xs),
                                        minWidth = 0.dp,
                                        minHeight = 34.dp,
                                    )
                                }
                            }
                            if (showDiscardFiles) items(extras.discarded, key = { "discard:${it.id}" }) { file ->
                                Text("${file.name}（父目录ID ${file.parentId}） → 回收站", color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = FontSize.caption, modifier = Modifier.padding(horizontal = Space.md, vertical = 3.dp))
                            }
                        }
                        items(visibleCandidates, key = { it.second.candidateKey }) { (index, item) ->
                            CandidateRow(
                                item = item,
                                onToggle = { checked ->
                                    val currentIndex = items.indexOfFirst { it.candidateKey == item.candidateKey }
                                    if (currentIndex >= 0) items[currentIndex] = items[currentIndex].copy(selected = checked)
                                },
                                onEdit = { detailIndex = items.indexOfFirst { it.candidateKey == item.candidateKey }.takeIf { it >= 0 } },
                                onToggleEpisode = { epIndex, checked ->
                                    val currentIndex = items.indexOfFirst { it.candidateKey == item.candidateKey }
                                    if (currentIndex >= 0) {
                                        val current = items[currentIndex]
                                        val eps = current.episodes.toMutableList()
                                        eps[epIndex] = eps[epIndex].copy(selected = checked)
                                        items[currentIndex] = applyOutputNames(current.copy(episodes = eps), config)
                                    }
                                },
                                onEditEpisode = { epIndex ->
                                    items.indexOfFirst { it.candidateKey == item.candidateKey }.takeIf { it >= 0 }
                                        ?.let { editingEpisode = it to epIndex }
                                },
                                onPickEpisode = { epIndex ->
                                    items.indexOfFirst { it.candidateKey == item.candidateKey }.takeIf { it >= 0 }
                                        ?.let { episodePicker = it to epIndex }
                                },
                                archiveMode = config.archiveMode,
                                config = config,
                                categoryName = organizeCategory(config, item),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val fileCount = selectionSummary.selectedFiles
                    val selectableCount = selectionSummary.selectableCandidates
                    val selectedCount = selectionSummary.selectedCandidates
                    val allSelected = selectionSummary.allSelected
                    val bulkSelectableCount = selectionSummary.bulkSelectableCandidates
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.defaultColors(color = Color.Transparent),
                        insideMargin = PaddingValues(vertical = 4.dp),
                        onClick = if (!executing && !preparingExecution && bulkSelectableCount > 0) ({
                            val target = !allSelected
                            Snapshot.withMutableSnapshot {
                                items.indices.forEach { i ->
                                    if (isBulkOrganizeSelectionEligible(items[i].tmdbId, items[i].needsConfirmation, items[i].score)) {
                                        items[i] = items[i].copy(selected = target)
                                    }
                                }
                            }
                        }) else null,
                        showIndication = !executing && !preparingExecution && bulkSelectableCount > 0,
                    ) {
                        Text(
                            if (executing) "正在归档 $executeIndex/$fileCount"
                            else "可自动项已选 $selectedCount / $selectableCount",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            "${selectionSummary.selectedGroups} 组 · $fileCount 个文件" +
                                if (!executing && !preparingExecution && bulkSelectableCount > 0) {
                                    " · 点此${if (allSelected) "取消批量全选" else "全选可自动项"}"
                                } else "",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                    Button(
                        onClick = { prepareAndExecute() },
                        enabled = fileCount > 0 && scannedPolicy != null && !executing && !preparingExecution && !scanning && !strategyBusy && !searchBusy,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = Space.xl, vertical = 12.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        if (executing || preparingExecution) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                    foregroundColor = MiuixTheme.colorScheme.onPrimary,
                                ),
                                size = 16.dp,
                            )
                            Spacer(Modifier.width(Space.xs))
                        }
                        Text(
                            when {
                                preparingExecution -> "检查计划…"
                                executing -> "执行中"
                                config.archiveMode -> "执行归档"
                                else -> "执行整理"
                            },
                            fontSize = FontSize.body, fontWeight = FontWeight.Medium,
                            color = if (fileCount > 0 && !executing) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 110.dp).zIndex(10f))
        }

        if (preparingExecution) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(MiuixTheme.colorScheme.background.copy(alpha = 0.82f))
                    .clickable(enabled = true, onClick = {})
                    .zIndex(20f),
                contentAlignment = Alignment.Center,
            ) {
                Card {
                    Row(
                        modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.md),
                    ) {
                        CircularProgressIndicator(size = 22.dp)
                        Text("正在检查整批目标和冲突…", fontSize = FontSize.sub)
                    }
                }
            }
        }

        detailIndex?.let { index ->
            val item = items.getOrNull(index)
            if (item != null) {
                OrganizeDetailScreen(
                    item = item,
                    config = config,
                    version = detailVersion,
                    onBack = { detailIndex = null; episodePicker = null },
                    strategyBusy = strategyBusy,
                    onPickEpisode = { epIndex -> episodePicker = index to epIndex },
                    onApplyStrategy = { kind, targetSeason, episodeStart, seasonOffset, episodeOffset ->
                        if (!strategyBusy && item.episodes.isNotEmpty()) {
                            strategyBusy = true
                            val targetGeneration = scanGeneration
                            val targetKey = item.candidateKey
                            val sourceConfig = config
                            scope.launch {
                                try {
                                    organizeAttempt {
                                        if (kind == SeasonStrategyKind.Default) {
                                            val eps = item.episodes.map {
                                                it.copy(season = it.originalSeason, episode = it.originalEpisode)
                                            }
                                            val titledEps = if (namingFieldEnabled("tv", "episodeTitle", sourceConfig.namingRules)) {
                                                loadEpisodeTitles(sourceConfig.apiKey, item.tmdbId, eps)
                                            } else eps
                                            if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@organizeAttempt
                                            val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                            if (currentIndex < 0) return@organizeAttempt
                                            val current = items[currentIndex]
                                            items[currentIndex] = applyOutputNames(
                                                current.copy(
                                                    episodes = titledEps,
                                                    strategyKind = kind.name,
                                                    strategyLabel = "",
                                                    targetSeason = 0,
                                                    episodeStart = 0,
                                                    seasonOffset = 0,
                                                    episodeOffset = 0,
                                                    strategyWarnings = emptyList(),
                                                ),
                                                sourceConfig,
                                            )
                                            toast = "已重置为识别季集"
                                        } else {
                                            if (item.tmdbId <= 0) error("请先匹配 TMDB 条目")
                                            val details = AppGraph.tmdb.details(sourceConfig.apiKey, item.tmdbId, "tv")
                                            val structure = AppGraph.strategySources.resolve(
                                                tmdbId = item.tmdbId,
                                                title = item.title,
                                                englishTitle = item.englishTitle,
                                                year = item.year,
                                                tmdbSeasons = details.seasons,
                                                genreIds = details.genreIds,
                                            )
                                            val strategyEpisodes = item.episodes.map {
                                                StrategyEpisode(
                                                    id = it.file.id,
                                                    season = it.originalSeason,
                                                    episode = it.originalEpisode,
                                                    span = it.span,
                                                    name = it.file.name,
                                                    originalText = "S%02dE%02d".format(it.originalSeason, it.originalEpisode),
                                                )
                                            }
                                            val shift = if (targetSeason <= 0) {
                                                detectNamedSeasonShift(strategyEpisodes, structure)
                                            } else null
                                            val mappedEpisodes = if (shift == null) strategyEpisodes else strategyEpisodes.map {
                                                if (it.season == shift.from) it.copy(season = shift.to) else it
                                            }
                                            val plan = planSeasonStrategy(
                                                kind = kind,
                                                episodes = mappedEpisodes,
                                                structure = structure,
                                                targetSeason = targetSeason,
                                                episodeStart = episodeStart,
                                                seasonOffset = seasonOffset,
                                                episodeOffset = episodeOffset,
                                            ).let { base ->
                                                if (shift == null) base else base.copy(
                                                    warnings = base.warnings + "已按文件名「第 ${shift.to} 季」把 S%02d 重映射为 S%02d".format(shift.from, shift.to),
                                                )
                                            }
                                            val eps = item.episodes.map { ep ->
                                                val match = plan.assignments[ep.file.id]
                                                if (match == null) ep
                                                else ep.copy(season = match.season, episode = match.episode, selected = true)
                                            }
                                            val titledEps = if (namingFieldEnabled("tv", "episodeTitle", sourceConfig.namingRules)) {
                                                loadEpisodeTitles(sourceConfig.apiKey, item.tmdbId, eps)
                                            } else eps
                                            if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@organizeAttempt
                                            val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                            if (currentIndex < 0) return@organizeAttempt
                                            val current = items[currentIndex]
                                            items[currentIndex] = applyOutputNames(
                                                current.copy(
                                                    episodes = titledEps,
                                                    strategyKind = kind.name,
                                                    strategyLabel = kind.label,
                                                    targetSeason = targetSeason,
                                                    episodeStart = episodeStart,
                                                    seasonOffset = seasonOffset,
                                                    episodeOffset = episodeOffset,
                                                    strategyWarnings = plan.warnings,
                                                    selected = true,
                                                ),
                                                sourceConfig,
                                            )
                                            toast = if (plan.warnings.isEmpty()) {
                                                "已应用：${kind.label}"
                                            } else {
                                                "已应用：${kind.label}（${plan.warnings.size} 条提示）"
                                            }
                                        }
                                    }.onFailure { toast = it.message ?: "季策略执行失败" }
                                } finally {
                                    strategyBusy = false
                                }
                            }
                        }
                    },
                    onProbe = {
                        if (!strategyBusy) {
                            val target = organizeProbeTarget(item)
                            if (target == null) {
                                toast = "本组没有可识别元数据的视频文件"
                            } else {
                                strategyBusy = true
                                val targetGeneration = scanGeneration
                                val targetKey = item.candidateKey
                                val sourceConfig = config
                                scope.launch {
                                    try {
                                        organizeAttempt {
                                            val meta = MediaMetaRepository.probe(target)
                                                ?: error("读取不到视频元数据")
                                            val fields = probedFieldsOf(meta)
                                            if (fields.isEmpty()) error("没有读到可用的视频规格")
                                            if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@organizeAttempt
                                            val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                            if (currentIndex < 0) return@organizeAttempt
                                            val current = items[currentIndex]
                                            items[currentIndex] = applyOutputNames(
                                                current.copy(
                                                    probed = current.probed + fields,
                                                    status = "已识别元数据",
                                                ),
                                                sourceConfig,
                                            )
                                            toast = "已识别：" + listOf(
                                                fields["videoFormat"],
                                                fields["videoCodec"],
                                                fields["audioCodec"],
                                                fields["fps"]?.let { "${it}fps" },
                                            ).filterNotNull().filter { it.isNotBlank() }.joinToString(" / ")
                                        }.onFailure { toast = it.message ?: "识别元数据失败" }
                                    } finally {
                                        strategyBusy = false
                                    }
                                }
                            }
                        }
                    },
                    onCalibrate = { targetSeason, episodeStart ->
                        if (!strategyBusy && item.episodes.isNotEmpty()) {
                            strategyBusy = true
                            val targetGeneration = scanGeneration
                            val targetKey = item.candidateKey
                            val sourceConfig = config
                            scope.launch {
                                try {
                                    organizeAttempt {
                                        if (item.tmdbId <= 0) error("请先匹配 TMDB 条目")
                                        val details = AppGraph.tmdb.details(sourceConfig.apiKey, item.tmdbId, "tv")
                                        val structure = AppGraph.strategySources.resolve(
                                            tmdbId = item.tmdbId,
                                            title = item.title,
                                            englishTitle = item.englishTitle,
                                            year = item.year,
                                            tmdbSeasons = details.seasons,
                                            genreIds = details.genreIds,
                                        )
                                        val dateEpisodes = if (item.episodes.any { parseEpisodeAirDate(it.file.name) != null }) {
                                            val result = mutableMapOf<String, Pair<Int, Int>>()
                                            structure.seasons.filter { it.season >= 0 && it.count > 0 }.forEach { capacity ->
                                                organizeAttempt {
                                                    AppGraph.tmdb.seasonEpisodes(sourceConfig.apiKey, item.tmdbId, capacity.season)
                                                }.getOrDefault(emptyList()).forEach { meta ->
                                                    if (meta.airDate.isNotBlank()) {
                                                        result[meta.airDate] = capacity.season to meta.episode
                                                    }
                                                }
                                            }
                                            result
                                        } else emptyMap()
                                        val strategyEpisodes = item.episodes.map {
                                            StrategyEpisode(
                                                id = it.file.id,
                                                season = it.originalSeason,
                                                episode = it.originalEpisode,
                                                span = it.span,
                                                name = it.file.name,
                                                originalText = "S%02dE%02d".format(it.originalSeason, it.originalEpisode),
                                                airDate = parseEpisodeAirDate(it.file.name).orEmpty(),
                                            )
                                        }
                                        val shift = if (targetSeason <= 0) {
                                            detectNamedSeasonShift(strategyEpisodes, structure)
                                        } else null
                                        val mappedEpisodes = if (shift == null) strategyEpisodes else strategyEpisodes.map {
                                            if (it.season == shift.from) it.copy(season = shift.to) else it
                                        }
                                        val plan = calibrateToStructure(
                                            episodes = mappedEpisodes,
                                            structure = structure,
                                            targetSeason = targetSeason,
                                            airDateEpisodes = dateEpisodes,
                                        ).let { base ->
                                            if (shift == null) base else base.copy(
                                                warnings = base.warnings + "已按文件名「第 ${shift.to} 季」把 S%02d 重映射为 S%02d".format(shift.from, shift.to),
                                            )
                                        }
                                        val eps = item.episodes.map { ep ->
                                            val match = plan.assignments[ep.file.id]
                                            if (match == null) ep
                                            else ep.copy(season = match.season, episode = match.episode, selected = true)
                                        }
                                        val titledEps = if (namingFieldEnabled("tv", "episodeTitle", sourceConfig.namingRules)) {
                                            loadEpisodeTitles(sourceConfig.apiKey, item.tmdbId, eps)
                                        } else eps
                                        if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@organizeAttempt
                                        val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                        if (currentIndex < 0) return@organizeAttempt
                                        val current = items[currentIndex]
                                        items[currentIndex] = applyOutputNames(
                                            current.copy(
                                                episodes = titledEps,
                                                strategyKind = SeasonStrategyKind.Default.name,
                                                strategyLabel = "TMDB 校准",
                                                targetSeason = targetSeason,
                                                episodeStart = episodeStart,
                                                seasonOffset = 0,
                                                episodeOffset = 0,
                                                strategyWarnings = plan.warnings,
                                                selected = true,
                                            ),
                                            sourceConfig,
                                        )
                                        toast = if (plan.warnings.isEmpty()) {
                                            "已按 ${structure.sourceLabel} 校准季集"
                                        } else {
                                            "已校准，${plan.warnings.size} 条提示"
                                        }
                                    }.onFailure { toast = it.message ?: "TMDB 校准失败" }
                                } finally {
                                    strategyBusy = false
                                }
                            }
                        }
                    },
                    onSearch = {
                        detailIndex = null
                        searchFileId = null
                        searchQuery = item.title.ifBlank { item.file.name }
                        searchType = if (item.episodes.isNotEmpty() || item.mediaType == "tv") "tv" else "movie"
                        searchResults = emptyList()
                        searchError = ""
                        searchIndex = index
                    },
                    onSearchFile = { fileId ->
                        val targetFile = item.episodes.firstOrNull { it.file.id == fileId }?.file
                            ?: item.file.takeIf { it.id == fileId && !it.isFolder }
                        if (targetFile != null) {
                            searchFileId = fileId
                            // 预填解析后的片名，不要把分辨率/编码/扩展名整串丢给 TMDB。
                            searchQuery = parseMediaName(
                                targetFile.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode,
                            ).first.ifBlank {
                                targetFile.name.substringBeforeLast('.').ifBlank { targetFile.name }
                            }
                            searchType = if (item.mediaType == "tv" || item.episodes.isNotEmpty()) "tv" else "movie"
                            searchResults = emptyList()
                            searchError = ""
                            searchIndex = index
                        }
                    },
                    onEditBasic = { titleText, englishText, yearText, tmdbText ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        items[index] = applyOutputNames(
                            current.copy(
                                title = titleText,
                                englishTitle = englishText,
                                year = yearText,
                                tmdbId = tmdbText.toIntOrNull() ?: 0,
                            ),
                            config,
                        )
                    },
                    onEditField = { key, value ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        items[index] = applyOutputNames(
                            current.copy(fieldOverrides = current.fieldOverrides + (key to value)),
                            config,
                        )
                    },
                    onCategory = { name ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        items[index] = current.copy(categoryOverride = name)
                    },
                    onEditPlan = { target, start, seasonShift, episodeShift ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        if (current.episodes.isEmpty()) return@OrganizeDetailScreen
                        val plan = com.cloud123.app.core.manualEpisodePlan(current.episodes.map {
                            StrategyEpisode(it.file.id, it.originalSeason, it.originalEpisode, it.span)
                        }, target, start, seasonShift, episodeShift)
                        if (plan.assignments.isEmpty()) { toast = plan.warnings.joinToString("；"); return@OrganizeDetailScreen }
                        val mapped = current.episodes.map { episode ->
                            val assignment = plan.assignments.getValue(episode.file.id)
                            episode.copy(season = assignment.season, episode = assignment.episode)
                        }
                        items[index] = applyOutputNames(
                            current.copy(
                                episodes = mapped,
                                targetSeason = target,
                                episodeStart = start,
                                seasonOffset = seasonShift,
                                episodeOffset = episodeShift,
                            ),
                            config,
                        )
                    },
                    onEditFileField = { fileId, key, value ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        val episodeIndex = current.episodes.indexOfFirst { it.file.id == fileId }
                        if (key == "seasonEpisode" && episodeIndex >= 0) {
                            val episode = current.episodes[episodeIndex]
                            val parsed = parseEpisode(value, episode.season)
                            if (parsed != null) {
                                val eps = current.episodes.toMutableList()
                                eps[episodeIndex] = episode.copy(season = parsed.first, episode = parsed.second)
                                items[index] = applyOutputNames(current.copy(episodes = eps), config)
                            }
                        } else if (key == "episodeTitle" && episodeIndex >= 0) {
                            val eps = current.episodes.toMutableList()
                            eps[episodeIndex] = eps[episodeIndex].copy(episodeTitle = value)
                            items[index] = applyOutputNames(current.copy(episodes = eps), config)
                        } else {
                            val perFile = current.fileFieldOverrides.toMutableMap()
                            perFile[fileId] = perFile[fileId].orEmpty() + (key to value)
                            items[index] = applyOutputNames(current.copy(fileFieldOverrides = perFile), config)
                        }
                    },
                    onToggleEpisode = { epIndex, checked ->
                        val current = items.getOrNull(index) ?: return@OrganizeDetailScreen
                        val eps = current.episodes.toMutableList()
                        eps[epIndex] = eps[epIndex].copy(selected = checked)
                        items[index] = applyOutputNames(current.copy(episodes = eps), config)
                    },
                    onEditEpisode = { epIndex -> editingEpisode = index to epIndex },
                )
            }
        }

        editingIndex?.let { index ->
            val item = items.getOrNull(index)
            if (item != null) {
                OrganizeEditSheet(
                    item = item,
                    wordRules = config.wordRules,
                    wordRuleMode = config.wordRuleMode,
                    fixedMappings = config.fixedMappings,
                    specialGroups = config.specialGroups,
                    onDismiss = { editingIndex = null },
                    onSearch = {
                        val index = editingIndex
                        val target = index?.let { items.getOrNull(it) }
                        if (index != null && target != null) {
                            editingIndex = null
                            searchFileId = null
                            searchQuery = target.title.ifBlank { target.file.name }
                            searchType = if (target.episodes.isNotEmpty() || target.mediaType == "tv") "tv" else "movie"
                            searchResults = emptyList()
                            searchError = ""
                            searchIndex = index
                        }
                    },
                    onSave = { title, year, tmdbId, seasonText, startText ->
                        saveCandidate(index, title, year, tmdbId, seasonText, startText)
                        editingIndex = null
                    },
                )
            }
        }

        editingEpisode?.let { (itemIndex, epIndex) ->
            val item = items.getOrNull(itemIndex)
            val episode = item?.episodes?.getOrNull(epIndex)
            if (item != null && episode != null) {
                OrganizeEpisodeEditSheet(
                    episode = episode,
                    showTitle = item.title,
                    onDismiss = { editingEpisode = null },
                    onSave = { seasonNo, episodeNo, checked ->
                        val eps = item.episodes.toMutableList()
                        eps[epIndex] = episode.copy(season = seasonNo, episode = episodeNo, selected = checked)
                        items[itemIndex] = applyOutputNames(item.copy(episodes = eps), config)
                        editingEpisode = null
                    },
                )
            }
        }

        episodePicker?.let { (itemIndex, epIndex) ->
            val item = items.getOrNull(itemIndex)
            val episode = item?.episodes?.getOrNull(epIndex)
            if (item != null && episode != null) {
                OrganizeEpisodePickerSheet(
                    item = item,
                    episode = episode,
                    apiKey = config.apiKey,
                    onDismiss = { episodePicker = null },
                    onPick = { choice ->
                        val eps = item.episodes.toMutableList()
                        eps[epIndex] = episode.copy(
                            season = choice.season,
                            episode = choice.episode,
                            episodeTitle = choice.title,
                            airDate = choice.airDate,
                            selected = true,
                        )
                        items[itemIndex] = applyOutputNames(item.copy(episodes = eps), config)
                        episodePicker = null
                    },
                    onReset = {
                        val eps = item.episodes.toMutableList()
                        eps[epIndex] = episode.copy(
                            season = episode.originalSeason,
                            episode = episode.originalEpisode,
                            episodeTitle = "",
                            airDate = "",
                            selected = true,
                        )
                        items[itemIndex] = applyOutputNames(item.copy(episodes = eps), config)
                        episodePicker = null
                    },
                )
            }
        }

        searchIndex?.let { index ->
            val item = items.getOrNull(index)
            if (item != null) {
                val singleTarget = searchFileId?.let { id ->
                    item.episodes.firstOrNull { it.file.id == id }?.file
                        ?: item.file.takeIf { it.id == id && !it.isFolder }
                }
                OrganizeSearchScreen(
                    item = item,
                    targetLabel = singleTarget?.name.orEmpty(),
                    single = singleTarget != null,
                    query = searchQuery,
                    mediaType = searchType,
                    busy = searchBusy,
                    results = searchResults,
                    error = searchError,
                    onQueryChange = { searchQuery = it },
                    onTypeChange = {
                        searchType = it
                        searchResults = emptyList()
                        searchError = ""
                    },
                    onSearch = { runSearch(searchQuery, searchType) },
                    onApply = { match ->
                        if (!searchBusy) {
                            searchBusy = true
                            val targetGeneration = scanGeneration
                            val targetKey = item.candidateKey
                            val targetFileId = searchFileId
                            val sourceConfig = config
                            val requestedType = searchType
                            scope.launch {
                                try {
                                    organizeAttempt {
                                        AppGraph.tmdb.details(sourceConfig.apiKey, match.id, requestedType)
                                    }
                                        .onSuccess { details ->
                                            if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@onSuccess
                                            val initialIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                            if (initialIndex < 0) return@onSuccess
                                            val initialCurrent = items[initialIndex]
                                            if (targetFileId != null) {
                                                // 单文件改判：只重建目标文件，原组里其余集保持不动；新条目独立成组。
                                                val episode = initialCurrent.episodes.firstOrNull { it.file.id == targetFileId }
                                                val file = episode?.file
                                                    ?: initialCurrent.file.takeIf { it.id == targetFileId && !it.isFolder }
                                                if (file == null) {
                                                    searchError = "这个文件已不在当前组，请返回重试"
                                                    return@onSuccess
                                                }
                                                val parsed = parseEpisode(recognizedFileName(file.name, sourceConfig), 1) ?: (1 to 1)
                                                var freshEpisodes = if (details.mediaType == "tv") {
                                                    listOf(
                                                        OrganizeEpisode(
                                                            file = file,
                                                            season = parsed.first,
                                                            episode = parsed.second,
                                                            originalSeason = parsed.first,
                                                            originalEpisode = parsed.second,
                                                        ),
                                                    )
                                                } else {
                                                    emptyList()
                                                }
                                                if (freshEpisodes.isNotEmpty() &&
                                                    namingFieldEnabled("tv", "episodeTitle", sourceConfig.namingRules)
                                                ) {
                                                    freshEpisodes = loadEpisodeTitles(sourceConfig.apiKey, details.id, freshEpisodes)
                                                }
                                                if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@onSuccess
                                                val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                                if (currentIndex < 0) return@onSuccess
                                                val current = items[currentIndex]
                                                val currentEpisode = current.episodes.firstOrNull { it.file.id == targetFileId }
                                                val fresh = OrganizeCandidate(
                                                    file = file,
                                                    companionFiles = current.companionFiles.filter { it.parentId == file.parentId },
                                                    title = details.title.ifBlank { match.title },
                                                    englishTitle = details.englishTitle,
                                                    year = details.year,
                                                    tmdbId = details.id,
                                                    mediaType = details.mediaType,
                                                    episodes = freshEpisodes,
                                                    seasonCounts = details.seasons.associate { it.number to it.episodeCount },
                                                    seasonDates = details.seasons.associate { it.number to it.airDate },
                                                    score = 1.0,
                                                    posterPath = details.posterPath,
                                                    collectionName = details.collectionName,
                                                    genreIds = details.genreIds,
                                                    originalLanguage = details.originalLanguage,
                                                    originCountries = details.originCountries,
                                                    productionCountries = details.productionCountries,
                                                    status = "手动修改（单文件）",
                                                    selected = true,
                                                    needsConfirmation = false,
                                                    targetSeason = if (details.mediaType == "tv") parsed.first else 0,
                                                    fileFieldOverrides = current.fileFieldOverrides
                                                        .filterKeys { it == targetFileId },
                                                    categoryOverride = current.categoryOverride,
                                                )
                                                val remaining = if (currentEpisode != null) {
                                                    current.episodes.filterNot { it.file.id == targetFileId }
                                                } else {
                                                    emptyList()
                                                }
                                                val insertAt: Int
                                                if (remaining.isEmpty()) {
                                                    items.removeAt(currentIndex)
                                                    insertAt = currentIndex
                                                } else {
                                                    items[currentIndex] = applyOutputNames(current.copy(episodes = remaining), sourceConfig)
                                                    insertAt = currentIndex + 1
                                                }
                                                val freshCandidate = applyOutputNames(fresh, sourceConfig)
                                                items.add(insertAt.coerceIn(0, items.size), freshCandidate)
                                                detailIndex = items.indexOfFirst { it.candidateKey == freshCandidate.candidateKey }.takeIf { it >= 0 }
                                                detailVersion += 1
                                                searchIndex = null
                                                searchFileId = null
                                                toast = "已按${if (details.mediaType == "tv") "剧集" else "电影"}重建这个文件，并从原组拆出"
                                            } else {
                                                // 换条目为电影时清空分集；为剧集且含多季时保留原季集分组，并仅在启用集标题时拉取。
                                                val nextEpisodes = when {
                                                    details.mediaType == "movie" -> emptyList()
                                                    initialCurrent.episodes.isNotEmpty() -> {
                                                        val distinctSeasons = initialCurrent.episodes.map { it.season }.distinct()
                                                        val baseEps = if (distinctSeasons.size > 1) {
                                                            initialCurrent.episodes.map { ep ->
                                                                ep.copy(season = ep.originalSeason, episode = ep.originalEpisode)
                                                            }
                                                        } else {
                                                            val season = initialCurrent.episodes.first().season
                                                            initialCurrent.episodes.mapIndexed { i, ep ->
                                                                ep.copy(season = season, episode = i + 1)
                                                            }
                                                        }
                                                        if (namingFieldEnabled("tv", "episodeTitle", sourceConfig.namingRules)) {
                                                            loadEpisodeTitles(sourceConfig.apiKey, details.id, baseEps)
                                                        } else {
                                                            baseEps.map { it.copy(episodeTitle = "", airDate = "") }
                                                        }
                                                    }
                                                    else -> emptyList()
                                                }
                                                if (!isOrganizeScanGenerationCurrent(scanGeneration, targetGeneration)) return@onSuccess
                                                val currentIndex = items.indexOfFirst { it.candidateKey == targetKey }
                                                if (currentIndex < 0) return@onSuccess
                                                val current = items[currentIndex]
                                                val updated = current.copy(
                                                    title = details.title.ifBlank { match.title },
                                                    englishTitle = details.englishTitle,
                                                    year = details.year,
                                                    tmdbId = details.id,
                                                    mediaType = details.mediaType,
                                                    score = 1.0,
                                                    posterPath = details.posterPath,
                                                    collectionName = details.collectionName,
                                                    genreIds = details.genreIds,
                                                    originalLanguage = details.originalLanguage,
                                                    originCountries = details.originCountries,
                                                    productionCountries = details.productionCountries,
                                                    status = "手动修改",
                                                    selected = true,
                                                    needsConfirmation = false,
                                                    seasonCounts = details.seasons
                                                        .associate { it.number to it.episodeCount },
                                                    seasonDates = details.seasons
                                                        .associate { it.number to it.airDate },
                                                    episodes = nextEpisodes,
                                                )
                                                items[currentIndex] = applyOutputNames(updated, sourceConfig)
                                                detailVersion += 1
                                                searchIndex = null
                                                toast = "已改用 ${details.title}"
                                            }
                                        }
                                        .onFailure { searchError = it.message ?: "读取条目失败" }
                                } finally {
                                    searchBusy = false
                                }
                            }
                        }
                    },
                    onClose = {
                        if (!searchBusy) {
                            searchIndex = null
                            searchFileId = null
                        }
                    },
                )
            }
        }

        if (historyOpen) {
            OrganizeHistoryScreen(
                records = history,
                restoringId = restoringId,
                onClose = { historyOpen = false },
                onRestore = { confirmRestore = it },
                onDelete = { record ->
                    OrganizeHistoryStore.remove(context, record.id, account)
                    history = OrganizeHistoryStore.load(context, account)
                    toast = "已删除整理记录"
                },
            )
        }

        confirmRestore?.let { record ->
            OverlayDialog(
                show = true,
                title = "还原这次整理？",
                onDismissRequest = { confirmRestore = null },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        Text(
                            "将把 ${record.rows.size} 个文件改回原名" +
                                (if (record.rows.any { it.targetParentId.isNotEmpty() }) "并移回原目录" else "") +
                                "。已被再次改名或移动的文件会自动跳过。",
                            fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, lineHeight = 20.sp,
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            TextButton(text = "取消", onClick = { confirmRestore = null }, modifier = Modifier.fillMaxWidth())
                        }
                        Box(Modifier.weight(1f)) {
                            TextButton(
                                text = "还原",
                                onClick = {
                                            confirmRestore = null
                                            restore(record)
                                        },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                            )
                        }
                    }
                }
            }
        }

        if (wallOpen) {
            OrganizePosterWall(
                items = items,
                onClose = { wallOpen = false },
                onToggle = { candidateKey, checked ->
                    val index = items.indexOfFirst { it.candidateKey == candidateKey }
                    if (index >= 0 && items[index].tmdbId > 0) {
                        items[index] = items[index].copy(selected = checked)
                    }
                },
            )
        }

    }
}

@Composable
internal fun OrganizeSettingsTheme(content: @Composable () -> Unit) {
    // Keep these subpages on the app-wide Miuix palette. Replacing the primary accent here
    // made setup screens look like a separate product from Files, Settings, and Media Library.
    content()
}

@Composable
internal fun OrganizeSettingsOverview(
    config: OrganizePrefs.Config,
    apiDraft: String,
    onApiDraftChange: (String) -> Unit,
    tmdbBaseDraft: String = config.tmdbBaseUrl,
    onTmdbBaseDraftChange: (String) -> Unit = {},
    onClearTmdbBase: () -> Unit = {},
    testing: Boolean,
    testMessage: String,
    testOk: Boolean,
    onTest: () -> Unit,
    onSave: () -> Unit,
    onPickRoot: () -> Unit,
    onToggleCollection: (Boolean) -> Unit,
    onRestoreDefaults: () -> Unit,
    onOpenCleanup: () -> Unit,
    onOpenWordRules: () -> Unit,
    onOpenSpecialGroups: () -> Unit,
    onOpenSpecialKinds: () -> Unit,
    onOpenFixedMappings: () -> Unit,
    onOpenNaming: () -> Unit,
    onOpenCategories: () -> Unit,
    onInfo: (String) -> Unit,
    onClose: () -> Unit,
    toastMessage: String,
) = OrganizeSettingsTheme {
    var tmdbExpanded by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    val ready = config.ready
    val rootSelected = config.rootId.isNotBlank()
    BackHandler { onClose() }

    val readinessTitle = if (ready) "可以开始整理" else "还不能开始整理"
    val readinessDetail = when {
        !rootSelected -> "先选择媒体库目录，才能开始整理"
        config.apiKey.isBlank() -> "媒体库：${config.rootLabel} · 还需填写 TMDB Key"
        else -> "媒体库：${config.rootLabel} · TMDB 已填写"
    }
    val statusText = when {
        config.apiKey.isBlank() -> "未填写"
        testing -> "测试中"
        testOk -> "连接正常"
        testMessage.isNotEmpty() -> "Key 无效"
        else -> "已填写"
    }
    val statusColor = when {
        testing -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        testOk -> MiuixTheme.colorScheme.primary
        testMessage.isNotEmpty() -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurfaceVariantActions
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "整理设置",
            onBack = onClose,
            modifier = Modifier.navigationBarsPadding(),
        ) {

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(bottom = Space.xl),
            ) {
                Spacer(Modifier.height(Space.xs))
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsIcon(
                            if (ready) MiuixIcons.Symbol.Ok else MiuixIcons.Symbol.Error1,
                            danger = !ready,
                        )
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(
                                readinessTitle,
                                fontSize = FontSize.sub,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                readinessDetail,
                                fontSize = FontSize.caption,
                                lineHeight = 17.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        if (!rootSelected) {
                            TextButton(
                                text = "去选择",
                                onClick = onPickRoot,
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.primary,
                                    disabledColor = Color.Transparent,
                                ),
                                insideMargin = PaddingValues(horizontal = Space.xs, vertical = 6.dp),
                                minWidth = 0.dp,
                                minHeight = 34.dp,
                            )
                        }
                    }
                }

                SettingsSectionTitle("媒体库", "按当前网盘独立生效")
                SettingsCardContent {
                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.FolderFill,
                        label = "媒体库目录",
                        value = config.rootLabel,
                        onClick = onPickRoot,
                    )

                    SwitchPreference(
                        checked = config.collectionFolder,
                        onCheckedChange = onToggleCollection,
                        title = "按合集分目录",
                        startAction = { SettingsIcon(MiuixIcons.Symbol.Favorites) },
                    )
                }

                SettingsSectionTitle("识别与匹配", "跨网盘共用 · 改动下次整理生效")
                SettingsCardContent {
                    BasicComponent(
                        title = "TMDB API Key",
                        summary = statusText,
                        summaryColor = BasicComponentDefaults.summaryColor(statusColor),
                        startAction = { SettingsIcon(MiuixIcons.Symbol.Ai) },
                        endActions = { Icon(if (tmdbExpanded) MiuixSymbols.expandLess else MiuixSymbols.expandMore1, null) },
                        onClick = { tmdbExpanded = !tmdbExpanded },
                    )
                    if (tmdbExpanded) {
                        Column(Modifier.padding(horizontal = Space.md)) {
                        OrganizeTextField(
                            apiDraft,
                            onApiDraftChange,
                            "TMDB API Key",
                            KeyboardType.Password,
                            password = true,
                        )
                        Spacer(Modifier.height(Space.sm))
                        OrganizeTextField(
                            tmdbBaseDraft,
                            onTmdbBaseDraftChange,
                            "TMDB 替代源地址（可选，如 https://example.com/3）",
                            KeyboardType.Uri,
                        )
                        if (tmdbBaseDraft.isNotEmpty() || config.tmdbBaseUrl.isNotEmpty()) {
                            TextButton(
                                text = "清空替代源",
                                onClick = onClearTmdbBase,
                                enabled = !testing,
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.error,
                                    disabledColor = Color.Transparent,
                                ),
                                insideMargin = PaddingValues(horizontal = Space.xs, vertical = 4.dp),
                                minWidth = 0.dp,
                                minHeight = 30.dp,
                            )
                        }
                        Spacer(Modifier.height(Space.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            SettingsActionButton(
                                text = "保存",
                                primary = false,
                                enabled = !testing && (apiDraft.trim() != config.apiKey || tmdbBaseDraft.trim() != config.tmdbBaseUrl),
                                modifier = Modifier.weight(1f),
                                onClick = onSave,
                            )
                            SettingsActionButton(
                                text = if (testing) "测试中…" else "测试连接",
                                primary = true,
                                enabled = !testing && apiDraft.trim().isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = onTest,
                            )
                        }
                        if (testMessage.isNotEmpty()) {
                            Spacer(Modifier.height(Space.xs))
                            Text(
                                testMessage,
                                fontSize = FontSize.caption,
                                color = if (testOk) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(Space.xs))
                        }
                    }

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Folder,
                        label = "二级分类",
                        value = "${config.categoryRules.size} 条",
                        onClick = onOpenCategories,
                    )

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Edit,
                        label = "识别词",
                        value = "${config.wordRules.count { it.isNotBlank() }} 条",
                        onClick = onOpenWordRules,
                    )

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Tv,
                        label = "固定映射",
                        value = "${config.fixedMappings.size} 条",
                        onClick = onOpenFixedMappings,
                    )

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Favorites,
                        label = "特殊发布组",
                        value = "${config.specialGroups.size} 组",
                        onClick = onOpenSpecialGroups,
                    )

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Tags,
                        label = "特别篇关键词",
                        value = "${config.specialKinds.size} 类",
                        onClick = onOpenSpecialKinds,
                    )
                }

                SettingsSectionTitle("命名与清理", "跨网盘共用")
                SettingsCardContent {
                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Edit,
                        label = "文件名与文件夹名",
                        onClick = onOpenNaming,
                    )

                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Delete,
                        label = "清理规则",
                        value = if (config.cleanupSourceFolders) "自动回收" else "保留空目录",
                        onClick = onOpenCleanup,
                    )
                }

                SettingsSectionTitle("维护")
                SettingsCardContent {
                    SettingsEntryRow(
                        icon = MiuixIcons.Symbol.Undo,
                        label = "恢复默认规则",
                        danger = true,
                        onClick = { confirmRestore = true },
                    )
                }
            }
        }

        if (toastMessage.isNotEmpty()) {
            PageMessage(toastMessage, Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp))
        }
    }

    if (confirmRestore) {
        OverlayDialog(
            show = true,
            title = "恢复默认规则",
            onDismissRequest = { confirmRestore = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        "清理规则、识别规则和命名规则会恢复成默认值，你改过的部分会丢失。\n\nTMDB Key 和媒体库目录不会改动。",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 21.sp,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(text = "取消", onClick = { confirmRestore = false }, modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            text = "恢复默认",
                            onClick = {
                                        confirmRestore = false
                                        onRestoreDefaults()
                                    },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onError),
                        )
                    }
                }
            }
        }
    }
}

// 整理设置/预览与「我的」页共用同一套 PreferenceGroup/PreferenceIcon：
// 黑色粗线条图标、无圆底、卡片左右 Space.md、行内边距用组件默认值。
@Composable
private fun SettingsSectionTitle(title: String, detail: String = "") {
    SmallTitle(text = title, modifier = Modifier.padding(top = Space.xs))
    if (detail.isNotEmpty()) Text(detail, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = Space.lg, bottom = Space.xs))
}

@Composable
private fun SettingsCardContent(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
        content = content,
    )
}

@Composable
private fun SettingsIcon(icon: VariableSymbol, danger: Boolean = false) {
    PreferenceIcon(icon, tint = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onBackground)
}

@Composable
private fun SettingsEntryRow(
    icon: VariableSymbol,
    label: String,
    value: String = "",
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    ArrowPreference(
        title = label,
        titleColor = BasicComponentDefaults.titleColor(if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface),
        endActions = { if (value.isNotEmpty()) Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        startAction = { SettingsIcon(icon, danger = danger) },
        onClick = onClick,
    )
}

@Composable
private fun SettingsActionButton(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(Control.buttonHeight),
        colors = if (primary) ButtonDefaults.buttonColorsPrimary()
            else ButtonDefaults.buttonColors(),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(text, color = if (primary) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface) }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    PreferenceGroup(title, content)
}

@Composable
private fun ArchiveSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onChecked,
        title = title,
        summary = subtitle,
        enabled = enabled,
    )
}

@Composable
private fun OrganizeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    password: Boolean = false,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = placeholder,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * 整理详情页：点候选卡进入，整页校对一部片 / 一部剧。
 * 顶部分段「媒体信息 / 季集 / 文件预览」，字段改动先留在本页草稿，点「保存」回写并重算命名；
 * 搜索纠错在导航栏，选用 TMDB 条目后回到整理列表看到新名字。视觉按鸿蒙 OrganizeDetailPage。
 */
@Composable
internal fun OrganizeDetailScreen(
    item: OrganizeCandidate,
    config: OrganizePrefs.Config,
    version: Int = 0,
    onBack: () -> Unit,
    strategyBusy: Boolean = false,
    onPickEpisode: (Int) -> Unit = {},
    onApplyStrategy: (SeasonStrategyKind, Int, Int, Int, Int) -> Unit = { _, _, _, _, _ -> },
    onCalibrate: (Int, Int) -> Unit = { _, _ -> },
    onProbe: () -> Unit = {},
    onSearch: () -> Unit,
    onSearchFile: (String) -> Unit = {},
    onEditBasic: (title: String, englishTitle: String, year: String, tmdbId: String) -> Unit = { _, _, _, _ -> },
    onEditField: (key: String, value: String) -> Unit = { _, _ -> },
    onCategory: (name: String) -> Unit = {},
    onEditPlan: (targetSeason: Int, episodeStart: Int, seasonOffset: Int, episodeOffset: Int) -> Unit =
        { _, _, _, _ -> },
    onEditFileField: (fileId: String, key: String, value: String) -> Unit = { _, _, _ -> },
    onToggleEpisode: (Int, Boolean) -> Unit,

    onEditEpisode: (Int) -> Unit,
) {
    BackHandler { onBack() }
    val parsed = remember(item.file.id, config) {
        runCatching { parseMediaName(item.file.name, config.wordRules, config.fixedMappings, config.specialGroups, config.wordRuleMode) }.getOrElse { item.title to item.year }
    }
    var title by remember(item.file.id, version) { mutableStateOf(item.title.ifBlank { parsed.first }) }
    var englishTitle by remember(item.file.id, version) { mutableStateOf(item.englishTitle) }
    var year by remember(item.file.id, version) { mutableStateOf(item.year.ifBlank { parsed.second }) }
    var tmdbId by remember(item.file.id, version) { mutableStateOf(item.tmdbId.takeIf { it > 0 }?.toString().orEmpty()) }
    var season by remember(item.file.id, version) {
        mutableStateOf(item.targetSeason.takeIf { it > 0 }?.toString().orEmpty())
    }
    var startEpisode by remember(item.file.id, version) {
        mutableStateOf(item.episodeStart.takeIf { it > 0 }?.toString().orEmpty())
    }
    var seasonOffset by remember(item.file.id, version) { mutableStateOf(item.seasonOffset.toString()) }
    var episodeOffset by remember(item.file.id, version) { mutableStateOf(item.episodeOffset.toString()) }
    var seasonDirty by remember(item.file.id, version) { mutableStateOf(false) }
    var episodeDirty by remember(item.file.id, version) { mutableStateOf(false) }
    var strategyMenu by remember { mutableStateOf(false) }
    var tab by remember(item.file.id) { mutableStateOf("info") }
    var seasonOpen by remember(item.file.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var seasonTouched by remember(item.file.id) { mutableStateOf(false) }
    var showAllFiles by remember(item.file.id) { mutableStateOf(false) }
    val isTv = item.episodes.isNotEmpty() || item.mediaType == "tv"
    val tabs = if (isTv) listOf("info" to "媒体信息", "season" to "季集", "files" to "剧集预览")
    else listOf("info" to "媒体信息", "files" to "文件预览")
    val seasonNumbers = remember(item.episodes) { item.episodes.map { it.season }.distinct().sorted() }
    val singleSeason = seasonNumbers.size == 1
    val openSeasons = if (!seasonTouched && singleSeason) seasonNumbers.toSet() else seasonOpen
    val fileTargetCounts = remember(item.innerOutputs) { item.innerOutputs.groupingBy { it }.eachCount() }
    val episodeTargetCounts = remember(item.episodes, config) {
        item.episodes.filter { it.selected }.groupingBy { ep ->
            val parent = if (config.archiveMode) {
                if (config.seasonFolder) organizeSeasonName(item, ep.season, config) else "show"
            } else ep.file.parentId
            parent to ep.proposed(item.title)
        }.eachCount()
    }
    val previewName = item.proposed // 已保存计划，与列表和执行共用命名结果。

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = title.ifBlank { item.file.name },
            onBack = onBack,
            actions = {
                PageIconButton(onClick = onSearch) {
                    Icon(MiuixSymbols.search, "搜索纠错", Modifier.size(23.dp))
                }
                Spacer(Modifier.width(4.dp))
                PageIconButton(onClick = onProbe, enabled = !strategyBusy) {
                    Icon(
                        MiuixSymbols.ai,
                        "识别元数据",
                        Modifier.size(23.dp),
                        tint = if (!strategyBusy) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
                    )
                }
                if (isTv) {
                    Spacer(Modifier.width(4.dp))
                    Box {
                        PageIconButton(onClick = { strategyMenu = true }, enabled = !strategyBusy) {
                            Icon(
                                MiuixSymbols.more,
                                "季策略",
                                Modifier.size(23.dp),
                                tint = if (!strategyBusy) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
                            )
                        }
                        if (strategyMenu) {
                            OverlayListPopup(
                                show = true,
                                onDismissRequest = { strategyMenu = false },
                            ) {
                                ListPopupColumn {
                                    SeasonStrategyKind.entries.forEach { kind ->
                                        val current = item.strategyKind == kind.name
                                        BasicComponent(
                                            title = (if (current) "✓ " else "") + kind.label,
                                            onClick = {
                                                strategyMenu = false
                                                onApplyStrategy(
                                                    kind,
                                                    if (kind == SeasonStrategyKind.Merge) season.toIntOrNull() ?: 0 else 0,
                                                    if (kind == SeasonStrategyKind.Merge) startEpisode.toIntOrNull() ?: 0 else 0,
                                                    seasonOffset.toIntOrNull() ?: 0,
                                                    episodeOffset.toIntOrNull() ?: 0,
                                                )
                                            },
                                            titleColor = BasicComponentDefaults.titleColor(if (current) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface),
                                        )
                                    }
                                    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                                    Text(
                                        "拆分/合并会自动按 CureTMDb → Bangumi 续集链 → TMDB 官方季 的顺序找分季结构；失败时回落到 TMDB。",
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        lineHeight = 17.sp,
                                        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm).width(280.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text(
                    if (isTv) "剧集 · ${item.episodes.size} 集" else "电影",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            TabRowWithContour(
                tabs = tabs.map { it.second },
                selectedTabIndex = tabs.indexOfFirst { it.first == tab }.coerceAtLeast(0),
                modifier = Modifier.padding(horizontal = Space.md),
                maxWidth = 200.dp,
                onTabSelected = { tab = tabs[it].first },
            )
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)

            when (tab) {
                "season" -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                                .shadow(2.dp, RoundedCornerShape(Radius.lg))
                                .clip(RoundedCornerShape(Radius.lg))
                                .background(MiuixTheme.colorScheme.surface)
                                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                                .padding(Space.md),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "当前策略：" + if (
                                            item.strategyKind == SeasonStrategyKind.Default.name || item.strategyLabel.isBlank()
                                        ) "默认策略（识别季集）" else item.strategyLabel,
                                        fontSize = FontSize.sub,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                                if (item.tmdbId > 0) {
                                    TextButton(
                                        text = "TMDB 校准",
                                        onClick = {
                                            val target = if (seasonDirty) season.toIntOrNull() ?: 0 else item.targetSeason
                                            val start = if (episodeDirty) startEpisode.toIntOrNull() ?: 0 else item.episodeStart
                                            seasonDirty = false
                                            episodeDirty = false
                                            onCalibrate(target, start)
                                        },
                                        enabled = !strategyBusy,
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.primary,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                                        minWidth = 0.dp,
                                        minHeight = 34.dp,
                                    )
                                }
                                if (item.strategyKind != SeasonStrategyKind.Default.name ||
                                    item.targetSeason > 0 || item.episodeStart > 0 ||
                                    item.seasonOffset != 0 || item.episodeOffset != 0
                                ) {
                                    TextButton(
                                        text = "重置",
                                        onClick = {
                                            season = ""
                                            startEpisode = ""
                                            seasonOffset = "0"
                                            episodeOffset = "0"
                                            seasonDirty = false
                                            episodeDirty = false
                                            onApplyStrategy(SeasonStrategyKind.Default, 0, 0, 0, 0)
                                        },
                                        enabled = !strategyBusy,
                                        colors = ButtonDefaults.textButtonColors(
                                            color = Color.Transparent,
                                            textColor = MiuixTheme.colorScheme.primary,
                                            disabledColor = Color.Transparent,
                                        ),
                                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                                        minWidth = 0.dp,
                                        minHeight = 34.dp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "目标季、起始集留空就跟随识别结果；填了起始集时第一个文件取该集号，其后文件依次 +1。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                lineHeight = 17.sp,
                            )
                            Text(
                                "「合并：多季合并一季」会采用这里的目标季；没有分季结构时再用起始集顺序编号，留空则自动。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                lineHeight = 17.sp,
                            )
                            Text(
                                "「TMDB 校准」按官方分集清单给每个文件对季集（综艺按播出日期对集时先点它），对不上的会在文件行提示，展开后可手选。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                lineHeight = 17.sp,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                Column(Modifier.weight(1f)) {
                                    Text("目标季", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Spacer(Modifier.height(4.dp))
                                    OrganizeTextField(season, {
                                        season = it.filter(Char::isDigit).take(2)
                                        seasonDirty = true
                                        onEditPlan(
                                            season.toIntOrNull() ?: 0,
                                            startEpisode.toIntOrNull() ?: 0,
                                            seasonOffset.toIntOrNull() ?: 0,
                                            episodeOffset.toIntOrNull() ?: 0,
                                        )
                                    }, "自动", KeyboardType.Number)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("起始集", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Spacer(Modifier.height(4.dp))
                                    OrganizeTextField(startEpisode, {
                                        startEpisode = it.filter(Char::isDigit).take(3)
                                        episodeDirty = true
                                        onEditPlan(
                                            season.toIntOrNull() ?: 0,
                                            startEpisode.toIntOrNull() ?: 0,
                                            seasonOffset.toIntOrNull() ?: 0,
                                            episodeOffset.toIntOrNull() ?: 0,
                                        )
                                    }, "自动", KeyboardType.Number)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                Column(Modifier.weight(1f)) {
                                    Text("季偏移", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Spacer(Modifier.height(4.dp))
                                    OrganizeTextField(
                                        seasonOffset,
                                        {
                                            seasonOffset = it.filter { ch -> ch.isDigit() || ch == '-' }.take(3)
                                            onEditPlan(
                                                season.toIntOrNull() ?: 0,
                                                startEpisode.toIntOrNull() ?: 0,
                                                seasonOffset.toIntOrNull() ?: 0,
                                                episodeOffset.toIntOrNull() ?: 0,
                                            )
                                        },
                                        "0",
                                        KeyboardType.Number,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("集偏移", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Spacer(Modifier.height(4.dp))
                                    OrganizeTextField(
                                        episodeOffset,
                                        {
                                            episodeOffset = it.filter { ch -> ch.isDigit() || ch == '-' }.take(4)
                                            onEditPlan(
                                                season.toIntOrNull() ?: 0,
                                                startEpisode.toIntOrNull() ?: 0,
                                                seasonOffset.toIntOrNull() ?: 0,
                                                episodeOffset.toIntOrNull() ?: 0,
                                            )
                                        },
                                        "0",
                                        KeyboardType.Number,
                                    )
                                }
                            }
                            item.strategyWarnings.take(3).forEach { warning ->
                                Text(
                                    "· $warning",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.error,
                                    lineHeight = 17.sp,
                                )
                            }
                        }
                    }
                }
                "files" -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    item {
                        if (item.file.isFolder) {
                            DetailFileCard(
                                icon = MiuixSymbols.folder,
                                original = item.file.name,
                                target = previewName,
                                note = "媒体文件夹",
                            )
                        } else {
                            DetailEditableFileRow(
                                fileId = item.file.id,
                                icon = MiuixSymbols.movie,
                                original = item.file.name,
                                target = previewName,
                                note = "文件 · 点击展开字段",
                                fields = buildFileDetailFields(item, item.file.id, config),
                                onSearchFile = if (!item.file.isFolder) {
                                    { onSearchFile(item.file.id) }
                                } else null,
                                onFieldChange = { key, value -> onEditFileField(item.file.id, key, value) },
                            )
                        }
                    }
                    if (item.companionTargets.isNotEmpty()) {
                        item { Text("附属文件跟随预览", color = MiuixTheme.colorScheme.primary, fontSize = FontSize.sub, modifier = Modifier.padding(Space.md)) }
                        items(item.companionTargets, key = { "companion:${it.file.id}" }) { target ->
                            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                                Text(target.file.name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
                                Text("→ ${target.targetName}" + if (config.archiveMode) "（随视频进入目标目录）" else "（原地改名）",
                                    color = MiuixTheme.colorScheme.primary, fontSize = FontSize.caption)
                            }
                        }
                    }
                    item.innerVideos.ifEmpty { listOfNotNull(item.innerVideo) }.forEachIndexed { index, video ->
                        item {
                            val videoTarget = previewMediaFileName(item, video.id, video.name, config)
                            val duplicate = (fileTargetCounts[videoTarget] ?: 0) > 1
                            DetailEditableFileRow(
                                fileId = video.id,
                                icon = MiuixSymbols.movie,
                                original = video.name,
                                target = videoTarget,
                                note = if (index == 0) "文件夹内视频 · 点击展开字段" else "文件夹内视频 ${index + 1}",
                                fields = buildFileDetailFields(item, video.id, config),
                                warning = if (duplicate) "目标文件名与另一个文件相同；请调整字段或取消项目，未解决前不会执行" else "",
                                onFieldChange = { key, value -> onEditFileField(video.id, key, value) },
                            )
                        }
                    }
                    if (item.episodes.isNotEmpty()) {
                        seasonNumbers.forEach { season ->
                            item(key = "season-$season") {
                                val known = item.episodes.count { it.season == season }
                                val total = item.seasonCounts[season] ?: 0
                                val head = buildList {
                                    add(seasonSectionTitle(season))
                                    item.seasonDates[season]?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    add("已识别 $known 集" + if (total > 0) " | 共 $total 集" else "")
                                }.joinToString(" · ")
                                BasicComponent(
                                    title = head,
                                    endActions = { Icon(if (season in openSeasons) MiuixSymbols.expandLess else MiuixSymbols.expandMore1, null) },
                                    onClick = {
                                        seasonTouched = true
                                        seasonOpen = if (season in openSeasons) openSeasons - season else openSeasons + season
                                    },
                                )
                            }
                            if (season in openSeasons) {
                                val seasonEpisodes = item.episodes.filter { it.season == season }
                                val shownEpisodes = if (singleSeason && !showAllFiles) {
                                    seasonEpisodes.take(3)
                                } else seasonEpisodes
                                items(
                                    shownEpisodes,
                                    key = { ep -> ep.file.id },
                                ) { episode ->
                                    val episodeTarget = previewMediaFileName(
                                        item, episode.file.id, episode.file.name, config, episode,
                                    )
                                    val parentKey = if (config.archiveMode) {
                                        if (config.seasonFolder) episode.season.toString() else "show"
                                    } else episode.file.parentId
                                    val duplicate = (episodeTargetCounts[parentKey to episodeTarget] ?: 0) > 1
                                    DetailEditableFileRow(
                                        fileId = episode.file.id,
                                        icon = MiuixSymbols.movie,
                                        original = episode.file.name,
                                        target = episodeTarget,
                                        note = "",
                                        badge = "S%02dE%02d".format(episode.season, episode.episode),
                                        calibrationInfo = listOfNotNull(
                                            episode.episodeTitle.takeIf { it.isNotBlank() },
                                            episode.airDate.takeIf { it.isNotBlank() },
                                        ).joinToString(" · "),
                                        warning = if (duplicate) "目标文件名与另一个文件相同；请调整字段或取消项目，未解决前不会执行" else "",
                                        selected = episode.selected,
                                        onBadgeClick = { onPickEpisode(item.episodes.indexOf(episode)) },
                                        onToggleSelected = {
                                            val ei = item.episodes.indexOf(episode)
                                            if (ei >= 0) onToggleEpisode(ei, !episode.selected)
                                        },
                                        onSearchFile = { onSearchFile(episode.file.id) },
                                        fields = buildFileDetailFields(item, episode.file.id, config, episode),
                                        onFieldChange = { key, value -> onEditFileField(episode.file.id, key, value) },
                                    )
                                }
                                if (singleSeason && seasonEpisodes.size > 3) {
                                    item(key = "season-more") {
                                        TextButton(
                                            text = if (showAllFiles) "收起文件" else "展开全部文件（${seasonEpisodes.size}）",
                                            onClick = { showAllFiles = !showAllFiles },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.textButtonColors(
                                                color = Color.Transparent,
                                                textColor = MiuixTheme.colorScheme.primary,
                                                disabledColor = Color.Transparent,
                                            ),
                                            insideMargin = PaddingValues(horizontal = Space.xs, vertical = 10.dp),
                                            minWidth = 0.dp,
                                            minHeight = 34.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            "整理后落盘位置在列表分组卡的目标路径里查看；本页只校对条目与文件名。",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = Space.xs),
                        )
                    }
                }
                else -> Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = Space.md, vertical = Space.sm),
                ) {
                  Column(
                    modifier = Modifier.fillMaxWidth()
                        .shadow(2.dp, RoundedCornerShape(Radius.lg))
                        .clip(RoundedCornerShape(Radius.lg))
                        .background(MiuixTheme.colorScheme.surface)
                        .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                        .padding(Space.md),
                  ) {
                    Text("标题", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(5.dp))
                    OrganizeTextField(
                        title,
                        {
                            title = it
                            onEditBasic(title, englishTitle, year, tmdbId)
                        },
                        "影片标题",
                        KeyboardType.Text,
                    )

                    Spacer(Modifier.height(Space.md))
                    CategorySelector(item, config, onCategory)

                    Spacer(Modifier.height(Space.md))
                    Text("英文标题", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(5.dp))
                    OrganizeTextField(
                        englishTitle,
                        {
                            englishTitle = it
                            onEditBasic(title, englishTitle, year, tmdbId)
                        },
                        "可留空",
                        KeyboardType.Text,
                    )

                    Spacer(Modifier.height(Space.md))
                    Text("年份", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(5.dp))
                    OrganizeTextField(
                        year,
                        {
                            year = it.filter(Char::isDigit).take(4)
                            onEditBasic(title, englishTitle, year, tmdbId)
                        },
                        "如 2025",
                        KeyboardType.Number,
                    )

                    Spacer(Modifier.height(Space.md))
                    Text("TMDB ID", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(5.dp))
                    OrganizeTextField(
                        tmdbId,
                        {
                            tmdbId = it.filter(Char::isDigit)
                            onEditBasic(title, englishTitle, year, tmdbId)
                        },
                        "可留空",
                        KeyboardType.Number,
                    )

                    val technicalKeys = enabledTechnicalFields(config, if (isTv) "tv" else "movie")
                    var fieldDraft by remember(item.file.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
                    if (technicalKeys.isNotEmpty()) {
                        Spacer(Modifier.height(Space.md))
                        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
                        Spacer(Modifier.height(Space.md))
                        technicalKeys.chunked(2).forEach { rowKeys ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                                rowKeys.forEach { key ->
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            ORGANIZE_FIELD_LABELS[key] ?: key,
                                            fontSize = FontSize.caption,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                        Spacer(Modifier.height(5.dp))
                                        OrganizeTextField(
                                            fieldDraft[key] ?: candidateFieldValue(item, key, config),
                                            {
                                                fieldDraft = fieldDraft + (key to it)
                                                onEditField(key, it)
                                            },
                                            "",
                                            KeyboardType.Text,
                                        )
                                    }
                                }
                                if (rowKeys.size == 1) Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(Space.sm))
                        }
                    }

                    Spacer(Modifier.height(Space.md))
                    Text(
                        "命名预览：$previewName",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(Space.md))
                  }
                  Spacer(Modifier.height(Space.xl))
                }
            }
        }
    }

}

@Composable
private fun CategorySelector(
    item: OrganizeCandidate,
    config: OrganizePrefs.Config,
    onCategory: (String) -> Unit,
) {
    val choices = organizeCategoryChoices(config, item)
    val current = item.categoryOverride.ifBlank { organizeCategory(config, item) }
    OverlayDropdownPreference(
        title = "二级分类",
        summary = current.ifBlank { "未分类" },
        items = choices,
        selectedIndex = choices.indexOf(item.categoryOverride).coerceAtLeast(0),
        onSelectedIndexChange = { index -> onCategory(if (index == 0) "" else choices[index]) },
    )
}

@Composable
private fun DetailFileCard(
    icon: ImageVector,
    original: String,
    target: String,
    note: String,
    onClick: (() -> Unit)? = null,
) {
    Card(Modifier.fillMaxWidth()) {
        BasicComponent(
            title = target,
            summary = listOf(original, note).filter { it.isNotBlank() }.joinToString("\n"),
            startAction = { Icon(icon, null, Modifier.padding(end = Space.sm), tint = MiuixTheme.colorScheme.primary) },
            onClick = onClick,
        )
    }
}

/**
 * 逐文件行：点主行就地展开该文件的命名字段，与鸿蒙 `OrganizeFileRow` 的「点行编辑」一致。
 * 表单值每次从最新 item 算；本地 draft 只负责输入过程中的即时回显，避免光标被重组打断。
 */
@Composable
private fun DetailEditableFileRow(
    fileId: String,
    icon: ImageVector,
    original: String,
    target: String,
    note: String,
    fields: List<DetailField>,
    badge: String = "",
    calibrationInfo: String = "",
    warning: String = "",
    selected: Boolean? = null,
    onBadgeClick: (() -> Unit)? = null,
    onToggleSelected: (() -> Unit)? = null,
    onSearchFile: (() -> Unit)? = null,
    onFieldChange: (key: String, value: String) -> Unit,
) {
    var expanded by remember(fileId) { mutableStateOf(false) }
    var draft by remember(fileId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.surface),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth() ,
            colors = CardDefaults.defaultColors(color = Color.Transparent),
            onClick = { expanded = !expanded },
            showIndication = true,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (badge.isNotBlank()) {
                    Button(
                        onClick = { onBadgeClick?.invoke() },
                        modifier = Modifier.height(30.dp),
                        enabled = onBadgeClick != null,
                        insideMargin = PaddingValues(horizontal = Space.xs),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Text(
                            badge, fontSize = FontSize.caption,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Icon(
                            MiuixSymbols.expandMore1, null, tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(Space.sm))
                } else {
                    Icon(icon, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Space.sm))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        target, fontSize = FontSize.body, fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        original, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (calibrationInfo.isNotBlank()) {
                        Text(
                            calibrationInfo, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary,
                            lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (warning.isNotBlank()) {
                        Text(
                            warning, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error,
                            lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (note.isNotBlank()) {
                        Text(note, fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
                if (selected != null && onToggleSelected != null) {
                    OrganizeSelectDot(checked = selected, enabled = true) { onToggleSelected() }
                } else {
                    Icon(
                        if (expanded) MiuixSymbols.expandLess else MiuixSymbols.expandMore1,
                        null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md, bottom = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                fields.chunked(2).forEach { rowFields ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        rowFields.forEach { field ->
                            Column(Modifier.weight(1f)) {
                                Text(field.label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                Spacer(Modifier.height(4.dp))
                                OrganizeTextField(
                                    draft[field.key] ?: field.value,
                                    {
                                        draft = draft + (field.key to it)
                                        onFieldChange(field.key, it)
                                    },
                                    "",
                                    KeyboardType.Text,
                                )
                            }
                        }
                        if (rowFields.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (onSearchFile != null) {
                    ArrowPreference(
                        title = "单独搜索这个文件（可改电影 / 剧集）",
                        startAction = { Icon(MiuixSymbols.search, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                        onClick = onSearchFile,
                    )
                }
            }
        }
    }
}

/**
 * 纠错搜索：整页盖在整理页上，按片名 / 年份 / TMDB ID 查当前类型。
 * 选用后替换候选的 TMDB 条目并重算全部输出名；视觉按鸿蒙 OrganizeSearchPage 的搜索条 + 候选卡。
 */
@Composable
internal fun OrganizeSearchScreen(
    item: OrganizeCandidate,
    targetLabel: String = "",
    single: Boolean = false,
    query: String,
    mediaType: String,
    busy: Boolean,
    results: List<TmdbApi.Match>,
    error: String,
    onQueryChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
    onSearch: () -> Unit,
    onApply: (TmdbApi.Match) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { if (!busy) onClose() }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "搜索纠错",
            onBack = { if (!busy) onClose() },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text(
                    targetLabel.ifBlank { item.file.name },
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = Space.md, vertical = Space.sm),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TabRowWithContour(
                    tabs = listOf("电影", "剧集"),
                    selectedTabIndex = if (mediaType == "tv") 1 else 0,
                    maxWidth = 280.dp,
                    onTabSelected = { index -> if (!busy) onTypeChange(if (index == 0) "movie" else "tv") },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Box(Modifier.weight(1f)) {
                        OrganizeTextField(
                            query,
                            onQueryChange,
                            "片名、年份或 TMDB ID",
                            KeyboardType.Text,
                        )
                    }
                    TextButton(
                        text = if (busy) "搜索中…" else "搜索",
                        onClick = onSearch,
                        enabled = !busy && query.trim().isNotEmpty(),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = Space.lg, vertical = 12.dp),
                        minWidth = 0.dp,
                    )
                }
                Text(
                    if (single) {
                        "按${if (mediaType == "tv") "剧集" else "电影"}搜索这一个文件，可改判类型。找不到可直接填 TMDB ID；选用后只重建这个文件，并从原组拆出。"
                    } else {
                        "按${if (mediaType == "tv") "剧集" else "电影"}搜索。找不到可直接填 TMDB ID；点候选即整组改用该条目。"
                    },
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    lineHeight = 17.sp,
                )
                when {
                    busy -> Box(Modifier.fillMaxWidth().padding(top = Space.xl), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                            ),
                            size = 28.dp,
                        )
                    }
                    error.isNotEmpty() -> Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(top = Space.md))
                    results.isEmpty() -> Text(
                        if (query.isBlank()) "输入片名或 TMDB ID 开始搜索" else "没有找到匹配条目，换个片名或类型再试",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(top = Space.xl),
                    )
                    else -> LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        items(results, key = { "${it.mediaType}-${it.id}" }) { match ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
                                onClick = if (!busy) ({ onApply(match) }) else null,
                                showIndication = !busy,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(Space.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.width(52.dp).height(78.dp).clip(RoundedCornerShape(Radius.xs))
                                            .background(MiuixTheme.colorScheme.secondaryContainer),
                                    ) {
                                        val poster = TmdbApi.posterUrl(match.posterPath)
                                        if (poster.isNotEmpty()) {
                                            AsyncImage(
                                                imageLoader = PosterCache.loader,
                                                model = poster,
                                                contentDescription = match.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(Space.sm))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            match.title,
                                            fontSize = FontSize.body,
                                            fontWeight = FontWeight.Medium,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            listOfNotNull(
                                                match.year.takeIf { it.isNotBlank() },
                                                if (mediaType == "tv") "剧集" else "电影",
                                                "TMDB ${match.id}",
                                            ).joinToString(" · "),
                                            fontSize = FontSize.caption,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        )
                                        if (match.originalTitle.isNotBlank() && match.originalTitle != match.title) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                match.originalTitle,
                                                fontSize = FontSize.caption,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Text("选用", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrganizeEditSheet(
    item: OrganizeCandidate,
    wordRules: List<String>,
    wordRuleMode: String,
    fixedMappings: List<String>,
    specialGroups: List<String>,
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onSave: (title: String, year: String, tmdbId: String, season: String, startEpisode: String) -> Unit,
) {
    val parsed = remember(item.file.id, wordRules, wordRuleMode, fixedMappings, specialGroups) {
        runCatching { parseMediaName(item.file.name, wordRules, fixedMappings, specialGroups, wordRuleMode) }.getOrElse { item.title to item.year }
    }
    var title by remember(item.file.id) { mutableStateOf(item.title.ifBlank { parsed.first }) }
    var year by remember(item.file.id) { mutableStateOf(item.year.ifBlank { parsed.second }) }
    var tmdbId by remember(item.file.id) { mutableStateOf(item.tmdbId.takeIf { it > 0 }?.toString().orEmpty()) }
    var season by remember(item.file.id) { mutableStateOf(item.episodes.firstOrNull()?.season?.toString().orEmpty()) }
    var startEpisode by remember(item.file.id) { mutableStateOf(item.episodes.firstOrNull()?.episode?.toString().orEmpty()) }
    val hasEpisodes = item.episodes.isNotEmpty()
    val canEditEpisodes = hasEpisodes || item.file.isFolder
    val canSave = title.isNotBlank() &&
        (tmdbId.isBlank() || tmdbId.toIntOrNull() != null) &&
        (!hasEpisodes || ((season.toIntOrNull() ?: 0) > 0 && (startEpisode.toIntOrNull() ?: 0) > 0))

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "编辑整理信息", fontSize = FontSize.headline, fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f),
            )
            Button(
                onClick = onSearch,
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary.copy(alpha = 0.1f)),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Icon(MiuixSymbols.search, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("搜索纠错", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            item.file.name,
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.lg))
        Text("标题", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(6.dp))
        OrganizeTextField(title, { title = it }, "影片标题", KeyboardType.Text)
        Spacer(Modifier.height(Space.md))
        Text("年份", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(6.dp))
        OrganizeTextField(year, { year = it.filter(Char::isDigit).take(4) }, "如 2025", KeyboardType.Number)
        Spacer(Modifier.height(Space.md))
        Text("TMDB 编号", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(6.dp))
        OrganizeTextField(tmdbId, { tmdbId = it.filter(Char::isDigit) }, "留空则不按 TMDB 命名", KeyboardType.Number)
        if (canEditEpisodes) {
            Spacer(Modifier.height(Space.md))
            Text("季号 / 起始集", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                OrganizeTextField(season, { season = it.filter(Char::isDigit).take(2) }, "季", KeyboardType.Number, modifier = Modifier.weight(1f))
                OrganizeTextField(startEpisode, { startEpisode = it.filter(Char::isDigit).take(3) }, "起始集", KeyboardType.Number, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (hasEpisodes) {
                    "保存后按当前顺序重排 ${item.episodes.size} 集：S${season.padStart(2, '0')}E${startEpisode.padStart(2, '0')} 起"
                } else {
                    "文件夹尚未识别集数；填写季号或起始集后，保存时会尝试读取视频。留空则只修改标题信息。"
                },
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "命名预览：${organizeProposed(item.file, title.trim(), year, tmdbId.toIntOrNull() ?: 0)}",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
        Spacer(Modifier.height(Space.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                insideMargin = PaddingValues(vertical = 12.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "保存",
                onClick = { onSave(title, year, tmdbId, season, startEpisode) },
                modifier = Modifier.weight(1f),
                enabled = canSave,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(vertical = 12.dp),
                minWidth = 0.dp,
            )
        }
        Spacer(Modifier.height(Space.sm))
    }
}

@Composable
private fun OrganizeEpisodeEditSheet(
    episode: OrganizeEpisode,
    showTitle: String,
    onDismiss: () -> Unit,
    onSave: (season: Int, episode: Int, selected: Boolean) -> Unit,
) {
    var season by remember(episode.file.id) { mutableStateOf(episode.season.toString()) }
    var episodeNo by remember(episode.file.id) { mutableStateOf(episode.episode.toString()) }
    var checked by remember(episode.file.id) { mutableStateOf(episode.selected) }
    val seasonValue = season.toIntOrNull() ?: 0
    val episodeValue = episodeNo.toIntOrNull() ?: 0
    val canSave = seasonValue in 1..99 && episodeValue in 1..999
    val preview = if (canSave) {
        episode.copy(season = seasonValue, episode = episodeValue).proposed(showTitle)
    } else episode.file.name

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Text("编辑集数信息", fontSize = FontSize.headline, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(
            episode.file.name, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.lg))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Column(Modifier.weight(1f)) {
                Text("季号", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(6.dp))
                OrganizeTextField(season, { season = it.filter(Char::isDigit).take(2) }, "季", KeyboardType.Number)
            }
            Column(Modifier.weight(1f)) {
                Text("集号", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(6.dp))
                OrganizeTextField(episodeNo, { episodeNo = it.filter(Char::isDigit).take(3) }, "集", KeyboardType.Number)
            }
        }
        Spacer(Modifier.height(Space.md))
        Text("命名预览：$preview", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(Space.md))
        CheckboxPreference(
            title = "参与本次整理",
            checked = checked,
            onCheckedChange = { checked = it },
        )
        Spacer(Modifier.height(Space.lg))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                insideMargin = PaddingValues(vertical = 12.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = "保存",
                onClick = { onSave(seasonValue, episodeValue, checked) },
                modifier = Modifier.weight(1f),
                enabled = canSave,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(vertical = 12.dp),
                minWidth = 0.dp,
            )
        }
        Spacer(Modifier.height(Space.sm))
    }
}

@Composable
private fun OrganizeEpisodePickerSheet(
    item: OrganizeCandidate,
    episode: OrganizeEpisode,
    apiKey: String,
    onDismiss: () -> Unit,
    onPick: (EpisodeChoice) -> Unit,
    onReset: () -> Unit,
) {
    var choices by remember(item.tmdbId, episode.file.id) { mutableStateOf<List<EpisodeChoice>>(emptyList()) }
    var loading by remember(item.tmdbId, episode.file.id) { mutableStateOf(item.tmdbId > 0) }
    var error by remember(item.tmdbId, episode.file.id) { mutableStateOf("") }

    LaunchedEffect(item.tmdbId, episode.season, item.seasonCounts.size, apiKey) {
        if (item.tmdbId <= 0) {
            loading = false
            error = "请先匹配 TMDB 条目"
            return@LaunchedEffect
        }
        loading = true
        error = ""
        val seasons = mutableSetOf(episode.season)
        item.seasonCounts.filterValues { it > 0 }.keys.forEach { seasons += it }
        item.episodes.map { it.season }.forEach { seasons += it }
        val collected = mutableListOf<EpisodeChoice>()
        seasons.filter { it >= 0 }.sorted().take(24).forEach { season ->
            organizeAttempt { AppGraph.tmdb.seasonEpisodes(apiKey, item.tmdbId, season) }
                .getOrDefault(emptyList())
                .forEach { meta ->
                    collected += EpisodeChoice(season, meta.episode, meta.title, meta.airDate)
                }
        }
        choices = collected.distinctBy { it.season to it.episode }
            .sortedWith(compareBy({ it.season }, { it.episode }))
        if (choices.isEmpty()) error = "没有读取到分集数据，请检查 TMDB Key 或网络"
        loading = false
    }

    val auto = episode.season == episode.originalSeason && episode.episode == episode.originalEpisode

    AppSheet(onDismiss = onDismiss, scrollable = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("选择季集", fontSize = FontSize.headline, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                Spacer(Modifier.height(3.dp))
                Text(
                    "共 ${choices.size} 集 · 选择后锁定，选回「自动季集」恢复",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
            TextButton(
                text = "关闭",
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.primary,
                    disabledColor = Color.Transparent,
                ),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 4.dp),
                minWidth = 0.dp,
                minHeight = 34.dp,
            )
        }
        Spacer(Modifier.height(Space.md))
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                    size = 18.dp,
                )
                Spacer(Modifier.width(Space.xs))
                Text("正在加载分集池…", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            error.isNotBlank() -> Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
            else -> {
                BasicComponent(
                    title = "自动季集",
                    endActions = { if (auto) Icon(MiuixSymbols.ok, "已选择", tint = MiuixTheme.colorScheme.primary) },
                    onClick = onReset,
                )
                choices.forEach { choice ->
                    val picked = !auto && choice.season == episode.season && choice.episode == episode.episode
                    BasicComponent(
                        title = "S%02dE%02d".format(choice.season, choice.episode),
                        summary = listOf(choice.airDate, choice.title).filter { it.isNotBlank() }.joinToString(" · "),
                        endActions = { if (picked) Icon(MiuixSymbols.ok, "已选择", tint = MiuixTheme.colorScheme.primary) },
                        onClick = { onPick(choice) },
                    )
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
    }
}

@Composable
internal fun CandidateRow(
    item: OrganizeCandidate,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onToggleEpisode: (Int, Boolean) -> Unit,
    onEditEpisode: (Int) -> Unit,
    onPickEpisode: (Int) -> Unit = {},
    archiveMode: Boolean = false,
    config: OrganizePrefs.Config,
    categoryName: String = "",
) {
    val matched = item.tmdbId > 0
    val isTv = item.episodes.isNotEmpty() || item.mediaType == "tv"
    val kindLabel = if (isTv) "剧集" else "电影"
    val needsReview = !matched || item.strategyWarnings.isNotEmpty() ||
        item.episodes.any { it.season <= 0 || it.episode <= 0 }
    val subtitle = item.englishTitle.takeIf { it.isNotBlank() && it != item.title }
        ?: item.collectionName.takeIf { it.isNotBlank() }.orEmpty()
    val meta = listOf(
        item.year,
        if (item.companionTargets.isNotEmpty()) "随行 ${item.companionTargets.size} 项" else "",
        if (matched) "TMDB ${item.tmdbId}" else "",
        item.originCountries.ifBlank { item.productionCountries },
    ).filter { it.isNotBlank() }.joinToString(" · ")
    val first = item.episodes.minWithOrNull(compareBy({ it.season }, { it.episode }))
    val last = item.episodes.maxWithOrNull(compareBy({ it.season }, { it.episode }))
    val episodeLine = if (item.episodes.isNotEmpty() && first != null && last != null) {
        "全 ${item.episodes.size} 集 · S%02dE%02d–S%02dE%02d".format(
            first.season, first.episode, last.season, last.episode,
        )
    } else ""
    val issueLine = when {
        !matched -> "未匹配 TMDB，将按文件名整理"
        item.strategyWarnings.isNotEmpty() -> item.strategyWarnings.joinToString(" · ")
        else -> ""
    }
    val segments = if (item.isRoot) {
        listOf(config.rootName)
    } else buildList {
        add(config.rootName)
        if (config.rootName !in ORGANIZE_CATEGORIES && categoryName.isNotBlank()) add(categoryName)
        if (config.collectionFolder && item.collectionName.isNotBlank()) add(item.collectionName)
        add(organizeFolderName(item, config))
    }.filter { it.isNotBlank() }
    val targetPath = "/" + segments.joinToString("/")
    val movieBasePath = if (item.isRoot || item.file.isFolder) {
        targetPath
    } else "/" + segments.dropLast(1).joinToString("/")
    val targetText = when {
        isTv -> {
            // 剧集行也要在折叠状态下展示一个实际目标文件和位置，避免执行前只能看到目录。
            val previewEpisode = item.episodes.minWithOrNull(compareBy({ it.season }, { it.episode }))
            val episodeName = previewEpisode?.let {
                previewMediaFileName(item, it.file.id, it.file.name, config, it)
            }
            val seasonPath = if (previewEpisode != null && config.archiveMode && config.seasonFolder) {
                "/${organizeSeasonName(item, previewEpisode.season, config)}"
            } else ""
            val target = episodeName?.takeIf { it.isNotBlank() }
            val shown = if (target != null) "$targetPath$seasonPath/$target" else "$targetPath$seasonPath"
            val remaining = (item.episodes.size - 1).coerceAtLeast(0)
            if (remaining > 0) "$shown（另 ${remaining} 集）" else shown
        }
        item.file.isFolder && item.innerOutputs.isNotEmpty() -> "$targetPath/${item.innerOutputs.first()}"
        item.file.isFolder -> targetPath
        else -> "$movieBasePath/${item.proposed}"
    }
    var showEpisodes by remember(item.file.id) { mutableStateOf(false) }
    val poster = TmdbApi.posterUrl(item.posterPath)

    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(
                elevation = 4.dp,
                shape = RoundedCornerShape(Radius.lg),
                clip = false,
                ambientColor = MiuixTheme.colorScheme.windowDimming,
                spotColor = MiuixTheme.colorScheme.windowDimming,
            )
            .clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.surface)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg)),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = Color.Transparent),
            onClick = onEdit,
            showIndication = true,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(Radius.xs))
                        .background(MiuixTheme.colorScheme.secondaryContainer),
                ) {
                    if (matched && poster.isNotEmpty()) {
                        AsyncImage(
                            imageLoader = PosterCache.loader,
                            model = poster,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            MiuixSymbols.movie, null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.align(Alignment.Center).size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.title.ifBlank { item.file.name },
                            fontSize = FontSize.headline,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(Space.xxs))
                        OrganizeChip(kindLabel, MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.secondaryContainer)
                        if (needsReview) {
                            Spacer(Modifier.width(Space.xxs))
                            OrganizeChip("需检查", MiuixTheme.colorScheme.error, MiuixTheme.colorScheme.error.copy(alpha = 0.13f))
                        }
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            meta, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (episodeLine.isNotBlank()) {
                        Text(
                            episodeLine, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (issueLine.isNotBlank()) {
                        Text(
                            issueLine, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)

        BasicComponent(
            title = "原名 → 新名 / 位置",
            summary = "${item.file.name} → $targetText",
            startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = Space.sm)) },
            endActions = {
                OrganizeSelectDot(checked = item.selected && matched, enabled = matched) { onToggle(!item.selected) }
            },
            onClick = onEdit,
        )

        if (isTv) {
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            BasicComponent(
                title = if (showEpisodes) "收起剧集详情" else "查看剧集详情",
                endActions = { Icon(if (showEpisodes) MiuixSymbols.expandLess else MiuixSymbols.expandMore1, null) },
                onClick = { showEpisodes = !showEpisodes },
            )
            if (showEpisodes) {
                item.episodes.groupBy { it.season }.toSortedMap().forEach { (season, episodes) ->
                    val total = item.seasonCounts[season] ?: 0
                    Text(
                        "${seasonSectionTitle(season)} (${if (total > 0) "${episodes.size}/$total" else "${episodes.size}"})",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = 4.dp),
                    )
                    episodes.take(12).forEachIndexed { index, episode ->
                        CardEpisodeRow(
                            item = item,
                            episode = episode,
                            config = config,
                            onOpen = onEdit,
                            onPick = { onPickEpisode(item.episodes.indexOf(episode)) },
                        )
                        if (index < minOf(episodes.size, 12) - 1) {
                            HorizontalDivider(
                                thickness = Control.hairline,
                                color = MiuixTheme.colorScheme.dividerLine,
                                modifier = Modifier.padding(horizontal = Space.md),
                            )
                        }
                    }
                    if (episodes.size > 12) {
                        TextButton(
                            text = "还有 ${episodes.size - 12} 个文件，点这里去详情页看全部",
                            onClick = onEdit,
                            modifier = Modifier.padding(horizontal = Space.md, vertical = 6.dp) ,
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                                disabledColor = Color.Transparent,
                            ),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardEpisodeRow(
    item: OrganizeCandidate,
    episode: OrganizeEpisode,
    config: OrganizePrefs.Config,
    onOpen: () -> Unit,
    onPick: (() -> Unit)? = null,
) {
    val target = previewMediaFileName(item, episode.file.id, episode.file.name, config, episode)
    val info = listOfNotNull(
        episode.episodeTitle.takeIf { it.isNotBlank() },
        episode.airDate.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = onOpen,
        showIndication = true,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { (onPick ?: onOpen).invoke() },
                modifier = Modifier.height(26.dp),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                insideMargin = PaddingValues(horizontal = Space.xs),
                minWidth = 0.dp,
                minHeight = 32.dp,
            ) {
                Text(
                    "S%02dE%02d".format(episode.season, episode.episode),
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                )
                Icon(
                    MiuixSymbols.expandMore1, null, tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    target, fontSize = FontSize.body, fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    episode.file.name, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (info.isNotBlank()) {
                    Text(
                        info, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrganizeChip(text: String, color: Color, background: Color) {
    Badge(containerColor = background, contentColor = color) {
        Text(text, fontSize = FontSize.caption, color = color, maxLines = 1)
    }
}

@Composable
private fun OrganizeSelectDot(checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    SelectionCheck(
        selected = checked,
        onClick = { onToggle() },
        enabled = enabled,
        modifier = Modifier.size(44.dp),
    )
}

@Composable
private fun OrganizePosterWall(
    items: List<OrganizeCandidate>,
    onClose: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "海报墙",
            onBack = onClose,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text(
                    "已识别 ${items.count { it.tmdbId > 0 }}/${items.size} 项 · 点海报切换是否整理",
                    fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xs, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                gridItems(items, key = { it.candidateKey }) { item ->
                    PosterCard(item) { onToggle(item.candidateKey, !item.selected) }
                }
            }
        }
    }
}

@Composable
private fun PosterCard(item: OrganizeCandidate, onToggle: () -> Unit) {
    val matched = item.tmdbId > 0
    val poster = TmdbApi.posterUrl(item.posterPath)
    val shape = RoundedCornerShape(Radius.sm)
    Card(
        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).then(if (item.selected && matched) Modifier.border(2.dp, MiuixTheme.colorScheme.primary, shape) else Modifier),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        onClick = if (matched) onToggle else null,
        showIndication = matched,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (poster.isNotEmpty()) {
                AsyncImage(
                    imageLoader = PosterCache.loader,
                    model = poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(MiuixTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixSymbols.folder, null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.size(30.dp))
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1f to MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.78f),
                    ),
                ),
            )
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(Space.xs),
            ) {
                Text(
                    if (matched) item.title else item.file.name,
                    fontSize = FontSize.caption, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        !matched -> item.status
                        item.year.isBlank() -> if (item.mediaType == "tv") "剧集" else "电影"
                        else -> "${if (item.mediaType == "tv") "剧集" else "电影"} · ${item.year}"
                    },
                    fontSize = 10.sp, color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.78f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.selected && matched) {
                SelectionCheck(
                    selected = item.selected,
                    onClick = { onToggle() },
                    modifier = Modifier.align(Alignment.TopStart).padding(Space.xs),
                )
            }
            if (matched) {
                Text(
                    "${(item.score * 100).toInt()}%",
                    fontSize = 9.sp, color = MiuixTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Space.xs)
                        .clip(RoundedCornerShape(50)).background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.45f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/**
 * 单条整理记录详情：逐行勾选要还原的文件，默认全不选，点谁还谁。
 * 还原只动勾选行；失败的行留在记录里，可再次尝试。
 */
@Composable
internal fun OrganizeRestoreDetailScreen(
    record: OrganizeHistoryStore.Record,
    restoring: Boolean,
    onBack: () -> Unit,
    onRestore: (List<OrganizeHistoryStore.Row>) -> Unit,
    onDelete: () -> Unit,
) {
    BackHandler { if (!restoring) onBack() }
    var selectedIds by remember(record.id) { mutableStateOf<Set<String>>(emptySet()) }
    var confirm by remember { mutableStateOf(false) }
    val timeFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val selectedRows = record.rows.filter { it.fileId in selectedIds }
    val allSelected = selectedIds.size == record.rows.size && record.rows.isNotEmpty()

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "整理还原",
            onBack = { if (!restoring) onBack() },
            actions = {
                TextButton(
                    text = "删除",
                    onClick = onDelete,
                    enabled = !restoring,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.error,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 7.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text(
                    "${record.rows.size} 个文件 · ${timeFormat.format(Date(record.createdAt))}",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier.width(96.dp).height(144.dp).clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (record.posterUrl.isNotBlank()) {
                        AsyncImage(
                            imageLoader = PosterCache.loader,
                            model = record.posterUrl,
                            contentDescription = record.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Icon(
                            if (record.mediaType == "tv") MiuixSymbols.tv else MiuixSymbols.movie,
                            null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Spacer(Modifier.width(Space.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        record.title.ifBlank { record.folderName },
                        fontSize = FontSize.title,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        record.folderName,
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (record.createdAt != record.updatedAt) {
                        Text(
                            "首次整理 ${timeFormat.format(Date(record.createdAt))}",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                    Text(
                        "最近整理 ${timeFormat.format(Date(record.updatedAt))}",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                    Text(
                        "共 ${record.rows.size} 个文件",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .padding(Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MiuixSymbols.undo, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    Text(
                        "共 ${record.rows.size} 个文件 · 已选 ${selectedRows.size}",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        "按整理的反向顺序改回原名；有原目录信息的会移回原目录，默认全不选。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 17.sp,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, top = 2.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                items(record.rows, key = { it.fileId }) { row ->
                    val checked = row.fileId in selectedIds
                    Card(modifier = Modifier.fillMaxWidth()) {
                        CheckboxPreference(
                            title = row.originalName,
                            summary = "现名：${row.targetName}" + if (row.targetParentId.isNotBlank()) "\n还原时移回原目录" else "",
                            checked = checked,
                            enabled = !restoring,
                            endActions = { Text(if (row.isFolder) "文件夹" else "文件", style = MiuixTheme.textStyles.body2) },
                            onCheckedChange = { selectedIds = if (checked) selectedIds - row.fileId else selectedIds + row.fileId },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = Space.md, vertical = Space.sm)
                .clip(RoundedCornerShape(50))
                .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.98f))
                .border(1.dp, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(50))
                .padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                text = if (allSelected) "取消全选" else "全选",
                onClick = {
                    selectedIds = if (allSelected) emptySet() else record.rows.map { it.fileId }.toSet()
                },
                enabled = !restoring,
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.primary,
                    disabledColor = Color.Transparent,
                ),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 34.dp,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                text = if (selectedRows.isEmpty()) "还原所选" else "还原所选（${selectedRows.size}）",
                onClick = { confirm = true },
                enabled = selectedRows.isNotEmpty() && !restoring,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.lg, vertical = 10.dp),
                minWidth = 0.dp,
            )
        }
    }

    if (confirm) {
        OverlayDialog(
            show = true,
            title = "还原所选文件？",
            onDismissRequest = { confirm = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        "将把选中的 ${selectedRows.size} 个文件改回原名" +
                            (if (selectedRows.any { it.targetParentId.isNotBlank() }) "，并移回原目录" else "") +
                            "。未选中的文件会继续留在记录里。",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 20.sp,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(text = "取消", onClick = { confirm = false }, modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            text = "还原",
                            onClick = {
                                        confirm = false
                                        onRestore(selectedRows)
                                    },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 整理还原：我的 → 整理还原 的独立页。
 * 记录按日期分组，整条记录一键还原；还原执行复用 OrganizeScreen 的 restore()（反向改回文件名与目录）。
 */
@Composable
internal fun OrganizeRestoreScreen(
    records: List<OrganizeHistoryStore.Record>,
    restoringId: String?,
    onClose: () -> Unit,
    onRestore: (OrganizeHistoryStore.Record, List<OrganizeHistoryStore.Row>) -> Unit,
    onRestoreMany: (List<OrganizeHistoryStore.Record>) -> Unit = {},
    onDelete: (OrganizeHistoryStore.Record) -> Unit,
    onOpenSettings: () -> Unit,
    toastMessage: String,
) {
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingRestore by remember { mutableStateOf<List<OrganizeHistoryStore.Record>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<OrganizeHistoryStore.Record?>(null) }
    var pendingClearAll by remember { mutableStateOf(false) }
    var openRecordId by remember { mutableStateOf<String?>(null) }
    fun backFromHistory() {
        when {
            openRecordId != null -> openRecordId = null
            selecting -> {
                selecting = false
                selectedIds = emptySet()
            }
            else -> onClose()
        }
    }
    BackHandler { backFromHistory() }
    val dayFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val fullFormat = remember { SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.getDefault()) }
    val today = remember { dayFormat.format(Date()) }
    val yesterday = remember {
        dayFormat.format(Date(System.currentTimeMillis() - 24L * 60 * 60 * 1000))
    }
    val fileCount = records.sumOf { it.rows.size }
    val selectedRecords = records.filter { it.id in selectedIds }
    val groups = records.groupBy { dayFormat.format(Date(it.updatedAt)) }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "整理还原",
            onBack = { backFromHistory() },
            actions = {
                if (records.isNotEmpty()) {
                    TextButton(
                        text = if (selecting) "取消" else "选择",
                        onClick = {
                            selecting = !selecting
                            if (!selecting) selectedIds = emptySet()
                        },
                        enabled = restoringId == null,
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.primary,
                            disabledColor = Color.Transparent,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                        minWidth = 0.dp,
                        minHeight = 34.dp,
                    )
                }
                TextButton(
                    text = "整理设置",
                    onClick = onOpenSettings,
                    enabled = restoringId == null,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text(
                    if (records.isEmpty()) "把整理过的文件改回原名与原目录"
                    else "海报墙 · ${records.size} 条记录 · $fileCount 个文件",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)

            if (records.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = Space.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(MiuixTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.undo, null, tint = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(Space.md))
                    Text("还没有可还原的整理记录", fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "执行一次整理后，这里会按批次保留文件名与归档位置，可随时还原。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 18.sp,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.sm, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    item(key = "summary") {
                        Column(Modifier.fillMaxWidth().padding(bottom = Space.xs)) {
                            Text(
                                "${records.size} 条记录 · $fileCount 个文件",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "最近整理 ${fullFormat.format(Date(records.maxOf { it.updatedAt }))} · 最多保留 30 条",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        }
                    }
                    groups.forEach { (day, dayRecords) ->
                        item(key = "day-$day") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = Space.sm, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    when (day) {
                                        today -> "今天"
                                        yesterday -> "昨天"
                                        else -> {
                                            val date = Date(dayRecords.first().updatedAt)
                                            SimpleDateFormat(
                                                if (day.startsWith(today.take(4))) "M月d日" else "yyyy年M月d日",
                                                Locale.getDefault(),
                                            ).format(date)
                                        }
                                    },
                                    fontSize = FontSize.sub,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "${dayRecords.size} 条 · ${dayRecords.sumOf { it.rows.size }} 个文件",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        }
                        dayRecords.chunked(3).forEach { chunk ->
                            item(key = "row-${day}-${chunk.first().id}") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    chunk.forEach { record ->
                                        RestorePosterCell(
                                            record = record,
                                            selecting = selecting,
                                            selected = record.id in selectedIds,
                                            restoring = restoringId == record.id,
                                            timeFormat = timeFormat,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (restoringId != null) return@RestorePosterCell
                                                if (selecting) {
                                                    selectedIds = if (record.id in selectedIds) selectedIds - record.id else selectedIds + record.id
                                                } else {
                                                    openRecordId = record.id
                                                }
                                            },
                                        )
                                    }
                                    repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (records.isNotEmpty()) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = Space.md, vertical = Space.sm)
                    .clip(RoundedCornerShape(50))
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.98f))
                    .border(1.dp, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(50))
                    .padding(horizontal = Space.md, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selecting) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape)
                            .background(if (selectedRecords.isNotEmpty()) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selectedRecords.isNotEmpty()) {
                            Icon(MiuixSymbols.ok, null, tint = MiuixTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
                        }
                    }
                    Spacer(Modifier.width(Space.xs))
                    Text("已选 ${selectedRecords.size} 条", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                }
                val actionEnabled = restoringId == null && (!selecting || selectedRecords.isNotEmpty())
                TextButton(
                    text = when {
                        restoringId != null -> "还原中…"
                        selecting -> "还原所选（${selectedRecords.size} 条）"
                        else -> "全部还原（${records.size} 条 · $fileCount 个文件）"
                    },
                    onClick = {
                        pendingRestore = if (selecting) selectedRecords else records
                    },
                    modifier = Modifier.then(if (selecting) Modifier else Modifier.weight(1f)),
                    enabled = actionEnabled,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.lg, vertical = 10.dp),
                    minWidth = 0.dp,
                )
            }
        }

        if (toastMessage.isNotEmpty()) {
            PageMessage(toastMessage, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 92.dp))
        }
    }

    val openRecord = records.firstOrNull { it.id == openRecordId }
    if (openRecord != null) {
        OrganizeRestoreDetailScreen(
            record = openRecord,
            restoring = restoringId == openRecord.id,
            onBack = { openRecordId = null },
            onRestore = { rows ->
                openRecordId = null
                onRestore(openRecord, rows)
            },
            onDelete = {
                openRecordId = null
                pendingDelete = openRecord
            },
        )
    }

    if (pendingRestore.isNotEmpty()) {
        val files = pendingRestore.sumOf { it.rows.size }
        OverlayDialog(
            show = true,
            title = "还原整理记录？",
            onDismissRequest = { pendingRestore = emptyList() },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        "将还原 ${pendingRestore.size} 条记录、$files 个文件，按原路径放回。已被再次改名或移动的文件会自动跳过。",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 20.sp,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(text = "取消", onClick = { pendingRestore = emptyList() }, modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            text = "还原",
                            onClick = {
                                        val target = pendingRestore
                                        pendingRestore = emptyList()
                                        selecting = false
                                        selectedIds = emptySet()
                                        if (target.size == 1) onRestore(target.first(), target.first().rows)
                                        else onRestoreMany(target)
                                    },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { record ->
        OverlayDialog(
            show = true,
            title = "删除整理记录？",
            onDismissRequest = { pendingDelete = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text(
                        "只删除还原记录，不会改动云盘文件。删除后将无法再把这一批文件一键改回原名。",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 20.sp,
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(text = "取消", onClick = { pendingDelete = null }, modifier = Modifier.fillMaxWidth())
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            text = "删除",
                            onClick = {
                                        pendingDelete = null
                                        onDelete(record)
                                    },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestorePosterCell(
    record: OrganizeHistoryStore.Record,
    selecting: Boolean,
    selected: Boolean,
    restoring: Boolean,
    timeFormat: SimpleDateFormat,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.sm)
    Card(
        modifier = modifier.aspectRatio(2f / 3f).then(if (selected) Modifier.border(2.dp, MiuixTheme.colorScheme.primary, shape) else Modifier),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
        onClick = onClick,
        showIndication = true,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (record.posterUrl.isNotBlank()) {
                AsyncImage(
                    imageLoader = PosterCache.loader,
                    model = record.posterUrl,
                    contentDescription = record.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (record.mediaType == "tv") MiuixSymbols.tv else MiuixSymbols.movie,
                        null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.82f)),
                    ),
                ),
            )
            Column(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp),
            ) {
                Text(
                    record.title.ifBlank { record.folderName },
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${timeFormat.format(Date(record.updatedAt))} · ${record.rows.size} 个文件",
                    fontSize = 10.sp,
                    color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selecting) {
                SelectionCheck(
                    selected = selected,
                    onClick = { onClick() },
                    modifier = Modifier.align(Alignment.TopStart).padding(Space.xs),
                )
            }
            if (restoring) {
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                        size = 22.dp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun OrganizeHistoryScreen(
    records: List<OrganizeHistoryStore.Record>,
    restoringId: String?,
    onClose: () -> Unit,
    onRestore: (OrganizeHistoryStore.Record) -> Unit,
    onDelete: (OrganizeHistoryStore.Record) -> Unit,
) {
    BackHandler { onClose() }
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "整理记录",
            onBack = onClose,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                Text("每条记录可还原到整理前的位置与文件名", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
            if (records.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有整理记录", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Spacer(Modifier.height(4.dp))
                        Text("执行整理后会自动记录，可随时还原", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    items(records, key = { it.id }) { record ->
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
                                .background(MiuixTheme.colorScheme.surface).padding(Space.md),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        record.title.ifBlank { record.folderName },
                                        fontSize = FontSize.body, fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${record.rows.size} 个文件 · ${timeFormat.format(Date(record.createdAt))}",
                                        fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                }
                                TextButton(
                                    text = "还原",
                                    onClick = { onRestore(record) },
                                    enabled = restoringId == null,
                                    colors = ButtonDefaults.textButtonColors(
                                        color = MiuixTheme.colorScheme.primary.copy(alpha = 0.1f),
                                        textColor = MiuixTheme.colorScheme.primary,
                                    ),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 7.dp),
                                    minWidth = 0.dp,
                                    minHeight = 34.dp,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            record.rows.take(3).forEach { row ->
                                Text(
                                    "${row.targetName}  →  ${row.originalName}",
                                    fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(vertical = 1.dp),
                                )
                            }
                            if (record.rows.size > 3) {
                                Text("还有 ${record.rows.size - 3} 个文件", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (restoringId == record.id) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                            foregroundColor = MiuixTheme.colorScheme.primary,
                                        ),
                                        size = 14.dp,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("还原中…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(
                                    text = "删除记录",
                                    onClick = { onDelete(record) },
                                    enabled = restoringId == null,
                                    colors = ButtonDefaults.textButtonColors(
                                        color = Color.Transparent,
                                        textColor = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        disabledColor = Color.Transparent,
                                    ),
                                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                                    minWidth = 0.dp,
                                    minHeight = 34.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class OrganizeCandidate(
    val file: PanFile,
    val title: String,
    val englishTitle: String = "",
    val year: String,
    val candidateKey: String = java.util.UUID.randomUUID().toString(),
    val tmdbId: Int = 0,
    val mediaType: String = "",
    val episodes: List<OrganizeEpisode> = emptyList(),
    val companionFiles: List<PanFile> = emptyList(),
    val companionTargets: List<com.cloud123.app.data.OrganizeCompanions.Target> = emptyList(),
    /** TMDB 官方季集数：季号 → 总集数；文件预览季头显示「共 N 集」。 */
    val seasonCounts: Map<Int, Int> = emptyMap(),
    /** TMDB 官方季首播日：季号 → yyyy-MM-dd。 */
    val seasonDates: Map<Int, String> = emptyMap(),
    /** 电影文件夹内的视频文件；鸿蒙会按视频文件而不是文件夹做标准命名。 */
    val innerVideo: PanFile? = null,
    /** 电影文件夹内第一层的全部视频：花絮 / 多版本也参与改名。 */
    val innerVideos: List<PanFile> = emptyList(),
    /** 电影文件夹内视频按当前命名规则生成的目标文件名（与 innerVideos 对齐）。 */
    val innerVideoOutput: String = "",
    val innerOutputs: List<String> = emptyList(),
    val score: Double = 0.0,
    val posterPath: String = "",
    val collectionName: String = "",
    val genreIds: String = "",
    val originalLanguage: String = "",
    val originCountries: String = "",
    val productionCountries: String = "",
    val status: String = "待匹配",
    val selected: Boolean = true,
    val needsConfirmation: Boolean = false,
    /** 整理根就是这个条目本身（选了单部剧/单个媒体文件夹），执行时不要把它再移进自己。 */
    val isRoot: Boolean = false,
    val outputName: String = "",
    val outputConfigured: Boolean = false,
    /** 季策略：default / SplitSequential / SplitKeep / Merge（枚举名）。 */
    val strategyKind: String = "Default",
    val strategyLabel: String = "",
    val targetSeason: Int = 0,
    val episodeStart: Int = 0,
    val seasonOffset: Int = 0,
    val episodeOffset: Int = 0,
    val strategyWarnings: List<String> = emptyList(),
    /** 容器实测字段（分辨率/编码/帧率等）；非空时覆盖文件名反推值。 */
    val probed: Map<String, String> = emptyMap(),
    /** 详情页手工改写的技术字段；优先级高于容器实测与文件名反推。 */
    val fieldOverrides: Map<String, String> = emptyMap(),
    /** 逐文件技术字段：fileId → 字段覆盖；优先级高于整组字段。 */
    val fileFieldOverrides: Map<String, Map<String, String>> = emptyMap(),
    /** 详情页手选的二级分类；空串表示继续按分类规则命中。 */
    val categoryOverride: String = "",
) {
    val proposed: String get() = if (outputConfigured) outputName else outputName.ifBlank { organizeProposed(file, title, year, tmdbId) }
}

private data class EpisodeChoice(
    val season: Int,
    val episode: Int,
    val title: String,
    val airDate: String,
)

internal data class OrganizeEpisode(
    val file: PanFile,
    val season: Int,
    val episode: Int,
    val selected: Boolean = true,
    /** TMDB 官方分集中文标题；未匹配/未启用时为空。 */
    val episodeTitle: String = "",
    /** TMDB 官方分集播出日期；文件行用于逐集核对。 */
    val airDate: String = "",
    /** 按命名规则拼好的名字，`__SE__` 会在展示/执行时替换成 SxxEyy。 */
    val outputTemplate: String = "",
    val outputConfigured: Boolean = false,
    /** 特别篇类型（先导片/幕后花絮等），用于集标题前缀；普通集为空。 */
    val specialKind: String = "",
    /** 识别时的原始季集，季策略「重置」用。 */
    val originalSeason: Int = season,
    val originalEpisode: Int = episode,
    /** 多集文件跨度（S01E01-E03 = 3），策略按整段占座，命名输出 E01-E03。 */
    val span: Int = 1,
) {
    fun proposed(showTitle: String): String {
        val seasonEpisode = if (span > 1) {
            "S%02dE%02d-E%02d".format(season, episode, episode + span - 1)
        } else {
            "S%02dE%02d".format(season, episode)
        }
        if (outputConfigured || outputTemplate.isNotEmpty()) return outputTemplate.replace("__SE__", seasonEpisode)
        val ext = file.name.substringAfterLast('.', "")
        val base = "%s %s".format(showTitle.trim(), seasonEpisode)
        return if (ext.isBlank()) base else "$base.$ext"
    }
}

/** 详情页可手改的技术字段：键与命名规则、探针覆盖表一致，中文名沿用鸿蒙字段清单。 */
private val ORGANIZE_FIELD_LABELS = linkedMapOf(
    "videoFormat" to "分辨率",
    "webSource" to "流媒体平台",
    "resourceType" to "资源类型",
    "effect" to "特效",
    "fps" to "帧率",
    "videoBit" to "位深",
    "videoCodec" to "视频编码",
    "audioCodec" to "音频编码",
    "releaseGroup" to "发布组",
    "customization" to "自定义",
)

private fun enabledTechnicalFields(config: OrganizePrefs.Config, media: String): List<String> {
    val line = config.namingRules.firstOrNull { it.startsWith("$media\u001F") } ?: return emptyList()
    return line.split('\u001F').drop(1).filter { ORGANIZE_FIELD_LABELS.containsKey(it) }
}

private fun candidateFieldValue(item: OrganizeCandidate, key: String, config: OrganizePrefs.Config): String {
    val source = item.episodes.firstOrNull()?.file
        ?: item.innerVideos.firstOrNull()
        ?: item.innerVideo
        ?: item.file
    val parsed = applyFieldOverrides(
        mergeProbed(parseTechnicalFields(recognizedFileName(source.name, config), config.fixedMappings, config.specialGroups), item.probed).copy(customization = config.customizationText),
        item.fieldOverrides,
    )
    return when (key) {
        "videoFormat" -> parsed.videoFormat
        "webSource" -> parsed.webSource
        "resourceType" -> parsed.resourceType
        "effect" -> parsed.effect
        "fps" -> parsed.fps
        "videoBit" -> parsed.videoBit
        "videoCodec" -> parsed.videoCodec
        "audioCodec" -> parsed.audioCodec
        "releaseGroup" -> parsed.releaseGroup
        "customization" -> parsed.customization
        else -> ""
    }
}

/** 详情页逐文件表单的一行：键只用于回调，value 每次从最新 item 计算。 */
private data class DetailField(val key: String, val label: String, val value: String)

private fun fileTechnicalValue(
    item: OrganizeCandidate,
    fileId: String,
    key: String,
    config: OrganizePrefs.Config,
): String {
    when (key) {
        "title" -> return item.fileFieldOverrides[fileId]?.get("title") ?: item.title
        "enTitle" -> return item.fileFieldOverrides[fileId]?.get("enTitle") ?: item.englishTitle
        "year" -> return item.fileFieldOverrides[fileId]?.get("year") ?: item.year
    }
    val source = item.episodes.firstOrNull { it.file.id == fileId }?.file
        ?: item.innerVideos.firstOrNull { it.id == fileId }
        ?: item.innerVideo?.takeIf { it.id == fileId }
        ?: item.file.takeIf { it.id == fileId }
        ?: return ""
    val parsed = applyFieldOverrides(
        mergeProbed(parseTechnicalFields(recognizedFileName(source.name, config), config.fixedMappings, config.specialGroups), item.probed).copy(customization = config.customizationText),
        item.fieldOverrides + item.fileFieldOverrides[fileId].orEmpty(),
    )
    return when (key) {
        "videoFormat" -> parsed.videoFormat
        "webSource" -> parsed.webSource
        "resourceType" -> parsed.resourceType
        "effect" -> parsed.effect
        "fps" -> parsed.fps
        "videoBit" -> parsed.videoBit
        "videoCodec" -> parsed.videoCodec
        "audioCodec" -> parsed.audioCodec
        "releaseGroup" -> parsed.releaseGroup
        "customization" -> parsed.customization
        else -> ""
    }
}

private fun buildFileDetailFields(
    item: OrganizeCandidate,
    fileId: String,
    config: OrganizePrefs.Config,
    episode: OrganizeEpisode? = null,
): List<DetailField> {
    val media = if (episode != null || item.mediaType == "tv") "tv" else "movie"
    val output = mutableListOf<DetailField>()
    output += DetailField("title", "标题", fileTechnicalValue(item, fileId, "title", config))
    output += DetailField("enTitle", "英文标题", fileTechnicalValue(item, fileId, "enTitle", config))
    output += DetailField("year", "年份", fileTechnicalValue(item, fileId, "year", config))
    if (episode != null) {
        output += DetailField("seasonEpisode", "季集", "S%02dE%02d".format(episode.season, episode.episode))
        if (namingFieldEnabled("tv", "episodeTitle", config.namingRules)) {
            output += DetailField("episodeTitle", "集标题", episode.episodeTitle)
        }
    }
    enabledTechnicalFields(config, media).forEach { key ->
        output += DetailField(key, ORGANIZE_FIELD_LABELS[key] ?: key, fileTechnicalValue(item, fileId, key, config))
    }
    return output
}

private fun seasonSectionTitle(season: Int): String =
    if (season == 0) "特别篇" else "第 $season 季"

private fun organizeCategoryChoices(config: OrganizePrefs.Config, item: OrganizeCandidate): List<String> {
    val media = if (item.mediaType == "tv") "tv" else "movie"
    val names = config.categoryRules.mapNotNull { line ->
        val parts = line.split('\u001F')
        if (parts.size >= 2 && parts[0] == media) parts[1] else null
    }.distinct()
    val choices = names.ifEmpty { ORGANIZE_CATEGORIES.toList() }
    return listOf("按规则自动归类") + choices
}

internal val ORGANIZE_CATEGORIES = setOf("电影", "剧集", "动漫", "综艺", "纪录片", "演唱会", "儿童", "其他")

/** 归档二级分类：按配置从上往下判断，命中即停；空条件为兜底。 */
internal fun organizeCategory(config: OrganizePrefs.Config, item: OrganizeCandidate): String {
    if (config.rootName in ORGANIZE_CATEGORIES) return config.rootName
    if (item.categoryOverride.isNotBlank()) return item.categoryOverride
    val media = if (item.mediaType == "tv") "tv" else "movie"
    for (line in config.categoryRules) {
        val parts = line.split('\u001F')
        if (parts.size < 2 || parts[0] != media) continue
        val conditions = parts.getOrNull(2).orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (conditions.isEmpty()) return parts[1]
        if (conditions.all { conditionMatches(it, item) }) return parts[1]
    }
    return if (media == "tv") "剧集" else "电影"
}

private fun conditionMatches(condition: String, item: OrganizeCandidate): Boolean {
    val field = condition.substringBefore('=', "").trim()
    val value = condition.substringAfter('=', "").trim()
    val facts = when (field) {
        "genre_ids" -> item.genreIds.split(',', '，')
        "release_year" -> listOf(item.year)
        "original_language" -> listOf(item.originalLanguage)
        "production_countries" -> item.productionCountries.split(',', '，')
        "origin_country" -> item.originCountries.split(',', '，')
        "filename" -> listOf(item.file.name)
        else -> return false
    }
    return com.cloud123.app.core.OrganizeCategories.matches(field, value, facts)
}

/** 扫描出 TMDB 后，按当前命名规则生成文件/文件夹名与每集模板。 */
private fun probedFieldsOf(meta: MediaMeta): Map<String, String> {
    if (meta.kind != MediaMeta.Kind.VIDEO) return emptyMap()
    val output = linkedMapOf<String, String>()
    val longest = maxOf(meta.width, meta.height)
    val resolution = when {
        longest >= 3000 -> "2160p"
        longest >= 2400 -> "1440p"
        longest >= 1800 -> "1080p"
        longest >= 1200 -> "720p"
        longest >= 900 -> "576p"
        longest >= 600 -> "480p"
        else -> ""
    }
    if (resolution.isNotEmpty()) output["videoFormat"] = resolution
    if (meta.videoCodec.isNotBlank()) output["videoCodec"] = meta.videoCodec
    if (meta.audioCodec.isNotBlank()) output["audioCodec"] = meta.audioCodec
    if (meta.frameRate > 0f) {
        output["fps"] = String.format(java.util.Locale.US, "%.3f", meta.frameRate)
            .trimEnd('0').trimEnd('.')
    }
    if (meta.hdr.isNotBlank()) output["effect"] = meta.hdr
    return output
}

private fun organizeProbeTarget(item: OrganizeCandidate): PanFile? {
    if (item.episodes.isNotEmpty()) {
        return item.episodes.firstOrNull { it.selected }?.file ?: item.episodes.first().file
    }
    val videos = item.innerVideos.ifEmpty { listOfNotNull(item.innerVideo) }
    if (videos.isNotEmpty()) return videos.maxByOrNull { it.size }
    return item.file.takeUnless { it.isFolder }
}

/** 详情页手工字段覆盖：键存在即生效，空串代表用户主动清空该段。 */
private fun applyFieldOverrides(base: MediaNameFields, overrides: Map<String, String>): MediaNameFields {
    if (overrides.isEmpty()) return base
    fun pick(key: String, current: String): String =
        if (overrides.containsKey(key)) overrides[key].orEmpty().trim() else current
    return base.copy(
        title = pick("title", base.title),
        enTitle = pick("enTitle", base.enTitle),
        year = pick("year", base.year),
        tmdbId = pick("tmdbId", base.tmdbId),
        videoFormat = pick("videoFormat", base.videoFormat),
        resourceType = pick("resourceType", base.resourceType),
        effect = pick("effect", base.effect),
        videoCodec = pick("videoCodec", base.videoCodec),
        videoBit = pick("videoBit", base.videoBit),
        audioCodec = pick("audioCodec", base.audioCodec),
        fps = pick("fps", base.fps),
        webSource = pick("webSource", base.webSource),
        releaseGroup = pick("releaseGroup", base.releaseGroup),
        customization = pick("customization", base.customization),
    )
}

private fun mergeProbed(base: MediaNameFields, probed: Map<String, String>): MediaNameFields {
    if (probed.isEmpty()) return base
    fun value(key: String): String = probed[key].orEmpty().trim()
    return base.copy(
        videoFormat = value("videoFormat").ifBlank { base.videoFormat },
        videoCodec = value("videoCodec").ifBlank { base.videoCodec },
        audioCodec = value("audioCodec").ifBlank { base.audioCodec },
        fps = value("fps").ifBlank { base.fps },
        effect = value("effect").ifBlank { base.effect },
        videoBit = value("videoBit").ifBlank { base.videoBit },
    )
}

/** 单文件字段：整组字段 + 本文件字段覆盖，输出名与详情页预览共用。 */
private fun mediaFileFieldsFor(
    item: OrganizeCandidate,
    fileId: String,
    sourceName: String,
    config: OrganizePrefs.Config,
    episode: OrganizeEpisode? = null,
    seasonEpisode: String = "",
): MediaNameFields {
    val parsed = mergeProbed(
        parseTechnicalFields(recognizedFileName(sourceName, config), config.fixedMappings, config.specialGroups),
        item.probed,
    )
    val fields = parsed.copy(
        title = item.title,
        enTitle = item.englishTitle,
        year = item.year,
        season = episode?.season ?: 0,
        seasonEpisode = if (episode != null) "__SE__" else seasonEpisode.ifBlank {
            if (item.mediaType == "tv") parseEpisode(sourceName, 1)?.let { (s, e) -> "S%02dE%02d".format(s, e) }.orEmpty() else ""
        },
        episodeTitle = if (episode != null && namingFieldEnabled("tv", "episodeTitle", config.namingRules)) {
            composeEpisodeTitle(
                episode.specialKind.ifBlank { specialKindOf(recognizedFileName(sourceName, config), config.specialKinds) },
                episode.episodeTitle,
            )
        } else "",
        tmdbId = item.tmdbId.takeIf { it > 0 }?.toString().orEmpty(),
        customization = config.customizationText,
    )
    return applyFieldOverrides(fields, item.fieldOverrides + item.fileFieldOverrides[fileId].orEmpty())
}

/** 详情页单个文件的即时目标名；不依赖整组预计算，改本文件标题/字段后立即刷新。 */
private fun previewMediaFileName(
    item: OrganizeCandidate,
    fileId: String,
    sourceName: String,
    config: OrganizePrefs.Config,
    episode: OrganizeEpisode? = null,
): String {
    if (item.tmdbId <= 0) return sourceName
    if (episode?.outputConfigured == true) return episode.proposed(item.title)
    if (item.outputConfigured) {
        val inner = item.innerVideos.indexOfFirst { it.id == fileId }
        if (inner >= 0) item.innerOutputs.getOrNull(inner)?.let { return it }
        if (item.file.id == fileId && !item.file.isFolder) return item.outputName
    }
    val fields = mediaFileFieldsFor(item, fileId, sourceName, config, episode)
    val kind = if (episode != null || item.mediaType == "tv") "tv" else "movie"
    val planned = applyOutputNames(item, config)
    if (episode != null) planned.episodes.firstOrNull { it.file.id == fileId }?.let { return it.proposed(item.title) }
    val innerIndex = planned.innerVideos.indexOfFirst { it.id == fileId }
    if (innerIndex >= 0) planned.innerOutputs.getOrNull(innerIndex)?.let { return it }
    val built = buildMediaFileName(kind, fields, config.namingRules)
    if (episode == null) return built
    val seasonEpisode = if (episode.span > 1) {
        "S%02dE%02d-E%02d".format(episode.season, episode.episode, episode.episode + episode.span - 1)
    } else {
        "S%02dE%02d".format(episode.season, episode.episode)
    }
    return built.replace("__SE__", seasonEpisode)
}

internal fun applyOutputNames(item: OrganizeCandidate, config: OrganizePrefs.Config): OrganizeCandidate {
    if (item.tmdbId <= 0) return item
    // 单文件剧集也建同一份季集计划，不能执行时退回原名重新解析或重复改名。
    val sourceEpisodes = if (item.episodes.isEmpty() && !item.file.isFolder && item.mediaType == "tv") {
        parseEpisode(recognizedFileName(item.file.name, config), 1)?.let { (season, episode) ->
            listOf(OrganizeEpisode(item.file, season, episode, span = parseEpisodeSpan(recognizedFileName(item.file.name, config))))
        }.orEmpty()
    } else item.episodes
    val source = item.copy(episodes = sourceEpisodes)
    val folderName = sanitize(organizeFolderName(source, config))
    val innerVideos = source.innerVideos.ifEmpty { listOfNotNull(source.innerVideo) }
    val innerOutputs = if (source.file.isFolder && source.mediaType != "tv" && innerVideos.isNotEmpty()) {
        val targets = innerVideos.map { video ->
            com.cloud123.app.core.OrganizeVariants.Target(video.name,
                buildMediaFileName("movie", mediaFileFieldsFor(source, video.id, video.name, config), config.namingRules), year = source.year)
        }
        com.cloud123.app.core.OrganizeVariants.resolve(targets)
    } else emptyList()
    val baseEpisodes = sourceEpisodes.sortedWith(compareBy({ it.season }, { it.episode })).map { episode ->
        episode.copy(outputConfigured = true, outputTemplate = buildMediaFileName(
            "tv", mediaFileFieldsFor(source, episode.file.id, episode.file.name, config, episode), config.namingRules,
        ))
    }
    val seasonFolders = if (config.archiveMode && config.seasonFolder)
        baseEpisodes.map { it.season }.distinct().associateWith { sanitize(organizeSeasonName(source, it, config)) }
        else emptyMap()
    val selectedEpisodeIndices = baseEpisodes.indices.filter { baseEpisodes[it].selected }
    val selectedVariantOutputs = com.cloud123.app.core.OrganizeVariants.resolve(selectedEpisodeIndices.map { index ->
        val episode = baseEpisodes[index]
        val parent = if (config.archiveMode) {
            if (config.seasonFolder) seasonFolders.getValue(episode.season) else "show"
        } else episode.file.parentId
        com.cloud123.app.core.OrganizeVariants.Target(episode.file.name, episode.outputTemplate,
            collisionName = episode.proposed(source.title), parent = parent, year = source.year, special = episode.season == 0)
    })
    val variantOutputs = selectedEpisodeIndices.zip(selectedVariantOutputs).toMap()
    val episodes = baseEpisodes.mapIndexed { index, episode -> episode.copy(outputTemplate = variantOutputs[index] ?: episode.outputTemplate) }
    val output = if (source.file.isFolder) folderName else
        episodes.firstOrNull { it.file.id == source.file.id }?.proposed(source.title)
            ?: buildMediaFileName(if (source.mediaType == "tv") "tv" else "movie",
                mediaFileFieldsFor(source, source.file.id, source.file.name, config), config.namingRules)
    val companionVideos = when {
        episodes.isNotEmpty() -> episodes.map { com.cloud123.app.data.OrganizeCompanions.Video(it.file, it.proposed(source.title), it.season, it.selected) }
        source.file.isFolder -> innerVideos.mapIndexed { index, file -> com.cloud123.app.data.OrganizeCompanions.Video(file, innerOutputs.getOrNull(index).orEmpty()) }
        else -> listOf(com.cloud123.app.data.OrganizeCompanions.Video(source.file, output))
    }
    val companions = com.cloud123.app.data.OrganizeCompanions.plan(companionVideos, source.companionFiles)
    return source.copy(
        outputName = output,
        outputConfigured = true,
        episodes = episodes,
        companionTargets = companions,
        innerVideo = innerVideos.firstOrNull(),
        innerVideos = innerVideos,
        innerVideoOutput = innerOutputs.firstOrNull().orEmpty(),
        innerOutputs = innerOutputs,
        // 改规则只重算目标名，不重新勾选低置信度或被用户取消的项目。
        selected = source.selected,
    )
}

/** 媒体文件夹名：按「媒体文件夹」命名规则里的字段顺序拼，默认 标题 (年份) {tmdb-编号}。 */
private fun organizeFolderFields(item: OrganizeCandidate, config: OrganizePrefs.Config): MediaNameFields {
    val source = organizeProbeTarget(item) ?: item.file
    val episode = item.episodes.firstOrNull { it.file.id == source.id }
    val value = mediaFileFieldsFor(item, source.id, source.name, config, episode)
    val seasonEpisode = episode?.let { "S%02dE%02d".format(it.season, it.episode) } ?: value.seasonEpisode
    return value.copy(fileExt = "", seasonEpisode = seasonEpisode)
}

internal fun organizeFolderName(item: OrganizeCandidate, config: OrganizePrefs.Config): String =
    com.cloud123.app.core.OrganizeNaming.folder("folder", organizeFolderFields(item, config), config.namingRules)

internal fun organizeSeasonName(item: OrganizeCandidate, season: Int, config: OrganizePrefs.Config): String {
    val episode = item.episodes.firstOrNull { it.season == season && it.selected }
    val fields = organizeFolderFields(item, config).copy(
        season = season,
        seasonEpisode = episode?.let { "S%02dE%02d".format(it.season, it.episode) }.orEmpty(),
    )
    return com.cloud123.app.core.OrganizeNaming.folder("season", fields, config.namingRules)
}

private fun organizeProposed(file: PanFile, title: String, year: String, tmdbId: Int): String {
    if (tmdbId <= 0) return file.name
    val base = "$title${if (year.isBlank()) "" else " ($year)"} {tmdb-$tmdbId}"
    if (file.isFolder) return base
    val ext = file.name.substringAfterLast('.', "")
    return if (ext.isBlank()) base else "$base.$ext"
}

internal data class ScoredMatch(
    val id: Int,
    val title: String,
    val englishTitle: String,
    val year: String,
    val mediaType: String,
    val score: Double,
    val posterPath: String,
    val collectionName: String = "",
    val genreIds: String = "",
    val originalLanguage: String = "",
    val originCountries: String = "",
    val productionCountries: String = "",
    val seasonCounts: Map<Int, Int> = emptyMap(),
    val seasonDates: Map<Int, String> = emptyMap(),
    val originalTitle: String = "",
    val searchQuery: String = "",
    val requestedType: String? = null,
    val detailsAvailable: Boolean = false,
    val exactTitleMatch: Boolean = false,
    val autoSelectable: Boolean = false,
    val confirmationReason: String = "",
)

internal fun looksLikeTv(name: String): Boolean =
    Regex("(?i)(s\\d{1,2}\\s*e\\d{1,2}|s\\d{1,2}(?:[ ._\\[-]|$)|season\\s*\\d|第\\s*(?:\\d+|[一二三四五六七八九十]+)\\s*季)")
        .containsMatchIn(name)

internal fun looksLikeAnime(name: String): Boolean =
    Regex("(?i)(?:^|[\\s._\\-\\[【(（])(?:anime|动画|動漫|动漫|番剧|新番|日漫)(?:$|[\\s._\\-\\]】)）])")
        .containsMatchIn(name)

internal fun isWeakMediaDirectory(name: String): Boolean {
    val value = name.trim().lowercase(java.util.Locale.ROOT)
        .replace(Regex("[\\[【(（].*?[\\]】)）]"), " ")
        .replace(Regex("[._-]+"), " ").trim()
    return value in setOf(
        "动漫", "動畫", "动画", "anime", "电影", "movie", "movies", "剧集", "电视剧", "tv",
        "series", "season", "season 1", "season 2", "待整理", "未整理", "其他", "媒体库",
    ) || Regex("(?i)^season\\s*\\d{1,2}$").matches(value) || Regex("^第\\s*(?:\\d+|[一二三四五六七八九十]+)\\s*季$").matches(value)
}

/** 按季批量取 TMDB 分集标题，失败整段降级为空标题，不阻塞扫描。 */
private suspend fun loadEpisodeTitles(
    apiKey: String,
    tvId: Int,
    episodes: List<OrganizeEpisode>,
): List<OrganizeEpisode> {
    if (apiKey.isBlank() || tvId <= 0 || episodes.isEmpty()) return episodes
    val bySeason = mutableMapOf<Int, Map<Int, com.cloud123.app.data.TmdbApi.EpisodeMeta>>()
    return episodes.map { episode ->
        var metas = bySeason[episode.season]
        if (metas == null) {
            metas = organizeAttempt { AppGraph.tmdb.seasonEpisodes(apiKey, tvId, episode.season) }
                .getOrDefault(emptyList())
                .associateBy { it.episode }
            bySeason[episode.season] = metas
        }
        val meta = metas[episode.episode]
        episode.copy(episodeTitle = meta?.title.orEmpty(), airDate = meta?.airDate.orEmpty())
    }
}

/** 逐页列目录，避免分类/剧集超过一页时漏项；页大小由服务端决定，空页即结束。 */
private suspend fun listAllFiles(folderId: String, maxPages: Int = 1000): List<PanFile> =
    AppGraph.files.listAll(folderId, maxPages)

/** 取消不是业务失败，不得吞掉后继续移动/改名。 */
private inline fun <T> organizeAttempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
catch (error: Exception) { Result.failure(error) }

private suspend fun loadEpisodes(
    folderId: String,
    folderName: String,
    config: OrganizePrefs.Config,
    collectedVideos: MutableList<PanFile>? = null,
): List<OrganizeEpisode> {
    val token = AppGraph.auth.requireToken()
    val specialKinds = config.specialKinds
    val defaultSeason = seasonOfFolder(recognizedFileName(folderName, config)) ?: 1
    val output = mutableListOf<OrganizeEpisode>()
    val seen = mutableSetOf<String>()
    val seenVideos = mutableSetOf<String>()
    val directories = mutableSetOf<String>()

    suspend fun walk(id: String, inheritedSeason: Int, depth: Int, names: List<String>) {
        require(depth <= 32 && directories.add(id) && directories.size <= 10_000) { "剧集目录循环或层级超过上限" }
        require(output.size <= 20_000) { "剧集文件数量超过上限" }
        AppGraph.auth.ensureCurrent(token)
        val files = listAllFiles(id)
        AppGraph.auth.ensureCurrent(token)
        files.forEach { file ->
            if (file.trashed || file.isSystem || file.name.startsWith(".") ||
                com.cloud123.app.data.OrganizeScanPolicy.excluded(file.name, names, config) ||
                com.cloud123.app.data.OrganizeScanPolicy.sample(file.name, names)) return@forEach
            if (!file.isFolder && isVideoFile(file.name)) {
                if (collectedVideos != null && seenVideos.add(file.id)) {
                    collectedVideos += file
                    require(collectedVideos.size <= 20_000) { "剧集视频文件数量超过上限" }
                }
                val recognized = recognizedFileName(file.name, config)
                val marker = parseOrganizeEpisodeMarker(recognized, inheritedSeason, specialKinds)
                if (marker != null && seen.add(file.id)) {
                    output += OrganizeEpisode(
                        file, marker.season, marker.episode, span = marker.span, specialKind = marker.specialKind,
                    )
                }
            }
            require(output.size <= 20_000) { "剧集文件数量超过上限" }
            if (file.isFolder) {
                // 剧集常见结构是「剧名 / Season 1 / S01E01.mkv」，按季目录继承季号。
                walk(file.id, seasonOfFolder(recognizedFileName(file.name, config)) ?: inheritedSeason, depth + 1, names + file.name)
            }
        }
    }

    walk(folderId, defaultSeason, 0, listOf(folderName))

    // SPxx 缺失的特别篇按文件名顺序补号，避开已显式占用的 S00 集号。
    var nextSpecial = 1
    output.indices.filter { output[it].season == 0 }
        .sortedBy { output[it].file.name }
        .forEach { index ->
            val episode = output[index]
            if (episode.episode > 0) {
                nextSpecial = maxOf(nextSpecial, episode.episode + 1)
            } else {
                while (output.any { it.season == 0 && it.episode == nextSpecial }) nextSpecial += 1
                output[index] = episode.copy(episode = nextSpecial)
                nextSpecial += 1
            }
        }
    return output.sortedWith(compareBy({ it.season }, { it.episode }))
}

/** 手动补救时递归收集文件夹里的全部视频（不要求文件名带集号标记）。 */
private suspend fun loadFolderVideos(
    folderId: String,
    folderName: String,
    config: OrganizePrefs.Config,
): List<PanFile> {
    val output = mutableListOf<PanFile>()
    val directories = mutableSetOf<String>()
    suspend fun walk(id: String, depth: Int, names: List<String>) {
        require(depth <= 32 && directories.add(id) && directories.size <= 10_000) { "目录层级超过上限" }
        listAllFiles(id).forEach { file ->
            if (file.trashed || file.isSystem || file.name.startsWith(".") ||
                com.cloud123.app.data.OrganizeScanPolicy.excluded(file.name, names, config) ||
                com.cloud123.app.data.OrganizeScanPolicy.sample(file.name, names)) return@forEach
            if (!file.isFolder && isVideoFile(file.name)) output += file
            if (file.isFolder) walk(file.id, depth + 1, names + file.name)
        }
    }
    walk(folderId, 0, listOf(folderName))
    return output
}

internal fun seasonOfFolder(name: String): Int? =
    Regex("(?i)(?:^|[ ._\\-\\[【(（])(?:s|season[ ._-]*)(\\d{1,2})(?:$|[ ._\\-\\]】)）])").find(name)
        ?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?: Regex("第\\s*(\\d+)\\s*季").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ?: Regex("第\\s*([一二三四五六七八九十]+)\\s*季").find(name)?.groupValues?.getOrNull(1)
            ?.let(::chineseSeasonNumber)

private fun chineseSeasonNumber(value: String): Int? {
    val digits = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    return when {
        value.length == 1 && value[0] == '十' -> 10
        value.length == 1 -> digits[value[0]]
        value.length == 2 && value[0] == '十' -> digits[value[1]]?.plus(10)
        value.length == 2 && value[1] == '十' -> digits[value[0]]?.times(10)
        value.length == 3 && value[1] == '十' ->
            digits[value[0]]?.times(10)?.plus(digits[value[2]] ?: return null)
        else -> null
    }
}

private fun parseSpecialNumber(fileName: String): Int? =
    Regex("(?i)(?:^|[ ._-])(?:sp|special|特别篇|特典)[ ._-]*(\\d{1,3})(?![0-9])")
        .find(fileName)?.groupValues?.getOrNull(1)?.toIntOrNull()

private const val BARE_EPISODE_RELEASE_TOKEN =
    "2160p|1080p|720p|480p|4k|uhd|hdr10?|dv|dolby|vision|web[- ]?dl|webrip|blu[- ]?ray|bluray|hdtv|remux|bdrip|dvdrip|x264|x265|h264|h265|hevc|avc|aac|ac3|dts|truehd|atmos|nf|amzn|dsnp|hmax|atvp|hulu|proper|repack|limited|internal|extended|remastered|uncut"
private val BARE_EPISODE_PATTERN = Regex(
    "(?:^|[\\s._-])(?:\\[(\\d{1,3})\\]|(\\d{1,3}))(?:[\\s._-]*(?:\\[(?:$BARE_EPISODE_RELEASE_TOKEN)\\]|(?:$BARE_EPISODE_RELEASE_TOKEN)))*[\\s._-]*$",
    RegexOption.IGNORE_CASE,
)

internal fun parseBareEpisodeNumber(fileName: String): Int? {
    val extension = fileName.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    val stem = if (extension in PARSE_EXTENSIONS || isVideoFile(fileName)) {
        fileName.substringBeforeLast('.', fileName)
    } else {
        fileName
    }.trim()
    val match = BARE_EPISODE_PATTERN.find(stem) ?: return null
    return (match.groupValues[1].ifBlank { match.groupValues[2] }).toIntOrNull()
}

internal fun parseEpisode(fileName: String, defaultSeason: Int): Pair<Int, Int>? {
    Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})").find(fileName)?.let {
        return (it.groupValues[1].toIntOrNull() ?: defaultSeason) to (it.groupValues[2].toIntOrNull() ?: return null)
    }
    Regex("(?i)(\\d{1,2})x(\\d{1,3})").find(fileName)?.let {
        return it.groupValues[1].toInt() to it.groupValues[2].toInt()
    }
    // 字幕组命名：Title S3 [05][Ma10p_2160p][x265_aac_ass]_enhance.mkv
    Regex("(?i)(?:^|[\\s._-])s(\\d{1,2})[\\s._-]*\\[(\\d{1,3})\\]").find(fileName)?.let {
        return it.groupValues[1].toInt() to it.groupValues[2].toInt()
    }
    // Title [05][1080p]...：方括号集号后面紧跟技术标记括号
    Regex("\\[(\\d{1,3})\\](?=\\[)").find(fileName)?.let {
        return defaultSeason to it.groupValues[1].toInt()
    }
    Regex("(?i)(?:^|[ ._-])(?:ep|episode)[ ._-]*(\\d{1,3})(?:[ ._-]|$)").find(fileName)?.let {
        return defaultSeason to it.groupValues[1].toInt()
    }
    Regex("第\\s*(\\d{1,3})\\s*[集话]").find(fileName)?.let {
        return defaultSeason to it.groupValues[1].toInt()
    }
    Regex("(?i)(?:^|[ ._-])e(?:p)?(\\d{1,3})(?:[ ._-]|$)").find(fileName)?.let {
        return defaultSeason to it.groupValues[1].toInt()
    }
    parseBareEpisodeNumber(fileName)?.let { return defaultSeason to it }
    return null
}

internal data class OrganizeEpisodeMarker(
    val season: Int,
    val episode: Int,
    val span: Int = 1,
    val specialKind: String = "",
)

internal fun parseOrganizeEpisodeMarker(
    fileName: String,
    defaultSeason: Int,
    specialKinds: List<String>,
): OrganizeEpisodeMarker? {
    val specialNumber = parseSpecialNumber(fileName)
    val specialKind = specialKindOf(fileName, specialKinds)
        .ifBlank { if (specialNumber != null || hasVcbSpecialTag(fileName)) "特别篇" else "" }
    if (specialKind.isNotBlank()) {
        return OrganizeEpisodeMarker(0, specialNumber ?: 0, specialKind = specialKind)
    }
    val parsed = parseEpisode(fileName, defaultSeason) ?: return null
    return OrganizeEpisodeMarker(parsed.first, parsed.second, parseEpisodeSpan(fileName))
}

internal fun parseEpisodeSpan(fileName: String): Int {
    val match = Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})[ ._-]*-[ ._-]*e?(\\d{1,3})(?![0-9])")
        .find(fileName) ?: return 1
    val start = match.groupValues[2].toIntOrNull() ?: return 1
    val end = match.groupValues[3].toIntOrNull() ?: return 1
    return if (end > start) end - start + 1 else 1
}

private fun isVideoFile(name: String): Boolean = com.cloud123.app.data.OrganizeScanPolicy.video(name)

/** 去扩展名/年份/发布标记，得到用于检索的片名。 */
private fun parseTmdbId(raw: String): Int =
    Regex("\\{tmdb(?:id)?[-=]?(\\d+)\\}", RegexOption.IGNORE_CASE)
        .find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

private val PARSE_EXTENSIONS = setOf(
    "mkv", "mp4", "avi", "mov", "wmv", "flv", "ts", "m2ts", "m4v", "webm", "rmvb",
    "srt", "ass", "ssa", "sub", "sup", "nfo",
)

internal fun recognizedFileName(raw: String, config: OrganizePrefs.Config): String {
    val extension = raw.substringAfterLast('.', "")
    val hasExtension = extension.lowercase(java.util.Locale.ROOT) in PARSE_EXTENSIONS || isVideoFile(raw)
    val stem = if (hasExtension) raw.substringBeforeLast('.') else raw
    val value = com.cloud123.app.core.RecognitionWords.apply(stem, config.wordRules, config.wordRuleMode)
    return value + if (hasExtension) ".$extension" else ""
}

internal fun parseMediaName(
    raw: String,
    wordRules: List<String> = emptyList(),
    fixedMappings: List<String> = emptyList(),
    specialGroups: List<String> = emptyList(),
    wordRuleMode: String = com.cloud123.app.core.RecognitionWords.LITERAL,
): Pair<String, String> {
    // 文件夹名本身常带点（如 100.Days...S01.1080p.NF.WEB-DL），不能把最后一段当扩展名剥掉。
    // 只有明确是媒体/字幕文件时才去扩展名，否则原样保留再按发布标记清洗。
    val extension = raw.substringAfterLast('.', "").lowercase()
    var name = if (extension in PARSE_EXTENSIONS || isVideoFile(raw)) raw.substringBeforeLast('.', raw) else raw
    name = com.cloud123.app.core.RecognitionWords.apply(name, wordRules, wordRuleMode)
    fixedMappings.forEach { line ->
        val parts = line.split('\u001F')
        if (parts.size >= 4) {
            parts[3].split(',').map { it.trim() }.filter { it.isNotEmpty() }
                .sortedByDescending { it.length }
                .forEach { alias ->
                    val boundaryStart = if (alias.first().isLetterOrDigit() && alias.first().code < 128) "(?<![A-Za-z0-9])" else ""
                    val boundaryEnd = if (alias.last().isLetterOrDigit() && alias.last().code < 128) "(?![A-Za-z0-9])" else ""
                    name = name.replace(Regex("(?i)" + boundaryStart + Regex.escape(alias) + boundaryEnd), " ")
                }
        }
    }
    specialGroups.forEach { line ->
        val group = line.split('\u001F').firstOrNull()?.trim().orEmpty()
        if (group.isNotEmpty()) name = name.replace(group, " ", ignoreCase = true)
    }
    name = name.replace(Regex("\\{tmdb(?:id)?[-=]?\\d+\\}", RegexOption.IGNORE_CASE), " ")
    name = name.replace(Regex("[\\[【(（]((?:19|20)\\d{2})[\\]】)）]"), " $1 ")
    name = name.replace(Regex("[\\[【(（].*?[\\]】)）]"), " ")
    name = name.replace('.', ' ').replace('_', ' ')
    val yearMatch = Regex("(?<!\\d)((?:19|20)\\d{2})(?!\\d)").find(name)
    val year = yearMatch?.groupValues?.get(1).orEmpty()
    var title = if (yearMatch != null) name.substring(0, yearMatch.range.first) else name
    // 剧集文件夹的季/集标记之后全是 1080p、NF、WEB-DL、AAC 2.0、H.264 等发布信息；
    // 先把 title 截到季集标记之前，避免这些尾缀污染 TMDB 检索词（多选单集文件名同样适用）。
    Regex("(?i)(?:^|\\s)(?:s\\d{1,2}(?:\\s*e\\d{1,3})?|season\\s*\\d+|第\\s*\\d+\\s*季)(?=\\s|$)")
        .find(title)?.let { marker ->
            if (marker.range.first > 0) title = title.substring(0, marker.range.first)
        }
    Regex("(?i)(?:^|[\\s._-])(?:\\d{1,2}\\s*x\\s*\\d{1,3}|(?:ep|episode|e)\\s*\\d{1,3}|第\\s*\\d+\\s*[集话]|\\d{1,3}\\s*集)(?=$|[\\s._-])")
        .find(title)?.let { marker -> if (marker.range.first > 0) title = title.substring(0, marker.range.first) }
    BARE_EPISODE_PATTERN.find(title)?.let { marker -> title = title.removeRange(marker.range) }
    listOf(
        "2160p", "1080p", "720p", "480p", "4k", "uhd", "hdr", "hdr10", "dv", "dolby", "vision",
        "bluray", "blu-ray", "web-dl", "webrip", "web", "hdtv", "remux", "bdrip", "dvdrip",
        "x264", "x265", "h264", "h265", "hevc", "avc", "aac", "ac3", "dts", "truehd", "atmos",
        "国语", "国配", "中字", "双语", "粤语", "英语", "简繁", "内嵌", "外挂",
    ).forEach { token ->
        title = title.replace(Regex("(?i)(^|[\\s\\-])" + Regex.escape(token) + "($|[\\s\\-])"), " ")
    }
    title = title.replace(Regex("(?i)(^|[\\s._-])(season\\s*\\d+|第\\s*\\d+\\s*季|s\\d{1,2})([\\s._-]|$)"), " ")
    title = title.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', ':', '：').trim()
    return (title.ifBlank { if (parseBareEpisodeNumber(raw) != null) "" else raw }) to year
}

private fun cleanTvQuery(query: String): String =
    query.replace(Regex("(?i)\\s*(?:s|season\\s*)\\d{1,2}\\s*$"), "").trim()

private class AppGraphOrganizeTmdbLookup(private val apiKey: String) : OrganizeTmdbLookup {
    override suspend fun search(query: String, year: String?, mediaType: String, language: String): List<TmdbApi.Match> =
        AppGraph.tmdb.search(apiKey, query, year, mediaType, language)

    override suspend fun details(id: Int, mediaType: String): TmdbApi.Details =
        AppGraph.tmdb.details(apiKey, id, mediaType, includeAlternativeTitles = true)
}

internal suspend fun matchTmdb(
    apiKey: String,
    query: String,
    year: String,
    withCollection: Boolean = false,
    expectedType: String? = null,
    preferredType: String? = null,
    targetSeasons: Set<Int> = emptySet(),
    lookup: OrganizeTmdbLookup = AppGraphOrganizeTmdbLookup(apiKey),
): ScoredMatch? {
    val tvLike = Regex("(?i)(s\\d{1,2}\\s*e\\d{1,2}|season\\s*\\d|第\\s*\\d+\\s*季)").containsMatchIn(query)
    val types = organizeSearchTypes(expectedType, preferredType ?: if (tvLike) "tv" else "movie")
    val queries = buildSearchQueries(query)
    val candidates = linkedMapOf<String, ScoredMatch>()
    fun bestSearchScore(): Double = candidates.values.maxOfOrNull { it.score } ?: 0.0

    fun consider(
        matches: List<TmdbApi.Match>,
        candidateQuery: String,
        englishSearch: Boolean = false,
    ) {
        matches.forEach { match ->
            if (expectedType != null && match.mediaType != expectedType) return@forEach
            val score = similarity(candidateQuery, match.title, match.originalTitle, year, match.year, expectedType, match.mediaType)
            val candidate = ScoredMatch(
                id = match.id,
                title = match.title,
                englishTitle = if (englishSearch) match.title else "",
                originalTitle = match.originalTitle,
                year = match.year,
                mediaType = match.mediaType,
                score = score,
                posterPath = match.posterPath,
                genreIds = match.genreIds,
                originalLanguage = match.originalLanguage,
                originCountries = match.originCountry,
                searchQuery = candidateQuery,
                requestedType = expectedType,
            )
            val key = "${match.mediaType}:${match.id}"
            if (candidates[key]?.score?.let { it >= score } != true) candidates[key] = candidate
        }
    }

    for (type in types) {
        for (candidateQuery in queries) {
            val primary = organizeAttempt {
                lookup.search(candidateQuery, year.takeIf { it.isNotBlank() }, type, "zh-CN")
            }
                .getOrDefault(emptyList())
            val hasExactYearMatch = primary.any { candidate ->
                similarity(candidateQuery, candidate.title, candidate.originalTitle, year, candidate.year, expectedType, candidate.mediaType) >= 0.98
            }
            val relaxed = if (year.isNotBlank() && !hasExactYearMatch) {
                organizeAttempt { lookup.search(candidateQuery, null, type, "zh-CN") }.getOrDefault(emptyList())
            } else emptyList()
            consider(primary + relaxed, candidateQuery)
            if (bestSearchScore() >= 0.93) break
        }
        if (bestSearchScore() >= 0.93 && expectedType != null) break
    }

    // 中文检索拿到的 title / original_title 可能都是中文（如日本电影《国宝》的英文检索词 Kokuho），
    // 此时用英文语言再查一遍，让英文标题参与相似度，避免明明搜到却判 0%。
    if (bestSearchScore() < 0.93 && query.any { it.code < 128 && it.isLetter() }) {
        for (type in types) {
            for (candidateQuery in queries) {
                val primary = organizeAttempt {
                    lookup.search(candidateQuery, year.takeIf { it.isNotBlank() }, type, "en-US")
                }.getOrDefault(emptyList())
                val hasExactYearMatch = primary.any { candidate ->
                    similarity(candidateQuery, candidate.title, candidate.originalTitle, year, candidate.year, expectedType, candidate.mediaType) >= 0.98
                }
                val relaxed = if (year.isNotBlank() && !hasExactYearMatch) {
                    organizeAttempt { lookup.search(candidateQuery, null, type, "en-US") }.getOrDefault(emptyList())
                } else emptyList()
                consider(primary + relaxed, candidateQuery, englishSearch = true)
                if (bestSearchScore() >= 0.93) break
            }
            if (bestSearchScore() >= 0.93 && expectedType != null) break
        }
    }

    // Details include translated and alternative names. Resolve a small, high-ranked candidate set so
    // aliases can improve the match without issuing a details request for every search result.
    val ranked = candidates.values.sortedByDescending { it.score }.take(10)
    if (ranked.isEmpty()) return null
    val resolved = ranked.map { candidate ->
        val details = organizeAttempt {
            lookup.details(candidate.id, candidate.mediaType)
        }.getOrNull()
        val detailsType = details?.mediaType?.ifBlank { candidate.mediaType }
        if (details == null || details.id != candidate.id || detailsType != candidate.mediaType) {
            candidate
        } else {
            val titles = listOf(
                candidate.title, candidate.originalTitle, candidate.englishTitle,
                details.title, details.originalTitle, details.englishTitle,
            ) + details.alternativeTitles
            val resultYear = details.year.ifBlank { candidate.year }
            val detailScore = scoreOrganizeCandidate(
                query = candidate.searchQuery,
                queryYear = year,
                resultYear = resultYear,
                requestedType = expectedType,
                resultType = details.mediaType.ifBlank { candidate.mediaType },
                titles = titles,
            )
            candidate.copy(
                title = details.title.ifBlank { candidate.title },
                englishTitle = details.englishTitle.ifBlank { candidate.englishTitle },
                score = penalizeMissingTargetSeasons(
                    detailScore,
                    targetSeasons,
                    details.seasons.map { it.number }.toSet(),
                ),
                collectionName = if (withCollection) details.collectionName else "",
                genreIds = details.genreIds.ifBlank { candidate.genreIds },
                originalLanguage = details.originalLanguage.ifBlank { candidate.originalLanguage },
                originCountries = details.originCountries.ifBlank { candidate.originCountries },
                productionCountries = details.productionCountries,
                seasonCounts = details.seasons.associate { it.number to it.episodeCount },
                seasonDates = details.seasons.associate { it.number to it.airDate },
                year = resultYear,
                detailsAvailable = true,
                // Only the full original query counts as exact: subset search queries
                // drop digits/other-language parts (e.g. 「进击的巨人2」→「进击的巨人」),
                // so a subset exact hit must not auto-select a sequel onto the first work.
                exactTitleMatch = hasExactOrganizeTitleMatch(query, titles),
            )
        }
    }
    val ordered = resolved.sortedByDescending { it.score }
    val best = ordered.firstOrNull() ?: return null
    val reason = organizeMatchConfirmationReason(
        expectedType = expectedType,
        score = best.score,
        exactTitleMatch = best.exactTitleMatch,
        queryYear = year,
        resultYear = best.year,
        secondScore = ordered.getOrNull(1)?.score,
        detailsAvailable = best.detailsAvailable,
    )
    return best.copy(
        autoSelectable = reason == null,
        confirmationReason = reason.orEmpty(),
    ).takeIf { it.score >= 0.55 }
}

internal fun buildSearchQueries(query: String): List<String> {
    val clean = query.replace(Regex("[._]+"), " ").replace(Regex("\\s+"), " ").trim()
    val noTechnical = clean.replace(
        Regex("(?i)\\b(2160p|1080p|720p|480p|4k|uhd|hdr10?|web[- ]?dl|webrip|bluray|h\\.?265|h\\.?264|x265|x264|hevc|aac|ac3|dts)\\b.*$"),
        "",
    ).trim()
    val chinese = noTechnical.filter { it.code in 0x3400..0x9fff || it.code in 0x3040..0x30ff }
    val english = noTechnical.split(Regex("[^A-Za-z0-9]+"))
        .filter { it.any(Char::isLetter) && it.all { ch -> ch.code < 128 } }.joinToString(" ")
    return listOf(query.trim(), clean, noTechnical, chinese, english)
        .filter(String::isNotBlank).distinct()
}

internal fun similarity(
    query: String,
    title: String,
    original: String,
    queryYear: String,
    resultYear: String,
    requestedType: String? = null,
    resultType: String? = null,
): Double {
    val q = normalize(query)
    if (q.isEmpty()) return 0.0
    var best = 0.0
    listOf(title, original).map(::normalize).filter { it.isNotEmpty() }.forEach { t ->
        val base = when {
            t == q -> 1.0
            t.contains(q) || q.contains(t) -> 0.86
            else -> bigramJaccard(q, t)
        }
        val penalty = if (queryYear.isBlank() || resultYear.isBlank() || queryYear == resultYear) 0.0 else 0.18
        val typePenalty = if (requestedType != null && resultType != null && requestedType != resultType) 0.45 else 0.0
        val candidateType = base - penalty - typePenalty
        best = max(best, candidateType.coerceIn(0.0, 1.0))
    }
    return best
}

internal fun normalize(text: String): String =
    text.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、：；「」『』（）《》【】·]"), "")

private fun bigramJaccard(a: String, b: String): Double {
    if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
    val sa = a.windowed(2).toSet()
    val sb = b.windowed(2).toSet()
    if (sa.isEmpty() || sb.isEmpty()) return 0.0
    return sa.intersect(sb).size.toDouble() / sa.union(sb).size
}

private fun sanitize(name: String): String =
    com.cloud123.app.core.sanitizeMediaName(name)
