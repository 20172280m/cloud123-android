package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.AppGraph
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.LumenTransferMode
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.EmbyLookupResult
import com.cloud123.app.data.EmbyQuery
import com.cloud123.app.data.LumenApi
import com.cloud123.app.data.LumenAuthRequiredException
import com.cloud123.app.data.LumenCategory
import com.cloud123.app.data.LumenDetail
import com.cloud123.app.data.LumenHighlightKind
import com.cloud123.app.data.LumenItem
import com.cloud123.app.data.LumenSort
import com.cloud123.app.data.LumenSubtitleTrack
import com.cloud123.app.data.LumenTransferManager
import com.cloud123.app.data.LumenTransferState
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.files.CloudFolderPickerSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 光影阁（LUMEN）资源板块：口令加密登录、本机版本缓存、分类海报墙与后台自动转存。 */
@Composable
internal fun LumenSection(
    bottomClearance: Dp,
    headerContent: @Composable () -> Unit,
    onOpenDetail: (LumenItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasCreds by remember { mutableStateOf(LumenCredentialStore.hasCredentials()) }
    var allItems by remember { mutableStateOf<List<LumenItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf("") }
    var loggingIn by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(LumenCategory.ALL) }
    var sort by remember { mutableStateOf(LumenSort.NEWEST) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var folderPickerSlotIndex by remember { mutableIntStateOf(-1) }

    fun fetchCatalog(forceRefresh: Boolean = false) {
        if (loading) return
        loading = true
        errorText = ""
        authError = ""
        scope.launch {
            runCatching { LumenApi.loadCatalog(context, forceRefresh = forceRefresh) }
                .onSuccess { list ->
                    allItems = list
                    hasCreds = true
                    loading = false
                    if (forceRefresh) onShowToast("已更新片库（${list.size} 部）")
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    loading = false
                    if (err is LumenAuthRequiredException) {
                        hasCreds = false
                        authError = err.message.orEmpty()
                    } else {
                        errorText = err.message ?: "加载光影阁片库失败"
                    }
                }
        }
    }

    LaunchedEffect(hasCreds) {
        if (hasCreds && allItems.isEmpty()) {
            fetchCatalog(forceRefresh = false)
        }
    }

    val filtered = remember(allItems, category, query, sort) {
        LumenApi.filterAndSort(allItems, category, query, sort)
    }
    val activeJobs = LumenTransferManager.activeCount()
    val baseReferer = remember(LumenCredentialStore.revision) { "${LumenCredentialStore.loadBaseUrl()}/" }
    val embyIndexVersion = EmbyLibraryManager.indexVersion

    LaunchedEffect(EmbyCredentialStore.revision) {
        EmbyLibraryManager.ensureLoaded(context)
    }

    Column(Modifier.fillMaxSize()) {
        headerContent()

        if (!hasCreds) {
            LumenLoginPane(
                busy = loggingIn,
                errorText = authError,
                bottomClearance = bottomClearance,
                onLogin = { url, code ->
                    loggingIn = true
                    authError = ""
                    scope.launch {
                        runCatching { LumenApi.login(code, url) }
                            .onSuccess {
                                loggingIn = false
                                hasCreds = true
                                allItems = emptyList()
                                fetchCatalog(forceRefresh = false)
                            }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                loggingIn = false
                                authError = err.message ?: "登录失败，请检查站点地址与访问口令"
                            }
                    }
                },
            )
        } else {
            LumenCatalogContent(
                query = query,
                onQueryChange = { query = it },
                category = category,
                onCategoryChange = { category = it },
                sort = sort,
                onSortToggle = {
                    val entries = LumenSort.entries
                    sort = entries[(entries.indexOf(sort) + 1) % entries.size]
                },
                items = filtered,
                totalCount = allItems.size,
                loading = loading,
                errorText = errorText,
                activeJobs = activeJobs,
                baseReferer = baseReferer,
                bottomClearance = bottomClearance,
                transferStates = LumenTransferManager.states,
                embyIndexVersion = embyIndexVersion,
                onRefresh = { fetchCatalog(forceRefresh = true) },
                onRetry = { fetchCatalog(forceRefresh = false) },
                onOpenSettings = { showAccountDialog = true },
                onOpenDetail = onOpenDetail,
            )
        }
    }

    if (showAccountDialog) {
        val folderCount = remember(LumenCredentialStore.revision) { LumenCredentialStore.loadTargetFolderCount() }
        val folderSlots = remember(LumenCredentialStore.revision, folderCount) {
            LumenCredentialStore.loadTargetFolderSlots(folderCount)
        }
        LumenAccountDialog(
            targetFolderCount = folderCount,
            folderSlotNames = folderSlots.map { it?.second.orEmpty() },
            onFolderCountChange = { count ->
                LumenCredentialStore.saveTargetFolderCount(count)
            },
            onPickFolderAt = { slotIdx ->
                showAccountDialog = false
                if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                    onShowToast("请先登录 123 云盘后再选择保存目录")
                } else {
                    folderPickerSlotIndex = slotIdx
                }
            },
            onDismiss = { showAccountDialog = false },
            onSave = { newUrl, newPass ->
                showAccountDialog = false
                if (newPass.isNotBlank()) {
                    loggingIn = true
                    scope.launch {
                        runCatching { LumenApi.login(newPass, newUrl) }
                            .onSuccess {
                                loggingIn = false
                                LumenApi.clearMemoryCache(context)
                                allItems = emptyList()
                                hasCreds = true
                                fetchCatalog(forceRefresh = true)
                            }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                loggingIn = false
                                onShowToast(err.message ?: "更新口令失败")
                            }
                    }
                } else {
                    LumenCredentialStore.saveBaseUrl(newUrl)
                    onShowToast("已保存站点地址")
                }
            },
            onLogout = {
                showAccountDialog = false
                scope.launch {
                    LumenApi.logout()
                    LumenApi.clearMemoryCache(context)
                    allItems = emptyList()
                    hasCreds = false
                    query = ""
                    onShowToast("已清除光影阁口令与登录态")
                }
            },
        )
    }

    if (folderPickerSlotIndex >= 0) {
        val slotIdx = folderPickerSlotIndex
        CloudFolderPickerSheet(
            title = if (slotIdx == 0) "选择 123 云盘默认保存目录" else "选择 123 云盘保存目录 ${slotIdx + 1}",
            confirmText = if (slotIdx == 0) "设为默认目录" else "设为目录 ${slotIdx + 1}",
            backend = AppGraph.cloud123Files,
            onDismiss = { folderPickerSlotIndex = -1 },
            onPick = { id, name ->
                onShowToast(saveLumenFolderSlotChecked(slotIdx, id, name))
            },
        )
    }
}

@Composable
internal fun LumenCatalogContent(
    query: String,
    onQueryChange: (String) -> Unit,
    category: LumenCategory,
    onCategoryChange: (LumenCategory) -> Unit,
    sort: LumenSort,
    onSortToggle: () -> Unit,
    items: List<LumenItem>,
    totalCount: Int,
    loading: Boolean,
    errorText: String,
    activeJobs: Int,
    baseReferer: String,
    bottomClearance: Dp,
    transferStates: Map<String, LumenTransferState>,
    embyIndexVersion: Int = 0,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDetail: (LumenItem) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        HgemeCompactSearchInput(
            value = query,
            placeholder = "搜索片名 / 拼音 / 演员 / 导演",
            onValueChange = onQueryChange,
            onSearch = {},
            onClear = { onQueryChange("") },
            modifier = Modifier.weight(1f),
        )
        PageIconButton(onClick = onRefresh, enabled = !loading) {
            Icon(MiuixSymbols.refresh, "刷新片库", Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurface)
        }
        PageIconButton(onClick = onOpenSettings) {
            Icon(MiuixSymbols.profileOutline, "光影阁设置", Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurface)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.md, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LumenCategory.entries.forEach { cat ->
            val selected = cat == category
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(
                        if (selected) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    )
                    .clickable { onCategoryChange(cat) }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = cat.label,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(MiuixTheme.colorScheme.secondaryContainer)
                .clickable(onClick = onSortToggle)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(
                text = "排序：${sort.label}",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }

    if (activeJobs > 0) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            CircularProgressIndicator(size = 13.dp, strokeWidth = 1.8.dp)
            Text(
                text = "正在后台自动转存 $activeJobs 部影片到 123 云盘…",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.primary,
            )
        }
    } else {
        Spacer(Modifier.height(4.dp))
    }

    when {
        loading && totalCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(size = 26.dp)
                Spacer(Modifier.height(Space.xs))
                Text("正在同步光影阁片库…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
        errorText.isNotEmpty() && totalCount == 0 -> Column(
            modifier = Modifier.fillMaxSize().padding(Space.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(errorText, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(Space.sm))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
            ) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
        }
        items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("没有找到匹配的影片", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        else -> LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = Space.md,
                end = Space.md,
                top = Space.xs,
                bottom = bottomClearance + Space.lg,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(3) }, key = "_summary") {
                Text(
                    text = "共 ${items.size} 部",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            items(items, key = { it.id }) { item ->
                val inEmby = remember(item.id, item.tmdbId, item.imdbId, embyIndexVersion) {
                    EmbyLibraryManager.findInIndex(
                        tmdbId = item.tmdbId,
                        imdbId = item.imdbId,
                        title = item.titleZh,
                        originalTitle = item.titleEn.ifBlank { item.titleOriginal },
                        year = item.year,
                        mediaType = item.mediaType,
                    ) != null
                }
                LumenPosterCard(
                    item = item,
                    baseReferer = baseReferer,
                    transferState = transferStates[item.id] ?: LumenTransferState.Idle,
                    inEmby = inEmby,
                    onClick = { onOpenDetail(item) },
                )
            }
        }
    }
}

@Composable
private fun LumenLoginPane(
    busy: Boolean,
    errorText: String,
    bottomClearance: Dp,
    onLogin: (String, String) -> Unit,
) {
    var passcode by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf(LumenCredentialStore.loadBaseUrl()) }
    var showUrl by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.xl, vertical = Space.xl)
            .padding(bottom = bottomClearance),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
            cornerRadius = 20.dp,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(Space.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Text("光影阁 · LUMEN", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    "私人影库，点击即后台转存 123 云盘（口令仅加密保存在本机）",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextField(
                    value = passcode,
                    onValueChange = { passcode = it },
                    label = "访问口令",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showUrl) {
                    TextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = "站点地址",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (errorText.isNotBlank()) {
                    Text(errorText, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                }
                val canSubmit = !busy && passcode.isNotBlank()
                Button(
                    onClick = { onLogin(baseUrl, passcode) },
                    enabled = canSubmit,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) {
                    Text(
                        if (busy) "登录中…" else "进入影库",
                        color = if (canSubmit) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                TextButton(
                    text = if (showUrl) "收起站点地址" else "自定义站点地址",
                    onClick = { showUrl = !showUrl },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@Composable
private fun LumenPosterCard(
    item: LumenItem,
    baseReferer: String,
    transferState: LumenTransferState,
    inEmby: Boolean = false,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var useFallback by remember(item.id) { mutableStateOf(false) }
    val modelUrl = if (useFallback) item.cardPosterFallback else item.cardPosterUrl

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.secondaryContainer),
        ) {
            if (modelUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(modelUrl)
                        .addHeader("Referer", baseReferer)
                        .crossfade(true)
                        .build(),
                    contentDescription = item.displayTitle,
                    contentScale = ContentScale.Crop,
                    onError = {
                        if (!useFallback && item.cardPosterFallback != item.cardPosterUrl) {
                            useFallback = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (item.ratings.primaryScore > 0.0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "%.1f".format(item.ratings.primaryScore),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFFD166),
                    )
                }
            }
            when (transferState) {
                is LumenTransferState.Running -> Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        size = 11.dp,
                        strokeWidth = 1.6.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = Color.White),
                    )
                }
                is LumenTransferState.Succeeded -> Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MiuixTheme.colorScheme.primary)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("已存", fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onPrimary)
                }
                is LumenTransferState.Pending -> Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("转存中", fontSize = 9.5.sp, color = Color.White)
                }
                is LumenTransferState.Failed -> Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MiuixTheme.colorScheme.error)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("待处理", fontSize = 9.5.sp, color = Color.White)
                }
                LumenTransferState.Idle -> Unit
            }
            if (inEmby) {
                EmbyInLibraryBadge(modifier = Modifier.align(Alignment.BottomStart))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = item.displayTitle,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = buildList {
            if (item.year > 0) add(item.year.toString())
            if (item.episodes > 0) add("${item.episodes}集")
            else if (item.share.totalSize.isNotBlank()) add(item.share.totalSize)
        }.joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun LumenDetailScreen(
    item: LumenItem,
    bottomClearance: Dp,
    onClose: () -> Unit,
    onOpenShareLink: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var detail by remember(item.id) { mutableStateOf<LumenDetail?>(null) }
    var loadingDetail by remember(item.id) { mutableStateOf(true) }
    var folderPickerSlotIndex by remember { mutableIntStateOf(-1) }
    var embyRefreshSeq by remember(item.id) { mutableIntStateOf(0) }
    var embyResult by remember(item.id) {
        mutableStateOf<EmbyLookupResult>(
            if (EmbyCredentialStore.isConfigured()) EmbyLookupResult.Loading else EmbyLookupResult.NotConfigured,
        )
    }

    val defaultFolderCount = remember(LumenCredentialStore.revision) { LumenCredentialStore.loadTargetFolderCount() }
    var activeFolderCount by remember(item.id, defaultFolderCount) { mutableIntStateOf(defaultFolderCount) }
    val multiOptionCount = remember(defaultFolderCount) { defaultFolderCount.coerceAtLeast(2) }
    val activeSlots = remember(LumenCredentialStore.revision, activeFolderCount) {
        LumenCredentialStore.loadTargetFolderSlots(activeFolderCount)
    }
    val transferState = LumenTransferManager.stateOf(item.id)
    val baseReferer = remember(LumenCredentialStore.revision) { "${LumenCredentialStore.loadBaseUrl()}/" }
    val embyCredRevision = EmbyCredentialStore.revision

    LaunchedEffect(item.id, embyRefreshSeq, embyCredRevision) {
        if (!EmbyCredentialStore.isConfigured()) {
            embyResult = EmbyLookupResult.NotConfigured
            return@LaunchedEffect
        }
        embyResult = EmbyLookupResult.Loading
        embyResult = EmbyLibraryManager.lookupDetail(
            query = EmbyQuery(
                tmdbId = item.tmdbId,
                imdbId = item.imdbId,
                title = item.titleZh,
                originalTitle = item.titleEn.ifBlank { item.titleOriginal },
                year = item.year,
                mediaType = item.mediaType,
            ),
            forceRefresh = embyRefreshSeq > 0,
        )
    }

    LaunchedEffect(item.id) {
        loadingDetail = true
        runCatching { LumenApi.fetchDetail(item.id) }
            .onSuccess {
                detail = it
                loadingDetail = false
            }
            .onFailure {
                loadingDetail = false
            }
    }

    FullScreenLayer(onClose = onClose) {
        LumenDetailContent(
            item = item,
            detail = detail,
            loadingDetail = loadingDetail,
            activeFolderCount = activeFolderCount,
            multiOptionCount = multiOptionCount,
            folderSlotNames = activeSlots.map { it?.second.orEmpty() },
            transferState = transferState,
            baseReferer = baseReferer,
            bottomClearance = bottomClearance,
            embyResult = embyResult,
            onRefreshEmby = { embyRefreshSeq += 1 },
            onClose = onClose,
            onActiveFolderCountChange = { next ->
                activeFolderCount = next.coerceIn(
                    LumenCredentialStore.MIN_TARGET_FOLDER_COUNT,
                    LumenCredentialStore.MAX_TARGET_FOLDER_COUNT,
                )
            },
            onPickFolderAt = { slotIdx ->
                if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                    onShowToast("请先登录 123 云盘后再选择保存目录")
                } else {
                    folderPickerSlotIndex = slotIdx
                }
            },
            onStartTransfer = {
                val missingIdx = activeSlots.indexOfFirst { it == null || it.first.isBlank() }
                if (missingIdx >= 0) {
                    if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                        onShowToast("请先登录 123 云盘后再选择保存目录")
                    } else {
                        onShowToast("请先选择保存目录 ${missingIdx + 1}")
                        folderPickerSlotIndex = missingIdx
                    }
                } else {
                    LumenTransferManager.startTransfer(item, targetCountOverride = activeFolderCount)
                }
            },
            onOpenShareLink = onOpenShareLink,
            onCopyLink = { url ->
                clipboard.setText(AnnotatedString(url))
                onShowToast("已复制 123 云盘转存链接")
            },
            onOpenBrowser = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure { onShowToast("未找到可用浏览器") }
            },
        )
    }

    if (folderPickerSlotIndex >= 0) {
        val slotIdx = folderPickerSlotIndex
        CloudFolderPickerSheet(
            title = if (slotIdx == 0) "选择 123 云盘保存目录" else "选择 123 云盘保存目录 ${slotIdx + 1}",
            confirmText = if (slotIdx == 0) "保存至此目录" else "保存至目录 ${slotIdx + 1}",
            backend = AppGraph.cloud123Files,
            onDismiss = { folderPickerSlotIndex = -1 },
            onPick = { id, name ->
                onShowToast(saveLumenFolderSlotChecked(slotIdx, id, name, activeCount = activeFolderCount))
            },
        )
    }
}

/** 紧凑一屏式详情内容：封面、名称、规格、评分、保存目录与转存按钮全部在首屏可见，无需下滑。 */
@Composable
internal fun LumenDetailContent(
    item: LumenItem,
    detail: LumenDetail?,
    loadingDetail: Boolean,
    activeFolderCount: Int = 1,
    multiOptionCount: Int = 2,
    folderSlotNames: List<String> = listOf("全部文件"),
    transferState: LumenTransferState,
    baseReferer: String,
    bottomClearance: Dp,
    embyResult: EmbyLookupResult = EmbyLookupResult.NotConfigured,
    onRefreshEmby: () -> Unit = {},
    onClose: () -> Unit,
    onActiveFolderCountChange: (Int) -> Unit = {},
    onPickFolderAt: (Int) -> Unit = {},
    onStartTransfer: () -> Unit,
    onOpenShareLink: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onOpenBrowser: (String) -> Unit,
) {
    val context = LocalContext.current
    var showMediaInfo by remember(item.id) { mutableStateOf(true) }
    var expandOverview by remember(item.id) { mutableStateOf(false) }
    var posterFallback by remember(item.id) { mutableStateOf(false) }
    var backdropFallback by remember(item.id) { mutableStateOf(false) }

    val overview = detail?.overview?.ifBlank { item.overview } ?: item.overview
    val directors = detail?.directors?.ifBlank { item.directors } ?: item.directors
    val cast = detail?.cast?.ifBlank { item.cast } ?: item.cast
    val share = detail?.share?.takeIf { it.totalSize.isNotBlank() || it.quality.isNotBlank() } ?: item.share
    val ratings = detail?.ratings?.takeIf { it.primaryScore > 0.0 } ?: item.ratings
    val shareUrl = when (transferState) {
        is LumenTransferState.Running -> transferState.url
        is LumenTransferState.Succeeded -> transferState.url
        is LumenTransferState.Pending -> transferState.url
        is LumenTransferState.Failed -> transferState.url
        LumenTransferState.Idle -> ""
    }
    val isRunning = transferState is LumenTransferState.Running

    PageScaffold(
        title = item.displayTitle,
        compact = true,
        onBack = onClose,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = bottomClearance + Space.md),
        ) {
            // 紧凑首屏头图：左竖版大封面 + 右上评分徽章卡 + 片名/类型/规格微标签/体积码率，一屏直达操作区
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 172.dp),
            ) {
                val bdUrl = if (backdropFallback) item.backdropFallback else item.backdropUrl
                if (bdUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(bdUrl)
                            .addHeader("Referer", baseReferer)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        onError = { if (!backdropFallback && item.backdropFallback != item.backdropUrl) backdropFallback = true },
                        modifier = Modifier.matchParentSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MiuixTheme.colorScheme.background.copy(alpha = 0.66f),
                                    MiuixTheme.colorScheme.background.copy(alpha = 0.88f),
                                    MiuixTheme.colorScheme.background,
                                ),
                            ),
                        ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    val psUrl = if (posterFallback) item.cardPosterFallback else item.detailPosterUrl
                    Box(
                        modifier = Modifier
                            .size(width = 104.dp, height = 156.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.secondaryContainer),
                    ) {
                        if (psUrl.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(psUrl)
                                    .addHeader("Referer", baseReferer)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = item.displayTitle,
                                contentScale = ContentScale.Crop,
                                onError = { if (!posterFallback && item.cardPosterFallback != item.detailPosterUrl) posterFallback = true },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    val isDarkSurface = MiuixTheme.colorScheme.background.luminance() < 0.5f
                    val ratingEntries = buildList {
                        if (ratings.douban > 0.0) add("豆瓣" to ratings.douban)
                        if (ratings.imdb > 0.0) add("IMDb" to ratings.imdb)
                        if (ratings.tmdb > 0.0) add("TMDB" to ratings.tmdb)
                    }
                    val durationText = remember(detail?.mediaInfo, detail?.episodeRunTimeMin) {
                        detail?.mediaInfo?.durationLabel.orEmpty().ifBlank {
                            val epMin = detail?.episodeRunTimeMin ?: 0
                            if (epMin > 0) "单集 ${epMin}m" else ""
                        }
                    }
                    val bitrateText = remember(detail?.mediaInfo) {
                        detail?.mediaInfo?.bitrateLabel.orEmpty()
                    }
                    val releaseGroup = remember(detail?.mediaInfo) {
                        detail?.mediaInfo?.releaseGroup.orEmpty()
                    }
                    val highlightBadges = remember(detail?.mediaInfo, share.quality) {
                        detail?.mediaInfo?.highlightBadges(share.quality).orEmpty()
                    }
                    val showGroupTag = releaseGroup.isNotBlank() && !share.quality.contains(releaseGroup, ignoreCase = true)

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // 片名 + 英文原名同基线混排，避免短片名右侧留出大块空白
                        val onSurfaceColor = MiuixTheme.colorScheme.onSurface
                        val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(fontSize = 18.5.sp, fontWeight = FontWeight.Bold, color = onSurfaceColor)) {
                                        append(item.displayTitle)
                                    }
                                    val en = item.titleEn.takeIf { it.isNotBlank() && it != item.titleZh }
                                    if (en != null) {
                                        append("  ")
                                        withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = mutedColor)) {
                                            append(en)
                                        }
                                    }
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = buildList {
                                if (item.year > 0) add(item.year.toString())
                                detail?.originCountryLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    ?: item.catLabel.takeIf { it.isNotBlank() }?.let { add(it) }
                                if (item.episodes > 0) add("${item.episodes}集")
                                else if (durationText.isNotBlank()) add(durationText)
                                if (item.genres.isNotEmpty()) add(item.genres.take(3).joinToString("/"))
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    fontSize = 11.5.sp,
                                    color = mutedColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // 横向全宽三平台评分条：左右铺满右侧栏，消除原右上角中间空洞
                        if (ratingEntries.isNotEmpty()) {
                            val stripBg = if (isDarkSurface) Color.White.copy(alpha = 0.06f) else Color(0xFFF59E0B).copy(alpha = 0.08f)
                            val starGold = if (isDarkSurface) Color(0xFFFFD166) else Color(0xFFD97706)
                            val dividerColor = MiuixTheme.colorScheme.dividerLine
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(stripBg)
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ratingEntries.forEachIndexed { idx, (platform, score) ->
                                    if (idx > 0) {
                                        Box(
                                            modifier = Modifier
                                                .width(Control.hairline)
                                                .height(18.dp)
                                                .background(dividerColor),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(1.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            if (idx == 0) {
                                                Icon(
                                                    imageVector = MiuixSymbols.starFill,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(11.dp),
                                                    tint = starGold,
                                                )
                                            }
                                            Text(
                                                text = "%.1f".format(score),
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (idx == 0) starGold else onSurfaceColor,
                                                maxLines = 1,
                                            )
                                        }
                                        Text(
                                            text = platform,
                                            fontSize = 9.5.sp,
                                            color = mutedColor,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // 带矢量图标的分色规格微标签（画质 / 杜比视界 / HDR / 音轨 / 制作组）
                        if (share.quality.isNotBlank() || highlightBadges.isNotEmpty() || showGroupTag) {
                            val dvBg = if (isDarkSurface) Color(0xFFA78BFA).copy(alpha = 0.16f) else Color(0xFF6366F1).copy(alpha = 0.10f)
                            val dvFg = if (isDarkSurface) Color(0xFFC4B5FD) else Color(0xFF4F46E5)
                            val hdrBg = if (isDarkSurface) Color(0xFFFFD166).copy(alpha = 0.15f) else Color(0xFFF59E0B).copy(alpha = 0.12f)
                            val hdrFg = if (isDarkSurface) Color(0xFFFFD166) else Color(0xFFB45309)
                            val audioBg = if (isDarkSurface) Color(0xFF2DD4BF).copy(alpha = 0.15f) else Color(0xFF0D9488).copy(alpha = 0.10f)
                            val audioFg = if (isDarkSurface) Color(0xFF5EEAD4) else Color(0xFF0F766E)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (share.quality.isNotBlank()) {
                                    LumenHeroTag(
                                        text = share.quality,
                                        icon = MiuixSymbols.movie,
                                        bgColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                                        textColor = MiuixTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                highlightBadges.forEach { badge ->
                                    val (icon, bg, fg) = when (badge.kind) {
                                        LumenHighlightKind.DOLBY_VISION -> Triple(MiuixSymbols.visionSpark, dvBg, dvFg)
                                        LumenHighlightKind.HDR -> Triple(MiuixSymbols.displayBrightness, hdrBg, hdrFg)
                                        LumenHighlightKind.AUDIO -> Triple(MiuixSymbols.volumeUp, audioBg, audioFg)
                                        LumenHighlightKind.FPS -> Triple(MiuixSymbols.playbackSpeed, audioBg, audioFg)
                                    }
                                    LumenHeroTag(
                                        text = badge.text,
                                        icon = icon,
                                        bgColor = bg,
                                        textColor = fg,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                if (showGroupTag) {
                                    LumenHeroTag(
                                        text = releaseGroup,
                                        icon = MiuixSymbols.tags,
                                        bgColor = onSurfaceColor.copy(alpha = 0.07f),
                                        textColor = onSurfaceColor,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        if (share.totalSize.isNotBlank() || share.fileCount > 0 || bitrateText.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = MiuixSymbols.folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = mutedColor,
                                )
                                Text(
                                    text = buildAnnotatedString {
                                        var appended = false
                                        if (share.totalSize.isNotBlank()) {
                                            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = onSurfaceColor)) {
                                                append(share.totalSize.replace(" ", "\u00A0"))
                                            }
                                            appended = true
                                        }
                                        if (share.fileCount > 0) {
                                            if (appended) withStyle(SpanStyle(color = mutedColor)) { append(" · ") }
                                            withStyle(SpanStyle(color = mutedColor)) { append("${share.fileCount} 文件") }
                                            appended = true
                                        }
                                        if (bitrateText.isNotBlank()) {
                                            if (appended) withStyle(SpanStyle(color = mutedColor)) { append(" · ") }
                                            withStyle(SpanStyle(color = mutedColor)) { append(bitrateText.replace(" ", "\u00A0")) }
                                        }
                                    },
                                    fontSize = FontSize.caption,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md, vertical = Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                EmbyLibraryStatusSection(
                    result = embyResult,
                    onRefresh = onRefreshEmby,
                )

                val safeActiveCount = activeFolderCount.coerceIn(
                    LumenCredentialStore.MIN_TARGET_FOLDER_COUNT,
                    LumenCredentialStore.MAX_TARGET_FOLDER_COUNT,
                )
                val safeMultiCount = multiOptionCount.coerceIn(2, LumenCredentialStore.MAX_TARGET_FOLDER_COUNT)
                val displaySlots = List(safeActiveCount) { idx ->
                    folderSlotNames.getOrNull(idx).orEmpty().let { raw ->
                        if (idx == 0) raw.ifBlank { "全部文件" } else raw
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "保存至 123 云盘",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    LumenTransferModeSwitcher(
                        activeCount = safeActiveCount,
                        multiOptionCount = safeMultiCount,
                        enabled = !isRunning,
                        onSelectCount = onActiveFolderCountChange,
                    )
                }

                if (safeActiveCount == 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                            .clickable(enabled = !isRunning) { onPickFolderAt(0) }
                            .padding(horizontal = Space.sm, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "目标目录：",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Text(
                            displaySlots.first(),
                            fontSize = FontSize.caption,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text("更换 ›", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f)),
                    ) {
                        displaySlots.forEachIndexed { idx, slotName ->
                            if (idx > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = Space.sm),
                                    thickness = Control.hairline,
                                    color = MiuixTheme.colorScheme.dividerLine,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isRunning) { onPickFolderAt(idx) }
                                    .padding(horizontal = Space.sm, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "目录 ${idx + 1}：",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                val missing = idx > 0 && slotName.isBlank()
                                Text(
                                    text = if (missing) "未选择（点击选择）" else slotName,
                                    fontSize = FontSize.caption,
                                    fontWeight = if (missing) FontWeight.Normal else FontWeight.Medium,
                                    color = if (missing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    if (missing) "选择 ›" else "更换 ›",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onStartTransfer,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        color = MiuixTheme.colorScheme.primary,
                        disabledColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.78f),
                    ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        if (isRunning) {
                            CircularProgressIndicator(
                                size = 14.dp,
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.onPrimary),
                            )
                        }
                        Text(
                            text = when (transferState) {
                                LumenTransferState.Idle -> if (safeActiveCount > 1) {
                                    "一键同时转存到 $safeActiveCount 个目录"
                                } else {
                                    "一键转存到 123 云盘"
                                }
                                is LumenTransferState.Running -> "后台转存中…"
                                is LumenTransferState.Succeeded -> if (safeActiveCount > 1) {
                                    "已后台转存（点此再存 $safeActiveCount 个目录）"
                                } else {
                                    "已后台转存（点此再存）"
                                }
                                is LumenTransferState.Pending -> "立即刷新转存状态"
                                is LumenTransferState.Failed -> "重试后台转存"
                            },
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }
                }

                when (transferState) {
                    is LumenTransferState.Running -> Text(
                        "${transferState.stage}，可返回继续浏览",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    is LumenTransferState.Succeeded -> Text(
                        if (transferState.folderCount > 1) {
                            "已同时保存 ${transferState.count} 项至「${transferState.folderName}」"
                        } else {
                            "已保存 ${transferState.count} 项至「${transferState.folderName}」"
                        },
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.primary,
                    )
                    is LumenTransferState.Pending -> Text(
                        "正在后台持续确认转存结果，完成后将自动更新",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    is LumenTransferState.Failed -> Text(
                        transferState.message,
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.error,
                    )
                    LumenTransferState.Idle -> Unit
                }

                if (shareUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LumenSecondaryActionPill(
                            icon = MiuixSymbols.copy,
                            label = "复制链接",
                            onClick = { onCopyLink(shareUrl) },
                            modifier = Modifier.weight(1f),
                        )
                        LumenSecondaryActionPill(
                            icon = MiuixSymbols.folder,
                            label = "手动转存",
                            highlighted = transferState is LumenTransferState.Failed,
                            onClick = { onOpenShareLink(shareUrl) },
                            modifier = Modifier.weight(1f),
                        )
                        LumenSecondaryActionPill(
                            icon = MiuixSymbols.openExternal,
                            label = "浏览器",
                            onClick = { onOpenBrowser(shareUrl) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (overview.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text("简介", fontSize = FontSize.sub, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                    Text(
                        text = overview,
                        fontSize = FontSize.sub,
                        lineHeight = 20.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = if (expandOverview) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { expandOverview = !expandOverview },
                    )
                }

                if (directors.isNotBlank()) {
                    Text(
                        "导演：${directors.replace("|", " / ")}",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cast.isNotBlank()) {
                    Text(
                        "主演：${cast.replace("|", " / ")}",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val mi = detail?.mediaInfo
                if (loadingDetail && mi == null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        CircularProgressIndicator(size = 14.dp, strokeWidth = 1.8.dp)
                        Text("正在加载媒体参数…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                } else if (mi != null && (mi.rows.isNotEmpty() || mi.fullText.isNotBlank())) {
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showMediaInfo = !showMediaInfo }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "MediaInfo 参数${if (mi.note.isNotBlank()) "（${mi.note}）" else ""}",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (showMediaInfo) "收起" else "展开",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    if (showMediaInfo) {
                        var expandAllSubtitles by remember(item.id) { mutableStateOf(false) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (mi.fileName.isNotBlank()) {
                                Text(mi.fileName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                            }
                            if (mi.rows.isNotEmpty()) {
                                mi.rows.forEach { (k, v) ->
                                    when {
                                        k == "字幕" -> {
                                            val tracks = remember(v) { LumenApi.parseSubtitleTracks(v) }
                                            LumenSubtitleParamRow(
                                                label = k,
                                                tracks = tracks,
                                                fallbackText = v,
                                                expanded = expandAllSubtitles,
                                                onToggleExpand = { expandAllSubtitles = !expandAllSubtitles },
                                            )
                                        }
                                        k == "音频" -> {
                                            val tracks = remember(v) { LumenApi.parseAudioTracks(v) }
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                                                Text(k, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(88.dp))
                                                if (tracks.size > 1) {
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        tracks.forEach { track ->
                                                            Text(track, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                                                        }
                                                    }
                                                } else {
                                                    Text(v, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                        else -> {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                                                Text(k, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(88.dp))
                                                Text(v, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            } else if (mi.fullText.isNotBlank()) {
                                Text(mi.fullText, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LumenHeroTag(
    text: String,
    icon: ImageVector,
    bgColor: Color,
    textColor: Color,
    fontWeight: FontWeight,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(11.dp),
            tint = textColor,
        )
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = fontWeight,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LumenSubtitleParamRow(
    label: String,
    tracks: List<LumenSubtitleTrack>,
    fallbackText: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(
            text = label,
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(88.dp),
        )
        if (tracks.isEmpty()) {
            Text(
                text = fallbackText,
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        } else {
            val collapsible = tracks.size > 8
            val shown = if (collapsible && !expanded) tracks.take(6) else tracks
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                shown.forEach { track ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = track.label,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (track.flag.isNotBlank() || track.format.isNotBlank()) {
                            val metaColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            val flagColor = MiuixTheme.colorScheme.primary
                            Text(
                                text = buildAnnotatedString {
                                    if (track.flag.isNotBlank()) {
                                        withStyle(SpanStyle(color = flagColor, fontWeight = FontWeight.Medium)) {
                                            append(track.flag)
                                        }
                                    }
                                    if (track.flag.isNotBlank() && track.format.isNotBlank()) {
                                        withStyle(SpanStyle(color = metaColor)) { append(" · ") }
                                    }
                                    if (track.format.isNotBlank()) {
                                        withStyle(SpanStyle(color = metaColor)) { append(track.format) }
                                    }
                                },
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (collapsible) {
                    Text(
                        text = if (expanded) "收起其余字幕" else "展开全部 ${tracks.size} 条字幕",
                        fontSize = 11.5.sp,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable(onClick = onToggleExpand)
                            .padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LumenSecondaryActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val bgColor = if (highlighted) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        MiuixTheme.colorScheme.secondaryContainer
    }
    val textColor = if (highlighted) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface
    }
    val iconColor = if (highlighted) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    }
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.xs),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = iconColor,
        )
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 校验并保存光影阁第 slotIndex 个默认保存目录，避免与已有槽位选择同一目录。 */
internal fun saveLumenFolderSlotChecked(
    slotIndex: Int,
    id: String,
    name: String,
    activeCount: Int = LumenCredentialStore.loadTargetFolderCount(),
): String {
    val cleanId = id.trim().toLongOrNull()?.takeIf { it >= 0 }?.toString() ?: "0"
    val cleanName = name.trim().ifBlank { if (cleanId == "0") "全部文件" else "目录 $cleanId" }
    val checkRange = maxOf(activeCount, LumenCredentialStore.loadTargetFolderCount(), slotIndex + 1)
        .coerceAtMost(LumenCredentialStore.MAX_TARGET_FOLDER_COUNT)
    val slots = LumenCredentialStore.loadTargetFolderSlots(checkRange)

    if (slotIndex == 0) {
        LumenCredentialStore.saveTargetFolderAt(0, cleanId, cleanName)
        val cleared = mutableListOf<Int>()
        for (i in 1 until checkRange) {
            if (slots.getOrNull(i)?.first == cleanId) {
                LumenCredentialStore.clearTargetFolderAt(i)
                cleared += (i + 1)
            }
        }
        return if (cleared.isNotEmpty()) {
            "目录 1 已设为「$cleanName」，请重新选择目录 ${cleared.joinToString("、")}"
        } else {
            "默认保存目录已设为「$cleanName」"
        }
    }

    val dupIdx = slots.indexOfFirst { slot -> slot != null && slot.first == cleanId }
    if (dupIdx >= 0 && dupIdx != slotIndex) {
        return "目录 ${slotIndex + 1} 不能与目录 ${dupIdx + 1} 相同，请另选目录"
    }
    LumenCredentialStore.saveTargetFolderAt(slotIndex, cleanId, cleanName)
    return "保存目录 ${slotIndex + 1} 已设为「$cleanName」"
}

@Composable
internal fun LumenDefaultTransferSettingsBlock(
    folderCount: Int,
    folderSlotNames: List<String>,
    onFolderCountChange: (Int) -> Unit,
    onPickFolderAt: (Int) -> Unit,
) {
    val safeCount = folderCount.coerceIn(
        LumenCredentialStore.MIN_TARGET_FOLDER_COUNT,
        LumenCredentialStore.MAX_TARGET_FOLDER_COUNT,
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "默认转存文件夹数量",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "每次在光影阁点一键转存时，默认同时保存到以下目录",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                )
            }
            Text(
                "$safeCount 个",
                color = MiuixTheme.colorScheme.primary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = Space.xs),
            )
        }
        LumenFolderCountSelector(
            selectedCount = safeCount,
            onSelect = onFolderCountChange,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f)),
        ) {
            for (idx in 0 until safeCount) {
                if (idx > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Space.sm),
                        thickness = Control.hairline,
                        color = MiuixTheme.colorScheme.dividerLine,
                    )
                }
                val slotName = folderSlotNames.getOrNull(idx).orEmpty().let {
                    if (idx == 0) it.ifBlank { "全部文件" } else it
                }
                val missing = idx > 0 && slotName.isBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickFolderAt(idx) }
                        .padding(horizontal = Space.sm, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (safeCount == 1) "默认保存目录" else "默认目录 ${idx + 1}",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        text = if (missing) "未选择（点击选择）" else slotName,
                        fontSize = FontSize.caption,
                        fontWeight = if (missing) FontWeight.Normal else FontWeight.Medium,
                        color = if (missing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (missing) "选择 ›" else "更换 ›",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun LumenFolderCountSelector(
    selectedCount: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (count in LumenCredentialStore.MIN_TARGET_FOLDER_COUNT..LumenCredentialStore.MAX_TARGET_FOLDER_COUNT) {
            val selected = selectedCount == count
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(if (selected) MiuixTheme.colorScheme.surface else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(count) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${count}个",
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LumenTransferModeSwitcher(
    activeCount: Int,
    multiOptionCount: Int,
    enabled: Boolean,
    onSelectCount: (Int) -> Unit,
) {
    val multiLabel = if (multiOptionCount == 2) "双目录" else "${multiOptionCount}目录"
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val singleSelected = activeCount <= 1
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(if (singleSelected) MiuixTheme.colorScheme.surface else Color.Transparent)
                .clickable(enabled = enabled) { onSelectCount(1) }
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "单目录",
                fontSize = 11.5.sp,
                fontWeight = if (singleSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (singleSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.pill))
                .background(if (!singleSelected) MiuixTheme.colorScheme.surface else Color.Transparent)
                .clickable(enabled = enabled) { onSelectCount(multiOptionCount) }
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = multiLabel,
                fontSize = 11.5.sp,
                fontWeight = if (!singleSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (!singleSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LumenAccountDialog(
    targetFolderCount: Int,
    folderSlotNames: List<String>,
    onFolderCountChange: (Int) -> Unit,
    onPickFolderAt: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onLogout: () -> Unit,
) {
    var baseUrl by remember { mutableStateOf(LumenCredentialStore.loadBaseUrl()) }
    var newPasscode by remember { mutableStateOf("") }

    OverlayDialog(
        show = true,
        title = "光影阁设置",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("默认转存文件夹数量", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface)
                    Text(
                        "${targetFolderCount} 个",
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
                LumenFolderCountSelector(
                    selectedCount = targetFolderCount,
                    onSelect = onFolderCountChange,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.button))
                    .background(MiuixTheme.colorScheme.secondaryContainer),
            ) {
                for (idx in 0 until targetFolderCount) {
                    if (idx > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = Space.md),
                            thickness = Control.hairline,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                    }
                    val slotName = folderSlotNames.getOrNull(idx).orEmpty().let {
                        if (idx == 0) it.ifBlank { "全部文件" } else it
                    }
                    val missing = idx > 0 && slotName.isBlank()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickFolderAt(idx) }
                            .padding(horizontal = Space.md, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (targetFolderCount == 1) "默认保存目录" else "保存目录 ${idx + 1}",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (missing) "未选择 ›" else "$slotName ›",
                            fontSize = FontSize.caption,
                            color = if (missing) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            TextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = "站点地址",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = newPasscode,
                onValueChange = { newPasscode = it },
                label = "更新访问口令（留空不改）",
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                TextButton(
                    text = "退出清除",
                    onClick = onLogout,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.error,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
                TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                Button(
                    onClick = { onSave(baseUrl, newPasscode) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("保存", color = MiuixTheme.colorScheme.onPrimary) }
            }
        }
    }
}
