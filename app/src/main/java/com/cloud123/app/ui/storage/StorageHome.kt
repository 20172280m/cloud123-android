package com.cloud123.app.ui.storage

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.core.*
import com.cloud123.app.data.supportsIncrementalShareSave
import com.cloud123.app.model.Crumb
import com.cloud123.app.ui.share.relativeShareAge
import com.cloud123.app.ui.share.shortFolderTail
import com.cloud123.app.ui.share.toPreviewPanFile
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.ProviderFileFilters
import com.cloud123.app.model.UserProfile
import com.cloud123.app.ui.components.FileTypeFilterChipGrid
import com.cloud123.app.ui.components.StorageCategoryGrid
import com.cloud123.app.ui.components.TopBarProviderSwitcher
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.mine.MineViewModel
import com.cloud123.app.ui.theme.MiuixSymbols as S
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.cloud123.app.ui.components.HistoryCover
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal enum class StoragePage(val title: String) { HOME("网盘"), TRANSFER("传输"), SHARES("分享"), FILES("全部文件") }

internal data class OpenedFile(
    val file: PanFile,
    val opened: Long,
    val providerId: String = "",
    val owner: String = "",
) {
    val provider: CloudProvider?
        get() = providerId.takeIf { it.isNotBlank() }?.let { raw ->
            CloudProvider.entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        }
    val key: String get() = "$providerId:$owner:${file.id}"
}

internal object RecentFiles {
    private var version by mutableIntStateOf(0)
    private val prefs get() = AccountStorage.preferences(AppGraph.appContext, "yunhe_recent_files")
    private val inMemory = LinkedHashMap<String, PanFile>()
    fun list(): List<OpenedFile> {
        version
        return decodeRecentFiles(prefs.getString("list", null)).map { row ->
            inMemory[row.key]?.let { row.copy(file = it) } ?: row
        }
    }
    private fun update(rows: List<OpenedFile>) {
        inMemory.keys.retainAll(rows.map { it.key }.toSet())
        prefs.edit().putString("list", encodeRecentFiles(rows)).apply()
        version++
    }
    fun record(
        file: PanFile,
        provider: CloudProvider = AccountStorage.provider,
        owner: String = AccountStorage.namespace,
    ) {
        if (file.isFolder || file.trashed || !validCloudFileId(file.id, provider)) return
        val entry = OpenedFile(file, System.currentTimeMillis(), provider.id, owner)
        val rows = mergeRecentFile(list(), entry)
        inMemory[entry.key] = file
        update(rows)
    }
    fun remove(key: String) = update(list().filterNot { it.key == key })
    fun clear() = update(emptyList())
}

internal fun mergeRecentFile(rows: List<OpenedFile>, latest: OpenedFile) =
    listOf(latest) + rows.filterNot { it.key == latest.key }.take(19)

internal fun encodeRecentFiles(rows: List<OpenedFile>): String = org.json.JSONArray().apply {
    rows.take(20).forEach { row ->
        val file = row.file
        put(org.json.JSONObject().put("id", file.id).put("name", file.name).put("size", file.size)
            .put("parent", file.parentId).put("etag", file.etag).put("time", row.opened).put("modified", file.modifiedAt)
            .put("provider", row.providerId).put("owner", row.owner))
    }
}.toString()

internal fun decodeRecentFiles(raw: String?): List<OpenedFile> = runCatching {
    val rows = org.json.JSONArray(raw ?: "[]")
    (0 until minOf(20, rows.length())).mapNotNull { i ->
        val row = rows.optJSONObject(i) ?: return@mapNotNull null
        val id = row.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val size = row.optLong("size")
        val file = PanFile(id, row.optString("name"), false, size, size, row.optLong("modified"), 0L,
            false, row.optString("parent"), row.optString("etag"), "", "", "", 0, 0L, "")
        OpenedFile(file, row.optLong("time"), row.optString("provider"), row.optString("owner"))
    }
}.getOrDefault(emptyList())

private enum class Shortcut(val title: String, val symbol: ImageVector, val color: Color, val route: String) {
    OFFLINE("离线下载", S.cloudFill, Color(0xff377bff), "addOffline"),
    UPLOAD("上传文件", S.uploadCloud, Color(0xff00b99c), "addUpload"),
    SAVE("链接转存", S.link, Color(0xff8963fb), "sharedLink"),
    STARRED("星标文件", S.starFill, Color(0xffffab21), "pan115Starred"),
    CHAT("老乡", S.profile, Color(0xff3982ff), "pan115Chat"),
    FAVORITE("我的收藏", S.starFill, Color(0xffffab21), "favorites"),
    DOWNLOAD("已下载", S.download, Color(0xff438bff), "downloads"),
    HISTORY("播放记录", S.play, Color(0xffff5267), "playbackHistory"),
    SORT("媒体整理", S.folderFill, Color(0xff4b87ff), "organizeSettings"),
    TRASH("回收站", S.delete, Color(0xff8495ae), "trash"),
    MUSIC("音乐", S.music1, Color(0xffe86193), "music"),
    TAGS("我的标签", S.tags, Color(0xff5b7cef), "tags"),
    CLEAN("空间清理", S.visionSpark, Color(0xff21adaa), "storageCleanup"),
    SHARE("分享管理", S.share, Color(0xff6285ed), "shares"),
}

private val ink @Composable get() = MiuixTheme.colorScheme.onSurface
private val muted @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val panel @Composable get() = if (ink.luminance() > .45f) Color(0xff1d1e22) else Color.White
private val cardShape = RoundedCornerShape(21.dp)

@Composable
internal fun StorageHome(
    onFileFilter: (FileTypeFilter) -> Unit,
    page: StoragePage, active: Boolean, bottom: Dp, safeBox: Boolean, topRequest: Int,
    onPage: (StoragePage) -> Unit, onRoute: (String) -> Unit, onOpen: (PanFile) -> Unit,
    onPlayDirect: (PanFile, CloudProvider, String) -> Unit = { file, _, _ -> onOpen(file) },
    onSwitchProviderAndOpen: (CloudProvider, String, PanFile) -> Unit = { _, _, file -> onOpen(file) },
    onOpenSavedTransfers: (Int) -> Unit = {},
    onOpenFolder: (Crumb) -> Unit = {},
    content: @Composable (StoragePage) -> Unit,
) {
    val context = LocalContext.current
    val provider = AppGraph.provider.current
    val prefs = remember { context.getSharedPreferences("yunhe_storage_home", 0) }
    var warm by remember { mutableStateOf(prefs.getBoolean("warm", false)) }
    var showRecent by remember { mutableStateOf(prefs.getBoolean("recent", true)) }
    var showSavedTransfers by remember { mutableStateOf(prefs.getBoolean("saved_transfers", true)) }
    var transferCardTab by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val owner = AccountStorage.namespace
    val savedShareStore = remember(provider, owner) { AppGraph.savedShareLinksFor(owner) }
    val allSavedLinks by savedShareStore.items.collectAsStateWithLifecycle()
    val allSavedTransferred by savedShareStore.transferred.collectAsStateWithLifecycle()
    val updateSnapshots by AppGraph.incrementalShareSync.updateCache.snapshots.collectAsStateWithLifecycle()
    val cloudTransferredMap by AppGraph.incrementalShareSync.updateCache.cloudTransferred.collectAsStateWithLifecycle()
    val cloudSyncingProviders by AppGraph.incrementalShareSync.updateCache.cloudSyncing.collectAsStateWithLifecycle()
    var opening by remember(owner) { mutableStateOf(false) }

    LaunchedEffect(active, provider, owner) {
        if (active && provider.supportsIncrementalShareSave()) {
            runCatching {
                AppGraph.incrementalShareSync.refreshCloudHistory(
                    provider = provider,
                    store = savedShareStore,
                    account = owner,
                    force = false,
                )
            }
        }
    }
    fun openRecent(item: OpenedFile) {
        if (opening) return
        val file = item.file
        val targetProvider = item.provider ?: provider
        val targetOwner = item.owner
        val category = fileCategoryOf(file.name)
        val isDirectPlayableMedia = category == FileCategory.VIDEO || category == FileCategory.AUDIO
        if (targetProvider != provider) {
            val hasSession = AppGraph.authFor(targetProvider).currentTokenOrNull() != null
            if (!hasSession) {
                android.widget.Toast.makeText(
                    context,
                    "该文件来自${targetProvider.displayName}，请先切换到${targetProvider.displayName}登录",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                return
            }
            val verifiedNs = AppGraph.verifiedNamespace(targetProvider)
            if (targetOwner.isNotBlank() && verifiedNs != null && verifiedNs != targetOwner) {
                android.widget.Toast.makeText(
                    context,
                    "该记录属于${targetProvider.displayName}的其他账号",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                return
            }
            if (!isDirectPlayableMedia) {
                onSwitchProviderAndOpen(targetProvider, targetOwner, file)
                return
            }
            // 视频/音频直接按原记录所属网盘起播，不切换当前浏览页面所在网盘。
            val playOwner = verifiedNs ?: targetOwner.ifBlank { owner }
            opening = true
            scope.launch {
                try {
                    val resolved = com.cloud123.app.ui.components.resolveHistoryFile(
                        file = file,
                        owner = playOwner,
                        provider = targetProvider,
                        allowBackground = true,
                    )
                    if (owner == AccountStorage.namespace) {
                        val target = resolved ?: file
                        RecentFiles.record(target, targetProvider, playOwner)
                        onPlayDirect(target, targetProvider, playOwner)
                    }
                } finally { opening = false }
            }
            return
        }
        if (targetOwner.isNotBlank() && targetOwner != owner) {
            android.widget.Toast.makeText(
                context,
                "该记录属于${provider.displayName}的其他账号",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            return
        }
        opening = true
        scope.launch {
            try {
                val resolved = com.cloud123.app.ui.components.resolveHistoryFile(file, owner, provider)
                if (owner == AccountStorage.namespace) {
                    val target = resolved ?: file
                    val canOpen = resolved != null || file.downloadUrl.isNotEmpty() ||
                        file.s3KeyFlag.isNotEmpty() || isDirectPlayableMedia
                    if (canOpen) {
                        if (isDirectPlayableMedia) {
                            RecentFiles.record(target, provider, owner)
                            onPlayDirect(target, provider, owner)
                        } else {
                            onOpen(target)
                        }
                    } else {
                        android.widget.Toast.makeText(context, "暂时无法读取这个文件，请在网盘中确认", 0).show()
                    }
                }
            } finally { opening = false }
        }
    }
    fun toggleRecent() {
        showRecent = !showRecent
        prefs.edit().putBoolean("recent", showRecent).apply()
    }
    fun toggleSavedTransfers() {
        showSavedTransfers = !showSavedTransfers
        prefs.edit().putBoolean("saved_transfers", showSavedTransfers).apply()
    }
    var downloads by remember { mutableIntStateOf(0) }
    val uploads by remember { derivedStateOf { AppGraph.uploads.tasks.count { it.active } } }
    val currentDownloads = AppGraph.downloads
    LaunchedEffect(active, currentDownloads, page) {
        while (active) {
            downloads = runCatching { currentDownloads.snapshots().count { it.running } }.getOrDefault(0)
            delay(if (downloads > 0) 2000 else 5000)
        }
    }
    val accent by animateColorAsState(if (warm) Color(0xffbe8635) else Color(0xff397eff))
    val scroll = rememberScrollState()
    LaunchedEffect(topRequest) { if (topRequest > 0) scroll.animateScrollTo(0) }
    val options = remember(provider) {
        Shortcut.entries.filter { (it != Shortcut.OFFLINE || provider.supportsCloudOffline) &&
            ((it != Shortcut.STARRED && it != Shortcut.CHAT) || provider == CloudProvider.PAN115) }
            .sortedBy { it == Shortcut.FAVORITE && provider == CloudProvider.PAN115 }
    }
    val prefKey = "tools_" + provider.id
    var tools by remember(provider) { mutableStateOf(prefs.getString(prefKey, null)?.split(',')?.mapNotNull { value ->
        options.find { it.name == value }
    }?.distinct()?.take(8)?.takeIf { it.isNotEmpty() } ?: options.take(8)) }
    fun setTools(list: List<Shortcut>) {
        tools = list
        prefs.edit().putString(prefKey, list.joinToString(",") { it.name }).apply()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TopBarProviderSwitcher() }
            HeaderButton(S.search, "搜索文件") { onRoute("search") }
            HeaderButton(S.theme, "存储配色") { sheet = "color" }
            HeaderButton(S.more, "更多选项") { sheet = "more" }
        }
        StorageSectionBar(
            page = page,
            safeBox = safeBox,
            transferCount = uploads + downloads,
            accent = accent,
            onPage = onPage,
            onSafeBox = { onRoute("safebox") },
        )
        val vm: MineViewModel = viewModel(factory = viewModelFactory { initializer { MineViewModel(AppGraph.users) } })
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                    slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { width ->
                        val offset = (width * 0.14f).roundToInt()
                        if (forward) offset else -offset
                    })
                    .togetherWith(
                        fadeOut(tween(150, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { width ->
                                val offset = (width * 0.10f).roundToInt()
                                if (forward) -offset else offset
                            },
                    )
                    .using(SizeTransform(clip = false))
            },
            label = "storagePageTransition",
        ) { targetPage ->
            if (targetPage == StoragePage.HOME) {
                LaunchedEffect(uploads, active) { if (active && uploads == 0 && !vm.state.loading) vm.reload() }
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (provider == CloudProvider.PAN115) {
                        Pan115SpaceCard(active, uploads, vm.state.profile, accent, onFileFilter) { onPage(StoragePage.FILES) }
                    } else CapacityCard(
                        provider = provider,
                        profile = vm.state.profile,
                        loading = vm.state.loading,
                        accent = accent,
                        onFilter = onFileFilter,
                        onMoreCategories = { sheet = "categories" },
                    ) { onPage(StoragePage.FILES) }
                    Column(Modifier.fillMaxWidth().background(panel, cardShape).padding(horizontal = 11.dp, vertical = 12.dp)) {
                        SectionTitle("常用功能", "编辑", S.edit, true) { sheet = "edit" }
                        tools.chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { tool ->
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable {
                                        if (tool == Shortcut.STARRED) onFileFilter(FileTypeFilter.STARRED) else onRoute(tool.route)
                                    }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        ToolIcon(tool, if (warm) accent else tool.color)
                                        Spacer(Modifier.height(8.dp))
                                        Text(tool.title, fontSize = 13.sp, color = ink.copy(alpha = .82f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth().background(panel, cardShape).padding(horizontal = 11.dp, vertical = 10.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("最近打开", color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                            HeaderButton(if (showRecent) S.show else S.hide, if (showRecent) "隐藏最近打开" else "显示最近打开", ::toggleRecent)
                            HeaderButton(S.chevronForward, "查看全部最近打开") { sheet = "recent" }
                        }
                        val recent = if (showRecent) RecentFiles.list() else emptyList()
                        if (recent.isEmpty()) Text(if (showRecent) "打开过的网盘文件会显示在这里" else "最近文件已隐藏",
                            fontSize = 14.sp, color = muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp).fillMaxWidth()
                                .background(ink.copy(alpha = .035f), RoundedCornerShape(12.dp)).padding(vertical = 12.dp))
                        recent.take(3).forEach { item -> RecentRow(item, onOpen = ::openRecent) }
                    }
                    if (provider.supportsIncrementalShareSave()) {
                        val localProviderTransfers = remember(allSavedTransferred, provider) {
                            allSavedTransferred.filter { it.provider == provider }
                        }
                        val cloudProviderTransfers = remember(cloudTransferredMap, provider) {
                            cloudTransferredMap[provider].orEmpty()
                        }
                        val providerTransfers = remember(localProviderTransfers, cloudProviderTransfers) {
                            com.cloud123.app.data.mergeTransferredItems(localProviderTransfers, cloudProviderTransfers)
                        }
                        val isCloudLoading = provider in cloudSyncingProviders
                        val providerLinks = remember(allSavedLinks, provider, updateSnapshots) {
                            allSavedLinks.filter { it.provider == provider }.sortedWith(
                                compareByDescending<com.cloud123.app.data.SavedShareLink> {
                                    (updateSnapshots[it.id]?.remainingCount ?: 0) > 0
                                }.thenByDescending { maxOf(it.lastSyncAt, it.createdAt) },
                            )
                        }
                        val pendingUpdateCount = remember(providerLinks, updateSnapshots) {
                            providerLinks.sumOf { updateSnapshots[it.id]?.remainingCount ?: 0 }
                        }
                        Column(Modifier.fillMaxWidth().background(panel, cardShape).padding(horizontal = 11.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    Text(
                                        text = "转存",
                                        color = if (transferCardTab == 0) ink else muted,
                                        fontWeight = if (transferCardTab == 0) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 18.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { transferCardTab = 0 }
                                            .padding(vertical = 2.dp),
                                    )
                                    Text(
                                        text = if (pendingUpdateCount > 0) "有更新 $pendingUpdateCount" else "有更新",
                                        color = if (transferCardTab == 1) ink else muted,
                                        fontWeight = if (transferCardTab == 1) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 18.sp,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { transferCardTab = 1 }
                                            .padding(vertical = 2.dp),
                                    )
                                }
                                HeaderButton(
                                    if (showSavedTransfers) S.show else S.hide,
                                    if (showSavedTransfers) "隐藏转存卡片" else "显示转存卡片",
                                    ::toggleSavedTransfers,
                                )
                                HeaderButton(S.chevronForward, "查看全部转存") { onOpenSavedTransfers(transferCardTab) }
                            }
                            if (!showSavedTransfers) {
                                Text(
                                    "转存内容已隐藏",
                                    fontSize = 14.sp,
                                    color = muted,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier
                                        .padding(horizontal = 9.dp, vertical = 7.dp)
                                        .fillMaxWidth()
                                        .background(ink.copy(alpha = .035f), RoundedCornerShape(12.dp))
                                        .padding(vertical = 12.dp),
                                )
                            } else if (transferCardTab == 0) {
                                if (providerTransfers.isEmpty()) {
                                    Text(
                                        if (isCloudLoading) "正在同步${provider.displayName}转存记录…" else "通过链接转存的内容会显示在这里",
                                        fontSize = 14.sp,
                                        color = muted,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier
                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(ink.copy(alpha = .035f))
                                            .clickable { onOpenSavedTransfers(0) }
                                            .padding(vertical = 12.dp),
                                    )
                                } else {
                                    providerTransfers.take(3).forEach { item ->
                                        val previewFile = remember(item) { item.toPreviewPanFile() }
                                        val meta = listOf(
                                            formatShortDateTime(item.savedAt),
                                            if (item.isFolder) "文件夹" else if (item.size > 0L) formatSize(item.size) else "",
                                        ).filter { it.isNotBlank() }.joinToString("  ")
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable {
                                                    onOpenFolder(Crumb(item.targetFolderId, shortFolderTail(item.targetFolderLabel)))
                                                }
                                                .padding(horizontal = 9.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            com.cloud123.app.ui.components.FileTypeIcon(file = previewFile, size = 40.dp)
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(item.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Text(meta, fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            } else {
                                if (providerLinks.isEmpty()) {
                                    Text(
                                        if (isCloudLoading) "正在同步${provider.displayName}更新列表…" else "已存分享链接的更新会显示在这里",
                                        fontSize = 14.sp,
                                        color = muted,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        modifier = Modifier
                                            .padding(horizontal = 9.dp, vertical = 7.dp)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(ink.copy(alpha = .035f))
                                            .clickable { onOpenSavedTransfers(1) }
                                            .padding(vertical = 12.dp),
                                    )
                                } else {
                                    val isDarkCard = ink.luminance() > 0.45f
                                    val linkTint = if (isDarkCard) accent else Color(0xFFE08538)
                                    val linkBg = if (isDarkCard) accent.copy(alpha = 0.14f) else Color(0xFFFFF4E6)
                                    providerLinks.take(3).forEach { link ->
                                        val snap = updateSnapshots[link.id]
                                        val remain = snap?.remainingCount ?: 0
                                        val sub = when {
                                            snap?.expired == true || link.lastStatus == com.cloud123.app.data.SavedShareSyncStatus.EXPIRED -> "链接已失效"
                                            remain > 0 -> "发现 $remain 项新增 · 存至 ${shortFolderTail(link.targetFolderLabel)}"
                                            else -> "${relativeShareAge(if (link.lastSyncAt > 0L) link.lastSyncAt else link.createdAt)} · 存至 ${shortFolderTail(link.targetFolderLabel)}"
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { onOpenSavedTransfers(1) }
                                                .padding(horizontal = 9.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(linkBg),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(S.link, null, Modifier.size(19.dp), tint = linkTint)
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(link.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = sub,
                                                    fontSize = 12.sp,
                                                    color = if (remain > 0) linkTint else muted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else Box(Modifier.fillMaxSize()) { content(targetPage) }
        }
    }
    if (sheet.isNotBlank() && active) AppSheet(onDismiss = { sheet = "" }, scrollable = true) {
        fun close() { sheet = "" }
        @Composable fun entry(title: String, icon: ImageVector, value: String = "", action: () -> Unit) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = action).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(23.dp), tint = accent)
                Text(title, color = ink, fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Text(value, color = muted, fontSize = 14.sp)
            }
        }
        when (sheet) {
            "color" -> {
                listOf(false to "云合蓝", true to "暖金").forEach { (selected, label) ->
                    entry(label, S.theme, if (selected == warm) "使用中" else "") {
                        warm = selected
                        prefs.edit().putBoolean("warm", warm).apply()
                        close()
                    }
                }
            }
            "edit" -> {
                Text("按选择顺序排列，最多 8 项", fontSize = 14.sp, color = muted, modifier = Modifier.padding(12.dp))
                options.forEach { tool ->
                    val order = tools.indexOf(tool)
                    entry(tool.title, tool.symbol, if (order >= 0) (order + 1).toString() else "＋") {
                        if (order >= 0 && tools.size > 1) setTools(tools - tool)
                        else if (order < 0 && tools.size < 8) setTools(tools + tool)
                        else android.widget.Toast.makeText(context, if (order < 0) "请先移除一个常用功能" else "至少保留一项", 0).show()
                    }
                }
                entry("恢复默认", S.undo) { setTools(options.take(8)) }
                entry("完成", S.ok) { close() }
            }
            "categories" -> {
                val allCategories = remember(provider) { ProviderFileFilters.categoriesFor(provider) }
                Text(
                    "${provider.displayName} · 筛选类型（${allCategories.size} 类）",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = ink,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
                FileTypeFilterChipGrid(
                    options = allCategories,
                    selected = null,
                    onSelect = { filter -> close(); onFileFilter(filter) },
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }
            "recent" -> {
                val list = RecentFiles.list()
                if (list.isEmpty()) Text("还没有打开过文件", color = muted, modifier = Modifier.padding(16.dp))
                else entry("清空最近记录", S.delete) { RecentFiles.clear(); close() }
                list.forEach { item -> RecentRow(item, removable = true) { close(); openRecent(it) } }
            }
            else -> {
                if (provider == CloudProvider.PAN115) {
                    entry("老乡", S.profile) { close(); onRoute("pan115Chat") }
                    entry("星标文件", S.starFill) { close(); onFileFilter(FileTypeFilter.STARRED) }
                    entry("我的收藏", S.favorites) { close(); onRoute("favorites") }
                }
                entry("编辑常用功能", S.edit) { sheet = "edit" }
                entry("显示最近打开", if (showRecent) S.show else S.hide, if (showRecent) "已开启" else "已关闭") {
                    toggleRecent()
                    close()
                }
                if (provider.supportsIncrementalShareSave()) {
                    entry("显示转存卡片", if (showSavedTransfers) S.show else S.hide, if (showSavedTransfers) "已开启" else "已关闭") {
                        toggleSavedTransfers()
                        close()
                    }
                }
                entry("底栏设置", S.tune) { close(); onRoute("homeNav") }
                entry("设置", S.settings) { close(); onRoute("settings") }
            }
        }
    }
}

@Composable
private fun StorageSectionBar(
    page: StoragePage,
    safeBox: Boolean,
    transferCount: Int,
    accent: Color,
    onPage: (StoragePage) -> Unit,
    onSafeBox: () -> Unit,
) {
    val tabPages = remember { StoragePage.entries.filter { it != StoragePage.FILES } }
    val totalSlots = tabPages.size + if (safeBox) 1 else 0
    val selectedIndex = tabPages.indexOf(page).coerceAtLeast(0)
    val indicatorColor = if (ink.luminance() > 0.45f) {
        Color.White.copy(alpha = 0.13f)
    } else {
        ink.copy(alpha = 0.07f)
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .height(44.dp),
    ) {
        val tabWidth = maxWidth / totalSlots
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = 380f,
            ),
            label = "storageSectionOffset",
        )
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .fillMaxHeight()
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .background(indicatorColor, CircleShape),
        )
        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            tabPages.forEach { item ->
                StorageSectionItem(
                    label = item.title,
                    selected = page == item,
                    count = if (item == StoragePage.TRANSFER) transferCount else 0,
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { onPage(item) },
                )
            }
            if (safeBox) {
                StorageSectionItem(
                    label = "保险箱",
                    selected = false,
                    count = 0,
                    accent = accent,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = onSafeBox,
                )
            }
        }
    }
}

@Composable
private fun StorageSectionItem(
    label: String,
    selected: Boolean,
    count: Int,
    accent: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "storageSectionScale",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            selected -> ink
            pressed -> ink.copy(alpha = 0.78f)
            else -> muted
        },
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "storageSectionColor",
    )
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        if (count > 0) {
            Text(
                text = if (count > 99) "99+" else count.toString(),
                color = accent,
                fontSize = 11.sp,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .background(accent.copy(alpha = 0.11f), CircleShape)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, title: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp, 48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, title, Modifier.size(23.dp), tint = ink)
    }
}

@Composable
private fun SectionTitle(title: String, action: String, symbol: ImageVector, iconFirst: Boolean, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 41.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ink, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Row(Modifier.clickable(onClick = click).padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (iconFirst) Icon(symbol, null, Modifier.size(14.dp), tint = muted)
            Text(action, color = muted, fontSize = 13.sp)
            if (!iconFirst) Icon(symbol, null, Modifier.size(13.dp), tint = muted)
        }
    }
}

@Composable
internal fun CapacitySubtitle(used: Long, total: Long, loading: Boolean) {
    if (total > 0) {
        val remaining = (total - used).coerceAtLeast(0L)
        Text("已用 ${formatSize(used)} / ${formatSize(total)}", fontSize = 13.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text("剩余 ${formatSize(remaining)}", fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        Text(if (loading) "正在读取容量…" else "查看网盘目录", fontSize = 13.sp, color = muted, maxLines = 1)
    }
}

@Composable
private fun CapacityCard(
    provider: CloudProvider,
    profile: UserProfile?,
    loading: Boolean,
    accent: Color,
    onFilter: (FileTypeFilter) -> Unit,
    onMoreCategories: () -> Unit,
    click: () -> Unit,
) {
    val base = panel
    val ratio by animateFloatAsState(profile?.usedRatio ?: 0f)
    val homeCategories = remember(provider) { ProviderFileFilters.homeCategoriesFor(provider) }
    val hasMore = remember(provider) { ProviderFileFilters.hasMoreHomeCategories(provider) }
    val used = profile?.spaceUsed ?: 0L
    val total = profile?.spaceTotal ?: 0L
    if (homeCategories.isEmpty()) {
        Row(Modifier.fillMaxWidth().clip(cardShape).background(Brush.horizontalGradient(listOf(base, lerp(base, accent, .10f))))
            .clickable(onClick = click).heightIn(min = 134.dp).padding(horizontal = 21.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("全部文件", fontWeight = FontWeight.Bold, color = ink, fontSize = 21.sp)
                    Icon(S.chevronForward, null, Modifier.padding(start = 8.dp).size(15.dp), tint = ink)
                }
                Spacer(Modifier.height(7.dp))
                CapacitySubtitle(used = used, total = total, loading = loading)
                if (total > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(accent.copy(alpha = .13f))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(Brush.horizontalGradient(listOf(lerp(accent, Color.White, .34f), accent)), CircleShape))
                        }
                        Text("${(ratio * 100).roundToInt()}%", modifier = Modifier.padding(start = 10.dp), color = accent, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.width(18.dp))
            CloudFolder(accent, Modifier.width(104.dp).height(88.dp))
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(cardShape)
            .background(Brush.horizontalGradient(listOf(base, lerp(base, accent, .09f))))
            .padding(top = 9.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("全部文件", fontWeight = FontWeight.Bold, color = ink, fontSize = 21.sp)
                    Icon(S.chevronForward, null, Modifier.padding(start = 8.dp).size(15.dp), tint = ink)
                }
                Spacer(Modifier.height(6.dp))
                CapacitySubtitle(used = used, total = total, loading = loading)
            }
            CloudFolder(accent, Modifier.size(86.dp, 72.dp))
        }
        if (total > 0) {
            Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(accent.copy(alpha = .13f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).background(Brush.horizontalGradient(listOf(lerp(accent, Color.White, .34f), accent)), CircleShape))
                }
                Text("${(ratio * 100).roundToInt()}%", modifier = Modifier.padding(start = 10.dp), color = accent, fontSize = 13.sp)
            }
        }
        StorageCategoryGrid(
            options = homeCategories,
            hasMore = hasMore,
            accent = accent,
            onSelect = onFilter,
            onMore = onMoreCategories,
        )
    }
}

@Composable
internal fun CloudFolder(accent: Color, modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width / 108f, size.height / 90f, pivot = Offset.Zero) {
            drawOval(Brush.radialGradient(listOf(accent.copy(alpha = .22f), Color.Transparent), Offset(56f,80f),48f), Offset(7f,72f), Size(96f,14f))
            rotate(-7f, Offset(54f,46f)) {
                val light = lerp(accent,Color(0xffbdeaff),.54f)
                drawRoundRect(light, Offset(6f,8f), Size(43f,28f), CornerRadius(10f))
                drawRoundRect(accent, Offset(6f,16f), Size(96f,61f), CornerRadius(11f))
                rotate(11f, Offset(50f,39f)) { drawRoundRect(lerp(light,Color.White,.54f), Offset(20f,10f),Size(70f,42f),CornerRadius(6f)) }
                rotate(3f, Offset(50f,39f)) { drawRoundRect(Color.White, Offset(14f,14f),Size(80f,43f),CornerRadius(6f)) }
                drawRoundRect(Brush.verticalGradient(listOf(light,accent),24f,75f),Offset(6f,25f),Size(95f,53f),CornerRadius(10f))
                drawCircle(Color.White, 11f, Offset(53f,48f))
                drawRoundRect(Color.White, Offset(34f,47f), Size(39f,16f), CornerRadius(10f))
            }
        }
    }
}

@Composable
private fun ToolIcon(tool: Shortcut, tint: Color) {
    val plain = tool in listOf(Shortcut.STARRED, Shortcut.FAVORITE, Shortcut.SAVE, Shortcut.SORT, Shortcut.TRASH, Shortcut.OFFLINE)
    val shape = if (tool in listOf(Shortcut.HISTORY, Shortcut.DOWNLOAD)) CircleShape else RoundedCornerShape(8.dp)
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        if (!plain) Box(Modifier.size(28.dp).background(Brush.verticalGradient(listOf(lerp(tint, Color.White, .24f), tint)), shape))
        Icon(tool.symbol, null, Modifier.size(if (plain) 32.dp else 19.dp), tint = if (plain) tint else Color.White)
        if (tool == Shortcut.OFFLINE) Icon(S.download, null, Modifier.size(15.dp), tint = Color.White)
        if (tool == Shortcut.SORT) Icon(S.visionSpark, null, Modifier.size(14.dp), tint = Color.White)
    }
}

@Composable
private fun RecentRow(item: OpenedFile, removable: Boolean = false, onOpen: (OpenedFile) -> Unit) {
    val file = item.file
    val coverProvider = item.provider ?: AccountStorage.provider
    val coverOwner = item.owner.ifBlank { AccountStorage.namespace }
    val meta = buildString {
        item.provider?.let { append(it.shortLabel).append("  ·  ") }
        append(formatShortDateTime(item.opened))
        append("  ·  ")
        append(formatSize(file.size))
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onOpen(item) }
        .padding(horizontal = 9.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(11.dp)).background(MiuixTheme.colorScheme.secondaryContainer)) {
            HistoryCover(
                file = file,
                modifier = Modifier.fillMaxSize(),
                provider = coverProvider,
                owner = coverOwner,
                legacyOwnerLookup = item.owner.isBlank(),
            )
            if (fileCategoryOf(file.name) == FileCategory.VIDEO) {
                Icon(S.play, null, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(17.dp)
                    .background(Color.Black.copy(alpha = .45f), CircleShape).padding(3.dp), tint = Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(file.name, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(meta, fontSize = 12.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (removable) HeaderButton(S.close1, "移除记录") { RecentFiles.remove(item.key) }
    }
}
