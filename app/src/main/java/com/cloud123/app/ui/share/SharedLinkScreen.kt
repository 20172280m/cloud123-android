package com.cloud123.app.ui.share

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.FastlinkImportResult
import com.cloud123.app.data.FastlinkImportStatus
import com.cloud123.app.data.FastlinkShareSelection
import com.cloud123.app.data.ParsedFastlink
import com.cloud123.app.data.IncrementalShareExpiredException
import com.cloud123.app.data.SavedShareLink
import com.cloud123.app.data.SavedShareSyncStatus
import com.cloud123.app.data.SavedTransferItem
import com.cloud123.app.data.SharedLinkInfo
import com.cloud123.app.data.canonicalShareUrl
import com.cloud123.app.data.detectSharedLinkProvider
import com.cloud123.app.data.normalizeShareKeyForProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.supportsIncrementalShareSave
import com.cloud123.app.data.guangya.GuangyaFastTransferEntry
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.components.TopBarProviderSwitcher
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import com.cloud123.app.ui.components.CloudSearch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.PanFile
import com.cloud123.app.data.SharedLinkFile
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.parseFastlinkInput
import com.cloud123.app.data.community.CommunityDeadLinkApi
import com.cloud123.app.data.community.CommunityDeadLinkContext
import com.cloud123.app.data.community.DeadLinkErrorType
import com.cloud123.app.data.community.classifyDeadLinkError
import com.cloud123.app.data.community.shareKeyHash
import com.cloud123.app.data.community.shouldReportDeadLinkFromDirectory
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

private data class SelectedSharedFile(
    val file: SharedLinkFile,
    /** 分享根目录下的相对路径；搜索结果缺少路径信息时保守使用文件名。 */
    val relativePath: String,
)

/**
 * 他人分享转存：粘贴/识别 123 分享链接 → 浏览分享目录 → 勾选内容 → 转存到我的云盘根目录。
 * 目录与转存参数对齐鸿蒙 SharedLinkPage / SharedLinkRepository。
 */
@Composable
fun SharedLinkScreen(
    onClose: () -> Unit,
    initialLink: String? = null,
    onBeforeProviderSwitch: (CloudProvider) -> Unit = {},
    onSwitchProviderWithLink: (CloudProvider, String) -> Unit = { _, _ -> },
) {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val accountNamespace = com.cloud123.app.core.AccountStorage.namespace
    val savedShareStore = remember(activeProvider, accountNamespace) { AppGraph.savedShareLinksFor(accountNamespace) }
    val allSavedLinks by savedShareStore.items.collectAsStateWithLifecycle()
    val providerSavedLinks = remember(allSavedLinks, activeProvider) {
        if (activeProvider.supportsIncrementalShareSave()) {
            allSavedLinks.filter { it.provider == activeProvider }
        } else {
            emptyList()
        }
    }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var lastProvider by remember { mutableStateOf(activeProvider) }
    var input by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf<SharedLinkRef?>(null) }
    var communityTid by remember { mutableStateOf<String?>(null) }
    var communityReplacedLinkHashes by remember { mutableStateOf<Set<String>>(emptySet()) }
    var info by remember { mutableStateOf<com.cloud123.app.data.SharedLinkInfo?>(null) }
    var pwdRequired by remember { mutableStateOf(false) }
    var pwdInput by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<SharedLinkFile>>(emptyList()) }
    val crumbs = remember { mutableStateListOf<Pair<String, String>>("0" to "分享根目录") }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var mismatchProvider by remember { mutableStateOf<CloudProvider?>(null) }
    var toast by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchNext by remember { mutableStateOf("-1") }
    var browseSnapshot by remember { mutableStateOf<List<SharedLinkFile>>(emptyList()) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerLoading by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf("") }
    var pickerFolders by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var saveTarget by remember { mutableStateOf("0") }
    val pickerCrumbs = remember { mutableStateListOf<Pair<String, String>>(Pair("0", "全部文件")) }
    // id 作为稳定键，目录切换和搜索结果变化都不清除已勾选项。
    val selected = remember { mutableStateMapOf<String, SelectedSharedFile>() }
    var saveOutcomeUnknown by remember { mutableStateOf(false) }
    var confirmClearSavePending by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var generatedLink by remember { mutableStateOf("") }
    var generatedJson by remember { mutableStateOf("") }
    var generatedIsGuangyaJson by remember { mutableStateOf(false) }
    var generatedFileCount by remember { mutableStateOf(0) }
    var generatedMissingEtag by remember { mutableStateOf(0) }
    var generatedUnavailableItems by remember { mutableStateOf<List<String>>(emptyList()) }
    var importInput by remember { mutableStateOf("") }
    var parsedImport by remember { mutableStateOf<ParsedFastlink?>(null) }
    var importResult by remember { mutableStateOf<FastlinkImportResult?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf("") }
    var importTargetFolderId by remember { mutableStateOf("0") }
    var pickerForImport by remember { mutableStateOf(false) }
    var rememberSavedLink by remember { mutableStateOf(true) }
    var incrementalSaveMode by remember { mutableStateOf(false) }
    var syncingMatched by remember { mutableStateOf(false) }
    var guangyaFastInput by remember { mutableStateOf("") }
    var requestVersion by remember { mutableStateOf(0) }
    var pickerVersion by remember { mutableStateOf(0) }
    fun reportDeadIfDefinitive(target: SharedLinkRef, problem: Throwable) {
        if (activeProvider != CloudProvider.CLOUD123) return
        val tid = communityTid ?: return
        val errorType = classifyDeadLinkError(problem.message, (problem as? ApiException)?.code ?: 0) ?: return
        scope.launch { CommunityDeadLinkApi.reportDead(tid, target.shareKey, errorType) }
    }

    fun load(target: SharedLinkRef, parentId: String) {
        val version = ++requestVersion
        files = emptyList()
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.sharedLinks.listAll(target, parentId) }
                .onSuccess {
                    if (version == requestVersion) {
                        files = it
                        // 社区帖子的分享能打开但根目录是空的，资源等于没了，按失效上报。
                        if (activeProvider == CloudProvider.CLOUD123 && it.isEmpty() && shouldReportDeadLinkFromDirectory(parentId.toLongOrNull() ?: -1L)) {
                            communityTid?.let { tid ->
                                scope.launch {
                                    CommunityDeadLinkApi.reportDead(tid, target.shareKey, DeadLinkErrorType.DELETED)
                                }
                            }
                        }
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version != requestVersion) return@onFailure
                    if (info?.hasPwd == true && target.sharePwd.isNotEmpty() &&
                        (it.message.orEmpty().contains("提取码") || it.message.orEmpty().contains("密码"))) {
                        ref = target.copy(sharePwd = "")
                        pwdRequired = true
                        toast = it.message ?: "提取码错误"
                    } else {
                        if (activeProvider == CloudProvider.CLOUD123 && shouldReportDeadLinkFromDirectory(parentId.toLongOrNull() ?: -1L)) {
                            reportDeadIfDefinitive(target, it)
                        }
                        error = it.message ?: "打开分享失败"
                    }
                }
            if (version == requestVersion) loading = false
        }
    }

    fun openLink(text: String, provider: CloudProvider = AppGraph.provider.current) {
        mismatchProvider = null
        val detected = detectSharedLinkProvider(text)
        if (detected != null && detected != provider) {
            mismatchProvider = detected
            error = "识别为${detected.displayName}分享链接，当前已选择${provider.displayName}"
            return
        }
        val parsed = parseSharedLinkForProvider(text, provider)
        if (parsed == null) {
            error = when (provider) {
                CloudProvider.GUANGYA -> "未识别到光鸭分享链接（请粘贴 guangyapan.com/s/...）"
                CloudProvider.PAN115 -> "未识别到 115 分享链接（请粘贴 115cdn.com/s/... 或 115.com/s/...）"
                CloudProvider.BAIDU -> "未识别到百度网盘分享链接（请粘贴 pan.baidu.com/s/...）"
                CloudProvider.PIKPAK -> "未识别到 PikPak 分享链接（请粘贴 mypikpak.com/s/...）"
                CloudProvider.QUARK -> "未识别到夸克网盘分享链接（请粘贴 pan.quark.cn/s/...）"
                CloudProvider.CLOUD123 -> "未识别到 123 分享链接"
            }
            return
        }
        val currentHash = if (provider == CloudProvider.CLOUD123) runCatching { shareKeyHash(parsed.shareKey) }.getOrNull() else null
        val transferContext = if (currentHash != null) {
            CommunityDeadLinkContext.consume(currentHash)
        } else {
            // Always clear any stale hand-off even when hash validation fails or provider differs.
            CommunityDeadLinkContext.consume("")
            null
        }
        communityTid = transferContext?.tid
        communityReplacedLinkHashes = transferContext?.replacedLinkHashes.orEmpty()
        val version = ++requestVersion
        searchMode = false; searchQuery = ""; searchNext = "-1"
        files = emptyList()
        ref = parsed
        info = null
        pwdRequired = false
        pwdInput = ""
        selected.clear()
        saveOutcomeUnknown = AppGraph.sharedLinks.isSavePending(parsed.shareKey)
        confirmClearSavePending = false
        crumbs.clear()
        crumbs.add(Pair("0", "分享根目录"))
        loading = true
        scope.launch {
            runCatching { AppGraph.sharedLinks.info(parsed) }
                .onSuccess { loaded ->
                    if (version != requestVersion) return@onSuccess
                    info = loaded
                    when {
                        loaded.expired -> {
                            if (provider == CloudProvider.CLOUD123) {
                                communityTid?.let { tid ->
                                    scope.launch { CommunityDeadLinkApi.reportDead(tid, parsed.shareKey, DeadLinkErrorType.EXPIRED) }
                                }
                            }
                            error = "分享已过期"
                            loading = false
                        }
                        loaded.hasPwd && parsed.sharePwd.isEmpty() -> {
                            pwdRequired = true
                            loading = false
                        }
                        else -> load(parsed, "0")
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version != requestVersion) return@onFailure
                    reportDeadIfDefinitive(parsed, it)
                    error = it.message ?: "分享不存在或已失效"
                    loading = false
                }
        }
    }

    LaunchedEffect(activeProvider) {
        if (lastProvider != activeProvider) {
            lastProvider = activeProvider
            requestVersion++
            pickerVersion++
            ref = null
            communityTid = null
            communityReplacedLinkHashes = emptySet()
            info = null
            files = emptyList()
            selected.clear()
            pwdRequired = false
            pwdInput = ""
            error = ""
            mismatchProvider = null
            searchMode = false
            searchQuery = ""
            pickerOpen = false
            pickerLoading = false
            pickerError = ""
            pickerForImport = false
            rememberSavedLink = true
            incrementalSaveMode = false
            syncingMatched = false
            pickerFolders = emptyList()
            saveTarget = "0"
            importTargetFolderId = "0"
            confirmClearSavePending = false
            pickerCrumbs.clear()
            pickerCrumbs.add("0" to "全部文件")
            generatedLink = ""
            generatedJson = ""
            generatedUnavailableItems = emptyList()
            importResult = null
            parsedImport = null
            importProgress = ""
            saveOutcomeUnknown = false
            crumbs.clear()
            crumbs.add(Pair("0", "分享根目录"))
        }
    }

    LaunchedEffect(initialLink) {
        val link = initialLink?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        input = link
        val detected = detectSharedLinkProvider(link)
        if (detected != null && detected != activeProvider && AppGraph.verifiedNamespace(detected) != null) {
            onSwitchProviderWithLink(detected, link)
        } else {
            openLink(link, activeProvider)
        }
    }

    fun enterSearch(query: String) {
        val target = ref ?: return
        if (query.isBlank()) return
        val version = ++requestVersion
        if (!searchMode) browseSnapshot = files
        searchMode = true
        searchQuery = query
        searchNext = "-1"
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.sharedLinks.searchAll(target, query) }
                .onSuccess {
                    if (version != requestVersion) return@onSuccess
                    files = it
                    searchNext = "-1"
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version == requestVersion) error = it.message ?: "搜索失败"
                }
            if (version == requestVersion) loading = false
        }
    }

    fun exitSearch() {
        searchMode = false
        searchQuery = ""
        searchNext = "-1"
        val target = ref
        if (target != null) {
            // 取消搜索后按当前面包屑重新拉目录，避免沿用搜索前的旧快照（含返回时的并发响应）。
            load(target, crumbs.lastOrNull()?.first ?: "0")
        } else {
            files = browseSnapshot
        }
    }

    fun loadPicker(parentId: String) {
        val version = ++pickerVersion
        pickerFolders = emptyList()
        pickerError = ""
        pickerLoading = true
        scope.launch {
            runCatching { AppGraph.files.listAll(parentId).filter { it.isFolder } }
                .onSuccess { if (version == pickerVersion) pickerFolders = it }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (version == pickerVersion) pickerError = it.message ?: "加载目录失败"
                }
            if (version == pickerVersion) pickerLoading = false
        }
    }

    fun buildSavedShareRecord(
        target: SharedLinkRef,
        picked: List<SharedLinkFile>,
        destinationId: String,
        destinationLabel: String,
        addedCount: Int,
        skippedCount: Int,
        message: String,
    ): SavedShareLink {
        val currentSourceDirId = if (searchMode) "0" else (crumbs.lastOrNull()?.first ?: "0")
        val sourcePathIds = if (searchMode) emptyList() else crumbs.drop(1).map { it.first }
        val sourcePathLabel = if (searchMode) {
            "分享根目录"
        } else {
            crumbs.joinToString(" / ") { it.second }.ifBlank { "分享根目录" }
        }
        val strictFolderSubset = !searchMode &&
            picked.isNotEmpty() &&
            picked.all { it.isFolder } &&
            files.isNotEmpty() &&
            picked.size < files.size
        val trackedNames = if (strictFolderSubset) picked.map { it.name }.distinct() else emptyList()
        val shareTitle = info?.shareName?.takeIf { it.isNotBlank() }
            ?: picked.singleOrNull()?.name?.takeIf { it.isNotBlank() }
            ?: "${activeProvider.displayName}分享"
        val now = System.currentTimeMillis()
        return SavedShareLink(
            id = "",
            provider = activeProvider,
            shareKey = normalizeShareKeyForProvider(activeProvider, target.shareKey),
            sharePwd = target.sharePwd.trim(),
            shareUrl = canonicalShareUrl(activeProvider, target.shareKey),
            title = shareTitle,
            sharerName = info?.sharerName.orEmpty(),
            expiration = info?.expiration.orEmpty(),
            sourceDirId = currentSourceDirId,
            sourcePathIds = sourcePathIds,
            sourcePathLabel = sourcePathLabel,
            trackedItemNames = trackedNames,
            targetFolderId = destinationId,
            targetFolderLabel = destinationLabel.ifBlank { "全部文件" },
            createdAt = now,
            lastSyncAt = now,
            lastAddedCount = addedCount,
            lastSkippedCount = skippedCount,
            lastStatus = SavedShareSyncStatus.OK,
            lastMessage = message,
        )
    }

    fun recordTransferredBatch(
        sourceLinkId: String,
        sourceTitle: String,
        destinationId: String,
        destinationLabel: String,
        items: List<SharedLinkFile>,
    ) {
        if (!activeProvider.supportsIncrementalShareSave() || items.isEmpty()) return
        val now = System.currentTimeMillis()
        savedShareStore.recordTransferred(
            items.map { item ->
                SavedTransferItem(
                    id = "",
                    provider = activeProvider,
                    name = item.name,
                    isFolder = item.isFolder,
                    size = item.size,
                    savedAt = now,
                    targetFolderId = destinationId,
                    targetFolderLabel = destinationLabel.ifBlank { "全部文件" },
                    sourceLinkId = sourceLinkId,
                    sourceTitle = sourceTitle,
                    etag = item.etag,
                )
            },
        )
    }

    fun syncMatchedSavedLink(record: SavedShareLink) {
        if (syncingMatched || saving) return
        syncingMatched = true
        val saveAccount = com.cloud123.app.core.AccountStorage.namespace
        scope.launch {
            runCatching {
                AppGraph.incrementalShareSync.sync(record, saveAccount) { p ->
                    toast = p.stage
                }
            }.onSuccess { result ->
                AppGraph.incrementalShareSync.updateCache.putPlan(result.plan)
                if (!result.hasFailure) {
                    AppGraph.incrementalShareSync.updateCache.markAllSaved(record.id)
                }
                val now = System.currentTimeMillis()
                if (result.totalAcceptedCount > 0) {
                    result.plan.batches.forEach { batch ->
                        val destLabel = if (batch.relativeDirPath.isBlank()) {
                            record.targetFolderLabel
                        } else {
                            "${record.targetFolderLabel} / ${batch.relativeDirPath}"
                        }
                        recordTransferredBatch(record.id, record.title, batch.targetParentDirId, destLabel, batch.items)
                    }
                }
                savedShareStore.updateById(record.id) { existing ->
                    existing.copy(
                        title = result.plan.info.shareName.takeIf { it.isNotBlank() } ?: existing.title,
                        sharerName = result.plan.info.sharerName.takeIf { it.isNotBlank() } ?: existing.sharerName,
                        expiration = result.plan.info.expiration.takeIf { it.isNotBlank() } ?: existing.expiration,
                        lastSyncAt = now,
                        lastAddedCount = result.totalAcceptedCount,
                        lastSkippedCount = result.skippedCount,
                        lastStatus = if (result.hasFailure) SavedShareSyncStatus.ERROR else SavedShareSyncStatus.OK,
                        lastMessage = result.summaryMessage(),
                    )
                }
                toast = result.summaryMessage()
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                val isExp = err is IncrementalShareExpiredException
                savedShareStore.updateById(record.id) { existing ->
                    existing.copy(
                        lastSyncAt = System.currentTimeMillis(),
                        lastStatus = if (isExp) SavedShareSyncStatus.EXPIRED else SavedShareSyncStatus.ERROR,
                        lastMessage = err.message ?: "增量转存失败",
                    )
                }
                toast = "${record.title}：${err.message ?: "增量转存失败"}"
            }
            syncingMatched = false
        }
    }

    fun save(
        destinationId: String = saveTarget,
        destinationLabel: String = pickerCrumbs.joinToString(" / ") { it.second }.ifBlank { "全部文件" },
        incrementalOnly: Boolean = false,
        saveToTracking: Boolean = activeProvider.supportsIncrementalShareSave() && rememberSavedLink,
    ) {
        if (saving) return
        if (saveOutcomeUnknown) {
            toast = "上次转存结果尚未确认；请先检查目标目录，重新打开分享后再操作"
            return
        }
        val target = ref ?: return
        val snapshot = selected.values.toList()
        if (snapshot.isEmpty()) {
            toast = "请先选择要转存的内容"
            return
        }
        saving = true
        val saveAccount = com.cloud123.app.core.AccountStorage.namespace
        scope.launch {
            if (incrementalOnly && !searchMode && activeProvider.supportsIncrementalShareSave()) {
                runCatching {
                    val picked = AppGraph.sharedLinks.normalizeSelection(target, snapshot.map { it.file })
                    require(picked.isNotEmpty()) { "没有可转存的选中项" }
                    val currentSourceDirId = crumbs.lastOrNull()?.first ?: "0"
                    val adhocRecord = SavedShareLink(
                        id = "",
                        provider = activeProvider,
                        shareKey = normalizeShareKeyForProvider(activeProvider, target.shareKey),
                        sharePwd = target.sharePwd.trim(),
                        shareUrl = canonicalShareUrl(activeProvider, target.shareKey),
                        title = info?.shareName?.takeIf { it.isNotBlank() } ?: "${activeProvider.displayName}分享",
                        sourceDirId = currentSourceDirId,
                        sourcePathIds = crumbs.drop(1).map { it.first },
                        sourcePathLabel = crumbs.joinToString(" / ") { it.second }.ifBlank { "分享根目录" },
                        trackedItemNames = picked.map { it.name }.distinct(),
                        targetFolderId = destinationId,
                        targetFolderLabel = destinationLabel.ifBlank { "全部文件" },
                    )
                    val result = AppGraph.incrementalShareSync.sync(adhocRecord, saveAccount) { p ->
                        toast = p.stage
                    }
                    picked to result
                }.onSuccess { (picked, result) ->
                    toast = result.summaryMessage()
                    selected.clear()
                    saveOutcomeUnknown = false
                    val savedRecord = if (saveToTracking) {
                        savedShareStore.upsert(
                            buildSavedShareRecord(
                                target = target,
                                picked = picked,
                                destinationId = destinationId,
                                destinationLabel = destinationLabel,
                                addedCount = result.totalAcceptedCount,
                                skippedCount = result.skippedCount,
                                message = result.summaryMessage(),
                            ),
                        )
                    } else null
                    if (result.totalAcceptedCount > 0) {
                        result.plan.batches.forEach { batch ->
                            val destLabel = if (batch.relativeDirPath.isBlank()) {
                                destinationLabel
                            } else {
                                "$destinationLabel / ${batch.relativeDirPath}"
                            }
                            recordTransferredBatch(
                                sourceLinkId = savedRecord?.id.orEmpty(),
                                sourceTitle = savedRecord?.title ?: info?.shareName.orEmpty(),
                                destinationId = batch.targetParentDirId,
                                destinationLabel = destLabel,
                                items = batch.items,
                            )
                        }
                    }
                }.onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    toast = "增量转存失败：${err.message ?: "请稍后重试"}"
                }
                saving = false
                return@launch
            }
            var requestAccepted = false
            runCatching {
                val picked = AppGraph.sharedLinks.normalizeSelection(target, snapshot.map { it.file })
                require(picked.isNotEmpty()) { "没有可转存的选中项" }
                val taskId = AppGraph.sharedLinks.save(target, picked, destinationId, saveAccount)
                requestAccepted = true
                val baiduAsync = activeProvider == CloudProvider.BAIDU && taskId.isNotBlank()
                if (!baiduAsync) {
                    AppGraph.sharedLinks.awaitSave(taskId)
                }
                AppGraph.sharedLinks.clearSavePending(target.shareKey, saveAccount)
                picked to baiduAsync
            }.onSuccess { (picked, baiduAsync) ->
                toast = when {
                    baiduAsync && saveToTracking -> "百度已提交后台转存（${picked.size} 项）并加入已存链接"
                    baiduAsync -> "百度已提交后台转存（${picked.size} 项），请稍后刷新目标目录"
                    saveToTracking && activeProvider.supportsIncrementalShareSave() ->
                        "已转存 ${picked.size} 项并加入已存链接"
                    else -> "已转存 ${picked.size} 项到我的云盘"
                }
                selected.clear()
                saveOutcomeUnknown = false
                val savedRecord = if (saveToTracking && activeProvider.supportsIncrementalShareSave()) {
                    savedShareStore.upsert(
                        buildSavedShareRecord(
                            target = target,
                            picked = picked,
                            destinationId = destinationId,
                            destinationLabel = destinationLabel,
                            addedCount = picked.size,
                            skippedCount = 0,
                            message = if (baiduAsync) "已提交 ${picked.size} 项后台转存" else "已转存 ${picked.size} 项",
                        ),
                    )
                } else null
                recordTransferredBatch(
                    sourceLinkId = savedRecord?.id.orEmpty(),
                    sourceTitle = savedRecord?.title ?: info?.shareName.orEmpty(),
                    destinationId = destinationId,
                    destinationLabel = destinationLabel,
                    items = picked,
                )
                if (activeProvider == CloudProvider.CLOUD123) {
                    communityTid?.let { tid ->
                        scope.launch {
                            CommunityDeadLinkApi.reportAlive(tid, target.shareKey)
                            communityReplacedLinkHashes.forEach { oldHash ->
                                CommunityDeadLinkApi.reportAliveHash(tid, oldHash)
                            }
                        }
                    }
                }
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (requestAccepted || error is com.cloud123.app.data.SaveResultPending) {
                    saveOutcomeUnknown = true
                    toast = "${error.message ?: "转存结果不明"}；请核对云盘后再决定下一步"
                } else {
                    toast = "转存失败：${error.message ?: "请稍后重试"}"
                }
            }
            saving = false
        }
    }

    fun generateFastlink() {
        if (generating || saving) return
        if (activeProvider != CloudProvider.CLOUD123 && activeProvider != CloudProvider.GUANGYA) {
            toast = "${activeProvider.displayName}不支持 123/光鸭秒传生成"
            return
        }
        val target = ref ?: return
        if (selected.isEmpty() && searchMode) {
            toast = "搜索模式下请先勾选要生成秒传的文件"
            return
        }
        val snapshot = if (selected.isNotEmpty()) {
            selected.values.toList()
        } else {
            val base = crumbs.drop(1).map { it.second }
            files.map { file ->
                SelectedSharedFile(file, (base + file.name).joinToString("/"))
            }
        }
        if (snapshot.isEmpty()) {
            toast = "当前目录没有可生成的分享内容"
            return
        }
        val isGuangyaMode = activeProvider == CloudProvider.GUANGYA
        generating = true
        generatedLink = ""
        generatedJson = ""
        generatedIsGuangyaJson = isGuangyaMode
        generatedUnavailableItems = emptyList()
        scope.launch {
            runCatching {
                val normalized = if (selected.isEmpty()) snapshot.map { it.file }.distinctBy { it.id }
                    else AppGraph.sharedLinks.normalizeSelection(target, snapshot.map { it.file })
                val normalizedIds = normalized.mapTo(mutableSetOf()) { it.id }
                val picks = snapshot.filter { it.file.id in normalizedIds }
                val collection = AppGraph.fastlinkImporter.collectShareRecords(
                    sharedLinks = AppGraph.sharedLinks,
                    ref = target,
                    selected = picks.map { FastlinkShareSelection(it.file, it.relativePath) },
                    allowGcid40 = isGuangyaMode,
                ) { scanned, name ->
                    toast = "正在读取分享校验信息 $scanned 项：$name"
                }
                val generated = when {
                    collection.files.isEmpty() -> null
                    isGuangyaMode -> {
                        val gyEntries = collection.files.map { entry ->
                            val isGcid40 = entry.gcid.length == 40 || entry.etag.length == 40
                            GuangyaFastTransferEntry(
                                path = entry.path,
                                size = entry.size,
                                md5 = if (!isGcid40 && entry.etag.length == 32) entry.etag else "",
                                gcid = entry.gcid.ifBlank { if (isGcid40) entry.etag.uppercase() else "" },
                                cid = entry.cid,
                            )
                        }
                        val gyJson = AppGraph.guangyaFastTransfer.buildExportJson(gyEntries)
                        com.cloud123.app.data.FastlinkGeneratedData(
                            link = gyJson,
                            json = gyJson,
                            fileCount = gyEntries.size,
                        )
                    }
                    else -> AppGraph.fastlink.generateFromEntries(
                        name = info?.shareName.orEmpty().ifBlank { "分享秒传" },
                        entries = collection.files,
                    )
                }
                generated to collection
            }.onSuccess { (generated, collection) ->
                generatedLink = generated?.link.orEmpty()
                generatedJson = generated?.json.orEmpty()
                generatedFileCount = collection.files.size
                generatedMissingEtag = collection.missingEtag
                generatedUnavailableItems = collection.unusablePaths.ifEmpty {
                    if (generated == null) listOf("未找到可导出的文件；所选目录可能为空或缺少哈希") else emptyList()
                }
                toast = if (generated == null) "没有可靠哈希/大小，无法生成秒传；请查看未导出文件清单"
                    else if (collection.missingEtag > 0) "秒传已生成；${collection.missingEtag} 个文件缺少可靠校验值"
                    else "秒传已生成（${collection.files.size} 个文件）"
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                toast = "生成秒传失败：${error.message ?: "请稍后重试"}"
            }
            generating = false
        }
    }

    fun startImport() {
        if (importing) return
        if (activeProvider != CloudProvider.CLOUD123 && activeProvider != CloudProvider.GUANGYA) {
            toast = "${activeProvider.displayName}不支持 123/光鸭秒传导入"
            return
        }
        if (importResult != null) {
            toast = "本次内容已有操作结果；请只重试明确失败项，或核对云端后清空重开"
            return
        }
        val isGuangya = AppGraph.provider.current == com.cloud123.app.core.CloudProvider.GUANGYA
        val parsed = try {
            if (isGuangya) {
                val gy = AppGraph.guangyaFastTransfer.parseFastTransferEntries(importInput)
                if (gy.isNotEmpty()) {
                    com.cloud123.app.data.ParsedFastlink(
                        files = gy.map {
                            com.cloud123.app.data.FastlinkEntry(
                                path = it.path,
                                etag = it.md5.ifBlank { it.gcid },
                                size = it.size,
                            )
                        },
                    )
                } else parseFastlinkInput(importInput)
            } else parseFastlinkInput(importInput)
        } catch (error: Exception) {
            toast = error.message ?: "秒传内容解析失败"
            return
        }
        if (parsed.files.isEmpty()) {
            toast = "没有可导入的有效秒传条目（无效 ${parsed.invalid} 项）"
            return
        }
        parsedImport = parsed
        importProgress = "解析成功：${parsed.files.size} 个有效条目，${parsed.invalid} 个无效条目已跳过；重名不覆盖。"
        pickerForImport = true
        pickerOpen = true
        pickerCrumbs.clear(); pickerCrumbs.add("0" to "全部文件")
        loadPicker("0")
    }

    fun runImport(targetFolderId: String, retry: Boolean = false) {
        if (importing) return
        val parsed = parsedImport
        val previous = importResult
        if (!retry && parsed == null) {
            toast = "请先解析秒传内容"
            return
        }
        if (retry && previous?.retryableCount == 0) {
            toast = "没有可安全重试的明确失败项"
            return
        }
        importTargetFolderId = targetFolderId
        importing = true
        importProgress = if (retry) "正在只重试明确失败项…" else "正在导入…"
        scope.launch {
            runCatching {
                val progress: (Int, Int, String) -> Unit = { done, total, name ->
                    importProgress = "正在秒传 $done/$total：$name"
                }
                if (retry) {
                    AppGraph.fastlinkImporter.retryFailed(previous!!, importTargetFolderId, progress)
                } else {
                    AppGraph.fastlinkImporter.importParsed(parsed!!, importTargetFolderId, progress)
                }
            }.onSuccess { report ->
                importResult = report
                importProgress = "完成：成功 ${report.succeeded}，未命中 ${report.misses}，失败 ${report.failures}，结果不明 ${report.unknown}"
                toast = importProgress
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                importProgress = "导入未完成：${error.message ?: "请检查目标目录"}"
                toast = importProgress
            }
            importing = false
        }
    }

    fun resetImport() {
        if (importing) return
        importInput = ""
        parsedImport = null
        importResult = null
        importProgress = ""
        importTargetFolderId = "0"
    }

    BackHandler {
        if (searchMode) {
            exitSearch()
        } else if (crumbs.size > 1) {
            crumbs.removeAt(crumbs.lastIndex)
            ref?.let { load(it, crumbs.last().first) }
        } else {
            onClose()
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        val matchedSavedLink = remember(ref, providerSavedLinks, activeProvider) {
            val activeRef = ref ?: return@remember null
            if (!activeProvider.supportsIncrementalShareSave()) return@remember null
            val normKey = normalizeShareKeyForProvider(activeProvider, activeRef.shareKey)
            providerSavedLinks.firstOrNull { it.normalizedShareKey == normKey }
        }
        SharedLinkContent(
            activeProvider = activeProvider,
            input = input,
            hasLink = ref != null,
            crumbs = crumbs,
            files = files,
            selected = selected.keys.toList(),
            info = info,
            searchMode = searchMode,
            searchQuery = searchQuery,
            pwdRequired = pwdRequired,
            pwdInput = pwdInput,
            saving = saving,
            loading = loading,
            error = error,
            mismatchProvider = mismatchProvider,
            saveOutcomeUnknown = saveOutcomeUnknown,
            generating = generating,
            importInput = importInput,
            importBusy = importing,
            importProgress = importProgress,
            importResult = importResult,
            guangyaFastInput = guangyaFastInput,
            matchedSavedLink = matchedSavedLink,
            syncingMatched = syncingMatched,
            onSyncMatchedSavedLink = { record -> syncMatchedSavedLink(record) },
            onGuangyaFastInput = { guangyaFastInput = it },
            onShowToast = { toast = it },
            onSwitchMismatchProvider = { target ->
                onSwitchProviderWithLink(target, input)
            },
            onBeforeProviderSwitch = onBeforeProviderSwitch,
            onClose = onClose,
            onRefresh = {
                if (searchMode && searchQuery.isNotBlank()) {
                    enterSearch(searchQuery)
                } else {
                    ref?.let { load(it, crumbs.last().first) }
                }
            },
            onInput = {
                input = it
                if (mismatchProvider != null) mismatchProvider = null
            },
            onPaste = {
                val text = clipboard.getText()?.text.orEmpty()
                input = text
                if (text.isNotEmpty()) openLink(text)
            },
            onOpen = { openLink(input) },
            onCrumb = jump@{ index ->
                val crumb = crumbs.getOrNull(index) ?: return@jump
                while (crumbs.size > index + 1) crumbs.removeAt(crumbs.lastIndex)
                ref?.let { load(it, crumb.first) }
            },
            onSearchQuery = { searchQuery = it },
            onSearch = ::enterSearch,
            onExitSearch = { searchQuery = ""; exitSearch() },
            onPassword = { pwdInput = it },
            onUnlock = unlock@{
                val base = ref ?: return@unlock
                if (pwdInput.isBlank()) {
                    toast = "请输入提取码"
                    return@unlock
                }
                val next = base.copy(sharePwd = pwdInput.trim())
                ref = next
                pwdRequired = false
                load(next, "0")
            },
            onCheck = { file ->
                if (selected.containsKey(file.id)) {
                    selected.remove(file.id)
                } else if (!com.cloud123.app.data.sharedSaveSelectionFits(selected.size, 1)) {
                    toast = "单次最多勾选 ${com.cloud123.app.data.MAX_SHARED_SAVE_ITEMS} 项，请先取消部分项目"
                } else {
                    val path = if (searchMode) file.name else (crumbs.drop(1).map { it.second } + file.name).joinToString("/")
                    selected[file.id] = SelectedSharedFile(file, path)
                }
            },
            onFolder = { file ->
                if (searchMode) {
                    searchMode = false; searchNext = "-1"; searchQuery = ""
                    // 搜索结果的父路径未知时从分享根目录开始，避免伪造当前位置。
                    crumbs.clear(); crumbs.add("0" to "分享根目录")
                }
                crumbs.add(Pair(file.id, file.name))
                ref?.let { load(it, file.id) }
            },
            onSelectAll = {
                val allVisibleSelected = files.isNotEmpty() && files.all { selected.containsKey(it.id) }
                if (allVisibleSelected) {
                    files.forEach { selected.remove(it.id) }
                } else {
                    val additional = files.count { it.id !in selected }
                    if (!com.cloud123.app.data.sharedSaveSelectionFits(selected.size, additional)) {
                        toast = "单次最多勾选 ${com.cloud123.app.data.MAX_SHARED_SAVE_ITEMS} 项，请先取消部分项目"
                    } else {
                        files.forEach { file ->
                            val path = if (searchMode) file.name else (crumbs.drop(1).map { it.second } + file.name).joinToString("/")
                            selected[file.id] = SelectedSharedFile(file, path)
                        }
                    }
                }
            },
            onSave = {
                if (saveOutcomeUnknown) {
                    toast = "上次转存结果不明；先检查目标目录，再解除保护"
                } else if (selected.isEmpty()) {
                    toast = "请先选择要转存的内容"
                } else {
                    pickerForImport = false
                    rememberSavedLink = true
                    incrementalSaveMode = matchedSavedLink != null && !searchMode
                    pickerOpen = true
                    pickerCrumbs.clear(); pickerCrumbs.add("0" to "全部文件")
                    loadPicker("0")
                }
            },
            onClearSavePending = { confirmClearSavePending = true },
            onGenerateFastlink = ::generateFastlink,
            onImportInput = { value ->
                importInput = value
                if (parsedImport != null || importResult != null) {
                    parsedImport = null
                    importResult = null
                    importProgress = "内容已修改，请重新解析"
                }
            },
            onImportPaste = {
                val text = clipboard.getText()?.text.orEmpty()
                if (text.isNotEmpty()) {
                    importInput = text
                    parsedImport = null
                    importResult = null
                    importProgress = "已粘贴；请解析后选择导入目录"
                }
            },
            onImport = ::startImport,
            onRetryImport = { runImport(importTargetFolderId, retry = true) },
            onResetImport = ::resetImport,
        )

        if (confirmClearSavePending) {
            OverlayDialog(
                show = true,
                title = "解除转存重复提交保护？",
                onDismissRequest = { confirmClearSavePending = false },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text("只有在检查目标目录并确认上次没有转存结果后，才解除此保护。否则再次提交可能产生重复文件。", color = MiuixTheme.colorScheme.onSurface)
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            modifier = Modifier.weight(1f), text = "保留保护",
                            onClick = { confirmClearSavePending = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                        )
                        TextButton(
                            modifier = Modifier.weight(1f), text = "确认后解除",
                            onClick = {
                                val shareKey = ref?.shareKey
                                if (shareKey == null) {
                                    toast = "当前分享已关闭，未解除保护"
                                } else {
                                    try {
                                        val cleared = AppGraph.sharedLinks.clearSavePending(shareKey)
                                        saveOutcomeUnknown = AppGraph.sharedLinks.isSavePending(shareKey)
                                        toast = when {
                                            !saveOutcomeUnknown && cleared -> "已解除保护；请再次确认目标目录后再提交"
                                            !saveOutcomeUnknown -> "待核对记录已不存在，保护已解除"
                                            else -> "未能解除保护，请稍后重试"
                                        }
                                    } catch (failure: Exception) {
                                        toast = failure.message ?: "解除保护失败，请重试"
                                    }
                                }
                                confirmClearSavePending = false
                            },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                        )
                    }
                }
            }
        }

        if (pickerOpen) {
            val isNormalSave = !pickerForImport
            AppSheet(onDismiss = { if (!saving) pickerOpen = false }, allowDismiss = !saving) {
                Text(
                    if (pickerForImport) "选择秒传导入位置" else "选择转存位置",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                if (pickerForImport) {
                    parsedImport?.let { parsed ->
                        Spacer(Modifier.height(Space.xs))
                        Text("${parsed.files.size} 个有效条目；${parsed.invalid} 个无效条目已跳过。重名不覆盖，秒传未命中不会补传。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        parsed.files.take(5).forEach { entry ->
                            Text("${entry.path} · ${formatSharedSize(entry.size)}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (parsed.files.size > 5) Text("还有 ${parsed.files.size - 5} 项…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                Spacer(Modifier.height(Space.sm))
                BreadcrumbBar(
                    items = pickerCrumbs.map { BreadcrumbItem(path = it.first.toString(), text = it.second) },
                    onItemClick = { index ->
                        val crumb = pickerCrumbs.getOrNull(index) ?: return@BreadcrumbBar
                        while (pickerCrumbs.size > index + 1) pickerCrumbs.removeAt(pickerCrumbs.lastIndex)
                        loadPicker(crumb.first)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.xs))
                if (pickerError.isNotEmpty()) {
                    Text(pickerError, color = MiuixTheme.colorScheme.error)
                    TextButton(
                        text = "重试",
                        onClick = { loadPicker(pickerCrumbs.last().first) },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
                if (pickerLoading) {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = MiuixTheme.colorScheme.primary,
                            ),
                        )
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(pickerFolders, key = { it.id }) { folder ->
                            ArrowPreference(
                                title = folder.name,
                                startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                                onClick = {
                                    pickerCrumbs.add(Pair(folder.id, folder.name))
                                    loadPicker(folder.id)
                                },
                            )
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
                if (isNormalSave && activeProvider.supportsIncrementalShareSave()) {
                    Spacer(Modifier.height(Space.xs))
                    if (!searchMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "仅增量转存（跳过目标已有文件）",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = incrementalSaveMode,
                                onCheckedChange = { incrementalSaveMode = it },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "记住链接用于后续增量转存",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = rememberSavedLink,
                            onCheckedChange = { rememberSavedLink = it },
                        )
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = {
                        val destination = pickerCrumbs.last().first
                        val destinationLabel = pickerCrumbs.joinToString(" / ") { it.second }.ifBlank { "全部文件" }
                        pickerOpen = false
                        if (pickerForImport) {
                            pickerForImport = false
                            runImport(destination)
                        } else {
                            saveTarget = destination
                            save(
                                destinationId = destination,
                                destinationLabel = destinationLabel,
                                incrementalOnly = incrementalSaveMode && !searchMode,
                                saveToTracking = activeProvider.supportsIncrementalShareSave() && rememberSavedLink,
                            )
                        }
                    },
                    enabled = !saving && !importing && !pickerLoading && pickerError.isEmpty(),
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        when {
                            importing -> "正在导入…"
                            pickerForImport -> "导入到这里"
                            saving -> "正在转存…"
                            incrementalSaveMode && !searchMode && activeProvider.supportsIncrementalShareSave() -> "增量转存到这里"
                            else -> "转存到这里"
                        },
                        fontSize = FontSize.body,
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }

        if (generatedLink.isNotEmpty() || generatedUnavailableItems.isNotEmpty()) {
            AppSheet(onDismiss = { generatedLink = ""; generatedJson = ""; generatedUnavailableItems = emptyList() }, scrollable = true) {
                Text(
                    when {
                        generatedLink.isNotEmpty() && generatedIsGuangyaJson -> "光鸭秒传 JSON 已生成"
                        generatedLink.isNotEmpty() -> "分享秒传已生成"
                        else -> "无法生成秒传"
                    },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Space.sm))
                Text("${generatedFileCount} 个文件可生成；${generatedMissingEtag} 个缺少可靠校验值/大小", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (generatedUnavailableItems.isNotEmpty()) {
                    Spacer(Modifier.height(Space.xs))
                    Text("未导出项目：", fontSize = FontSize.caption, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    generatedUnavailableItems.take(20).forEach { path ->
                        Text(path, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (generatedUnavailableItems.size > 20) Text("还有 ${generatedUnavailableItems.size - 20} 项未列出", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                if (generatedLink.isNotEmpty()) {
                    if (!generatedIsGuangyaJson) {
                        Spacer(Modifier.height(Space.xs))
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(generatedLink, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(Modifier.height(Space.sm))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        if (generatedIsGuangyaJson) {
                            Button(
                                onClick = {
                                    guangyaFastInput = generatedJson
                                    ref = null
                                    generatedLink = ""
                                    generatedJson = ""
                                    generatedUnavailableItems = emptyList()
                                    toast = "已填入光鸭秒传工具，请选择导入目录"
                                },
                                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) { Text("填入光鸭秒传", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary) }
                        } else {
                            Button(
                                onClick = {
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(generatedLink))
                                    toast = "已复制秒传链接"
                                },
                                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) { Text("复制链接", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary) }
                        }
                        Button(
                            onClick = {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(generatedJson))
                                toast = "已复制秒传 JSON"
                            },
                            modifier = Modifier.weight(1f).height(Control.buttonHeight),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) { Text("复制 JSON", fontSize = FontSize.body) }
                    }
                    Spacer(Modifier.height(Space.sm))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            generatedJson.take(4000) + if (generatedJson.length > 4000) "\n…（已截断，复制按钮复制完整 JSON）" else "",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.heightIn(max = 240.dp),
                        )
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            LaunchedEffect(toast) {
                kotlinx.coroutines.delay(2200)
                toast = ""
            }
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
        }
    }
}

@Composable
private fun SharedFileRow(
    file: SharedLinkFile,
    checked: Boolean,
    onCheck: () -> Unit,
    onOpen: (() -> Unit)?,
) {
    BasicComponent(
        title = file.name,
        summary = if (file.isFolder) null else formatSharedSize(file.size),
        startAction = {
            Icon(
                imageVector = if (file.isFolder) MiuixSymbols.folder else MiuixSymbols.file,
                contentDescription = null,
                modifier = Modifier.padding(horizontal = Space.sm),
                tint = if (file.isFolder) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        },
        endActions = { SelectionCheck(checked, onClick = onCheck) },
        onClick = { onOpen?.invoke() ?: onCheck() },
    )
}

private fun formatSharedSize(size: Long): String {
    if (size <= 0) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = size.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${size}B" else String.format(java.util.Locale.US, "%.1f%s", value, units[index])
}

@Composable
internal fun SharedLinkContent(
    activeProvider: CloudProvider = CloudProvider.CLOUD123,
    input: String,
    hasLink: Boolean,
    crumbs: List<Pair<String, String>>,
    files: List<SharedLinkFile>,
    selected: List<String>,
    info: SharedLinkInfo?,
    searchMode: Boolean,
    searchQuery: String,
    pwdRequired: Boolean,
    pwdInput: String,
    saving: Boolean,
    loading: Boolean,
    error: String,
    mismatchProvider: CloudProvider? = null,
    saveOutcomeUnknown: Boolean,
    generating: Boolean,
    importInput: String,
    importBusy: Boolean,
    importProgress: String,
    importResult: FastlinkImportResult?,
    guangyaFastInput: String = "",
    matchedSavedLink: SavedShareLink? = null,
    syncingMatched: Boolean = false,
    onSyncMatchedSavedLink: (SavedShareLink) -> Unit = {},
    onGuangyaFastInput: (String) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onSwitchMismatchProvider: (CloudProvider) -> Unit = {},
    onBeforeProviderSwitch: (CloudProvider) -> Unit = {},
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onInput: (String) -> Unit,
    onPaste: () -> Unit,
    onOpen: () -> Unit,
    onCrumb: (Int) -> Unit,
    onSearchQuery: (String) -> Unit,
    onSearch: (String) -> Unit,
    onExitSearch: () -> Unit,
    onPassword: (String) -> Unit,
    onUnlock: () -> Unit,
    onCheck: (SharedLinkFile) -> Unit,
    onFolder: (SharedLinkFile) -> Unit,
    onSelectAll: () -> Unit,
    onSave: () -> Unit,
    onClearSavePending: () -> Unit,
    onGenerateFastlink: () -> Unit,
    onImportInput: (String) -> Unit,
    onImportPaste: () -> Unit,
    onImport: () -> Unit,
    onRetryImport: () -> Unit,
    onResetImport: () -> Unit,
) {
    PageScaffold(
        title = when (activeProvider) {
            CloudProvider.GUANGYA -> "光鸭分享与秒传"
            CloudProvider.PAN115 -> "115 分享与转存"
            CloudProvider.BAIDU -> "百度分享与转存"
            CloudProvider.PIKPAK -> "PikPak 分享与转存"
            CloudProvider.QUARK -> "夸克分享与转存"
            CloudProvider.CLOUD123 -> "123 分享与秒传"
        },
        scrollState = if (!hasLink) rememberScrollState() else null,
        onBack = onClose,
        actions = {
            TopBarProviderSwitcher(onBeforeSwitch = onBeforeProviderSwitch)
            if (hasLink) {
                Spacer(Modifier.width(Space.xs))
                PageIconButton(onClick = onRefresh) {
                    Icon(MiuixSymbols.refresh, "刷新", Modifier.size(23.dp))
                }
            }
        },
    ) {

        if (!hasLink) {
            val isGuangya = activeProvider == CloudProvider.GUANGYA
            Column(Modifier.padding(horizontal = Space.md, vertical = Space.sm)) {
                Text(
                    when (activeProvider) {
                        CloudProvider.GUANGYA -> "打开光鸭分享"
                        CloudProvider.PAN115 -> "打开 115 分享"
                        CloudProvider.BAIDU -> "打开百度网盘分享"
                        CloudProvider.PIKPAK -> "打开 PikPak 分享"
                        CloudProvider.QUARK -> "打开夸克网盘分享"
                        CloudProvider.CLOUD123 -> "打开 123 分享"
                    },
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Space.xs))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextField(
                        value = input,
                        onValueChange = onInput,
                        modifier = Modifier.weight(1f),
                        label = when (activeProvider) {
                            CloudProvider.GUANGYA -> "粘贴光鸭分享链接"
                            CloudProvider.PAN115 -> "粘贴 115 分享链接"
                            CloudProvider.BAIDU -> "粘贴百度网盘分享链接（可带提取码）"
                            CloudProvider.PIKPAK -> "粘贴 PikPak 分享链接（可带提取码）"
                            CloudProvider.QUARK -> "粘贴夸克网盘分享链接（可带提取码）"
                            CloudProvider.CLOUD123 -> "粘贴 123 分享链接"
                        },
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                    IconButton(onClick = onPaste, modifier = Modifier.size(36.dp)) {
                        Icon(MiuixSymbols.paste, contentDescription = "粘贴分享链接", modifier = Modifier.size(36.dp).padding(6.dp), tint = MiuixTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = onOpen,
                    enabled = input.isNotBlank() && !loading,
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) { Text(if (loading) "正在打开…" else "打开分享", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary) }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(Space.sm))
                    Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                    if (mismatchProvider != null) {
                        Spacer(Modifier.height(Space.xxs))
                        TextButton(
                            text = "切换到${mismatchProvider.displayName}并打开",
                            onClick = { onSwitchMismatchProvider(mismatchProvider) },
                            colors = ButtonDefaults.textButtonColors(
                                color = MiuixTheme.colorScheme.secondaryContainer,
                                textColor = MiuixTheme.colorScheme.primary,
                            ),
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }

                val supportsFastlink = activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA
                if (supportsFastlink) {
                    Spacer(Modifier.height(Space.lg))
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    Spacer(Modifier.height(Space.md))
                }
                if (isGuangya) {
                    GuangyaFastTransferPanel(
                        jsonInput = guangyaFastInput,
                        onJsonInputChange = onGuangyaFastInput,
                        onShowToast = onShowToast,
                    )
                } else if (activeProvider == CloudProvider.CLOUD123) {
                    Text("123 秒传转存导入", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        "支持 JSON、123FLCP/123FSLink V1/V2、.123share 和多条链接。重名不覆盖、不自动保留副本；秒传未命中不会下载补传。二级种子会保留在目标目录，不自动删除。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(Space.sm))
                    TextField(
                        value = importInput,
                        onValueChange = onImportInput,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 210.dp),
                        label = "粘贴秒传 JSON / 链接",
                        useLabelAsPlaceholder = true,
                        singleLine = false,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
                    )
                    Spacer(Modifier.height(Space.xs))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(text = "粘贴", onClick = onImportPaste, enabled = !importBusy)
                        Button(
                            onClick = onImport,
                            enabled = importInput.isNotBlank() && !importBusy,
                            modifier = Modifier.weight(1f).height(Control.buttonHeight),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) { Text(if (importBusy) "正在导入…" else "解析并选择目录", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary) }
                    }
                    if (importProgress.isNotBlank()) {
                        Spacer(Modifier.height(Space.xs))
                        Text(importProgress, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    importResult?.let { result ->
                        Spacer(Modifier.height(Space.sm))
                        Text(
                            "成功 ${result.succeeded} · 跳过 ${result.skipped} · 未命中 ${result.misses} · 失败 ${result.failures} · 结果不明 ${result.unknown} · 无效 ${result.invalid}",
                            fontSize = FontSize.caption,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        if (result.retainedSeeds.isNotEmpty()) {
                            Text("种子已保留：${result.retainedSeeds.joinToString("、")}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        result.items.take(20).forEach { item ->
                            val label = when (item.status) {
                                FastlinkImportStatus.SUCCESS -> "成功"
                                FastlinkImportStatus.SKIPPED -> "已跳过"
                                FastlinkImportStatus.MISS -> "未命中"
                                FastlinkImportStatus.FAILED -> "失败"
                                FastlinkImportStatus.UNKNOWN -> "结果不明"
                            }
                            Text("$label：${item.entry.path}${item.message.takeIf(String::isNotBlank)?.let { "（$it）" }.orEmpty()}", fontSize = FontSize.caption, color = if (item.status == FastlinkImportStatus.UNKNOWN || item.status == FastlinkImportStatus.FAILED) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        if (result.items.size > 20) Text("其余 ${result.items.size - 20} 项请按统计信息核对", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            if (result.retryableCount > 0) {
                                TextButton(text = "仅重试明确失败 ${result.retryableCount} 项", onClick = onRetryImport, enabled = !importBusy)
                            }
                            TextButton(text = "清空 / 新建", onClick = onResetImport, enabled = !importBusy)
                        }
                    }
                }
            }

        } else {
            if (!searchMode) {
                BreadcrumbBar(
                    items = crumbs.map { BreadcrumbItem(path = it.first.toString(), text = it.second) },
                    onItemClick = onCrumb,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                )
            }

            info?.let { meta ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = meta.shareName.ifEmpty { "分享内容" },
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (meta.sharerName.isNotEmpty()) {
                        Text(meta.sharerName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }

            if (!pwdRequired && matchedSavedLink != null) {
                MatchedSavedShareBanner(
                    record = matchedSavedLink,
                    busy = syncingMatched || saving,
                    onIncrementalSync = { onSyncMatchedSavedLink(matchedSavedLink) },
                )
            }

            if (!pwdRequired) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        CloudSearch(searchQuery, onSearchQuery, "搜索分享内容", onSearch = onSearch)
                    }
                    if (searchMode) {
                        TextButton(text = "取消", onClick = onExitSearch)
                    } else {
                        TextButton(
                            text = "搜索",
                            onClick = { onSearch(searchQuery) },
                            enabled = searchQuery.isNotBlank() && !loading,
                        )
                    }
                }
            }

            if (pwdRequired) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("请输入提取码", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(Space.sm))
                    TextField(
                        value = pwdInput,
                        onValueChange = onPassword,
                        modifier = Modifier.fillMaxWidth(0.8f),
                        label = "提取码",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurface),
                    )
                    Spacer(Modifier.height(Space.sm))
                    Button(
                        onClick = onUnlock,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("打开分享", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            } else when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                }
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
                }
                files.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("分享内容为空", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(files, key = { it.id }) { file ->
                        SharedFileRow(
                            file = file,
                            checked = file.id in selected,
                            onCheck = { onCheck(file) },
                            onOpen = if (file.isFolder) {
                                { onFolder(file) }
                            } else null,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 52.dp, end = Space.md),
                            thickness = Control.hairline,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                    }
                }
            }

            if (saveOutcomeUnknown) {
                Column(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface).padding(horizontal = Space.md, vertical = Space.xs)) {
                    Text(
                        "上次转存结果不明。请检查目标目录；当前分享会话已禁用再次提交。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.error,
                    )
                    TextButton(
                        text = "已检查目标目录，解除保护…",
                        onClick = onClearSavePending,
                        enabled = !saving,
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }
            if (!pwdRequired && !loading && error.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        text = if (selected.isEmpty()) "全选" else "已选 ${selected.size} 项",
                        onClick = onSelectAll,
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            disabledColor = Color.Transparent,
                        ),
                        insideMargin = PaddingValues(6.dp),
                        minWidth = 0.dp,
                        minHeight = 34.dp,
                    )
                    Spacer(Modifier.weight(1f))
                    if (activeProvider == CloudProvider.CLOUD123 || activeProvider == CloudProvider.GUANGYA) {
                        Button(
                            onClick = onGenerateFastlink,
                            enabled = !generating && !saving && (selected.isNotEmpty() || (!searchMode && files.isNotEmpty())),
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(if (generating) "生成中…" else "生成秒传", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                        }
                        Spacer(Modifier.width(Space.sm))
                    }
                    Button(
                        onClick = onSave,
                        enabled = !saving && !saveOutcomeUnknown && selected.isNotEmpty(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(if (saving) "正在转存…" else "转存", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}
