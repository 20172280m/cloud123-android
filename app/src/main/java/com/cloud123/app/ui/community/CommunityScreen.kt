package com.cloud123.app.ui.community

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.IconButton
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.data.community.CommunityApi
import com.cloud123.app.data.community.CommunityCredentials
import com.cloud123.app.data.community.CommunityDeadLinkApi
import com.cloud123.app.data.community.CommunityDeadLinkContext
import com.cloud123.app.data.community.CommunityDeadLinkStatus
import com.cloud123.app.data.community.CommunityLoginDialog
import com.cloud123.app.data.community.CommunityLoginRequiredException
import com.cloud123.app.data.community.CommunityPost
import com.cloud123.app.data.community.CommunityReplyException
import com.cloud123.app.data.community.CommunitySessionStore
import com.cloud123.app.data.community.CommunitySite
import com.cloud123.app.data.community.CommunityThread
import com.cloud123.app.data.community.CommunityTransferFlow
import com.cloud123.app.data.community.formatCommunityDeadLinkDate
import com.cloud123.app.data.community.communityLinkHashPrefix
import com.cloud123.app.data.community.replacedDeadLinkHashPrefixes
import com.cloud123.app.data.community.shareKeyHash
import com.cloud123.app.data.community.shouldClearDeadLink
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun CommunityScreen(
    onClose: () -> Unit,
    onOpenTransfer: (String) -> Unit,
    initialQuery: String = "",
    onQueryChanged: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var domain by remember { mutableStateOf(CommunitySessionStore.currentDomain()) }
    var credentials by remember(domain) { mutableStateOf(CommunitySessionStore.credentials(domain)) }
    var loggedIn by remember(domain) { mutableStateOf(false) }
    var skipNextLoginCheckFor by remember(domain) { mutableStateOf<CommunityCredentials?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var posts by remember { mutableStateOf<List<CommunityPost>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchRequestId by remember { mutableStateOf(0) }
    var threadRequestId by remember { mutableStateOf(0) }
    var deadLinkStatuses by remember { mutableStateOf<List<CommunityDeadLinkStatus>>(emptyList()) }
    var deadLinkSharingEnabled by remember { mutableStateOf(CommunitySessionStore.deadLinkSharingEnabled()) }
    var deadLinkRequestId by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<CommunityPost?>(null) }
    var thread by remember { mutableStateOf<CommunityThread?>(null) }
    var loadingThread by remember { mutableStateOf(false) }
    var transferBusy by remember { mutableStateOf(false) }
    var replyReservationResetAvailable by remember { mutableStateOf(false) }
    var resetReplyConfirmation by remember { mutableStateOf(false) }
    var deadLinkStatus by remember { mutableStateOf<CommunityDeadLinkStatus?>(null) }
    var deadLinkInfoOpen by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun refreshDeadLinkStatuses(targetPosts: List<CommunityPost>, requestDomain: String = domain) {
        val requestId = ++deadLinkRequestId
        if (!deadLinkSharingEnabled) {
            deadLinkStatuses = emptyList()
            return
        }
        scope.launch {
            val statuses = CommunityDeadLinkApi.queryStatuses(targetPosts.map { it.id })
            if (domain == requestDomain && requestId == deadLinkRequestId && deadLinkSharingEnabled) {
                deadLinkStatuses = statuses
            }
        }
    }

    LaunchedEffect(domain, credentials) {
        val stored = CommunitySessionStore.credentials(domain)
        credentials = stored
        if (stored == null) {
            loggedIn = false
            return@LaunchedEffect
        }
        if (stored == skipNextLoginCheckFor) {
            skipNextLoginCheckFor = null
            loggedIn = true
            return@LaunchedEffect
        }
        runCatching { CommunityApi.isLoggedIn(domain, stored) }
            .onSuccess { if (credentials == stored) loggedIn = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                // Keep existing state on transient network / mirror redirect jitter.
            }
    }

    fun search() {
        if (query.isBlank() || searching) return
        val requestDomain = domain
        val requestId = ++searchRequestId
        threadRequestId += 1
        keyboard?.hide()
        searching = true
        loadingThread = false
        error = ""
        notice = ""
        progress = ""
        selected = null
        thread = null
        deadLinkStatus = null
        deadLinkInfoOpen = false
        resetReplyConfirmation = false
        deadLinkRequestId += 1
        posts = emptyList()
        deadLinkStatuses = emptyList()
        scope.launch {
            runCatching { CommunityApi.search(requestDomain, query.trim(), credentials) }
                .onSuccess {
                    if (domain != requestDomain || requestId != searchRequestId) return@onSuccess
                    posts = it
                    refreshDeadLinkStatuses(it, requestDomain)
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (domain != requestDomain || requestId != searchRequestId) return@onFailure
                    if (it is CommunityLoginRequiredException) {
                        runCatching { CommunitySessionStore.clear(requestDomain) }
                        credentials = null
                        loggedIn = false
                        loginOpen = true
                    }
                    error = it.message ?: "搜索失败"
                }
            if (domain == requestDomain && requestId == searchRequestId) searching = false
        }
    }

    LaunchedEffect(Unit) {
        if (query.isNotBlank()) {
            onQueryChanged(query)
            search()
        }
    }

    fun openPost(post: CommunityPost) {
        val requestDomain = domain
        val requestId = ++threadRequestId
        deadLinkRequestId += 1
        selected = post
        replyReservationResetAvailable = CommunitySessionStore.hasReplyAttempt(requestDomain, post.id)
        thread = null
        deadLinkStatus = null
        deadLinkInfoOpen = false
        resetReplyConfirmation = false
        progress = ""
        notice = ""
        error = ""
        loadingThread = true
        scope.launch {
            runCatching { CommunityApi.thread(requestDomain, post.id, credentials) }
                .onSuccess { loaded ->
                    if (domain != requestDomain || requestId != threadRequestId || selected?.id != post.id) return@onSuccess
                    thread = loaded
                    val share = loaded.shareLink?.let { parseSharedLinkForProvider(it, CloudProvider.CLOUD123) }
                    val currentHash = share?.let { runCatching { shareKeyHash(it.shareKey) }.getOrNull() }
                    if (deadLinkSharingEnabled) {
                        val dlRequestId = deadLinkRequestId
                        scope.launch {
                            val statuses = CommunityDeadLinkApi.queryStatuses(listOf(post.id))
                            if (domain != requestDomain || requestId != threadRequestId ||
                                dlRequestId != deadLinkRequestId || selected?.id != post.id || !deadLinkSharingEnabled
                            ) return@launch
                            deadLinkStatuses = deadLinkStatuses.filterNot { it.tid == post.id } + statuses
                            deadLinkStatus = if (currentHash != null) {
                                statuses.firstOrNull { it.linkHashPrefix == communityLinkHashPrefix(currentHash) }
                            } else {
                                // Hidden link: warn before the user spends a reply.
                                statuses.maxByOrNull { it.lastReportedAt }
                            }
                            // Merely viewing a post does not confirm either the current link or replacement.
                            // Replaced hashes are passed to SharedLinkScreen and reported alive only after
                            // the transfer flow confirms success.
                        }
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (domain != requestDomain || requestId != threadRequestId || selected?.id != post.id) return@onFailure
                    if (it is CommunityLoginRequiredException) {
                        runCatching { CommunitySessionStore.clear(requestDomain) }
                        credentials = null
                        loggedIn = false
                        loginOpen = true
                    }
                    error = it.message ?: "帖子加载失败"
                }
            if (domain == requestDomain && requestId == threadRequestId && selected?.id == post.id) {
                loadingThread = false
            }
        }
    }

    fun prepareTransfer(post: CommunityPost) {
        if (transferBusy) return
        val requestDomain = domain
        transferBusy = true
        error = ""
        notice = ""
        progress = "获取链接中"
        scope.launch {
            try {
                runCatching {
                    CommunityTransferFlow.prepareShareLink(requestDomain, post.id) { progress = it }
                }.onSuccess { link ->
                    progress = "进入转存"
                    parseSharedLinkForProvider(link, CloudProvider.CLOUD123)?.let { parsed ->
                        val currentHash = runCatching { shareKeyHash(parsed.shareKey) }.getOrNull()
                        val replacedHashes = if (deadLinkSharingEnabled && currentHash != null) {
                            replacedDeadLinkHashPrefixes(deadLinkStatuses, post.id, currentHash).toSet()
                        } else emptySet()
                        CommunityDeadLinkContext.remember(post.id, parsed.shareKey, replacedHashes)
                    }
                    onOpenTransfer(link)
                }.onFailure { problem ->
                    if (problem is kotlinx.coroutines.CancellationException) throw problem
                    error = when (problem) {
                        is CommunityLoginRequiredException -> {
                            runCatching { CommunitySessionStore.clear(requestDomain) }
                            credentials = null
                            loggedIn = false
                            loginOpen = true
                            "请先登录社区后再解锁隐藏链接"
                        }
                        is CommunityReplyException, is ApiException -> problem.message ?: "获取分享链接失败"
                        else -> problem.message ?: "获取分享链接失败"
                    }
                }
            } finally {
                transferBusy = false
                progress = ""
                replyReservationResetAvailable = runCatching {
                    CommunitySessionStore.hasReplyAttempt(requestDomain, post.id)
                }.getOrDefault(false)
            }
        }
    }

    val post = selected
    val deadLinkStatusByTid = deadLinkStatuses.groupBy { it.tid }
    fun selectDomain(option: String) {
        if (domain == option) return
        domain = option
        CommunitySessionStore.selectDomain(option)
        credentials = CommunitySessionStore.credentials(option)
        skipNextLoginCheckFor = null
        searchRequestId += 1
        threadRequestId += 1
        deadLinkRequestId += 1
        searching = false
        loadingThread = false
        selected = null
        thread = null
        posts = emptyList()
        deadLinkStatuses = emptyList()
        deadLinkStatus = null
        deadLinkInfoOpen = false
        resetReplyConfirmation = false
        error = ""
        notice = ""
        progress = ""
    }
    val handleBack = {
        if (showSettings) {
            showSettings = false
        } else if (transferBusy) {
            // Returning mid-transfer would orphan the reply/transfer flow.
            error = "转存处理中，请等待完成后再返回"
        } else if (post != null) {
            threadRequestId += 1
            deadLinkRequestId += 1
            selected = null
            thread = null
            loadingThread = false
            progress = ""
            deadLinkStatus = null
            deadLinkInfoOpen = false
            resetReplyConfirmation = false
            error = ""
            notice = ""
        } else onClose()
    }
    BackHandler(enabled = showSettings || post != null || transferBusy, onBack = handleBack)
    PageScaffold(
        title = when {
            showSettings -> "社区设置"
            post == null -> "社区搜索"
            else -> "帖子详情"
        },
        onBack = handleBack,
        actions = {
            if (post == null && !showSettings) {
                PageIconButton(onClick = { showSettings = true }) {
                    Icon(MiuixSymbols.settings, "社区设置", Modifier.size(23.dp))
                }
            }
        },
    ) {
        if (post == null) {
            if (showSettings) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                    Text(
                        "社区站点",
                        Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        Column {
                            CommunitySite.domains.forEach { option ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { selectDomain(option) }
                                        .padding(horizontal = Space.sm, vertical = Space.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SelectionCheck(selected = domain == option, onClick = { selectDomain(option) })
                                    Text(option, Modifier.padding(start = Space.xs), color = MiuixTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                    Text(
                        "失效链接提醒",
                        Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionCheck(
                            selected = deadLinkSharingEnabled,
                            onClick = {
                                val enabled = !deadLinkSharingEnabled
                                CommunitySessionStore.setDeadLinkSharingEnabled(enabled)
                                deadLinkSharingEnabled = enabled
                                if (enabled) {
                                    refreshDeadLinkStatuses(posts)
                                } else {
                                    deadLinkRequestId += 1
                                    deadLinkStatuses = emptyList()
                                    deadLinkStatus = null
                                }
                            },
                        )
                        Column(Modifier.padding(start = Space.xs)) {
                            Text("分享匿名失效状态", color = MiuixTheme.colorScheme.onSurface)
                            Text(
                                "允许匿名查询和反馈分享链接的失效状态，不会发送分享码、密码或登录信息。",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = FontSize.caption,
                            )
                        }
                    }
                    Text(
                        "社区账号",
                        Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Button(
                        onClick = {
                            if (transferBusy) return@Button
                            if (loggedIn) {
                                CommunitySessionStore.clear(domain)
                                credentials = null
                                skipNextLoginCheckFor = null
                                loggedIn = false
                                notice = ""
                            } else {
                                loginOpen = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    ) { Text(if (loggedIn) "退出社区" else "社区登录") }
                }
            } else {
                TextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onQueryChanged(it)
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    singleLine = true,
                    trailingIcon = { IconButton(onClick = ::search) { Icon(MiuixSymbols.search, "搜索") } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    label = "搜索社区帖子",
                    useLabelAsPlaceholder = false,
                )
                when {
                    searching -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    error.isNotBlank() -> Text(error, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm), color = MiuixTheme.colorScheme.error)
                    query.isNotBlank() && posts.isEmpty() -> Text("没有找到相关帖子", Modifier.fillMaxWidth().padding(24.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                if (notice.isNotBlank()) {
                    Text(notice, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs), color = MiuixTheme.colorScheme.primary)
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(posts, key = { it.id }) { row ->
                        val rowStatuses = deadLinkStatusByTid[row.id].orEmpty()
                        val uniqueLinkHashes = rowStatuses.map { it.linkHashPrefix }.distinct()
                        CommunityPostRow(
                            row,
                            rowStatuses.maxByOrNull { it.lastReportedAt }
                                .takeIf { deadLinkSharingEnabled },
                            multipleReportedLinks = deadLinkSharingEnabled && uniqueLinkHashes.size > 1,
                            onClick = { openPost(row) },
                        )
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                if (loadingThread) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                thread?.let { detail ->
                    Text(detail.title.ifBlank { post.title }, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                    Text("作者：${post.author.ifBlank { "未知" }}    ${post.publishedAt}", Modifier.fillMaxWidth().padding(horizontal = Space.md), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(Space.sm))
                    val share = detail.shareLink?.let { parseSharedLinkForProvider(it, CloudProvider.CLOUD123) }
                    val shareHash = share?.let { runCatching { shareKeyHash(it.shareKey) }.getOrNull() }
                    val matchingStatus = deadLinkStatus?.takeIf {
                        deadLinkSharingEnabled && it.tid == post.id &&
                            (shareHash == null || it.linkHashPrefix == communityLinkHashPrefix(shareHash))
                    }
                    if (matchingStatus != null) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)
                                .clip(RoundedCornerShape(Radius.sm)).background(MiuixTheme.colorScheme.surface).padding(Space.sm),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("社区提醒：${matchingStatus.reports} 人报告此链接疑似失效", modifier = Modifier.weight(1f), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                                top.yukonga.miuix.kmp.basic.TextButton(
                                    text = if (deadLinkInfoOpen) "收起说明" else "ⓘ 说明",
                                    onClick = { deadLinkInfoOpen = !deadLinkInfoOpen },
                                    colors = ButtonDefaults.textButtonColors(),
                                    insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    minWidth = 0.dp,
                                )
                            }
                            Text(
                                "最近报告：${formatCommunityDeadLinkDate(matchingStatus.lastReportedAt)}",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            if (deadLinkInfoOpen) {
                                Text(
                                    "此提醒来自近 30 天内用户的匿名反馈，仅供参考；不会发送分享码、密码或社区登录信息。",
                                    Modifier.fillMaxWidth().padding(top = Space.xs),
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                    Text(detail.body, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm), color = MiuixTheme.colorScheme.onSurface, lineHeight = 23.sp)
                }
                if (error.isNotBlank()) Text(error, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm), color = MiuixTheme.colorScheme.error)
                if (notice.isNotBlank()) Text(notice, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs), color = MiuixTheme.colorScheme.primary)
                if (progress.isNotBlank()) Text(progress, Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs), color = MiuixTheme.colorScheme.primary)
            }
            if (replyReservationResetAvailable && !transferBusy) {
                top.yukonga.miuix.kmp.basic.TextButton(
                    text = "手动解除本帖回复限制",
                    onClick = { resetReplyConfirmation = true },
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.md, vertical = Space.xs),
                    minWidth = 0.dp,
                )
            }
            Button(
                onClick = { prepareTransfer(post) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.md),
                enabled = !loadingThread && !transferBusy && thread != null,
            ) {
                if (transferBusy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text(if (transferBusy) progress.ifBlank { "处理中" } else "转存")
            }
        }
    }

    if (resetReplyConfirmation && post != null) {
        OverlayDialog(
            show = true,
            title = "解除本帖回复保护？",
            onDismissRequest = { resetReplyConfirmation = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "仅在确认上次没有成功回复时解除。否则再次转存可能会重复回复。每日回复计数和 45 秒节流仍保留。",
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    top.yukonga.miuix.kmp.basic.TextButton(
                        modifier = Modifier.weight(1f), text = "保留保护",
                        onClick = { resetReplyConfirmation = false },
                        colors = ButtonDefaults.textButtonColors(),
                        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                    top.yukonga.miuix.kmp.basic.TextButton(
                        modifier = Modifier.weight(1f), text = "确认解除",
                        onClick = {
                            val reset = runCatching { CommunitySessionStore.resetReplyAttempt(domain, post.id) }.getOrDefault(false)
                            replyReservationResetAvailable = !reset
                            if (reset) {
                                error = ""
                                notice = "已解除本帖保护；每日计数仍保留，请确认没有重复回复再重试"
                            } else {
                                notice = ""
                                error = "无法保存回复保护变更，请勿重复尝试"
                            }
                            resetReplyConfirmation = false
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp), minWidth = 0.dp,
                    )
                }
            }
        }
    }

    if (loginOpen) {
        CommunityLoginDialog(
            domain = domain,
            onDismiss = { loginOpen = false },
            onLoggedIn = { saved ->
                skipNextLoginCheckFor = saved
                credentials = saved
                loggedIn = true
                loginOpen = false
                error = ""
                notice = "社区已登录"
            },
        )
    }
}

@Composable
private fun CommunityPostRow(
    post: CommunityPost,
    deadLinkStatus: CommunityDeadLinkStatus?,
    multipleReportedLinks: Boolean = false,
    onClick: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = Space.md).clickable(onClick = onClick),
    ) {
        Column(Modifier.fillMaxWidth().padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(post.title.ifBlank { "（无标题）" }, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (post.tags.isNotEmpty()) Text(post.tags.joinToString(" · "), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${post.author.ifBlank { "未知作者" }} · ${post.publishedAt.ifBlank { "时间未知" }}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text("评论 ${post.comments ?: "—"} · 点赞 ${post.likes ?: "—"}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            if (deadLinkStatus != null) {
                val warning = if (multipleReportedLinks) {
                    "⚠ 多个历史链接有失效报告（最近 ${deadLinkStatus.reports} 人）· ${formatCommunityDeadLinkDate(deadLinkStatus.lastReportedAt)}"
                } else {
                    "⚠ ${deadLinkStatus.reports} 人报告分享链接疑似失效 · ${formatCommunityDeadLinkDate(deadLinkStatus.lastReportedAt)}"
                }
                Text(
                    warning,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.error,
                )
            }
        }
    }
}
