package com.cloud123.app.ui.cleanup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.DuplicateGroup
import com.cloud123.app.data.EmptyFolderEntry
import com.cloud123.app.data.IndexedCloudFile
import com.cloud123.app.data.KeepStrategy
import com.cloud123.app.data.StorageCleanupProgress
import com.cloud123.app.data.StorageCleanupResult
import com.cloud123.app.data.StorageCleanupScanner
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.ui.components.FileRowThumb
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val MIN_SIZE_OPTIONS = listOf(
    0L to "不限",
    1024L * 1024L to "≥1 MB",
    10L * 1024L * 1024L to "≥10 MB",
    100L * 1024L * 1024L to "≥100 MB",
)

private val SafeGreen = Color(0xFF15803D)
private val SafeGreenBg = Color(0x1816A34A)
private val WarnAmber = Color(0xFFB45309)
private val WarnAmberBg = Color(0x18F59E0B)

/**
 * 双网盘共用「存储清理（盘内查重 + 空文件夹清理）」页面：
 * - 123 云盘按 `(MD5 ETag, size)` 精确判重；
 * - 光鸭云盘按 `(GCID, size)` 精确判重；
 * - 一次目录遍历同时识别重复文件与嵌套空文件夹，并默认一律移入回收站（可还原）。
 */
@Composable
fun StorageCleanupScreen(
    onClose: () -> Unit,
    onFilesChanged: () -> Unit = {},
    onOpenDirectory: ((FolderNavigationTarget) -> Unit)? = null,
    initialRootId: String = "0",
    initialRootName: String = "全盘（根目录）",
    autoStart: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val provider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val fingerprintLabel = if (provider == CloudProvider.GUANGYA) "GCID" else "MD5"

    var scanRootId by remember(provider, initialRootId) { mutableStateOf(initialRootId.ifBlank { "0" }) }
    var scanRootName by remember(provider, initialRootId, initialRootName) {
        mutableStateOf(
            if (initialRootId.isBlank() || initialRootId == "0") "全盘（根目录）"
            else initialRootName.ifBlank { initialRootId },
        )
    }
    var showFolderPicker by remember { mutableStateOf(false) }

    var scanning by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<StorageCleanupProgress?>(null) }
    var result by remember(provider) { mutableStateOf<StorageCleanupResult?>(null) }
    var errorText by remember(provider) { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=重复文件 1=空文件夹
    var minSizeBytes by remember { mutableLongStateOf(0L) }
    var includeSuspected by remember { mutableStateOf(false) }
    var selectedDupIds by remember(provider) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderIds by remember(provider) { mutableStateOf<Set<String>>(emptySet()) }

    var trashing by remember { mutableStateOf(false) }
    var showConfirmTrash by remember { mutableStateOf(false) }
    var inspectedDup by remember { mutableStateOf<IndexedCloudFile?>(null) }

    DisposableEffect(Unit) {
        onDispose { scanJob?.cancel() }
    }
    BackHandler {
        if (inspectedDup != null) inspectedDup = null
        else if (showFolderPicker) showFolderPicker = false
        else if (showConfirmTrash && !trashing) showConfirmTrash = false
        else onClose()
    }

    fun displayedDupGroupsFor(
        scanResult: StorageCleanupResult?,
        minBytes: Long,
        withSuspected: Boolean,
    ): List<DuplicateGroup> {
        val r = scanResult ?: return emptyList()
        return buildList {
            addAll(StorageCleanupScanner.filterDuplicateGroups(r.exactDuplicates, minBytes))
            if (withSuspected) {
                addAll(StorageCleanupScanner.filterDuplicateGroups(r.suspectedDuplicates, minBytes))
            }
        }
    }

    fun visibleDupIdsFor(
        scanResult: StorageCleanupResult?,
        minBytes: Long,
        withSuspected: Boolean,
    ): Set<String> = displayedDupGroupsFor(scanResult, minBytes, withSuspected)
        .flatMap { it.items }
        .mapTo(LinkedHashSet()) { it.file.id }

    fun resetScanStateForRoot(newRootId: String, newRootName: String) {
        if (newRootId != scanRootId) {
            scanJob?.cancel()
            scanJob = null
            scanning = false
            progress = null
            result = null
            errorText = ""
            toast = ""
            selectedDupIds = emptySet()
            selectedFolderIds = emptySet()
        }
        scanRootId = newRootId
        scanRootName = newRootName
    }

    fun startScan() {
        scanJob?.cancel()
        scanning = true
        errorText = ""
        toast = ""
        progress = StorageCleanupProgress(0, 0, 0, scanRootName)
        selectedDupIds = emptySet()
        selectedFolderIds = emptySet()
        val backend = AppGraph.files
        val targetProvider = provider
        val rootIdSnap = scanRootId
        val rootNameSnap = scanRootName
        val job = scope.launch {
            val currentJob = currentCoroutineContext()[Job]
            try {
                val scanned = StorageCleanupScanner.scan(
                    backend = backend,
                    rootId = rootIdSnap,
                    rootName = if (rootIdSnap == "0") "根目录" else rootNameSnap,
                    providerLabel = targetProvider.displayName,
                    fingerprintLabel = if (targetProvider == CloudProvider.GUANGYA) "GCID" else "MD5",
                    onProgress = {
                        if (scanJob === currentJob) progress = it
                    },
                )
                if (scanJob !== currentJob) return@launch
                result = scanned
                selectedDupIds = StorageCleanupScanner.smartSelectDuplicates(
                    scanned.exactDuplicates,
                    KeepStrategy.OLDEST_CREATED,
                )
                selectedTab = if (scanned.exactDuplicates.isEmpty() && scanned.emptyFolders.isNotEmpty()) 1 else 0
            } catch (cancel: CancellationException) {
                if (scanJob === currentJob) toast = "已取消扫描"
                throw cancel
            } catch (err: Exception) {
                if (scanJob === currentJob) errorText = err.message ?: "扫描失败"
            } finally {
                if (scanJob === currentJob) scanning = false
            }
        }
        scanJob = job
    }

    LaunchedEffect(autoStart, provider, initialRootId) {
        if (autoStart && result == null && !scanning) {
            startScan()
        }
    }

    fun executeTrash() {
        val current = result ?: return
        val idsToTrash = if (selectedTab == 0) {
            selectedDupIds.intersect(visibleDupIdsFor(current, minSizeBytes, includeSuspected)).toList()
        } else {
            StorageCleanupScanner.effectiveFoldersToTrash(current.emptyFolders, selectedFolderIds)
                .map { it.file.id }
        }
        if (idsToTrash.isEmpty()) {
            showConfirmTrash = false
            return
        }
        trashing = true
        scope.launch {
            try {
                val outcome = StorageCleanupScanner.trashInBatches(AppGraph.files, idsToTrash)
                showConfirmTrash = false
                if (outcome.trashedIds.isNotEmpty()) {
                    onFilesChanged()
                    if (selectedTab == 0) {
                        val removed = outcome.trashedIds
                        val nextExact = current.exactDuplicates.mapNotNull { g ->
                            val left = g.items.filter { it.file.id !in removed }
                            if (left.size >= 2) g.copy(items = left) else null
                        }
                        val nextSuspected = current.suspectedDuplicates.mapNotNull { g ->
                            val left = g.items.filter { it.file.id !in removed }
                            if (left.size >= 2) g.copy(items = left) else null
                        }
                        result = current.copy(
                            exactDuplicates = nextExact,
                            suspectedDuplicates = nextSuspected,
                        )
                        selectedDupIds = selectedDupIds - removed
                    } else {
                        val trashedTopIds = outcome.trashedIds
                        val byId = current.emptyFolders.associateBy { it.file.id }
                        val removedSet = current.emptyFolders.filter { entry ->
                            if (entry.file.id in trashedTopIds) return@filter true
                            var parentId = entry.file.parentId
                            val seen = HashSet<String>()
                            while (parentId.isNotBlank() && parentId != "0" && seen.add(parentId)) {
                                if (parentId in trashedTopIds) return@filter true
                                parentId = byId[parentId]?.file?.parentId.orEmpty()
                            }
                            false
                        }.mapTo(HashSet()) { it.file.id }
                        val nextEmpty = current.emptyFolders.filter { it.file.id !in removedSet }
                        result = current.copy(emptyFolders = nextEmpty)
                        selectedFolderIds = selectedFolderIds - removedSet
                    }
                }
                toast = when {
                    outcome.failedCount == 0 -> "已将 ${outcome.trashedCount} 项移入回收站（可还原）"
                    outcome.trashedCount > 0 -> "已移入 ${outcome.trashedCount} 项，失败 ${outcome.failedCount} 项：${outcome.errorMessage}"
                    else -> "清理失败：${outcome.errorMessage}"
                }
            } finally {
                trashing = false
            }
        }
    }

    if (showFolderPicker) {
        OrganizeFolderPicker(
            title = "选择扫描目录",
            selectedId = scanRootId,
            onClose = { showFolderPicker = false },
            onPick = { id, name ->
                val cleanId = id.ifBlank { "0" }
                val cleanName = if (cleanId == "0") "全盘（根目录）" else name.ifBlank { id }
                resetScanStateForRoot(cleanId, cleanName)
                showFolderPicker = false
            },
        )
        return
    }

    StorageCleanupContent(
        providerLabel = provider.displayName,
        fingerprintLabel = fingerprintLabel,
        scanRootId = scanRootId,
        scanRootName = scanRootName,
        scanning = scanning,
        progress = progress,
        result = result,
        errorText = errorText,
        toast = toast,
        selectedTab = selectedTab,
        minSizeBytes = minSizeBytes,
        includeSuspected = includeSuspected,
        selectedDupIds = selectedDupIds,
        selectedFolderIds = selectedFolderIds,
        trashing = trashing,
        showConfirmTrash = showConfirmTrash,
        onBack = onClose,
        onSelectAllDrive = {
            resetScanStateForRoot("0", "全盘（根目录）")
        },
        onPickFolder = { showFolderPicker = true },
        onStartScan = ::startScan,
        onCancelScan = { scanJob?.cancel() },
        onTabChange = { selectedTab = it },
        onMinSizeChange = { nextMin ->
            minSizeBytes = nextMin
            selectedDupIds = selectedDupIds.intersect(visibleDupIdsFor(result, nextMin, includeSuspected))
        },
        onToggleSuspected = {
            val nextInclude = !includeSuspected
            includeSuspected = nextInclude
            selectedDupIds = selectedDupIds.intersect(visibleDupIdsFor(result, minSizeBytes, nextInclude))
        },
        onSmartSelect = { strategy ->
            val current = result ?: return@StorageCleanupContent
            val pool = buildList {
                addAll(StorageCleanupScanner.filterDuplicateGroups(current.exactDuplicates, minSizeBytes))
                if (includeSuspected) {
                    addAll(StorageCleanupScanner.filterDuplicateGroups(current.suspectedDuplicates, minSizeBytes))
                }
            }
            selectedDupIds = StorageCleanupScanner.smartSelectDuplicates(pool, strategy)
        },
        onClearDupSelection = { selectedDupIds = emptySet() },
        onToggleDupFile = { fileId ->
            selectedDupIds = if (fileId in selectedDupIds) selectedDupIds - fileId else selectedDupIds + fileId
        },
        onOpenDirectory = onOpenDirectory,
        onInspectDupFile = { entry -> inspectedDup = entry },
        onSelectAllEmpty = {
            selectedFolderIds = result?.emptyFolders?.map { it.file.id }?.toSet().orEmpty()
        },
        onSelectLeafEmpty = {
            selectedFolderIds = result?.emptyFolders
                ?.filter { !it.hasEmptySubfolders }
                ?.map { it.file.id }
                ?.toSet()
                .orEmpty()
        },
        onClearEmptySelection = { selectedFolderIds = emptySet() },
        onToggleEmptyFolder = { folderId ->
            selectedFolderIds = if (folderId in selectedFolderIds) selectedFolderIds - folderId else selectedFolderIds + folderId
        },
        onRequestTrash = { showConfirmTrash = true },
        onDismissTrash = { if (!trashing) showConfirmTrash = false },
        onConfirmTrash = ::executeTrash,
    )

    inspectedDup?.let { entry ->
        DuplicateFileDetailOverlay(
            entry = entry,
            onDismiss = { inspectedDup = null },
            onOpenDirectory = onOpenDirectory?.let { openDir ->
                { target ->
                    inspectedDup = null
                    openDir(target)
                }
            },
            onRenamed = { fileId, newName ->
                fun updateGroups(groups: List<DuplicateGroup>) = groups.map { g ->
                    g.copy(
                        items = g.items.map { item ->
                            if (item.file.id != fileId) item
                            else {
                                val slash = item.path.lastIndexOf('/')
                                val nextPath = if (slash >= 0) item.path.substring(0, slash + 1) + newName else newName
                                item.copy(file = item.file.copy(name = newName), path = nextPath)
                            }
                        },
                    )
                }
                result = result?.let { cur ->
                    cur.copy(
                        exactDuplicates = updateGroups(cur.exactDuplicates),
                        suspectedDuplicates = updateGroups(cur.suspectedDuplicates),
                    )
                }
            },
            onTrashed = { fileId ->
                result = result?.let { cur ->
                    cur.copy(
                        exactDuplicates = cur.exactDuplicates.mapNotNull { g ->
                            val left = g.items.filter { it.file.id != fileId }
                            if (left.size >= 2) g.copy(items = left) else null
                        },
                        suspectedDuplicates = cur.suspectedDuplicates.mapNotNull { g ->
                            val left = g.items.filter { it.file.id != fileId }
                            if (left.size >= 2) g.copy(items = left) else null
                        },
                    )
                }
                selectedDupIds = selectedDupIds - fileId
            },
            onFilesChanged = onFilesChanged,
            onToast = { toast = it },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StorageCleanupContent(
    providerLabel: String,
    fingerprintLabel: String,
    scanRootId: String,
    scanRootName: String,
    scanning: Boolean,
    progress: StorageCleanupProgress?,
    result: StorageCleanupResult?,
    errorText: String,
    toast: String,
    selectedTab: Int,
    minSizeBytes: Long,
    includeSuspected: Boolean,
    selectedDupIds: Set<String>,
    selectedFolderIds: Set<String>,
    trashing: Boolean,
    showConfirmTrash: Boolean,
    onBack: () -> Unit,
    onSelectAllDrive: () -> Unit,
    onPickFolder: () -> Unit,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onTabChange: (Int) -> Unit,
    onMinSizeChange: (Long) -> Unit,
    onToggleSuspected: () -> Unit,
    onSmartSelect: (KeepStrategy) -> Unit,
    onClearDupSelection: () -> Unit,
    onToggleDupFile: (String) -> Unit,
    onOpenDirectory: ((FolderNavigationTarget) -> Unit)? = null,
    onInspectDupFile: (IndexedCloudFile) -> Unit = {},
    onSelectAllEmpty: () -> Unit,
    onSelectLeafEmpty: () -> Unit,
    onClearEmptySelection: () -> Unit,
    onToggleEmptyFolder: (String) -> Unit,
    onRequestTrash: () -> Unit,
    onDismissTrash: () -> Unit,
    onConfirmTrash: () -> Unit,
) {
    val displayedDupGroups = remember(result, minSizeBytes, includeSuspected) {
        val r = result ?: return@remember emptyList()
        buildList {
            addAll(StorageCleanupScanner.filterDuplicateGroups(r.exactDuplicates, minSizeBytes))
            if (includeSuspected) {
                addAll(StorageCleanupScanner.filterDuplicateGroups(r.suspectedDuplicates, minSizeBytes))
            }
        }
    }
    val allDisplayedDupItems = remember(displayedDupGroups) {
        displayedDupGroups.flatMap { it.items }.associateBy { it.file.id }
    }
    val effectiveSelectedDupIds = remember(selectedDupIds, allDisplayedDupItems) {
        selectedDupIds.intersect(allDisplayedDupItems.keys)
    }
    val selectedDupBytes = remember(effectiveSelectedDupIds, allDisplayedDupItems) {
        effectiveSelectedDupIds.sumOf { allDisplayedDupItems[it]?.file?.size ?: 0L }
    }
    val wipedGroupsCount = remember(displayedDupGroups, effectiveSelectedDupIds) {
        displayedDupGroups.count { g -> g.items.isNotEmpty() && g.items.all { it.file.id in effectiveSelectedDupIds } }
    }
    val effectiveTrashFolders = remember(result, selectedFolderIds) {
        val r = result ?: return@remember emptyList()
        StorageCleanupScanner.effectiveFoldersToTrash(r.emptyFolders, selectedFolderIds)
    }

    val activeSelectedCount = if (selectedTab == 0) effectiveSelectedDupIds.size else selectedFolderIds.size
    val showBottomBar = activeSelectedCount > 0 && !scanning

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "存储清理",
            onBack = onBack,
            modifier = Modifier.fillMaxSize(),
            actions = {
                Text(
                    text = providerLabel,
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = if (showBottomBar) 96.dp else Space.xxl),
            ) {
                // 顶部扫描配置卡
                item(key = "config_card") {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(Space.md),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                Text(
                                    text = "扫描范围",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = FontSize.caption,
                                )
                                Spacer(Modifier.width(4.dp))
                                ScopeChip("全盘", selected = scanRootId == "0", onClick = onSelectAllDrive)
                                ScopeChip(
                                    if (scanRootId == "0") "指定目录" else scanRootName,
                                    selected = scanRootId != "0",
                                    onClick = onPickFolder,
                                )
                            }

                            Text(
                                text = "盘内按 $fingerprintLabel + 文件大小精确查重，一次遍历同时检测嵌套空文件夹；所有清理默认移入回收站（可还原）。",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    text = if (scanning) "取消扫描" else if (result == null) "开始扫描" else "重新扫描",
                                    colors = if (scanning) ButtonDefaults.textButtonColors() else ButtonDefaults.textButtonColorsPrimary(),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = { if (scanning) onCancelScan() else onStartScan() },
                                )
                            }

                            if (scanning && progress != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                ) {
                                    CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                                    Text(
                                        text = "已扫 ${progress.scannedFolders} 目录 · ${progress.scannedFiles} 文件" +
                                            if (progress.incompleteFolders > 0) " · 异常 ${progress.incompleteFolders}" else "",
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (progress.currentPath.isNotBlank()) {
                                    Text(
                                        text = progress.currentPath,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (errorText.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(Radius.md))
                                        .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                                        .padding(horizontal = Space.sm, vertical = Space.xs),
                                ) {
                                    Text(errorText, color = MiuixTheme.colorScheme.error, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                if (toast.isNotBlank()) {
                    item(key = "toast") {
                        Spacer(Modifier.height(Space.xs))
                        PageMessage(message = toast, modifier = Modifier.padding(horizontal = Space.md))
                    }
                }

                if (result != null) {
                    item(key = "stats") {
                        Spacer(Modifier.height(Space.sm))
                        // 统计与不完整扫描警告
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "共扫 ${result.scannedFolders} 目录 · ${result.scannedFiles} 文件",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                            )
                            if (result.skippedSystemFolders > 0) {
                                Text(
                                    text = "· 已跳过 ${result.skippedSystemFolders} 系统目录",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }

                    if (result.incompleteFolders.isNotEmpty()) {
                        item(key = "incomplete_warn") {
                            Spacer(Modifier.height(Space.xs))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Space.md)
                                    .clip(RoundedCornerShape(Radius.md))
                                    .background(WarnAmberBg)
                                    .padding(horizontal = Space.sm, vertical = Space.xs),
                            ) {
                                Text(
                                    text = "有 ${result.incompleteFolders.size} 个目录未完整读取（已自动排除出空文件夹候选，避免误删）",
                                    color = WarnAmber,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                        }
                    }

                    item(key = "tabs") {
                        Spacer(Modifier.height(Space.sm))
                        // 两个 Tab
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.md)
                                .clip(RoundedCornerShape(Radius.md))
                                .background(MiuixTheme.colorScheme.surfaceContainer)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val dupTabLabel = "重复文件 (${displayedDupGroups.size} 组)"
                            val emptyTabLabel = "空文件夹 (${result.emptyFolders.size} 个)"
                            listOf(0 to dupTabLabel, 1 to emptyTabLabel).forEach { (idx, label) ->
                                val active = selectedTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(Radius.sm))
                                        .background(if (active) MiuixTheme.colorScheme.surface else Color.Transparent)
                                        .clickable { onTabChange(idx) }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 13.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(Space.sm))
                    }

                    if (selectedTab == 0) {
                        item(key = "dup_controls") {
                            // 体积过滤 & 疑似重复开关
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = Space.md),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MIN_SIZE_OPTIONS.forEach { (threshold, label) ->
                                    ScopeChip(label, selected = minSizeBytes == threshold) { onMinSizeChange(threshold) }
                                }
                                if (result.suspectedDuplicates.isNotEmpty()) {
                                    ScopeChip(
                                        "含疑似 (${result.suspectedDuplicates.size})",
                                        selected = includeSuspected,
                                        onClick = onToggleSuspected,
                                    )
                                }
                            }

                            Spacer(Modifier.height(Space.xs))

                            // 智能勾选行
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                KeepStrategy.entries.forEach { strategy ->
                                    ActionChip(strategy.label) { onSmartSelect(strategy) }
                                }
                                if (effectiveSelectedDupIds.isNotEmpty()) {
                                    ActionChip("清空勾选", onClick = onClearDupSelection)
                                }
                            }

                            if (onOpenDirectory != null) {
                                Spacer(Modifier.height(Space.xs))
                                Text(
                                    text = "勾选移入回收站 · 点击条目进入所在目录 · 点击 ⓘ 查看属性",
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.padding(horizontal = Space.md),
                                )
                            }

                            Spacer(Modifier.height(Space.sm))
                        }

                        if (displayedDupGroups.isEmpty()) {
                            item(key = "dup_empty") {
                                EmptyResultCard("未发现符合条件的重复文件")
                            }
                        } else {
                            items(
                                items = displayedDupGroups,
                                key = { it.key },
                            ) { group ->
                                DuplicateGroupCard(
                                    group = group,
                                    selectedIds = effectiveSelectedDupIds,
                                    onToggleFile = onToggleDupFile,
                                    onOpenDirectory = onOpenDirectory,
                                    onInspectFile = onInspectDupFile,
                                    modifier = Modifier.padding(horizontal = Space.md, vertical = 5.dp),
                                )
                            }
                        }
                    } else {
                        item(key = "empty_controls") {
                            // 空文件夹快捷操作
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                ActionChip("全选", onClick = onSelectAllEmpty)
                                ActionChip("仅选末级空目录", onClick = onSelectLeafEmpty)
                                if (selectedFolderIds.isNotEmpty()) {
                                    ActionChip("清空勾选", onClick = onClearEmptySelection)
                                }
                            }

                            Spacer(Modifier.height(Space.sm))
                        }

                        if (result.emptyFolders.isEmpty()) {
                            item(key = "empty_none") {
                                EmptyResultCard("太干净了，没有发现空文件夹")
                            }
                        } else {
                            itemsIndexed(
                                items = result.emptyFolders,
                                key = { _, entry -> entry.file.id },
                            ) { idx, entry ->
                                val isFirst = idx == 0
                                val isLast = idx == result.emptyFolders.lastIndex
                                val shape = RoundedCornerShape(
                                    topStart = if (isFirst) Radius.lg else 0.dp,
                                    topEnd = if (isFirst) Radius.lg else 0.dp,
                                    bottomStart = if (isLast) Radius.lg else 0.dp,
                                    bottomEnd = if (isLast) Radius.lg else 0.dp,
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md)
                                        .clip(shape)
                                        .background(MiuixTheme.colorScheme.surface),
                                ) {
                                    EmptyFolderRow(
                                        entry = entry,
                                        selected = entry.file.id in selectedFolderIds,
                                        onToggle = { onToggleEmptyFolder(entry.file.id) },
                                        onOpenDirectory = onOpenDirectory?.let { openDir -> { openDir(entry.toFolderTarget()) } },
                                    )
                                    if (!isLast) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = Space.md)
                                                .height(Control.hairline)
                                                .background(MiuixTheme.colorScheme.dividerLine),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部确认栏
        if (showBottomBar) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface)
                    .border(Control.hairline, MiuixTheme.colorScheme.dividerLine)
                    .navigationBarsPadding()
                    .padding(horizontal = Space.md, vertical = Space.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (selectedTab == 0) {
                                "已选 ${effectiveSelectedDupIds.size} 份 · 可释放 ${formatSize(selectedDupBytes)}"
                            } else {
                                "已选 ${selectedFolderIds.size} 个（合并提交 ${effectiveTrashFolders.size} 个顶层目录）"
                            },
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selectedTab == 0 && wipedGroupsCount > 0) {
                            Text(
                                text = "警告：有 $wipedGroupsCount 组被全部勾选，建议每组保留 1 份",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 11.5.sp,
                            )
                        } else {
                            Text(
                                text = "移入回收站，误删可随时还原",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                    TextButton(
                        text = "移入回收站",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                        onClick = onRequestTrash,
                    )
                }
            }
        }

        if (showConfirmTrash) {
            OverlayDialog(
                show = true,
                title = if (selectedTab == 0) "移入回收站（${effectiveSelectedDupIds.size} 份文件）？" else "移入回收站（${selectedFolderIds.size} 个空文件夹）？",
                onDismissRequest = onDismissTrash,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val body = if (selectedTab == 0) {
                        "将把已勾选的 ${effectiveSelectedDupIds.size} 份重复文件（预计释放 ${formatSize(selectedDupBytes)}）移入回收站，可在回收站还原。" +
                            if (wipedGroupsCount > 0) "\n\n注意：当前有 $wipedGroupsCount 组重复文件被全部选中，确认后这些组将不保留副本。" else ""
                    } else {
                        "将把已勾选的空文件夹（自动合并为 ${effectiveTrashFolders.size} 个顶层空目录）移入回收站，可在回收站还原。"
                    }
                    Text(
                        text = body,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.body,
                        lineHeight = 20.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        TextButton(
                            text = "取消",
                            enabled = !trashing,
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onDismissTrash,
                        )
                        TextButton(
                            text = if (trashing) "处理中…" else "确认移入回收站",
                            enabled = !trashing,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onConfirmTrash,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    selectedIds: Set<String>,
    onToggleFile: (String) -> Unit,
    onOpenDirectory: ((FolderNavigationTarget) -> Unit)? = null,
    onInspectFile: (IndexedCloudFile) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val allSelected = group.items.all { it.file.id in selectedIds }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f))
                    .padding(horizontal = Space.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = group.items.first().file.name,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (group.exactHashMatch) "精确匹配" else "疑似重复",
                            color = if (group.exactHashMatch) SafeGreen else WarnAmber,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (group.exactHashMatch) SafeGreenBg else WarnAmberBg)
                                .padding(horizontal = 5.dp, vertical = 1.5.dp),
                        )
                        Text(
                            text = "${group.items.size} 份 · 单份 ${formatSize(group.sizeBytes)} · 可省 ${formatSize(group.reclaimableBytes)}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (allSelected) {
                        Text(
                            text = "整组都已选中，建议取消保留 1 份",
                            color = MiuixTheme.colorScheme.error,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            group.items.forEachIndexed { idx, item ->
                val checked = item.file.id in selectedIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Space.sm, end = Space.xs, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onToggleFile(item.file.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Checkbox(
                            state = ToggleableState(checked),
                            onClick = { onToggleFile(item.file.id) },
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(Radius.sm))
                            .clickable {
                                if (onOpenDirectory != null) {
                                    onOpenDirectory(item.toFolderTarget())
                                } else {
                                    onToggleFile(item.file.id)
                                }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FileRowThumb(file = item.file, size = 36.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = item.file.name,
                                color = if (checked) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "位置:${item.displayFolderPath()}",
                                    color = if (onOpenDirectory != null) {
                                        MiuixTheme.colorScheme.primary
                                    } else {
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    },
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (onOpenDirectory != null) {
                                    Icon(
                                        MiuixSymbols.chevronForward,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                            val timeText = if (item.file.modifiedAt > 0L) formatShortDateTime(item.file.modifiedAt) else "未知时间"
                            Text(
                                text = if (checked) "$timeText · 将移入回收站" else "$timeText · 保留",
                                color = if (checked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onInspectFile(item) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.info,
                            contentDescription = "文件属性",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (idx < group.items.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.md)
                            .height(Control.hairline)
                            .background(MiuixTheme.colorScheme.dividerLine),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyFolderRow(
    entry: EmptyFolderEntry,
    selected: Boolean,
    onToggle: () -> Unit,
    onOpenDirectory: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Space.sm, end = Space.md, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Checkbox(
                state = ToggleableState(selected),
                onClick = onToggle,
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(Radius.sm))
                .clickable(onClick = onOpenDirectory ?: onToggle)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(MiuixSymbols.folder, null, tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.file.name,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = if (entry.hasEmptySubfolders) "含空子目录" else "空目录",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 10.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MiuixTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    )
                }
                Text(
                    text = entry.path,
                    color = if (onOpenDirectory != null) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onOpenDirectory != null) {
                Icon(
                    MiuixSymbols.chevronForward,
                    contentDescription = "进入目录",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyResultCard(message: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = Space.md),
            contentAlignment = Alignment.Center,
        ) {
            Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.body)
        }
    }
}

@Composable
private fun ScopeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun ActionChip(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.primary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
    )
}
