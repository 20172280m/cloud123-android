package com.cloud123.app.ui.resource

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.data.ExtCatalogActor
import com.cloud123.app.data.ExtCatalogActorsPage
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtImageLoader
import com.cloud123.app.data.ExtLoginRequiredException
import com.cloud123.app.data.ExtSourcePlugin
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.coroutines.coroutineContext

/**
 * 扩展片库「女优」浏览页（对应原版首页第二格快捷入口）：
 * - 顶部四项下划线 Tab：推荐 / 有码 / 无码 / 欧美；
 * - 「推荐」展示新晋女优、月榜热门、热门推荐分组；
 * - 「有码 / 无码 / 欧美」展示 3 列女优头像网格并支持翻页；
 * - 点击任意女优进入 [ExtCatalogActorScreen] 作品页。
 */
@Composable
internal fun ExtCatalogActorsBrowse(
    plugin: ExtSourcePlugin,
    sourceKey: String,
    effectiveBaseUrl: String,
    activeTab: ExtActorsBrowseTab,
    page: Int,
    reloadSignal: Int,
    localReload: Int,
    accent: ExtAccentPalette,
    bottomClearance: Dp,
    onSelectTab: (ExtActorsBrowseTab) -> Unit,
    onChangePage: (Int) -> Unit,
    onOpenActor: (ExtCatalogActor, String) -> Unit,
    onOpenActorRanking: (() -> Unit)? = null,
    onVerifySite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val imageLoader = remember(context) { ExtImageLoader.get(context) }
    val listState = rememberLazyListState()

    val contentKey = "$sourceKey|actors|${activeTab.id}|$page"
    var pageData by remember(sourceKey) {
        mutableStateOf(ExtCatalogSessionCache.getActorsPage(sourceKey, contentKey))
    }
    var loadedKey by remember(sourceKey) {
        mutableStateOf(if (pageData != null) contentKey else "")
    }
    var loading by remember(sourceKey) { mutableStateOf(false) }
    var errorText by remember(sourceKey) { mutableStateOf("") }
    var verifyUrl by remember(sourceKey) { mutableStateOf("") }
    var loginRequiredUrl by remember(sourceKey) { mutableStateOf("") }
    var retryTick by remember(sourceKey) { mutableIntStateOf(0) }
    var handledReload by remember(sourceKey) { mutableIntStateOf(reloadSignal) }
    var handledLocalReload by remember(sourceKey) { mutableIntStateOf(localReload) }
    var handledRetryTick by remember(sourceKey) { mutableIntStateOf(0) }

    LaunchedEffect(contentKey) {
        if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(contentKey, reloadSignal, localReload, retryTick) {
        val forceRefresh = reloadSignal != handledReload ||
            localReload != handledLocalReload ||
            retryTick != handledRetryTick
        handledReload = reloadSignal
        handledLocalReload = localReload
        handledRetryTick = retryTick

        if (!forceRefresh) {
            if (loadedKey == contentKey && pageData != null && (pageData!!.actors.isNotEmpty() || pageData!!.groups.isNotEmpty())) {
                loading = false
                return@LaunchedEffect
            }
            val cached = ExtCatalogSessionCache.getActorsPage(sourceKey, contentKey)
            if (cached != null && (cached.actors.isNotEmpty() || cached.groups.isNotEmpty())) {
                pageData = cached
                loadedKey = contentKey
                errorText = ""
                verifyUrl = ""
                loginRequiredUrl = ""
                loading = false
                return@LaunchedEffect
            }
        }

        loading = true
        errorText = ""
        verifyUrl = ""
        loginRequiredUrl = ""
        try {
            val res = ExtSourcePluginEngine.fetchActorsBrowse(
                plugin = plugin,
                sectionValue = activeTab.sectionValue,
                page = if (activeTab == ExtActorsBrowseTab.RECOMMEND) 1 else page,
            )
            coroutineContext.ensureActive()
            pageData = res
            loadedKey = contentKey
            if (res.actors.isNotEmpty() || res.groups.isNotEmpty()) {
                ExtCatalogSessionCache.putActorsPage(sourceKey, contentKey, res)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (login: ExtLoginRequiredException) {
            if (coroutineContext.isActive) {
                pageData = null
                loadedKey = contentKey
                loginRequiredUrl = login.loginUrl.ifBlank { plugin.webBaseUrl.ifBlank { effectiveBaseUrl } }
                errorText = "请先登录"
            }
        } catch (verify: ResourceVerificationRequiredException) {
            if (coroutineContext.isActive) {
                pageData = null
                loadedKey = contentKey
                verifyUrl = verify.verifyUrl
                errorText = verify.message ?: "该站点需要完成人工验证"
            }
        } catch (err: Exception) {
            if (coroutineContext.isActive) {
                pageData = null
                loadedKey = contentKey
                errorText = err.message ?: "加载失败"
            }
        } finally {
            if (coroutineContext.isActive) loading = false
        }
    }

    val currentData = if (loadedKey == contentKey) pageData else null
    val transitioning = loadedKey != contentKey

    Column(modifier = modifier) {
        PluginTabs(ExtActorsBrowseTab.entries.map { it.label }, activeTab.label) { label ->
            val tab = ExtActorsBrowseTab.entries.first { it.label == label }
            if (activeTab != tab) onSelectTab(tab)
        }

        when {
            (loading || transitioning) && currentData == null -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(size = 24.dp, strokeWidth = 2.dp)
                }
            }

            (loginRequiredUrl.isNotBlank() || errorText.isNotBlank()) && currentData == null -> {
                ExtInlineStatusBlock(
                    loading = false,
                    message = if (loginRequiredUrl.isNotBlank()) "请先登录" else errorText,
                    actionText = when {
                        loginRequiredUrl.isNotBlank() -> "网页登录"
                        verifyUrl.isNotBlank() -> "网页验证"
                        else -> "重试"
                    },
                    onAction = {
                        when {
                            loginRequiredUrl.isNotBlank() -> onVerifySite(loginRequiredUrl)
                            verifyUrl.isNotBlank() -> onVerifySite(verifyUrl)
                            else -> retryTick += 1
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            currentData == null || (currentData.groups.isEmpty() && currentData.actors.isEmpty()) -> {
                ExtInlineStatusBlock(
                    loading = false,
                    message = "当前分类暂无女优数据",
                    actionText = "重试",
                    onAction = { retryTick += 1 },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }

            else -> {
                val showGroups = activeTab == ExtActorsBrowseTab.RECOMMEND && currentData.groups.isNotEmpty()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = Space.md,
                        end = Space.md,
                        top = Space.xs,
                        bottom = bottomClearance + Space.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (showGroups) {
                        currentData.groups.forEachIndexed { groupIdx, group ->
                            if (group.title.isNotBlank()) {
                                item(key = "grp_hdr_${groupIdx}_${group.title}") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = if (groupIdx == 0) 2.dp else 10.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = group.title,
                                            color = colors.onSurface,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (group.title == "月榜热门" && onOpenActorRanking != null) {
                                            Text(
                                                text = "完整月榜 ›",
                                                color = accent.pink,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(Radius.xs))
                                                    .clickable(onClick = onOpenActorRanking)
                                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                            )
                                        } else {
                                            Text(
                                                text = "${group.actors.size} 位",
                                                color = colors.onSurfaceVariantSummary,
                                                fontSize = 11.5.sp,
                                            )
                                        }
                                    }
                                }
                            }
                            itemsIndexed(
                                items = group.actors.chunked(3),
                                key = { rowIdx, _ -> "grp_${groupIdx}_row_$rowIdx" },
                            ) { _, rowActors ->
                                ExtActorGridRow(
                                    rowActors = rowActors,
                                    effectiveBaseUrl = effectiveBaseUrl,
                                    accent = accent,
                                    imageLoader = imageLoader,
                                    onOpenActor = onOpenActor,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = currentData.actors.chunked(3),
                            key = { rowIdx, _ -> "flat_${activeTab.id}_${page}_row_$rowIdx" },
                        ) { _, rowActors ->
                            ExtActorGridRow(
                                rowActors = rowActors,
                                effectiveBaseUrl = effectiveBaseUrl,
                                accent = accent,
                                imageLoader = imageLoader,
                                onOpenActor = onOpenActor,
                            )
                        }
                        if (activeTab != ExtActorsBrowseTab.RECOMMEND && (page > 1 || currentData.hasNext)) {
                            item(key = "actors_pager_${activeTab.id}_$page") {
                                ExtPaginationBar(
                                    page = page,
                                    hasNext = currentData.hasNext,
                                    onPrev = { if (page > 1) onChangePage(page - 1) },
                                    onNext = { if (currentData.hasNext) onChangePage(page + 1) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtActorGridRow(
    rowActors: List<ExtCatalogActor>,
    effectiveBaseUrl: String,
    accent: ExtAccentPalette,
    imageLoader: coil.ImageLoader,
    onOpenActor: (ExtCatalogActor, String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rowActors.forEach { actor ->
            val headers = remember(effectiveBaseUrl, actor.avatarUrl) {
                ExtCatalogService.imageHeadersFor(effectiveBaseUrl, actor.avatarUrl)
            }
            var triedAltAvatar by remember(actor.avatarUrl) { mutableStateOf(false) }
            val avatarReqUrl = if (triedAltAvatar) {
                ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).ifBlank { actor.avatarUrl }
            } else {
                actor.avatarUrl
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.surfaceSoft)
                    .clickable { onOpenActor(actor, effectiveBaseUrl) }
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .background(colors.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatarReqUrl.isNotBlank()) {
                        AsyncImage(
                            model = remember(avatarReqUrl, headers) {
                                buildDetailImageRequest(context, avatarReqUrl, headers)
                            },
                            imageLoader = imageLoader,
                            contentDescription = actor.name,
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (!triedAltAvatar && ExtCatalogService.alternateAvatarUrl(actor.avatarUrl).isNotBlank()) {
                                    triedAltAvatar = true
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = actor.name.take(1),
                            color = accent.pink,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = actor.name,
                    color = colors.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                )
            }
        }
        repeat((3 - rowActors.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
}
