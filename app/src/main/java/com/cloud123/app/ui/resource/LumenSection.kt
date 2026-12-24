package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.data.LumenApi
import com.cloud123.app.data.LumenAuthRequiredException
import com.cloud123.app.data.LumenCategory
import com.cloud123.app.data.LumenDetail
import com.cloud123.app.data.LumenItem
import com.cloud123.app.data.LumenSort
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 光影阁（LUMEN）资源板块：口令加密登录、本机版本缓存、分类海报墙与即时本地检索。 */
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
                    onValueChange = { query = it },
                    onSearch = {},
                    onClear = { query = "" },
                    modifier = Modifier.weight(1f),
                )
                PageIconButton(onClick = { fetchCatalog(forceRefresh = true) }, enabled = !loading) {
                    Icon(MiuixSymbols.refresh, "刷新片库", Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurface)
                }
                PageIconButton(onClick = { showAccountDialog = true }) {
                    Icon(MiuixSymbols.profile, "光影阁设置", Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurface)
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
                            .clickable { category = cat }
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
                        .clickable {
                            val entries = LumenSort.entries
                            sort = entries[(entries.indexOf(sort) + 1) % entries.size]
                        }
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

            Spacer(Modifier.height(4.dp))

            when {
                loading && allItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(size = 26.dp)
                        Spacer(Modifier.height(Space.xs))
                        Text("正在同步光影阁片库…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                errorText.isNotEmpty() && allItems.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(Space.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(errorText, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(Space.sm))
                    Button(
                        onClick = { fetchCatalog(forceRefresh = false) },
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                    ) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
                }
                filtered.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
                            text = "共 ${filtered.size} 部",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    items(filtered, key = { it.id }) { item ->
                        LumenPosterCard(item = item, onClick = { onOpenDetail(item) })
                    }
                }
            }
        }
    }

    if (showAccountDialog) {
        LumenAccountDialog(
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
                    "私人影库，支持 123 云盘一键转存（口令仅加密保存在本机）",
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
private fun LumenPosterCard(item: LumenItem, onClick: () -> Unit) {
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
                        .addHeader("Referer", "${LumenCredentialStore.loadBaseUrl()}/")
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
    val scope = rememberCoroutineScope()

    var detail by remember(item.id) { mutableStateOf<LumenDetail?>(null) }
    var loadingDetail by remember(item.id) { mutableStateOf(true) }
    var transferring by remember(item.id) { mutableStateOf(false) }
    var transferUrl by remember(item.id) { mutableStateOf("") }
    var transferError by remember(item.id) { mutableStateOf("") }
    var showMediaInfo by remember(item.id) { mutableStateOf(false) }
    var posterFallback by remember(item.id) { mutableStateOf(false) }
    var backdropFallback by remember(item.id) { mutableStateOf(false) }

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

    fun triggerTransfer() {
        if (transferring) return
        if (transferUrl.isNotBlank()) {
            onOpenShareLink(transferUrl)
            return
        }
        transferring = true
        transferError = ""
        scope.launch {
            runCatching { LumenApi.requestTransfer(item.id) }
                .onSuccess { res ->
                    transferring = false
                    transferUrl = res.url
                    onOpenShareLink(res.url)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    transferring = false
                    transferError = err.message ?: "获取转存链接失败"
                }
        }
    }

    val overview = detail?.overview?.ifBlank { item.overview } ?: item.overview
    val directors = detail?.directors?.ifBlank { item.directors } ?: item.directors
    val cast = detail?.cast?.ifBlank { item.cast } ?: item.cast
    val share = detail?.share?.takeIf { it.totalSize.isNotBlank() || it.quality.isNotBlank() } ?: item.share
    val ratings = detail?.ratings?.takeIf { it.primaryScore > 0.0 } ?: item.ratings
    val baseReferer = remember { "${LumenCredentialStore.loadBaseUrl()}/" }

    FullScreenLayer(onClose = onClose) {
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
                    .padding(bottom = bottomClearance + Space.lg),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .background(MiuixTheme.colorScheme.secondaryContainer),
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
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.15f), MiuixTheme.colorScheme.background),
                                ),
                            ),
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        val psUrl = if (posterFallback) item.cardPosterFallback else item.detailPosterUrl
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(psUrl)
                                .addHeader("Referer", baseReferer)
                                .crossfade(true)
                                .build(),
                            contentDescription = item.displayTitle,
                            contentScale = ContentScale.Crop,
                            onError = { if (!posterFallback && item.cardPosterFallback != item.detailPosterUrl) posterFallback = true },
                            modifier = Modifier
                                .size(width = 92.dp, height = 138.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.surfaceContainer),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = item.displayTitle,
                                fontSize = FontSize.title,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val en = item.titleEn.takeIf { it.isNotBlank() && it != item.titleZh }
                            if (en != null) {
                                Text(en, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            val meta = buildList {
                                if (item.year > 0) add(item.year.toString())
                                if (item.catLabel.isNotBlank()) add(item.catLabel)
                                if (item.episodes > 0) add("${item.episodes}集")
                                detail?.originCountryLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(meta, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                            val scoreLine = buildList {
                                if (ratings.douban > 0.0) add("豆瓣 %.1f".format(ratings.douban))
                                if (ratings.imdb > 0.0) add("IMDb %.1f".format(ratings.imdb))
                                if (ratings.tmdb > 0.0) add("TMDB %.1f".format(ratings.tmdb))
                            }.joinToString("  ·  ")
                            if (scoreLine.isNotBlank()) {
                                Text(scoreLine, fontSize = FontSize.caption, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    val shareSummary = buildList {
                        if (share.quality.isNotBlank()) add(share.quality)
                        if (share.totalSize.isNotBlank()) add(share.totalSize)
                        if (share.fileCount > 0) add("${share.fileCount} 个文件")
                    }.joinToString(" · ")
                    if (shareSummary.isNotBlank()) {
                        Text(shareSummary, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    }

                    Button(
                        onClick = { triggerTransfer() },
                        enabled = !transferring,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                    ) {
                        Text(
                            when {
                                transferring -> "正在获取 123 云盘链接…"
                                transferUrl.isNotBlank() -> "再次在 123 云盘打开转存"
                                else -> "转存到 123 云盘"
                            },
                            color = MiuixTheme.colorScheme.onPrimary,
                        )
                    }

                    if (transferError.isNotBlank()) {
                        Text(transferError, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                    }

                    if (transferUrl.isNotBlank()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            TextButton(
                                text = "复制转存链接",
                                onClick = {
                                    clipboard.setText(AnnotatedString(transferUrl))
                                    onShowToast("已复制 123 云盘转存链接")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "浏览器打开",
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(transferUrl)))
                                    }.onFailure { onShowToast("未找到可用浏览器") }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (overview.isNotBlank()) {
                        Text("简介", fontSize = FontSize.sub, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                        Text(overview, fontSize = FontSize.sub, lineHeight = 22.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }

                    if (directors.isNotBlank()) {
                        Text("导演：${directors.replace("|", " / ")}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (cast.isNotBlank()) {
                        Text("主演：${cast.replace("|", " / ")}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }

                    val mi = detail?.mediaInfo
                    if (loadingDetail && mi == null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            CircularProgressIndicator(size = 16.dp)
                            Text("正在加载媒体参数…", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    } else if (mi != null && (mi.rows.isNotEmpty() || mi.fullText.isNotBlank())) {
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showMediaInfo = !showMediaInfo }
                                .padding(vertical = 6.dp),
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
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (mi.fileName.isNotBlank()) {
                                    Text(mi.fileName, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
                                }
                                if (mi.rows.isNotEmpty()) {
                                    mi.rows.forEach { (k, v) ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                                            Text(k, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(88.dp))
                                            Text(v, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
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
}

@Composable
private fun LumenAccountDialog(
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
        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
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
