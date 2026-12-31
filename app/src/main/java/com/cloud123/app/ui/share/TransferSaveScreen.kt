package com.cloud123.app.ui.share

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.IncrementalPendingItem
import com.cloud123.app.data.IncrementalShareExpiredException
import com.cloud123.app.data.SavedLinkUpdateSnapshot
import com.cloud123.app.data.SavedShareLink
import com.cloud123.app.data.SavedShareSyncStatus
import com.cloud123.app.data.SavedTransferItem
import com.cloud123.app.data.mergeTransferredItems
import com.cloud123.app.data.supportsIncrementalShareSave
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

private val WarmAmber = Color(0xFFD98B2B)
private val WarmLinkTint = Color(0xFFE08538)
private val WarmLinkBgLight = Color(0xFFFFF4E6)

internal val CloudSaveIcon: ImageVector by lazy {
    ImageVector.Builder("CloudSave", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(6.5f, 18.5f)
            horizontalLineTo(17.5f)
            arcToRelative(4f, 4f, 0f, false, false, 0.8f, -7.92f)
            arcToRelative(5.5f, 5.5f, 0f, false, false, -10.56f, -1.36f)
            arcToRelative(3.8f, 3.8f, 0f, false, false, -1.24f, 9.28f)
            close()
        }
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 10.2f)
            verticalLineTo(15.4f)
            moveTo(9.8f, 13.4f)
            lineTo(12f, 15.6f)
            lineTo(14.2f, 13.4f)
        }
    }.build()
}

internal fun relativeShareAge(ms: Long, now: Long = System.currentTimeMillis()): String {
    if (ms <= 0L) return "刚刚"
    val diff = (now - ms).coerceAtLeast(0L)
    val mins = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        mins < 2L -> "刚刚"
        mins < 60L -> "${mins}分钟前"
        hours < 24L -> "${hours}小时前"
        days < 30L -> "${days}天前"
        days < 365L -> "${(days / 30L).coerceAtLeast(1L)}个月前"
        else -> "${(days / 365L).coerceAtLeast(1L)}年前"
    }
}

internal fun shortFolderTail(label: String): String {
    val clean = label.trim()
    if (clean.isEmpty()) return "全部文件"
    return clean.substringAfterLast(" / ").ifBlank { clean }
}

internal fun SavedTransferItem.toPreviewPanFile(): PanFile = PanFile(
    id = id,
    name = name,
    isFolder = isFolder,
    size = size,
    downloadSize = size,
    modifiedAt = savedAt,
    createdAt = savedAt,
    isSystem = false,
    parentId = targetFolderId,
    etag = etag,
    s3KeyFlag = "",
    downloadUrl = "",
    thumbnail = thumbnail,
    directLink = 0,
    liveSize = 0L,
    liveLink = "",
)

private enum class TransferContentSort(val label: String) {
    UPDATED_DESC("更新时间"),
    NAME_ASC("名称排序"),
    SIZE_DESC("文件大小"),
}

/**
 * 独立的「转存」全屏页（与「我的分享」彻底分离，参考光鸭官方双标签布局）：
 * - Tab 0「转存的内容」：已转存文件/文件夹列表，带更新时间、大小与「位置」直达目录。
 * - Tab 1「有更新」：按已存分享链接分组卡片展示，下方直接列出新增未存文件，右侧单键云朵逐条转存或整组一键转存。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TransferSaveScreen(
    initialTab: Int = 0,
    onClose: () -> Unit,
    onOpenSharedLink: (String?) -> Unit,
    onOpenFolder: (Crumb) -> Unit,
) {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val accountNamespace = AccountStorage.namespace
    val store = remember(activeProvider, accountNamespace) { AppGraph.savedShareLinksFor(accountNamespace) }
    val allLinks by store.items.collectAsStateWithLifecycle()
    val allTransferred by store.transferred.collectAsStateWithLifecycle()
    val updateSnapshots by AppGraph.incrementalShareSync.updateCache.snapshots.collectAsStateWithLifecycle()
    val cloudTransferredMap by AppGraph.incrementalShareSync.updateCache.cloudTransferred.collectAsStateWithLifecycle()
    val cloudSyncingProviders by AppGraph.incrementalShareSync.updateCache.cloudSyncing.collectAsStateWithLifecycle()
    val isCloudSyncing = activeProvider in cloudSyncingProviders

    val savedLinks = remember(allLinks, activeProvider) {
        allLinks.filter { it.provider == activeProvider }
    }
    val localTransferredItems = remember(allTransferred, activeProvider) {
        allTransferred.filter { it.provider == activeProvider }
    }
    val cloudTransferredItems = remember(cloudTransferredMap, activeProvider) {
        cloudTransferredMap[activeProvider].orEmpty()
    }
    val transferredItems = remember(localTransferredItems, cloudTransferredItems) {
        mergeTransferredItems(localTransferredItems, cloudTransferredItems)
    }

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var sortMode by remember { mutableStateOf(TransferContentSort.UPDATED_DESC) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var checkingAll by remember { mutableStateOf(false) }
    val checkingLinkIds = remember { mutableStateMapOf<String, Boolean>() }
    val savingItemKeys = remember { mutableStateMapOf<String, Boolean>() }
    val savingLinkIds = remember { mutableStateMapOf<String, Boolean>() }
    val expandedLinks = remember { mutableStateMapOf<String, Boolean>() }
    var inspectingLinkId by remember { mutableStateOf<String?>(null) }
    var removeTransferTarget by remember { mutableStateOf<SavedTransferItem?>(null) }
    var pickerForRetarget by remember { mutableStateOf<SavedShareLink?>(null) }
    var pickerLoading by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf("") }
    var pickerFolders by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var pickerVersion by remember { mutableIntStateOf(0) }
    val pickerCrumbs = remember { mutableStateListOf("0" to "全部文件") }
    var toast by remember { mutableStateOf("") }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    fun loadPicker(parentId: String) {
        val ver = ++pickerVersion
        pickerFolders = emptyList()
        pickerError = ""
        pickerLoading = true
        scope.launch {
            runCatching { AppGraph.files.listAll(parentId).filter { it.isFolder } }
                .onSuccess { if (ver == pickerVersion) pickerFolders = it }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (ver == pickerVersion) pickerError = it.message ?: "加载目录失败"
                }
            if (ver == pickerVersion) pickerLoading = false
        }
    }

    suspend fun checkOneLink(record: SavedShareLink) {
        if (checkingLinkIds[record.id] == true) return
        checkingLinkIds[record.id] = true
        try {
            val plan = AppGraph.incrementalShareSync.plan(record)
            AppGraph.incrementalShareSync.updateCache.putPlan(plan)
            val now = System.currentTimeMillis()
            val msg = if (plan.missingCount == 0) {
                "已是最新（已有 ${plan.skippedCount} 项）"
            } else {
                "有 ${plan.missingCount} 项更新"
            }
            store.updateById(record.id) { existing ->
                existing.copy(
                    title = plan.info.shareName.takeIf { it.isNotBlank() } ?: existing.title,
                    sharerName = plan.info.sharerName.takeIf { it.isNotBlank() } ?: existing.sharerName,
                    expiration = plan.info.expiration.takeIf { it.isNotBlank() } ?: existing.expiration,
                    lastSyncAt = now,
                    lastSkippedCount = plan.skippedCount,
                    lastStatus = SavedShareSyncStatus.OK,
                    lastMessage = msg,
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: IncrementalShareExpiredException) {
            val msg = expired.message ?: "分享链接已失效"
            AppGraph.incrementalShareSync.updateCache.putError(record.id, msg, expired = true)
            store.updateById(record.id) { existing ->
                existing.copy(
                    lastSyncAt = System.currentTimeMillis(),
                    lastStatus = SavedShareSyncStatus.EXPIRED,
                    lastMessage = msg,
                )
            }
        } catch (err: Exception) {
            val msg = err.message ?: "检查失败"
            AppGraph.incrementalShareSync.updateCache.putError(record.id, msg, expired = false)
            store.updateById(record.id) { existing ->
                existing.copy(
                    lastSyncAt = System.currentTimeMillis(),
                    lastStatus = SavedShareSyncStatus.ERROR,
                    lastMessage = msg,
                )
            }
        } finally {
            checkingLinkIds.remove(record.id)
        }
    }

    fun checkAllLinks(force: Boolean) {
        if (checkingAll) return
        val now = System.currentTimeMillis()
        val targets = savedLinks.filter { link ->
            val snap = updateSnapshots[link.id]
            force || snap == null || (now - snap.checkedAt > 5 * 60_000L)
        }
        if (targets.isEmpty()) return
        checkingAll = true
        scope.launch {
            try {
                val semaphore = Semaphore(3)
                coroutineScope {
                    targets.map { record ->
                        async {
                            semaphore.withPermit { checkOneLink(record) }
                        }
                    }.awaitAll()
                }
            } finally {
                checkingAll = false
            }
        }
    }

    fun saveSinglePending(record: SavedShareLink, pending: IncrementalPendingItem) {
        if (savingItemKeys[pending.key] == true || savingLinkIds[record.id] == true) return
        savingItemKeys[pending.key] = true
        val saveAccount = AccountStorage.namespace
        scope.launch {
            runCatching {
                AppGraph.incrementalShareSync.saveSingleItem(record, pending.batch, pending.file, saveAccount)
            }.onSuccess { res ->
                AppGraph.incrementalShareSync.updateCache.markItemSaved(record.id, pending.key)
                val destLabel = if (pending.batch.relativeDirPath.isBlank()) {
                    record.targetFolderLabel
                } else {
                    "${record.targetFolderLabel} / ${pending.batch.relativeDirPath}"
                }
                store.recordTransferred(
                    listOf(
                        SavedTransferItem(
                            id = "",
                            provider = record.provider,
                            name = pending.file.name,
                            isFolder = pending.file.isFolder,
                            size = pending.file.size,
                            savedAt = System.currentTimeMillis(),
                            targetFolderId = pending.batch.targetParentDirId,
                            targetFolderLabel = destLabel,
                            sourceLinkId = record.id,
                            sourceTitle = record.title,
                            etag = pending.file.etag,
                        ),
                    ),
                )
                toast = if (res.asyncSubmitted) {
                    "已提交后台转存：${pending.file.name}"
                } else {
                    "已转存：${pending.file.name}"
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                toast = "转存失败：${err.message ?: "请稍后重试"}"
            }
            savingItemKeys.remove(pending.key)
        }
    }

    fun saveAllForLink(record: SavedShareLink) {
        if (savingLinkIds[record.id] == true) return
        savingLinkIds[record.id] = true
        val saveAccount = AccountStorage.namespace
        scope.launch {
            runCatching {
                val cachedSnap = updateSnapshots[record.id]
                val cachedPlan = cachedSnap?.plan
                val result = if (cachedPlan != null && cachedSnap.savedItemKeys.isEmpty()) {
                    AppGraph.incrementalShareSync.execute(cachedPlan, saveAccount)
                } else {
                    AppGraph.incrementalShareSync.sync(record, saveAccount)
                }
                result
            }.onSuccess { result ->
                AppGraph.incrementalShareSync.updateCache.putPlan(result.plan)
                if (!result.hasFailure) {
                    AppGraph.incrementalShareSync.updateCache.markAllSaved(record.id)
                }
                val now = System.currentTimeMillis()
                val accepted = result.plan.batches.flatMap { batch ->
                    val destLabel = if (batch.relativeDirPath.isBlank()) {
                        record.targetFolderLabel
                    } else {
                        "${record.targetFolderLabel} / ${batch.relativeDirPath}"
                    }
                    batch.items.map { item ->
                        SavedTransferItem(
                            id = "",
                            provider = record.provider,
                            name = item.name,
                            isFolder = item.isFolder,
                            size = item.size,
                            savedAt = now,
                            targetFolderId = batch.targetParentDirId,
                            targetFolderLabel = destLabel,
                            sourceLinkId = record.id,
                            sourceTitle = record.title,
                            etag = item.etag,
                        )
                    }
                }
                if (result.totalAcceptedCount > 0) {
                    store.recordTransferred(accepted)
                }
                store.updateById(record.id) { existing ->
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
                if (err is CancellationException) throw err
                val isExp = err is IncrementalShareExpiredException
                AppGraph.incrementalShareSync.updateCache.putError(record.id, err.message ?: "转存失败", expired = isExp)
                store.updateById(record.id) { existing ->
                    existing.copy(
                        lastSyncAt = System.currentTimeMillis(),
                        lastStatus = if (isExp) SavedShareSyncStatus.EXPIRED else SavedShareSyncStatus.ERROR,
                        lastMessage = err.message ?: "增量转存失败",
                    )
                }
                toast = "${record.title}：${err.message ?: "增量转存失败"}"
            }
            savingLinkIds.remove(record.id)
        }
    }

    fun refreshCloudNow(force: Boolean, alsoCheckLinks: Boolean = false) {
        scope.launch {
            val res = runCatching {
                AppGraph.incrementalShareSync.refreshCloudHistory(
                    provider = activeProvider,
                    store = store,
                    account = accountNamespace,
                    force = force,
                )
            }.getOrNull()
            if (force && res != null && res.error.isNotBlank() && res.transferredCount == 0 && res.shareUpdatesCount == 0) {
                toast = "云端同步提示：${res.error}"
            }
            if (alsoCheckLinks) {
                checkAllLinks(force = force)
            }
        }
    }

    LaunchedEffect(activeProvider, accountNamespace) {
        refreshCloudNow(force = false, alsoCheckLinks = selectedTab == 1)
    }

    LaunchedEffect(selectedTab, savedLinks.size, activeProvider) {
        if (selectedTab == 1 && savedLinks.isNotEmpty()) {
            checkAllLinks(force = false)
        }
    }

    BackHandler {
        when {
            pickerForRetarget != null -> pickerForRetarget = null
            inspectingLinkId != null -> inspectingLinkId = null
            removeTransferTarget != null -> removeTransferTarget = null
            else -> onClose()
        }
    }

    val totalPendingUpdates = remember(savedLinks, updateSnapshots) {
        savedLinks.sumOf { updateSnapshots[it.id]?.remainingCount ?: 0 }
    }
    val sortedTransferred = remember(transferredItems, sortMode) {
        when (sortMode) {
            TransferContentSort.UPDATED_DESC -> transferredItems.sortedByDescending { it.savedAt }
            TransferContentSort.NAME_ASC -> transferredItems.sortedBy { it.name.lowercase(Locale.ROOT) }
            TransferContentSort.SIZE_DESC -> transferredItems.sortedByDescending { it.size }
        }
    }
    val orderedSavedLinks = remember(savedLinks, updateSnapshots) {
        savedLinks.sortedWith(
            compareByDescending<SavedShareLink> { (updateSnapshots[it.id]?.remainingCount ?: 0) > 0 }
                .thenByDescending { maxOf(it.lastSyncAt, it.createdAt) },
        )
    }

    val ink = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val surface = MiuixTheme.colorScheme.surface
    val bg = MiuixTheme.colorScheme.background
    val isDark = ink.luminance() > 0.45f
    val tabIndicatorColor = if (isDark) MiuixTheme.colorScheme.primary else WarmLinkTint

    Box(Modifier.fillMaxSize().background(bg)) {
        Column(Modifier.fillMaxSize()) {
            // 顶部导航栏：左返回 · 居中「转存」· 右侧简洁操作
            Column(Modifier.fillMaxWidth().background(surface).statusBarsPadding()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.back, "返回", Modifier.size(22.dp), tint = ink)
                    }
                    Text(
                        text = "转存",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val refreshingAny = isCloudSyncing || checkingAll
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !refreshingAny) {
                                    refreshCloudNow(force = true, alsoCheckLinks = selectedTab == 1)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (refreshingAny) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = tabIndicatorColor),
                                    size = 18.dp,
                                )
                            } else {
                                Icon(
                                    MiuixSymbols.refresh,
                                    if (selectedTab == 0) "刷新云端转存记录" else "刷新云端与全部更新",
                                    Modifier.size(20.dp),
                                    tint = ink,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { onOpenSharedLink(null) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MiuixSymbols.add, "粘贴新分享链接", Modifier.size(22.dp), tint = ink)
                        }
                    }
                }

                // 双标签：转存的内容 | 有更新
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    TransferUnderlineTab(
                        label = "转存的内容",
                        selected = selectedTab == 0,
                        indicatorColor = tabIndicatorColor,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 0 },
                    )
                    TransferUnderlineTab(
                        label = if (totalPendingUpdates > 0) "有更新 $totalPendingUpdates" else "有更新",
                        selected = selectedTab == 1,
                        indicatorColor = tabIndicatorColor,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedTab = 1 },
                    )
                }
            }

            if (selectedTab == 0) {
                // ===== Tab 0: 转存的内容 =====
                if (sortedTransferred.isEmpty() && isCloudSyncing) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = tabIndicatorColor),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("正在同步${activeProvider.displayName}云端转存记录…", fontSize = 13.sp, color = muted)
                        }
                    }
                } else if (sortedTransferred.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
                            Icon(CloudSaveIcon, null, Modifier.size(48.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                            Spacer(Modifier.height(12.dp))
                            Text("还没有转存内容", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "通过分享链接转存到${activeProvider.displayName}的文件会自动汇总在这里",
                                fontSize = 13.sp,
                                color = muted,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { onOpenSharedLink(null) },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                            ) {
                                Text("粘贴链接转存", fontSize = 14.sp, color = MiuixTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().background(surface)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { sortMenuOpen = true }
                                    .padding(vertical = 4.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(sortMode.label, fontSize = 14.sp, color = ink)
                                Spacer(Modifier.width(4.dp))
                                Icon(MiuixSymbols.expandMore1, null, Modifier.size(16.dp), tint = muted)
                            }
                            Spacer(Modifier.weight(1f))
                            Text("共 ${sortedTransferred.size} 项", fontSize = 12.sp, color = muted)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 28.dp),
                        ) {
                            items(sortedTransferred, key = { it.id }) { item ->
                                TransferredContentRow(
                                    item = item,
                                    onOpenLocation = {
                                        onOpenFolder(Crumb(item.targetFolderId, shortFolderTail(item.targetFolderLabel)))
                                    },
                                    onLongPress = {
                                        if (!item.fromCloud) removeTransferTarget = item
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                // ===== Tab 1: 有更新（光鸭风格分组卡片 + 单项云朵转存按钮）=====
                if (orderedSavedLinks.isEmpty() && isCloudSyncing) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = tabIndicatorColor),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("正在同步${activeProvider.displayName}云端更新列表…", fontSize = 13.sp, color = muted)
                        }
                    }
                } else if (orderedSavedLinks.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
                            Icon(MiuixSymbols.link, null, Modifier.size(46.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                            Spacer(Modifier.height(12.dp))
                            Text("还没有已存链接", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "转存${activeProvider.displayName}分享链接后会自动追踪，后续新增文件将直接列在这里一键转存",
                                fontSize = 13.sp,
                                color = muted,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { onOpenSharedLink(null) },
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
                            ) {
                                Text("打开分享链接", fontSize = 14.sp, color = MiuixTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(orderedSavedLinks, key = { it.id }) { record ->
                            val snap = updateSnapshots[record.id]
                            val isChecking = checkingLinkIds[record.id] == true
                            val isSavingGroup = savingLinkIds[record.id] == true
                            val isExpanded = expandedLinks[record.id] == true
                            ShareUpdateGroupCard(
                                record = record,
                                snapshot = snap,
                                checking = isChecking,
                                savingGroup = isSavingGroup,
                                expanded = isExpanded,
                                isDark = isDark,
                                isItemSaving = { key -> savingItemKeys[key] == true },
                                onHeaderClick = { inspectingLinkId = record.id },
                                onSaveAllGroup = { saveAllForLink(record) },
                                onSaveSingleItem = { pending -> saveSinglePending(record, pending) },
                                onToggleExpand = { expandedLinks[record.id] = !isExpanded },
                            )
                        }
                    }
                }
            }
        }

        // 排序选择弹窗
        if (sortMenuOpen) {
            AppSheet(onDismiss = { sortMenuOpen = false }) {
                Text("排序方式", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink)
                Spacer(Modifier.height(Space.sm))
                TransferContentSort.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                sortMode = option
                                sortMenuOpen = false
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            option.label,
                            fontSize = 15.sp,
                            fontWeight = if (option == sortMode) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (option == sortMode) tabIndicatorColor else ink,
                            modifier = Modifier.weight(1f),
                        )
                        if (option == sortMode) {
                            Icon(MiuixSymbols.ok, null, Modifier.size(18.dp), tint = tabIndicatorColor)
                        }
                    }
                }
            }
        }

        // 删除单条转存历史确认
        removeTransferTarget?.let { target ->
            OverlayDialog(
                show = true,
                title = "移除转存记录？",
                onDismissRequest = { removeTransferTarget = null },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "仅从本机「转存的内容」列表移除「${target.name}」，不会删除网盘中的文件。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            text = "取消",
                            onClick = { removeTransferTarget = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                        TextButton(
                            modifier = Modifier.weight(1f),
                            text = "移除",
                            onClick = {
                                store.removeTransferred(target.id)
                                removeTransferTarget = null
                                toast = "已移除记录"
                            },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }

        // 已存链接详情操作面板
        val inspectingRecord = inspectingLinkId?.let { id -> savedLinks.firstOrNull { it.id == id } }
        if (inspectingRecord != null && pickerForRetarget == null) {
            val snap = updateSnapshots[inspectingRecord.id]
            val busy = checkingLinkIds[inspectingRecord.id] == true || savingLinkIds[inspectingRecord.id] == true
            SavedShareLinkDetailSheet(
                item = inspectingRecord,
                busy = busy,
                remainingCount = snap?.remainingCount ?: 0,
                onDismiss = { inspectingLinkId = null },
                onSyncAll = {
                    inspectingLinkId = null
                    saveAllForLink(inspectingRecord)
                },
                onCheckNow = {
                    inspectingLinkId = null
                    scope.launch { checkOneLink(inspectingRecord) }
                },
                onOpenLink = {
                    val url = inspectingRecord.copyableText
                    inspectingLinkId = null
                    onOpenSharedLink(url)
                },
                onOpenTargetFolder = {
                    inspectingLinkId = null
                    onOpenFolder(Crumb(inspectingRecord.targetFolderId, shortFolderTail(inspectingRecord.targetFolderLabel)))
                },
                onChangeTarget = {
                    pickerForRetarget = inspectingRecord
                    pickerCrumbs.clear()
                    pickerCrumbs.add("0" to "全部文件")
                    loadPicker("0")
                },
                onCopyLink = {
                    clipboard.setText(AnnotatedString(inspectingRecord.copyableText))
                    Toast.makeText(context, "已复制分享链接", Toast.LENGTH_SHORT).show()
                },
                onRemove = {
                    val removing = inspectingRecord
                    store.remove(removing.id)
                    store.dismissCloudShare(removing.provider, removing.shareKey)
                    AppGraph.incrementalShareSync.updateCache.remove(removing.id)
                    inspectingLinkId = null
                    toast = "已移除该条链接追踪"
                    if (removing.cloudRecordId.isNotBlank()) {
                        scope.launch {
                            AppGraph.incrementalShareSync.deleteCloudShareUpdate(removing.provider, removing.cloudRecordId)
                        }
                    }
                },
            )
        }

        // 更改目标目录选择器
        pickerForRetarget?.let { retarget ->
            AppSheet(onDismiss = { pickerForRetarget = null }) {
                Text("更改目标目录", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink)
                Spacer(Modifier.height(Space.sm))
                BreadcrumbBar(
                    items = pickerCrumbs.map { BreadcrumbItem(path = it.first, text = it.second) },
                    onItemClick = { index ->
                        val crumb = pickerCrumbs.getOrNull(index) ?: return@BreadcrumbBar
                        while (pickerCrumbs.size > index + 1) pickerCrumbs.removeAt(pickerCrumbs.lastIndex)
                        loadPicker(crumb.first)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.xs))
                if (pickerError.isNotEmpty()) {
                    Text(pickerError, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
                    TextButton(
                        text = "重试",
                        onClick = { loadPicker(pickerCrumbs.last().first) },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
                if (pickerLoading) {
                    Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(pickerFolders, key = { it.id }) { folder ->
                            ArrowPreference(
                                title = folder.name,
                                startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                                onClick = {
                                    pickerCrumbs.add(folder.id to folder.name)
                                    loadPicker(folder.id)
                                },
                            )
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = {
                        val destId = pickerCrumbs.last().first
                        val destLabel = pickerCrumbs.joinToString(" / ") { it.second }.ifBlank { "全部文件" }
                        pickerForRetarget = null
                        inspectingLinkId = null
                        store.updateById(retarget.id) { existing ->
                            existing.copy(
                                targetFolderId = destId,
                                targetFolderLabel = destLabel,
                                lastStatus = SavedShareSyncStatus.IDLE,
                                lastMessage = "",
                            )
                        }
                        AppGraph.incrementalShareSync.updateCache.remove(retarget.id)
                        toast = "已更新目标目录：$destLabel"
                    },
                    enabled = !pickerLoading && pickerError.isEmpty(),
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("设为目标目录", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }

        if (toast.isNotEmpty()) {
            LaunchedEffect(toast) {
                kotlinx.coroutines.delay(2200)
                toast = ""
            }
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp))
        }
    }
}

@Composable
private fun TransferUnderlineTab(
    label: String,
    selected: Boolean,
    indicatorColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .height(44.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(if (selected) indicatorColor else Color.Transparent),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TransferredContentRow(
    item: SavedTransferItem,
    onOpenLocation: () -> Unit,
    onLongPress: () -> Unit,
) {
    val ink = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val previewFile = remember(item) { item.toPreviewPanFile() }
    val timeLabel = remember(item.savedAt) { formatShortDateTime(item.savedAt) }
    val sizeLabel = if (item.isFolder) "文件夹" else if (item.size > 0L) formatSize(item.size) else ""
    val locationLabel = remember(item.targetFolderLabel) { shortFolderTail(item.targetFolderLabel) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpenLocation, onLongClick = onLongPress)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileTypeIcon(file = previewFile, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.name,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Normal,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val leftMeta = listOf(timeLabel, sizeLabel).filter { it.isNotBlank() }.joinToString("  ")
                Text(
                    text = "$leftMeta  位置 · $locationLabel",
                    fontSize = 12.sp,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(2.dp))
                Icon(MiuixSymbols.chevronForward, null, Modifier.size(13.dp), tint = muted)
            }
        }
    }
}

@Composable
private fun ShareUpdateGroupCard(
    record: SavedShareLink,
    snapshot: SavedLinkUpdateSnapshot?,
    checking: Boolean,
    savingGroup: Boolean,
    expanded: Boolean,
    isDark: Boolean,
    isItemSaving: (String) -> Boolean,
    onHeaderClick: () -> Unit,
    onSaveAllGroup: () -> Unit,
    onSaveSingleItem: (IncrementalPendingItem) -> Unit,
    onToggleExpand: () -> Unit,
) {
    val ink = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val surface = MiuixTheme.colorScheme.surface
    val accent = if (isDark) MiuixTheme.colorScheme.primary else WarmLinkTint
    val linkBadgeBg = if (isDark) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f) else WarmLinkBgLight

    val expired = snapshot?.expired == true || record.lastStatus == SavedShareSyncStatus.EXPIRED
    val pendingItems = snapshot?.pendingItems.orEmpty()
    val remainingCount = snapshot?.remainingCount ?: 0
    val ageText = relativeShareAge(if (record.lastSyncAt > 0L) record.lastSyncAt else record.createdAt)
    val sharerPart = record.sharerName.takeIf { it.isNotBlank() }?.let { "${it}的分享" }
        ?: "存至 ${shortFolderTail(record.targetFolderLabel)}"
    val validityPart = when {
        expired -> "分享已失效"
        snapshot?.error?.isNotBlank() == true -> snapshot.error
        record.expiration.isNotBlank() -> record.expiration
        else -> "永久有效"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface)
            .padding(vertical = 4.dp),
    ) {
        // 分享链接主行（参考光鸭「有更新」卡片头）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onHeaderClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(linkBadgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MiuixSymbols.link, null, Modifier.size(21.dp), tint = accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = record.title,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = if (expired) MiuixTheme.colorScheme.error else WarmAmber)) {
                            append(ageText)
                        }
                        append("  ")
                        withStyle(SpanStyle(color = muted)) {
                            append(sharerPart)
                            append("  ")
                            append(validityPart)
                        }
                    },
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (checking || savingGroup) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = accent),
                    size = 18.dp,
                )
            } else if (remainingCount > 1) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(accent.copy(alpha = 0.12f))
                        .clickable(onClick = onSaveAllGroup)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "全部转存",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                    )
                }
            }
        }

        // 该链接下新增的待转存文件列表（每行右侧独立云朵转存按钮）
        if (pendingItems.isNotEmpty()) {
            val visibleItems = if (expanded) pendingItems else pendingItems.take(5)
            visibleItems.forEach { pending ->
                val saved = snapshot != null && pending.key in snapshot.savedItemKeys
                val savingThis = isItemSaving(pending.key)
                val previewFile = remember(pending.file) {
                    PanFile(
                        id = pending.file.id,
                        name = pending.file.name,
                        isFolder = pending.file.isFolder,
                        size = pending.file.size,
                        downloadSize = pending.file.size,
                        modifiedAt = 0L,
                        createdAt = 0L,
                        isSystem = false,
                        parentId = pending.batch.targetParentDirId,
                        etag = pending.file.etag,
                        s3KeyFlag = "",
                        downloadUrl = "",
                        thumbnail = pending.file.thumbnail,
                        directLink = 0,
                        liveSize = 0L,
                        liveLink = "",
                    )
                }
                val metaText = buildList {
                    if (pending.batch.relativeDirPath.isNotBlank()) add(pending.batch.relativeDirPath)
                    if (pending.file.isFolder) add("新增文件夹")
                    else if (pending.file.size > 0L) add(formatSize(pending.file.size))
                }.joinToString("  ")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileTypeIcon(file = previewFile, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = pending.file.name,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Normal,
                            color = if (saved) muted else ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (metaText.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = metaText,
                                fontSize = 12.sp,
                                color = muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .clickable(enabled = !saved && !savingThis && !savingGroup) {
                                onSaveSingleItem(pending)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (savingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = accent),
                                size = 16.dp,
                            )
                        } else {
                            Icon(
                                imageVector = CloudSaveIcon,
                                contentDescription = if (saved) "已转存" else "转存此项",
                                modifier = Modifier.size(20.dp),
                                tint = if (saved) ink.copy(alpha = 0.22f) else ink,
                            )
                        }
                    }
                }
            }
            if (pendingItems.size > 5) {
                Text(
                    text = if (expanded) "收起" else "展开其余 ${pendingItems.size - 5} 项",
                    fontSize = 12.sp,
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleExpand)
                        .padding(vertical = 8.dp),
                )
            }
        }
    }
}

/** 已存链接详情与低频操作底栏弹窗。 */
@Composable
internal fun SavedShareLinkDetailSheet(
    item: SavedShareLink,
    busy: Boolean,
    remainingCount: Int,
    onDismiss: () -> Unit,
    onSyncAll: () -> Unit,
    onCheckNow: () -> Unit,
    onOpenLink: () -> Unit,
    onOpenTargetFolder: () -> Unit,
    onChangeTarget: () -> Unit,
    onCopyLink: () -> Unit,
    onRemove: () -> Unit,
) {
    val ink = MiuixTheme.colorScheme.onSurface
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val accent = MiuixTheme.colorScheme.primary
    val danger = MiuixTheme.colorScheme.error

    AppSheet(onDismiss = { if (!busy) onDismiss() }, scrollable = true, allowDismiss = !busy) {
        Text(
            text = item.title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${item.provider.displayName} · ${item.canonicalUrl}",
            fontSize = FontSize.caption,
            color = muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Space.sm))
        val sourceScope = if (item.trackedItemNames.isNotEmpty()) {
            "${item.sourcePathLabel}（仅 ${item.trackedItemNames.joinToString("、")}）"
        } else {
            item.sourcePathLabel
        }
        Text("来源：$sourceScope", fontSize = FontSize.caption, color = muted)
        Spacer(Modifier.height(3.dp))
        Text("目标：${item.targetFolderLabel}", fontSize = FontSize.caption, color = muted)
        if (item.sharePwd.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text("提取码：${item.sharePwd}", fontSize = FontSize.caption, color = muted)
        }

        Spacer(Modifier.height(Space.md))
        Button(
            onClick = onSyncAll,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = when {
                    busy -> "处理中…"
                    remainingCount > 0 -> "一键转存全部 $remainingCount 项更新"
                    else -> "立即检查并增量转存"
                },
                fontSize = FontSize.body,
                color = MiuixTheme.colorScheme.onPrimary,
            )
        }

        Spacer(Modifier.height(Space.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Button(
                onClick = onCheckNow,
                enabled = !busy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text("刷新更新", fontSize = FontSize.sub, color = ink) }
            Button(
                onClick = onOpenLink,
                enabled = !busy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) { Text("打开原链接", fontSize = FontSize.sub, color = ink) }
        }

        Spacer(Modifier.height(Space.sm))
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        ArrowPreference(
            title = "查看目标目录",
            summary = item.targetFolderLabel,
            startAction = { Icon(MiuixSymbols.folder, null, Modifier.padding(end = 12.dp).size(20.dp), tint = accent) },
            onClick = { if (!busy) onOpenTargetFolder() },
        )
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        ArrowPreference(
            title = "更改目标目录",
            startAction = { Icon(MiuixSymbols.edit, null, Modifier.padding(end = 12.dp).size(20.dp), tint = accent) },
            onClick = { if (!busy) onChangeTarget() },
        )
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        ArrowPreference(
            title = "复制分享链接",
            summary = if (item.sharePwd.isNotBlank()) "含提取码 ${item.sharePwd}" else null,
            startAction = { Icon(MiuixSymbols.copy, null, Modifier.padding(end = 12.dp).size(20.dp), tint = accent) },
            onClick = { if (!busy) onCopyLink() },
        )
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        Text(
            text = "移除追踪记录（不删除云盘文件）",
            color = if (busy) MiuixTheme.colorScheme.disabledOnSurface else danger,
            textAlign = TextAlign.Center,
            fontSize = FontSize.sub,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.sm))
                .clickable(enabled = !busy, onClick = onRemove)
                .padding(vertical = 13.dp),
        )
    }
}

/** 打开已存的分享链接时，在标题下方展示一行轻量快捷增量条。 */
@Composable
internal fun MatchedSavedShareBanner(
    record: SavedShareLink,
    busy: Boolean,
    onIncrementalSync: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 4.dp)
            .clip(RoundedCornerShape(Radius.sm))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.08f))
            .padding(horizontal = Space.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "已存至「${shortFolderTail(record.targetFolderLabel)}」",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            text = if (busy) "同步中…" else "一键增量转存",
            onClick = onIncrementalSync,
            enabled = !busy,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
                disabledColor = Color.Transparent,
            ),
            insideMargin = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            minWidth = 0.dp,
            minHeight = 28.dp,
        )
    }
}
