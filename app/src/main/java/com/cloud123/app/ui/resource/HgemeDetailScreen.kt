package com.cloud123.app.ui.resource

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.data.HgemeApi
import com.cloud123.app.data.HgemeDetail
import com.cloud123.app.data.HgemeDownloadData
import com.cloud123.app.data.HgemeMagnet
import com.cloud123.app.data.HgemePan
import com.cloud123.app.data.HgemePlaylist
import com.cloud123.app.data.HgemeQualityChoice
import com.cloud123.app.data.HgemeItem
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 挂了站点原生详情页：
 * - 海报、标题、评分、简介、演职员信息；
 * - 「磁力资源 / 网盘资源 / 在线播放」三栏（对应站点 `/res/downurl/{dir}/{id}`）；
 * - 磁力点击直接弹出云盘保存面板，网盘复制/外部打开，在线播放使用站内网页播放器（共享登录会话）。
 */
@Composable
internal fun HgemeDetailScreen(
    baseUrl: String,
    item: HgemeItem,
    onClose: () -> Unit,
    onPickItem: (ResourceSearchItem) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var loading by remember(item.dir, item.id) { mutableStateOf(true) }
    var error by remember(item.dir, item.id) { mutableStateOf("") }
    var detail by remember(item.dir, item.id) { mutableStateOf<HgemeDetail?>(null) }
    var download by remember(item.dir, item.id) { mutableStateOf<HgemeDownloadData?>(null) }
    var downloadLoading by remember(item.dir, item.id) { mutableStateOf(false) }
    var downloadError by remember(item.dir, item.id) { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }
    var tab by remember(item.dir, item.id) { mutableIntStateOf(0) }
    var qualityKey by remember(item.dir, item.id) { mutableStateOf("") }
    var magnetQuery by remember(item.dir, item.id) { mutableStateOf("") }
    var playlistIdx by remember(item.dir, item.id) { mutableIntStateOf(0) }
    var resolvingKey by remember(item.dir, item.id) { mutableStateOf("") }
    var playUrl by remember(item.dir, item.id) { mutableStateOf<String?>(null) }

    BackHandler(enabled = playUrl == null) { onClose() }

    LaunchedEffect(baseUrl, item.dir, item.id, reloadKey) {
        loading = true
        error = ""
        detail = null
        download = null
        downloadError = ""
        try {
            detail = HgemeApi.fetchDetail(baseUrl, item.dir, item.id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            error = err.message ?: "加载影视详情失败"
            loading = false
            return@LaunchedEffect
        }
        loading = false
        downloadLoading = true
        try {
            download = HgemeApi.fetchDownload(baseUrl, item.dir, item.id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            downloadError = err.message ?: "加载磁力/网盘资源失败"
        } finally {
            downloadLoading = false
        }
    }

    fun openExternalBrowser() {
        val url = "${baseUrl.trimEnd('/')}/${item.dir}/${item.id}"
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { onShowToast("未找到可用浏览器") }
    }

    fun pickMagnet(m: HgemeMagnet) {
        val hash = m.hash.trim()
        if (hash.isNotBlank()) {
            onPickItem(
                ResourceSearchItem(
                    id = "hgeme_${hash.lowercase()}",
                    sourceId = "hgeme",
                    sourceName = "hgeme",
                    title = m.title,
                    magnet = HgemeApi.buildMagnet(hash, m.title),
                    sizeText = m.sizeText,
                    dateText = m.timeText,
                    seeders = m.seeds,
                    leechers = m.peers,
                    detailUrl = "${baseUrl.trimEnd('/')}/${item.dir}/${item.id}",
                ),
            )
            return
        }
        val resId = m.resourceId.trim()
        if (resId.isBlank()) {
            onShowToast("暂无可用磁力链接")
            return
        }
        if (resolvingKey.isNotBlank()) return
        resolvingKey = resId
        scope.launch {
            try {
                val magnet = HgemeApi.fetchMagnet(baseUrl, resId)
                onPickItem(
                    ResourceSearchItem(
                        id = "hgeme_${resId}_${m.title.hashCode()}",
                        sourceId = "hgeme",
                        sourceName = "hgeme",
                        title = m.title,
                        magnet = magnet,
                        sizeText = m.sizeText,
                        dateText = m.timeText,
                        seeders = m.seeds,
                        leechers = m.peers,
                        detailUrl = "${baseUrl.trimEnd('/')}/${item.dir}/${item.id}",
                    ),
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                onShowToast(err.message ?: "获取磁力失败")
            } finally {
                resolvingKey = ""
            }
        }
    }

    fun copyMagnet(m: HgemeMagnet) {
        val hash = m.hash.trim()
        if (hash.isBlank()) {
            onShowToast("该条目暂无直链磁力，点击条目获取")
            return
        }
        clipboard.setText(AnnotatedString(HgemeApi.buildMagnet(hash, m.title)))
        onShowToast("已复制磁力链接")
    }

    fun panCopyText(p: HgemePan): String {
        val parts = mutableListOf<String>()
        if (p.url.isNotBlank()) parts += p.url
        if (p.password.isNotBlank()) parts += "提取码: ${p.password}"
        return parts.joinToString(" ")
    }

    fun openPan(p: HgemePan) {
        if (p.url.isBlank()) {
            onShowToast("该网盘资源暂无可用链接")
            return
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url))) }
            .onFailure { onShowToast("未找到可用浏览器") }
    }

    val d = detail
    val cover = d?.coverUrl?.ifBlank { item.coverUrl } ?: item.coverUrl
    val title = d?.title?.ifBlank { item.title } ?: item.title
    val name = d?.name.orEmpty()
    val status = d?.statusText?.ifBlank { item.statusText } ?: item.statusText
    val qualityTags = item.qualityTags
    val infoRows = remember(d) {
        buildList {
            if (!d?.directors.isNullOrEmpty()) add("导演" to d!!.directors.joinToString(" / "))
            if (!d?.writers.isNullOrEmpty()) add("编剧" to d!!.writers.joinToString(" / "))
            if (!d?.actors.isNullOrEmpty()) add("主演" to d!!.actors.joinToString(" / "))
            if (!d?.genres.isNullOrEmpty()) add("类型" to d!!.genres.joinToString(" / "))
            if (!d?.regions.isNullOrEmpty()) add("地区" to d!!.regions.joinToString(" / "))
            if (!d?.languages.isNullOrEmpty()) add("语言" to d!!.languages.joinToString(" / "))
            if (!d?.releaseDate.isNullOrBlank()) add("上映" to d!!.releaseDate)
            if (!d?.duration.isNullOrBlank()) add("片长" to d!!.duration)
            if (!d?.panTypes.isNullOrEmpty()) add("网盘" to d!!.panTypes.joinToString(" / "))
        }
    }

    val downloadData = download
    val filteredMagnets = remember(downloadData, qualityKey, magnetQuery) {
        val all = downloadData?.magnets.orEmpty()
        val q = magnetQuery.trim()
        all.filter { m ->
            val qualityOk = qualityKey.isBlank() || m.qualityKey == qualityKey
            val queryOk = q.isBlank() ||
                m.title.contains(q, ignoreCase = true) ||
                m.subtitleLabel.contains(q, ignoreCase = true) ||
                m.qualityLabel.contains(q, ignoreCase = true) ||
                m.sizeText.contains(q, ignoreCase = true)
            qualityOk && queryOk
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            PageScaffold(
                title = "影视详情",
                onBack = onClose,
                compact = true,
                actions = {
                    PageIconButton(onClick = { openExternalBrowser() }) {
                        Icon(MiuixSymbols.link, "在浏览器打开")
                    }
                },
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = Space.xs, bottom = Space.xxl),
                ) {
                    item(key = "hero") {
                        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(Space.md),
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(96.dp)
                                            .aspectRatio(0.72f)
                                            .clip(RoundedCornerShape(Radius.md))
                                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                                    ) {
                                        if (cover.isNotBlank()) {
                                            AsyncImage(
                                                model = remember(cover) {
                                                    ImageRequest.Builder(context)
                                                        .data(cover)
                                                        .setHeader("User-Agent", HGEME_IMAGE_UA)
                                                        .setHeader("Referer", "https://img.1234cdn.com/")
                                                        .crossfade(true)
                                                        .build()
                                                },
                                                contentDescription = title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = title,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = 22.sp,
                                        )
                                        if (name.isNotBlank()) {
                                            Text(
                                                text = name,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                fontSize = 11.5.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val year = d?.year?.ifBlank { item.year } ?: item.year
                                            if (year.isNotBlank()) HgemeMetaPill(year)
                                            val dname = d?.dname.orEmpty()
                                            if (dname.isNotBlank()) HgemeMetaPill(dname)
                                        }
                                        if (status.isNotBlank()) {
                                            Text(
                                                text = status,
                                                color = MiuixTheme.colorScheme.primary,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val db = d?.doubanScore.orEmpty()
                                            val im = d?.imdbScore.orEmpty()
                                            if (db.isNotBlank() && db != "0") {
                                                HgemeMetaPill("豆瓣 $db", MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                            }
                                            if (im.isNotBlank() && im != "0") {
                                                HgemeMetaPill("IMDb $im", MiuixTheme.colorScheme.onSurface, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                            }
                                            if (db.isBlank() && im.isBlank() && item.scoreText.isNotBlank()) {
                                                HgemeMetaPill("★ ${item.scoreText}", MiuixTheme.colorScheme.primary, MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                            }
                                        }
                                        if (qualityTags.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                qualityTags.forEach { tag ->
                                                    HgemeMetaPill(tag, MiuixTheme.colorScheme.onSurfaceVariantSummary, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                                }
                                            }
                                        }
                                    }
                                }
                                val summary = d?.summary.orEmpty()
                                if (summary.isNotBlank()) {
                                    Text(
                                        text = summary,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 6,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(Space.sm))
                    }

                    if (item.magnetCount > 0 || item.panCount > 0 || item.playCount > 0) {
                        item(key = "resource_counts") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = Space.md, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (item.magnetCount > 0) HgemeMetaPill("磁力 ${item.magnetCount}")
                                if (item.panCount > 0) HgemeMetaPill("网盘 ${item.panCount}")
                                if (item.playCount > 0) HgemeMetaPill("在线 ${item.playCount}")
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    if (infoRows.isNotEmpty()) {
                        item(key = "info") {
                            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(Space.md),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    infoRows.forEach { (label, value) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Text(
                                                text = label,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.width(34.dp),
                                            )
                                            Text(
                                                text = value,
                                                color = MiuixTheme.colorScheme.onSurface,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp,
                                                maxLines = if (label == "主演") 2 else 3,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(Space.sm))
                        }
                    }

                    item(key = "tabs") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = Space.md, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HgemeFilterChip("磁力资源 ${downloadData?.magnets?.size ?: 0}", tab == 0) { tab = 0 }
                            HgemeFilterChip("网盘资源 ${downloadData?.pans?.size ?: 0}", tab == 1) { tab = 1 }
                            HgemeFilterChip("在线播放 ${downloadData?.playlists?.size ?: 0}", tab == 2) { tab = 2 }
                        }
                    }

                    when {
                        loading -> item(key = "detail_loading") { HgemeLoadingCard("正在加载详情…") }
                        error.isNotBlank() -> item(key = "detail_error") {
                            HgemeErrorCard(error = error, onRetry = { reloadKey += 1 }, onOpenBrowser = { openExternalBrowser() })
                        }
                        downloadLoading -> item(key = "download_loading") { HgemeLoadingCard("正在获取磁力、网盘与在线播放资源…") }
                        downloadError.isNotBlank() -> item(key = "download_error") {
                            HgemeErrorCard(error = downloadError, onRetry = { reloadKey += 1 }, onOpenBrowser = { openExternalBrowser() })
                        }
                        tab == 0 -> {
                            val choices = downloadData?.qualityChoices.orEmpty()
                            if (choices.isNotEmpty()) {
                                item(key = "quality_chips") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = Space.md, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        HgemeFilterChip("全部 ${downloadData?.magnets?.size ?: 0}", qualityKey.isBlank()) { qualityKey = "" }
                                        choices.forEach { choice ->
                                            HgemeFilterChip("${choice.label} ${choice.count}", qualityKey == choice.key) {
                                                qualityKey = if (qualityKey == choice.key) "" else choice.key
                                            }
                                        }
                                    }
                                }
                            }
                            item(key = "magnet_search") {
                                TextField(
                                    value = magnetQuery,
                                    onValueChange = { magnetQuery = it },
                                    label = "筛选磁力标题、格式、字幕或大小",
                                    useLabelAsPlaceholder = true,
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md, vertical = 4.dp),
                                )
                            }
                            if (downloadData?.magnets.isNullOrEmpty()) {
                                item(key = "magnet_empty") {
                                    HgemeEmptyCard("暂无磁力资源", "可切换到网盘资源、在线播放或在浏览器查看")
                                }
                            } else if (filteredMagnets.isEmpty()) {
                                item(key = "magnet_filtered_empty") {
                                    HgemeEmptyCard("没有符合当前筛选条件的资源", "调整清晰度筛选或清空关键词")
                                }
                            } else {
                                item(key = "magnet_caption") {
                                    HgemeSectionCaption("磁力资源（${filteredMagnets.size} 条 · 点击选择保存云盘与目录）")
                                }
                                itemsIndexed(
                                    items = filteredMagnets,
                                    key = { idx, m -> "hg_m_${m.resourceId}_${m.hash}_$idx" },
                                ) { idx, m ->
                                    HgemeMagnetRow(
                                        magnet = m,
                                        isFirst = idx == 0,
                                        isLast = idx == filteredMagnets.lastIndex,
                                        busy = resolvingKey.isNotBlank() && resolvingKey == m.resourceId,
                                        onClick = { pickMagnet(m) },
                                        onCopy = { copyMagnet(m) },
                                    )
                                }
                            }
                        }
                        tab == 1 -> {
                            val pans = downloadData?.pans.orEmpty()
                            if (pans.isEmpty()) {
                                item(key = "pan_empty") {
                                    HgemeEmptyCard("暂无网盘资源", "可切换磁力资源、在线播放或在浏览器查看")
                                }
                            } else {
                                item(key = "pan_caption") {
                                    HgemeSectionCaption("网盘资源（${pans.size} 条 · 点击外部打开，右侧复制链接与提取码）")
                                }
                                itemsIndexed(
                                    items = pans,
                                    key = { idx, p -> "hg_pan_${p.id}_$idx" },
                                ) { idx, p ->
                                    HgemePanRow(
                                        pan = p,
                                        isFirst = idx == 0,
                                        isLast = idx == pans.lastIndex,
                                        onClick = { openPan(p) },
                                        onCopy = {
                                            val text = panCopyText(p)
                                            if (text.isBlank()) {
                                                onShowToast("该网盘资源暂无可用链接")
                                            } else {
                                                clipboard.setText(AnnotatedString(text))
                                                onShowToast(if (p.password.isNotBlank()) "已复制网盘链接与提取码" else "已复制网盘链接")
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        else -> {
                            val playlists = downloadData?.playlists.orEmpty()
                            if (playlists.isEmpty()) {
                                item(key = "play_empty") {
                                    HgemeEmptyCard("暂无在线播放资源", "可切换磁力资源、网盘资源或在浏览器查看")
                                }
                            } else {
                                val safeIdx = playlistIdx.coerceIn(0, playlists.lastIndex)
                                item(key = "playlist_chips") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = Space.md, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        playlists.forEachIndexed { index, line ->
                                            HgemeFilterChip(line.title, safeIdx == index) { playlistIdx = index }
                                        }
                                    }
                                }
                                val line: HgemePlaylist = playlists[safeIdx]
                                item(key = "play_caption") {
                                    HgemeSectionCaption("在线播放 · ${line.title}（共 ${line.episodes.size} 集 · 点击集数使用站内网页播放器）")
                                }
                                val episodeRows = line.episodes.withIndex().chunked(5)
                                itemsIndexed(
                                    items = episodeRows,
                                    key = { idx, chunk -> "hg_ep_row_${line.id}_${chunk.firstOrNull()?.index ?: idx}_$idx" },
                                ) { _, chunk ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = Space.md, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        chunk.forEach { indexed ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(Radius.pill))
                                                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                                    .clickable {
                                                        playUrl = "${baseUrl.trimEnd('/')}/py/${line.id}/${indexed.index + 1}"
                                                    }
                                                    .padding(vertical = 8.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = indexed.value,
                                                    color = MiuixTheme.colorScheme.onSurface,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        repeat((5 - chunk.size).coerceAtLeast(0)) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val url = playUrl
        if (url != null) {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background).statusBarsPadding()) {
                HgemeWebPageOverlay(
                    startUrl = url,
                    bottomClearance = 0.dp,
                    onClose = { playUrl = null },
                    onPickItem = onPickItem,
                    onShowToast = onShowToast,
                )
            }
        }
    }
}

@Composable
private fun HgemeMagnetRow(
    magnet: HgemeMagnet,
    isFirst: Boolean,
    isLast: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = Space.md, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (busy) {
                    Text(
                        text = "正在获取磁力链接…",
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = magnet.title,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 17.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (magnet.qualityLabel.isNotBlank()) {
                        HgemeMetaPill(
                            magnet.qualityLabel,
                            MiuixTheme.colorScheme.primary,
                            MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                        )
                    }
                    if (magnet.subtitleLabel.isNotBlank()) {
                        HgemeMetaPill(magnet.subtitleLabel)
                    }
                    if (magnet.isFolder) {
                        HgemeMetaPill("文件夹/压缩包")
                    }
                    if (magnet.isSpam) {
                        HgemeMetaPill("谨慎下载", MiuixTheme.colorScheme.error, MiuixTheme.colorScheme.error.copy(alpha = 0.12f))
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (magnet.sizeText.isNotBlank()) {
                        Text(
                            text = magnet.sizeText,
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (magnet.seeds > 0 || magnet.peers > 0) {
                        Text(
                            text = "做种 ${magnet.seeds} · 下载 ${magnet.peers}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                        )
                    }
                    if (magnet.timeText.isNotBlank()) {
                        Text(
                            text = magnet.timeText,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (busy) {
                CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .clickable(onClick = onCopy),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MiuixSymbols.copy,
                        contentDescription = "复制磁力",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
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

@Composable
private fun HgemePanRow(
    pan: HgemePan,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = Space.md, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    HgemeMetaPill(
                        pan.panName,
                        MiuixTheme.colorScheme.primary,
                        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                    )
                    if (pan.password.isNotBlank()) {
                        HgemeMetaPill("提取码 ${pan.password}")
                    }
                    if (pan.user.isNotBlank()) {
                        HgemeMetaPill(pan.user)
                    }
                }
                Text(
                    text = pan.title,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 17.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pan.timeText.isNotBlank()) {
                    Text(
                        text = pan.timeText,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    .clickable(onClick = onCopy),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    MiuixSymbols.copy,
                    contentDescription = "复制网盘链接",
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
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
