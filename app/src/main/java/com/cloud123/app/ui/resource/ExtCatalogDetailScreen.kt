package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.data.ExtCatalogDetail
import com.cloud123.app.data.ExtCatalogItem
import com.cloud123.app.data.ExtCatalogMagnet
import com.cloud123.app.data.ExtCatalogService
import com.cloud123.app.data.ExtCatalogStore
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.data.ResourceVerificationRequiredException
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class ExtMagnetFilter(val label: String) {
    ALL("全部"),
    HD("高清"),
    SUB("含字幕"),
}

/**
 * 扩展片库详情页：
 * - 顶部可左右滑动的封面与预览图画廊（点击放大）；
 * - 精简元数据与标签，下方提供可筛选/排序的磁力列表，点击直接弹出 SaveMagnetSheet（含 WhatsLink 预览）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExtCatalogDetailScreen(
    siteName: String,
    baseUrl: String,
    item: ExtCatalogItem,
    bottomClearance: Dp = 0.dp,
    reloadSignal: Int = 0,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onVerifySite: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MiuixTheme.colorScheme

    var loading by remember(item.detailUrl) { mutableStateOf(true) }
    var detail by remember(item.detailUrl) { mutableStateOf<ExtCatalogDetail?>(null) }
    var errorText by remember(item.detailUrl) { mutableStateOf("") }
    var verifyUrl by remember(item.detailUrl) { mutableStateOf("") }
    var localReload by remember { mutableIntStateOf(0) }
    var filter by remember(item.detailUrl) { mutableStateOf(ExtMagnetFilter.ALL) }
    var sortBySize by remember(item.detailUrl) { mutableStateOf(false) }
    var zoomedUrl by remember { mutableStateOf<String?>(null) }
    val sourceRev = ResourceSourcePrefs.revision
    val isFav = remember(item.storageKey, sourceRev) { ExtCatalogStore.isFavorite(item) }

    LaunchedEffect(item.storageKey) {
        ExtCatalogStore.recordHistory(item)
    }

    LaunchedEffect(item.detailUrl, reloadSignal, localReload) {
        loading = true
        errorText = ""
        verifyUrl = ""
        try {
            val fetched = ExtCatalogService.fetchDetail(item, baseUrl, siteName)
            detail = fetched
            ExtCatalogStore.recordHistory(fetched.item)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (verify: ResourceVerificationRequiredException) {
            verifyUrl = verify.verifyUrl
            errorText = verify.message ?: "该站点需要完成人工验证"
        } catch (err: Exception) {
            errorText = err.message ?: "加载详情失败"
        } finally {
            loading = false
        }
    }

    val currentItem = detail?.item ?: item
    val gallery = remember(detail, item) {
        (detail?.galleryUrls?.takeIf { it.isNotEmpty() } ?: item.previewImages)
    }
    val shownMagnets = remember(detail, filter, sortBySize) {
        val raw = detail?.magnets.orEmpty()
        val filtered = when (filter) {
            ExtMagnetFilter.ALL -> raw
            ExtMagnetFilter.HD -> raw.filter { it.isHd }
            ExtMagnetFilter.SUB -> raw.filter { it.hasSub }
        }
        if (sortBySize) {
            filtered.sortedByDescending { ResourceSearchService.parseSizeBytes(it.sizeText) }
        } else {
            filtered
        }
    }

    fun pickMagnet(m: ExtCatalogMagnet) {
        val hash = ResourceSearchService.extractInfoHash(m.magnet) ?: m.magnet.hashCode().toString()
        onPickItem(
            ResourceSearchItem(
                id = "ext_$hash",
                sourceId = "ext_catalog",
                sourceName = siteName,
                title = m.title,
                magnet = m.magnet,
                sizeText = m.sizeText,
                dateText = m.dateText,
                detailUrl = currentItem.detailUrl,
            ),
        )
    }

    PageScaffold(
        title = currentItem.code.ifBlank { siteName },
        onBack = onClose,
        compact = true,
        actions = {
            PageIconButton(
                onClick = {
                    val nowFav = ExtCatalogStore.toggleFavorite(currentItem)
                    onShowToast(if (nowFav) "已加入关注" else "已取消关注")
                },
            ) {
                Icon(
                    imageVector = if (isFav) MiuixSymbols.favoritesFill else MiuixSymbols.favorites,
                    contentDescription = if (isFav) "取消关注" else "加入关注",
                    tint = if (isFav) Color(0xFFEC6F8C) else colors.onSurface,
                )
            }
            PageIconButton(onClick = { localReload += 1 }) {
                Icon(MiuixSymbols.refresh, "刷新详情")
            }
            PageIconButton(onClick = { onVerifySite(verifyUrl.ifBlank { currentItem.detailUrl }) }) {
                Icon(MiuixSymbols.openExternal, "网页打开")
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(
                start = Space.md,
                end = Space.md,
                top = Space.xs,
                bottom = bottomClearance + Space.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            // 多图预览画廊
            if (gallery.isNotEmpty()) {
                item {
                    val pagerState = rememberPagerState(pageCount = { gallery.size })
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.47f)
                            .clip(RoundedCornerShape(Radius.lg))
                            .background(colors.onSurface.copy(alpha = 0.06f)),
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxSize(),
                        ) { index ->
                            val url = gallery[index]
                            val headers = remember(currentItem.referer, url) {
                                ExtCatalogService.imageHeadersFor(currentItem.referer, url)
                            }
                            AsyncImage(
                                model = remember(url, headers) {
                                    ImageRequest.Builder(context)
                                        .data(url)
                                        .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = "预览图 ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { zoomedUrl = url },
                            )
                        }
                        if (gallery.size > 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${gallery.size}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // 标题、简介、元数据与标签
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = currentItem.title,
                        color = colors.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 22.sp,
                    )
                    val desc = detail?.description.orEmpty()
                    if (desc.isNotBlank()) {
                        Text(
                            text = desc,
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val meta = detail?.metaPairs.orEmpty()
                    if (meta.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            meta.forEach { (k, v) ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = k,
                                        color = colors.onSurfaceVariantSummary,
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        text = v,
                                        color = colors.onSurface,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    val tags = detail?.tags.orEmpty()
                    if (tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            tags.forEach { tag ->
                                MetaPill(
                                    text = tag,
                                    fg = colors.onSurfaceVariantSummary,
                                    bg = colors.onSurface.copy(alpha = 0.06f),
                                )
                            }
                        }
                    }
                }
            }

            // 状态提示
            if (loading) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Space.md),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                        Text("正在加载磁力列表…", color = colors.onSurfaceVariantSummary, fontSize = 12.5.sp)
                    }
                }
            } else if (errorText.isNotBlank()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Text(errorText, color = colors.onSurfaceVariantSummary, fontSize = 12.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            if (verifyUrl.isNotBlank()) {
                                TextButton(
                                    text = "去网页验证",
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                                    onClick = { onVerifySite(verifyUrl) },
                                )
                            }
                            TextButton(
                                text = "重试",
                                colors = ButtonDefaults.textButtonColors(),
                                insideMargin = PaddingValues(horizontal = Space.md, vertical = 8.dp),
                                onClick = { localReload += 1 },
                            )
                        }
                    }
                }
            } else {
                // 磁力筛选与排序栏
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "磁力 (${detail?.magnets?.size ?: 0})",
                            color = colors.onSurface,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        ExtMagnetFilter.entries.forEach { f ->
                            ToolbarPill(f.label, enabled = true, selected = filter == f) { filter = f }
                        }
                        ToolbarPill(if (sortBySize) "按体积" else "默认序", enabled = true, selected = sortBySize) {
                            sortBySize = !sortBySize
                        }
                    }
                }

                if (shownMagnets.isEmpty()) {
                    item {
                        Text(
                            text = "暂无符合条件的磁力链接",
                            color = colors.onSurfaceVariantSummary,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(vertical = Space.sm),
                        )
                    }
                } else {
                    itemsIndexed(shownMagnets, key = { idx, m -> "${idx}_${m.magnet.hashCode()}" }) { _, m ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(colors.onSurface.copy(alpha = 0.05f))
                                .clickable { pickMagnet(m) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = m.title,
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (m.sizeText.isNotBlank()) {
                                    MetaPill(m.sizeText, colors.primary, colors.primary.copy(alpha = 0.12f))
                                }
                                if (m.isHd) {
                                    MetaPill("HD", Color(0xFF0F766E), Color(0xFF0F766E).copy(alpha = 0.12f))
                                }
                                if (m.hasSub) {
                                    MetaPill("字幕", Color(0xFFB45309), Color(0xFFB45309).copy(alpha = 0.12f))
                                }
                                if (m.dateText.isNotBlank()) {
                                    Text(m.dateText, color = colors.onSurfaceVariantSummary, fontSize = 11.sp)
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "复制",
                                    color = colors.primary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .clickable {
                                            clipboard.setText(AnnotatedString(m.magnet))
                                            onShowToast("已复制磁力链接")
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val fullUrl = zoomedUrl
    if (fullUrl != null) {
        val headers = remember(currentItem.referer, fullUrl) {
            ExtCatalogService.imageHeadersFor(currentItem.referer, fullUrl)
        }
        OverlayDialog(
            show = true,
            title = "预览图",
            onDismissRequest = { zoomedUrl = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                AsyncImage(
                    model = remember(fullUrl, headers) {
                        ImageRequest.Builder(context)
                            .data(fullUrl)
                            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = "放大预览图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(Color.Black.copy(alpha = 0.88f)),
                )
                TextButton(
                    text = "关闭",
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(),
                    onClick = { zoomedUrl = null },
                )
            }
        }
    }
}
