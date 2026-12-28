package com.cloud123.app.ui.community

import com.cloud123.app.ui.userMessage
import androidx.compose.ui.text.style.TextOverflow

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
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.data.community.CommunityApi
import com.cloud123.app.data.community.CommunityLoginDialog
import com.cloud123.app.data.community.CommunityLoginRequiredException
import com.cloud123.app.data.community.CommunityMediaType
import com.cloud123.app.data.community.CommunityPostMetadata
import com.cloud123.app.data.community.CommunitySessionStore
import com.cloud123.app.data.community.CommunityThreadCreateException
import com.cloud123.app.data.community.CommunityThreadCreateOutcome
import com.cloud123.app.data.community.CommunityVideoInfo
import com.cloud123.app.data.community.communityBuildThreadDraft
import com.cloud123.app.data.community.communityMediaType
import com.cloud123.app.data.community.communitySourceLabel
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
    if (AppGraph.provider.current != CloudProvider.CLOUD123) return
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
    var requestedMediaType by remember { mutableStateOf<String?>(null) }
    var mediaTypeChoices by remember { mutableStateOf<List<String>>(emptyList()) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var unconfirmed by remember { mutableStateOf(false) }
    var posting by remember { mutableStateOf(false) }
    val busy = progress.isNotBlank()

    LaunchedEffect(domain, credentials) {
        val session = credentials?.takeIf { it.isValid }
        if (session == null) {
            loggedIn = false
        } else {
            try {
                loggedIn = CommunityApi.isLoggedIn(domain, session)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: CommunityLoginRequiredException) {
                runCatching { CommunitySessionStore.clear(domain) }
                credentials = null
                loggedIn = false
                message = "社区登录已失效，请重新登录"
            } catch (failure: Exception) {
                loggedIn = true
                message = "暂时无法确认登录状态；可尝试发布，若会话失效会提示重新登录"
            }
        }
    }

    LaunchedEffect(retry) {
        progress = "正在读取文件夹、媒体信息和 TMDB 详情…"
        message = ""
        metadata = null
        videoInfo = null
        mediaType = null
        try {
            require(AppGraph.provider.current == CloudProvider.CLOUD123) { "社区投稿仅支持 123 云盘" }
            val target = original ?: AppGraph.files.filesByIds(listOf(fileId)).singleOrNull { it.id == fileId }
                ?: error("文件夹已失效或无法访问")
            require(canSubmit(target)) { "仅支持名称含 TMDB 编号的普通文件夹" }
            folder = target
            val tmdbId = ZyDraft.tmdb(target.name).toIntOrNull() ?: error("TMDB 编号无效")
            val seed = ZyDraft.seed(target.name, null)
            val prepared = ZyDraft.prepare(target, ZyPreferences(context))
            val inferredKind = prepared.kind.ifBlank { seed.kind }
            val apiKey = OrganizePrefs.load(context).apiKey
            val tmdb = when {
                requestedMediaType != null -> AppGraph.tmdb.details(apiKey, tmdbId, requestedMediaType!!, includeCredits = true)
                inferredKind == "tv" || inferredKind == "movie" -> try {
                    AppGraph.tmdb.details(apiKey, tmdbId, inferredKind, includeCredits = true)
                } catch (failure: com.cloud123.app.core.ApiException) {
                    if (failure.code != 404) throw failure
                    AppGraph.tmdb.details(
                        apiKey,
                        tmdbId,
                        if (inferredKind == "tv") "movie" else "tv",
                        includeCredits = true,
                    )
                }
                else -> {
                    val candidates = listOf("movie", "tv").mapNotNull { candidate ->
                        val detail = try {
                            AppGraph.tmdb.details(apiKey, tmdbId, candidate, includeCredits = true)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (failure: com.cloud123.app.core.ApiException) {
                            if (failure.code == 404) null else throw failure
                        }
                        detail?.let { candidate to it }
                    }
                    when (candidates.size) {
                        0 -> error("无法读取 TMDB 电影或剧集详情，请核对编号")
                        1 -> candidates.single().second
                        else -> {
                            mediaTypeChoices = candidates.map { it.first }
                            message = "此编号同时匹配电影和剧集，请选择类型"
                            return@LaunchedEffect
                        }
                    }
                }
            }
            requestedMediaType = null
            mediaTypeChoices = emptyList()
            val type = communityMediaType(tmdb.mediaType, tmdb.genreIds)
            metadata = CommunityPostMetadata(
                title = tmdb.title,
                year = tmdb.year,
                posterUrl = tmdb.posterPath.takeIf(String::isNotBlank)?.let {
                    "https://image.tmdb.org/t/p/w500/${it.trimStart('/')}"
                }.orEmpty(),
                rating = tmdb.rating.takeIf { it > 0.0 }?.let { "%.1f".format(Locale.US, it) }.orEmpty(),
                genres = tmdb.genres.split("/").map(String::trim).filter(String::isNotBlank),
                director = tmdb.director,
                cast = tmdb.cast,
                plot = tmdb.overview,
                status = tmdb.status,
                countries = listOf(tmdb.originCountries, tmdb.productionCountries)
                    .filter(String::isNotBlank).joinToString(",")
                    .split(',').map(String::trim).filter(String::isNotBlank),
                shareUrl = initialLink,
            )
            videoInfo = CommunityVideoInfo(
                resolution = prepared.resolutions.firstOrNull().orEmpty(),
                source = communitySourceLabel(prepared.sampleName, prepared.channels.firstOrNull().orEmpty()),
                videoProfile = prepared.videoProfile,
                videoCodec = prepared.videoCodec,
                audioCodec = prepared.audioCodec.replace(Regex("\\s+(?:[1-8]\\.[0-8])$"), ""),
                audioProfile = if (Regex("(?i)(?<![a-z0-9])atmos(?![a-z0-9])").containsMatchIn(target.name)) "Atmos" else "",
                audioChannels = when (prepared.audioChannels) {
                    1 -> "1.0"
                    2 -> "2.0"
                    4 -> "4.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> Regex("(?<!\\d)([1-8]\\.[0-8])(?!\\d)").find(target.name)?.value.orEmpty()
                },
                filename = target.name,
            )
            mediaType = type
            if (prepared.warning.isNotBlank()) message = prepared.warning
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            message = failure.userMessage("读取失败，请重试")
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
                if (failure is CommunityThreadCreateException && failure.outcome == CommunityThreadCreateOutcome.UNCONFIRMED) {
                    unconfirmed = true
                }
                if (failure is CommunityLoginRequiredException) {
                    runCatching { CommunitySessionStore.clear(domain) }
                    credentials = null
                    loggedIn = false
                    loginOpen = true
                }
                message = failure.userMessage("请求失败，请检查网络和登录状态")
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

    ZyWindow("投稿到社区", { if (!posting) close() }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(folder?.name ?: "读取文件夹…", fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (completed || unconfirmed) {
                Text(message, color = if (completed) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Button(
                    onClick = close,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(if (completed) "完成" else "关闭", color = MiuixTheme.colorScheme.onPrimary) }
                return@Column
            }
            if (currentMetadata == null || currentVideoInfo == null || currentType == null) {
                Text(progress.ifBlank { message }, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (mediaTypeChoices.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        mediaTypeChoices.forEach { choice ->
                            Button(
                                onClick = {
                                    requestedMediaType = choice
                                    retry += 1
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(if (choice == "tv") "电视剧" else "电影") }
                        }
                    }
                }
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
                val info = currentVideoInfo ?: return@ZyChoice
                videoInfo = info.copy(resolution = if (info.resolution == it) "" else it)
            }
            val normalizedSource = if (currentVideoInfo.source == "WEBRip") "WEB-DL" else currentVideoInfo.source
            ZyChoice(
                "资源渠道",
                ZyDraft.channelOptions,
                ZyDraft.channelOptions.filter { communitySourceLabel("", it) == normalizedSource },
            ) {
                val info = currentVideoInfo ?: return@ZyChoice
                val source = communitySourceLabel("", it)
                val same = info.source == source || (source == "WEB-DL" && info.source == "WEBRip")
                videoInfo = info.copy(source = if (same) "" else source)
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
                                            require(AppGraph.provider.current == CloudProvider.CLOUD123) { "社区投稿仅支持 123 云盘" }
                                            posting = true
                                            try {
                                                message = CommunityApi.createThreadFromMetadata(
                                                    domain = domain,
                                                    credentials = session,
                                                    metadata = currentMetadata,
                                                    videoInfo = currentVideoInfo,
                                                    mediaType = currentType,
                                                )
                                                completed = true
                                            } finally {
                                                posting = false
                                            }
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
