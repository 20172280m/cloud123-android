package com.cloud123.app.ui.community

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.data.community.CommunityApi
import com.cloud123.app.data.community.CommunityLoginDialog
import com.cloud123.app.data.community.CommunityLoginRequiredException
import com.cloud123.app.data.community.CommunityMediaType
import com.cloud123.app.data.community.CommunityPostMetadata
import com.cloud123.app.data.community.CommunitySessionStore
import com.cloud123.app.data.community.CommunityVideoInfo
import com.cloud123.app.data.community.communityBuildThreadDraft
import com.cloud123.app.data.community.communityMediaType
import com.cloud123.app.data.zy.ZyDraft
import com.cloud123.app.data.zy.ZyPreferences
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.zy.ZyChoice
import com.cloud123.app.ui.zy.ZyWindow
import com.cloud123.app.ui.zy.canSubmit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable
internal fun CommunitySubmitEntry(fileId: String, link: String, file: PanFile? = null) {
    var show by remember(fileId, link) { mutableStateOf(false) }
    TextButton(
        text = "投稿到社区",
        onClick = { show = true },
        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        minWidth = 0.dp,
    )
    if (show) CommunitySubmission(fileId, file, link) { show = false }
}

@Composable
internal fun CommunitySubmission(fileId: String, original: PanFile?, initialLink: String = "", close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val domain = remember { CommunitySessionStore.currentDomain() }
    var credentials by remember(domain) { mutableStateOf(CommunitySessionStore.credentials(domain)) }
    var loggedIn by remember(domain) { mutableStateOf(false) }
    var loginOpen by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(original) }
    var metadata by remember { mutableStateOf<CommunityPostMetadata?>(null) }
    var videoInfo by remember { mutableStateOf<CommunityVideoInfo?>(null) }
    var mediaType by remember { mutableStateOf<CommunityMediaType?>(null) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    val busy = progress.isNotBlank()

    LaunchedEffect(domain, credentials) {
        loggedIn = credentials?.takeIf { it.isValid }
            ?.let { runCatching { CommunityApi.isLoggedIn(domain, it) }.getOrDefault(false) }
            ?: false
    }

    LaunchedEffect(retry) {
        progress = "正在读取文件夹、媒体信息和 TMDB 详情…"
        message = ""
        metadata = null
        videoInfo = null
        mediaType = null
        try {
            val target = original ?: AppGraph.files.filesByIds(listOf(fileId)).singleOrNull { it.id == fileId }
                ?: error("文件夹已失效或无法访问")
            require(canSubmit(target)) { "仅支持名称含 TMDB 编号的普通文件夹" }
            folder = target
            val tmdbId = ZyDraft.tmdb(target.name).toIntOrNull() ?: error("TMDB 编号无效")
            val seed = ZyDraft.seed(target.name, null)
            val tmdbMediaType = if (seed.kind == "tv") "tv" else "movie"
            val tmdb = AppGraph.tmdb.details(OrganizePrefs.load(context).apiKey, tmdbId, tmdbMediaType)
            val prepared = ZyDraft.prepare(target, ZyPreferences(context))
            val type = communityMediaType(seed.kind.ifBlank { tmdbMediaType }, tmdb.genreIds)
            metadata = CommunityPostMetadata(
                title = tmdb.title,
                year = tmdb.year,
                posterUrl = tmdb.posterPath.takeIf(String::isNotBlank)?.let {
                    "https://image.tmdb.org/t/p/w500/${it.trimStart('/')}"
                }.orEmpty(),
                rating = tmdb.rating.takeIf { it > 0.0 }?.let { "%.1f".format(Locale.US, it) }.orEmpty(),
                genres = tmdb.genres.split("/").map(String::trim).filter(String::isNotBlank),
                plot = tmdb.overview,
                countries = listOf(tmdb.originCountries, tmdb.productionCountries)
                    .filter(String::isNotBlank).joinToString(",")
                    .split(',').map(String::trim).filter(String::isNotBlank),
                shareUrl = initialLink,
            )
            videoInfo = CommunityVideoInfo(
                resolution = prepared.resolutions.firstOrNull().orEmpty(),
                source = communitySourceLabel(prepared.channels.firstOrNull().orEmpty()),
                filename = target.name,
            )
            mediaType = type
            if (prepared.warning.isNotBlank()) message = prepared.warning
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            message = failure.message?.take(160) ?: "读取失败，请重试"
        } finally {
            progress = ""
        }
    }

    fun runStep(title: String, call: suspend () -> Unit) {
        if (busy || completed) return
        progress = title
        message = ""
        scope.launch {
            try {
                call()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (failure is CommunityLoginRequiredException) {
                    runCatching { CommunitySessionStore.clear(domain) }
                    credentials = null
                    loggedIn = false
                    loginOpen = true
                }
                message = failure.message?.take(160) ?: "请求失败，请检查网络和登录状态"
            } finally {
                progress = ""
            }
        }
    }

    val currentMetadata = metadata
    val currentVideoInfo = videoInfo
    val currentType = mediaType
    val preview = if (currentMetadata != null && currentVideoInfo != null && currentType != null) {
        communityBuildThreadDraft(currentMetadata, currentVideoInfo, currentType)
    } else null

    ZyWindow("投稿到社区", { if (!busy) close() }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(folder?.name ?: "读取文件夹…", fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            if (completed) {
                Text(message, color = MiuixTheme.colorScheme.primary)
                Button(
                    onClick = close,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("完成", color = MiuixTheme.colorScheme.onPrimary) }
                return@Column
            }
            if (currentMetadata == null || currentVideoInfo == null || currentType == null) {
                Text(progress.ifBlank { message }, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (!busy) TextButton(
                    text = "重试",
                    onClick = { retry++ },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    minWidth = 0.dp,
                )
                return@Column
            }

            Text("站点：$domain", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            TextButton(
                text = if (loggedIn) "社区已登录" else "登录社区",
                onClick = { loginOpen = true },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                minWidth = 0.dp,
            )
            if (currentMetadata.shareUrl.isBlank()) {
                Text("将为此文件夹复用或创建单文件分享链接。分享链接会包含在帖子正文中。", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Button(
                    onClick = {
                        runStep("正在准备文件夹分享…") {
                            val target = requireNotNull(folder)
                            val url = AppGraph.shares.createSharesForFiles(listOf(target)).single().url
                            metadata = currentMetadata.copy(shareUrl = url)
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("复用或创建分享") }
            } else {
                Text(currentMetadata.shareUrl, fontSize = 13.sp, color = MiuixTheme.colorScheme.primary)
            }

            TextField(
                value = currentMetadata.title,
                onValueChange = { metadata = currentMetadata.copy(title = it.take(160)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = "标题",
                useLabelAsPlaceholder = false,
            )
            TextField(
                value = currentMetadata.year,
                onValueChange = { metadata = currentMetadata.copy(year = it.take(8)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = "年份",
                useLabelAsPlaceholder = false,
            )
            TextField(
                value = currentMetadata.plot,
                onValueChange = { metadata = currentMetadata.copy(plot = it.take(4000)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                label = "剧情简介",
                useLabelAsPlaceholder = false,
            )
            ZyChoice("分辨率", ZyDraft.resolutionOptions, listOf(currentVideoInfo.resolution).filter(String::isNotBlank)) {
                videoInfo = currentVideoInfo.copy(resolution = if (currentVideoInfo.resolution == it) "" else it)
            }
            ZyChoice(
                "资源渠道",
                ZyDraft.channelOptions,
                ZyDraft.channelOptions.filter { communitySourceLabel(it) == currentVideoInfo.source },
            ) {
                videoInfo = currentVideoInfo.copy(source = if (currentVideoInfo.source == communitySourceLabel(it)) "" else communitySourceLabel(it))
            }
            HorizontalDivider()
            Text("版块：${currentType.forumLabel}（fid ${currentType.fid}）", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            preview?.let {
                Text("帖子标题", fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Text(it.subject, color = MiuixTheme.colorScheme.primary)
                Text("标签 ID：${it.tagIds.joinToString()}", fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (message.isNotBlank()) Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            val missing = when {
                !loggedIn -> "请先登录社区"
                currentMetadata.shareUrl.isBlank() -> "请先准备分享链接"
                currentMetadata.title.isBlank() -> "请填写标题"
                currentVideoInfo.resolution.isBlank() || currentVideoInfo.source.isBlank() -> "请选择分辨率和资源渠道"
                else -> ""
            }
            Text(progress.ifBlank { missing }, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            Button(
                onClick = { confirm = true },
                enabled = missing.isBlank() && !busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) { Text("确认发帖", color = MiuixTheme.colorScheme.onPrimary) }
            Spacer(Modifier.height(12.dp))
            if (confirm && preview != null && currentMetadata != null && currentVideoInfo != null && currentType != null) {
                OverlayDialog(show = true, title = "发布社区帖子？", onDismissRequest = { confirm = false }) {
                    Column(Modifier.fillMaxWidth()) {
                        Text("将向 $domain 的${currentType.forumLabel}版块发布：\n${preview.subject}\n\n帖子会包含 TMDB 海报与简介，以及此文件夹的分享链接。社区发帖至少间隔 65 秒。")
                        Row(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.weight(1f)) {
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = "取消",
                                    onClick = { confirm = false },
                                    colors = ButtonDefaults.textButtonColors(),
                                    minWidth = 0.dp,
                                )
                            }
                            Box(Modifier.weight(1f)) {
                                TextButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    text = "确认发布",
                                    onClick = {
                                        confirm = false
                                        val session = credentials?.takeIf { it.isValid }
                                        if (session == null) {
                                            loginOpen = true
                                            return@TextButton
                                        }
                                        runStep("正在发布帖子…") {
                                            message = CommunityApi.createThreadFromMetadata(
                                                domain = domain,
                                                credentials = session,
                                                metadata = currentMetadata,
                                                videoInfo = currentVideoInfo,
                                                mediaType = currentType,
                                            )
                                            completed = true
                                        }
                                    },
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    minWidth = 0.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (loginOpen) {
        CommunityLoginDialog(
            domain = domain,
            onDismiss = { loginOpen = false },
            onLoggedIn = { saved ->
                credentials = saved
                loggedIn = true
                loginOpen = false
            },
        )
    }
}

private fun communitySourceLabel(value: String): String = when {
    "REMUX" in value.uppercase(Locale.ROOT) -> "REMUX"
    "WEB" in value.uppercase(Locale.ROOT) -> "WEB-DL"
    "HDTV" in value.uppercase(Locale.ROOT) -> "HDTV"
    "BDRIP" in value.uppercase(Locale.ROOT) || "BLURAYENCODE" in value.uppercase(Locale.ROOT) -> "BDRip"
    "蓝光原盘" in value || ".ISO" in value.uppercase(Locale.ROOT) -> "BluRay"
    else -> value
}