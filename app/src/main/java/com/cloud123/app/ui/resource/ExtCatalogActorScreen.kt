package com.cloud123.app.ui.resource

import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogActorPage
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtLoginRequiredException
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ExtImageLoader
import com.cloud123.app.data.ExtTitleTranslator
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val extActorPageCache = LruCache<String, ExtCatalogActorPage>(16)

private enum class ExtActorWorksFilter(val label: String) {
    ALL("全部"),
    SUB("含字幕"),
}

/**
 * 扩展片库演员主页（对齐原 App 演员页视觉结构）：
 * - 直连 actor.profileUrl（如 /actors/<id>）拉取演员资料与作品分页；缺少主页地址时自动回退姓名搜索；
 * - 顶部栏：返回 + 演员主名 + 本地关注（爱心）+ 双联/海报网格布局切换 + 刷新/网页打开/复制主页菜单；
 * - 资料头：圆形带描边头像（支持 .jpg/.jpeg 互换回退）+ 别名列表 + 影片数；
 * - 解析到主流社交主页时展示极简全宽描边按钮（如 Twitter / X）；
 * - 作品流复用主列表双联预览卡（ExtDualPreviewCard），支持双列海报网格切换与滑动自动翻页。
 */
@Composable
internal fun ExtCatalogActorScreen(
    siteName: String,
    baseUrl: String,
    actor: ExtCatalogActor,
    initialReferer: String,
    bottomClearance: Dp = 0.dp,
    reloadSignal: Int = 0,
    onClose: () -> Unit,
    onOpenDetail: (ExtCatalogItem) -> Unit,
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val accent = rememberExtAccentPalette()
    val sourceRev = ResourceSourcePrefs.revision

    val cacheKey = remember(baseUrl, actor.storageKey) { "$baseUrl|${actor.storageKey}" }
    val cachedFirstPage = remember(cacheKey) { extActorPageCache.get(cacheKey) }

    var pageData by remember(cacheKey) { mutableStateOf(cachedFirstPage) }
    var items by remember(cacheKey) { mutableStateOf(cachedFirstPage?.items.orEmpty()) }
    var page by remember(cacheKey) { mutableIntStateOf(cachedFirstPage?.page ?: 1) }
    var hasNext by remember(cacheKey) { mutableStateOf(cachedFirstPage?.hasNext ?: false) }
    var nextPageUrl by remember(cacheKey) { mutableStateOf(cachedFirstPage?.nextPageUrl.orEmpty()) }
    var loading by remember(cacheKey) { mutableStateOf(cachedFirstPage == null) }
    var loadingMore by remember(cacheKey) { mutableStateOf(false) }
    var errorText by remember(cacheKey) { mutableStateOf("") }
    var loginRequiredUrl by remember(cacheKey) { mutableStateOf("") }
    var verifyUrl by remember(cacheKey) { mutableStateOf("") }
    var localReload by remember { mutableIntStateOf(0) }
    var filter by remember(cacheKey) { mutableStateOf(ExtActorWorksFilter.ALL) }
    var menuOpen by remember { mutableStateOf(false) }
    val gridMode = remember(sourceRev) { ResourceSourcePrefs.isExtCatalogGridMode() }

    val favoriteItems = remember(sourceRev) { ExtCatalogStore.loadFavorites() }
    val favoriteKeys = remember(favoriteItems) { favoriteItems.map { it.storageKey }.toSet() }
    val autoTranslatePref = remember(sourceRev) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
    var showTranslated by remember(autoTranslatePref) { mutableStateOf(autoTranslatePref) }
    var translatingTitles by remember { mutableStateOf(false) }
    var manualTranslateSignal by remember { mutableIntStateOf(0) }
    val titleCacheRev = ExtTitleTranslator.cacheRevision
    val currentActor = pageData?.actor ?: actor
    val isFollowed = remember(currentActor.storageKey, sourceRev) {
        ExtCatalogStore.isActorFollowed(currentActor)
    }
    val listState = rememberLazyListState()

    BackHandler {
        if (menuOpen) menuOpen = false else onClose()
    }

    LaunchedEffect(cacheKey, reloadSignal, localReload) {
        val forceFresh = localReload > 0 || reloadSignal > 0
        if (!forceFresh && cachedFirstPage != null && pageData != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorText = ""
        loginRequiredUrl = ""
        verifyUrl = ""
        try {
            val fetched = ExtCatalogService.fetchActorPage(
                actor = actor,
                baseUrl = baseUrl,
                siteName = siteName,
                page = 1,
            )
            pageData = fetched
            items = fetched.items
            page = fetched.page
            hasNext = fetched.hasNext
            nextPageUrl = fetched.nextPageUrl
            extActorPageCache.put(cacheKey, fetched)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            errorText = verify.message ?: "该站点需要完成人工验证"
        } catch (login: ExtLoginRequiredException) {
            items = emptyList()
            loginRequiredUrl = login.loginUrl.ifBlank { baseUrl }
            errorText = "请先登录"
        } catch (err: Exception) {
            errorText = err.message ?: "加载演员主页失败"
        } finally {
            loading = false
        }
    }

    var loadMoreTrigger by remember(cacheKey) { mutableIntStateOf(0) }
    LaunchedEffect(loadMoreTrigger) {
        if (loadMoreTrigger == 0 || loading || loadingMore || !hasNext) return@LaunchedEffect
        loadingMore = true
        try {
            val nextPage = page + 1
            val fetched = ExtCatalogService.fetchActorPage(
                actor = currentActor,
                baseUrl = baseUrl,
                siteName = siteName,
                page = nextPage,
                pageUrlOverride = nextPageUrl,
            )
            val existing = items.map { it.storageKey }.toHashSet()
            val merged = items + fetched.items.filter { existing.add(it.storageKey) }
            items = merged
            page = fetched.page
            hasNext = fetched.hasNext && fetched.items.isNotEmpty()
            nextPageUrl = fetched.nextPageUrl
            val updatedHead = (pageData ?: fetched).copy(
                page = page,
                hasNext = hasNext,
                nextPageUrl = nextPageUrl,
                items = merged,
            )
            pageData = updatedHead
            extActorPageCache.put(cacheKey, updatedHead)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            onShowToast(verify.message ?: "请先完成网页验证")
        } catch (err: Exception) {
            onShowToast(err.message ?: "加载更多失败")
        } finally {
            loadingMore = false
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMore, hasNext, loading, loadingMore) {
        if (shouldLoadMore && hasNext && !loading && !loadingMore) {
            loadMoreTrigger += 1
        }
    }

    LaunchedEffect(showTranslated, items, manualTranslateSignal) {
        if (!showTranslated || items.isEmpty()) return@LaunchedEffect
        val isManual = manualTranslateSignal > 0
        val entries = items.distinctBy { it.title }.map { it.title to it.code }
        val needCount = entries.count { (t, c) ->
            ExtTitleTranslator.getCached(t) == null && ExtTitleTranslator.needsTranslation(t, c)
        }
        if (needCount == 0) return@LaunchedEffect
        translatingTitles = true
        try {
            val done = ExtTitleTranslator.translateItems(entries)
            if (isManual && done.isEmpty()) {
                onShowToast("翻译失败，请稍后重试或检查 AI 字幕配置")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (isManual) onShowToast(err.message ?: "翻译失败")
        } finally {
            translatingTitles = false
            manualTranslateSignal = 0
        }
    }

    var movieSort by remember(cacheKey) { mutableStateOf(ExtListSort.NEWEST) }
    var workTags by remember(cacheKey) { mutableStateOf(emptySet<String>()) }
    var tagSheet by remember(cacheKey) { mutableStateOf(false) }
    if (tagSheet) PluginTagPicker(items, workTags, { tagSheet = false }) { workTags = it; tagSheet = false }
    val shownItems = remember(items, filter, movieSort, workTags) {
        val subset = when (filter) {
            ExtActorWorksFilter.ALL -> items
            ExtActorWorksFilter.SUB -> items.filter { it.hasSub }
        }.filter { workTags.isEmpty() || it.matchesPluginTags(workTags) }
        when (movieSort) {
            ExtListSort.NEWEST -> subset.sortedByDescending { it.date }
            ExtListSort.MAGNET -> subset.filter { it.hasMagnet || it.isLtx }
            ExtListSort.RATING -> subset.sortedByDescending { it.rating }
        }
    }
    val aliases = pageData?.aliases.orEmpty()
    val movieCount = pageData?.movieCount ?: 0
    val displayUrl = remember(currentActor.profileUrl, baseUrl, currentActor.name, pageData?.pageUrl) {
        pageData?.pageUrl?.takeIf { it.isNotBlank() }
            ?: ExtCatalogService.buildActorUrl(currentActor, baseUrl, page = 1)
    }
    val avatarReferer = if (currentActor.hasProfileUrl) currentActor.profileUrl else initialReferer
    val ringColor = if (isDark) Color(0xFFB39879).copy(alpha = 0.72f) else Color(0xFF937B60).copy(alpha = 0.76f)
    val sheetBg = colors.background
    val menuBg = if (isDark) Color(0xFF23232A) else Color.White

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(sheetBg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部导航栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.back,
                        contentDescription = "返回",
                        tint = colors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = currentActor.name,
                    color = colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                )
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable {
                            val followed = ExtCatalogStore.toggleFollowActor(currentActor)
                            onShowToast(if (followed) "已关注" else "已取消关注")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFollowed) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                        contentDescription = if (isFollowed) "取消关注演员" else "关注演员",
                        tint = if (isFollowed) accent.pink else colors.onSurface,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { ResourceSourcePrefs.saveExtCatalogGridMode(!gridMode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (gridMode) MiuixSymbols.listView else MiuixSymbols.gridView,
                        contentDescription = if (gridMode) "切换为列表视图" else "切换为三列海报网格",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixSymbols.more,
                        contentDescription = "更多",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.md,
                    end = Space.md,
                    top = 6.dp,
                    bottom = bottomClearance + Space.xl,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 演员头像 + 别名 + 影片数量
                item(key = "actor_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            ActorCircleAvatar(
                                actor = currentActor,
                                referer = avatarReferer,
                                ringColor = ringColor,
                                placeholderBg = accent.surfaceSoft,
                                placeholderTextColor = colors.onSurfaceVariantSummary,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val aliasLine = if (aliases.isNotEmpty()) {
                                    (listOf(currentActor.name) + aliases).joinToString(", ")
                                } else {
                                    currentActor.name
                                }
                                Text(
                                    text = aliasLine,
                                    color = colors.onSurfaceVariantSummary,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val countLabel = when {
                                    movieCount > 0 -> "$movieCount 部影片"
                                    !loading && !hasNext && items.isNotEmpty() -> "${items.size} 部影片"
                                    else -> ""
                                }
                                if (countLabel.isNotEmpty()) {
                                    Text(
                                        text = countLabel,
                                        color = colors.onSurfaceVariantSummary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }

                        // 社交主页显示紧凑胶囊按钮（仅支持已确认的主流传社交域名）
                        val socialUrl = pageData?.socialUrl.orEmpty().trim()
                        val socialLabel = pageData?.socialLabel.orEmpty().trim()
                        if (socialUrl.isNotBlank() && socialLabel.isNotBlank() &&
                            listOf("twitter", "x.com", "instagram", "facebook", "tiktok").any { socialUrl.contains(it, ignoreCase = true) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .border(
                                        width = 0.8.dp,
                                        color = colors.onSurface.copy(alpha = if (isDark) 0.18f else 0.16f),
                                        shape = RoundedCornerShape(Radius.pill),
                                    )
                                    .clickable {
                                        runCatching { uriHandler.openUri(socialUrl) }
                                            .onFailure { onShowToast("无法打开链接") }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = socialLabel,
                                    color = accent.pink,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        if (!currentActor.hasProfileUrl) {
                            Text(
                                text = "未解析到演员主页地址，已按姓名搜索结果展示",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                // 「TA的作品」分区标题 + 轻量筛选胶囊
                item(key = "works_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "TA的作品",
                            color = colors.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (items.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (showTranslated) accent.pinkSoft else accent.surfaceSoft)
                                    .clickable {
                                        if (!showTranslated) {
                                            manualTranslateSignal += 1
                                            showTranslated = true
                                        } else {
                                            showTranslated = false
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (translatingTitles) {
                                    CircularProgressIndicator(size = 11.dp, strokeWidth = 1.6.dp)
                                } else {
                                    Text(
                                        text = if (showTranslated) "原" else "译",
                                        color = if (showTranslated) accent.pink else colors.onSurfaceVariantSummary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (showTranslated) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                            ExtActorWorksFilter.entries.forEach { f ->
                                val selected = filter == f
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(if (selected) accent.pinkSoft else accent.surfaceSoft)
                                        .clickable { filter = f }
                                        .padding(horizontal = 11.dp, vertical = 4.5.dp),
                                ) {
                                    Text(
                                        text = f.label,
                                        color = if (selected) accent.pink else colors.onSurfaceVariantSummary,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }

                if (items.isNotEmpty()) item(key = "work_options") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExtFilterPill("发布日期", movieSort == ExtListSort.NEWEST, accent, { movieSort = ExtListSort.NEWEST }, compact = true)
                        ExtFilterPill("评分", movieSort == ExtListSort.RATING, accent, { movieSort = ExtListSort.RATING }, compact = true)
                        ExtFilterPill("可下载", movieSort == ExtListSort.MAGNET, accent, { movieSort = ExtListSort.MAGNET }, compact = true)
                        ExtFilterPill(if (workTags.isEmpty()) "标签" else "标签 · ${workTags.size}", workTags.isNotEmpty(), accent, { tagSheet = true }, compact = true)
                    }
                }

                when {
                    loading -> item(key = "loading") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xxl),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "正在加载演员主页…",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    errorText.isNotBlank() && items.isEmpty() -> item(key = "error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (loginRequiredUrl.isNotBlank()) "请先登录" else errorText,
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (loginRequiredUrl.isNotBlank() || verifyUrl.isNotBlank()) {
                                    TextButton(
                                        text = if (loginRequiredUrl.isNotBlank()) "网页登录" else "去网页验证",
                                        colors = ButtonDefaults.textButtonColorsPrimary(),
                                        insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                                        onClick = { onVerifySite(loginRequiredUrl.ifBlank { verifyUrl }) },
                                    )
                                }
                                TextButton(
                                    text = "重试",
                                    colors = ButtonDefaults.textButtonColors(),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 6.dp),
                                    onClick = { localReload += 1 },
                                )
                            }
                        }
                    }
                    shownItems.isEmpty() -> item(key = "empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.xxl),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (filter == ExtActorWorksFilter.SUB) "当前已加载作品中暂无含字幕条目" else "暂无可显示的作品",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    gridMode -> {
                        val rows = shownItems.chunked(3)
                        items(rows.size, key = { idx -> "grid_row_${idx}_${rows[idx].firstOrNull()?.storageKey}" }) { idx ->
                            val rowItems = rows[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                rowItems.forEach { work ->
                                    ExtPosterCard(
                                        item = work,
                                        accent = accent,
                                        modifier = Modifier.weight(1f),
                                        translatedTitle = remember(work.title, showTranslated, titleCacheRev) {
                                            ExtTitleTranslator.displayTitle(work.title, showTranslated)
                                        },
                                        onClick = { onOpenDetail(work) },
                                    )
                                }
                                repeat((3 - rowItems.size).coerceAtLeast(0)) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    else -> {
                        items(shownItems, key = { "work_${it.storageKey}" }) { work ->
                            ExtDualPreviewCard(
                                item = work,
                                isFavorite = work.storageKey in favoriteKeys,
                                accent = accent,
                                rankNumber = null,
                                translatedTitle = remember(work.title, showTranslated, titleCacheRev) {
                                    ExtTitleTranslator.displayTitle(work.title, showTranslated)
                                },
                                onClick = { onOpenDetail(work) },
                                onToggleFavorite = {
                                    val saved = ExtCatalogStore.toggleFavorite(work)
                                    onShowToast(if (saved) "已加入关注" else "已取消关注")
                                },
                            )
                        }
                    }
                }

                // 底部加载更多 / 已全部加载指示
                if (!loading && items.isNotEmpty()) {
                    item(key = "actor_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Space.sm),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                loadingMore -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CircularProgressIndicator(size = 15.dp, strokeWidth = 2.dp)
                                    Text("加载更多…", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                                }
                                hasNext -> ToolbarPill("加载更多", enabled = true) {
                                    loadMoreTrigger += 1
                                }
                                else -> Text(
                                    text = "已加载全部",
                                    color = colors.onSurfaceVariantSummary.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 右上角轻量溢出菜单
        if (menuOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { menuOpen = false },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 52.dp, end = 12.dp)
                    .width(136.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(menuBg)
                    .border(0.6.dp, colors.onSurface.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
            ) {
                ActorMenuRow("刷新主页", colors.onSurface) {
                    menuOpen = false
                    localReload += 1
                }
                ActorMenuRow("网页打开", colors.onSurface) {
                    menuOpen = false
                    onVerifySite(displayUrl)
                }
                ActorMenuRow("复制主页链接", colors.onSurface) {
                    menuOpen = false
                    clipboard.setText(AnnotatedString(displayUrl))
                    onShowToast("已复制")
                }
            }
        }
    }
}

@Composable
private fun ActorCircleAvatar(
    actor: ExtCatalogActor,
    referer: String,
    ringColor: Color,
    placeholderBg: Color,
    placeholderTextColor: Color,
) {
    val context = LocalContext.current
    var triedAlternate by remember(actor.avatarUrl) { mutableStateOf(false) }
    var loadFailed by remember(actor.avatarUrl) { mutableStateOf(false) }
    val alternateUrl = remember(actor.avatarUrl) { ExtCatalogService.alternateAvatarUrl(actor.avatarUrl) }
    val activeUrl = if (!triedAlternate) actor.avatarUrl else alternateUrl
    val headers = remember(referer, activeUrl) {
        ExtCatalogService.imageHeadersFor(referer, activeUrl)
    }
    Box(
        modifier = Modifier
            .size(86.dp)
            .clip(CircleShape)
            .border(2.2.dp, ringColor, CircleShape)
            .padding(2.dp)
            .clip(CircleShape)
            .background(placeholderBg),
        contentAlignment = Alignment.Center,
    ) {
        if (activeUrl.isNotBlank() && !loadFailed) {
            AsyncImage(
                model = remember(activeUrl, headers) {
                    buildDetailImageRequest(context, activeUrl, headers)
                },
                imageLoader = remember(context) { ExtImageLoader.get(context) },
                contentDescription = actor.name,
                contentScale = ContentScale.Crop,
                onError = {
                    if (!triedAlternate && alternateUrl.isNotBlank()) {
                        triedAlternate = true
                    } else {
                        loadFailed = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = actor.name.take(1),
                color = placeholderTextColor,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ActorMenuRow(
    text: String,
    ink: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text = text, color = ink, fontSize = 13.sp)
    }
}
