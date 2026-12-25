package com.cloud123.app.ui.pan115

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.pan115.Pan115BroadcastThrottle
import com.cloud123.app.data.pan115.Pan115ChatFile
import com.cloud123.app.data.pan115.Pan115ChatMessage
import com.cloud123.app.data.pan115.Pan115ChatMsgType
import com.cloud123.app.data.pan115.Pan115Conversation
import com.cloud123.app.data.pan115.Pan115Friend
import com.cloud123.app.data.pan115.Pan115FriendRequest
import com.cloud123.app.data.pan115.Pan115Group
import com.cloud123.app.data.pan115.Pan115LocalGroup
import com.cloud123.app.data.pan115.Pan115LocalGroupMember
import com.cloud123.app.data.pan115.Pan115LocalGroupRecord
import com.cloud123.app.data.pan115.Pan115NoticeChannel
import com.cloud123.app.data.pan115.Pan115NoticeItem
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.resource.HgemeCompactSearchInput
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 115「老乡」（网页端 `https://115.com/chat`）原生界面。
 * 一级页：`会话` / `老乡` / `通知` 三段切换；二级页：聊天详情（历史、搜记录、收发文字与网盘文件、转存文件）。
 */
@Composable
fun Pan115ChatScreen(
    onClose: () -> Unit,
    initialDraftText: String = "",
    modifier: Modifier = Modifier,
) {
    val vm: Pan115ChatViewModel = viewModel(
        key = "pan115_chat",
        factory = viewModelFactory {
            initializer {
                Pan115ChatViewModel(
                    backend = AppGraph.pan115Chat,
                    initialDraftText = initialDraftText,
                    localGroupStore = AppGraph.pan115LocalGroups,
                )
            }
        },
    )
    LaunchedEffect(initialDraftText) {
        if (initialDraftText.isNotBlank()) {
            vm.updateDraft(initialDraftText)
        }
    }
    val state = vm.state
    LaunchedEffect(state.toast) {
        if (state.toast.isNotEmpty()) {
            delay(2000)
            vm.clearToast()
        }
    }

    var groupEditorVisible by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<Pan115LocalGroup?>(null) }

    val active = state.activeConversation
    val activeLocalGroup = state.activeLocalGroup
    BackHandler {
        when {
            active != null && state.historySearchOpen -> vm.toggleHistorySearch()
            active != null -> vm.closeConversation()
            activeLocalGroup != null -> vm.closeLocalGroup()
            else -> onClose()
        }
    }

    Box(modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        when {
            active != null -> ConversationThreadView(
                conv = active,
                state = state,
                onBack = vm::closeConversation,
                onRefresh = vm::refreshActiveConversation,
                onLoadOlder = vm::loadOlderMessages,
                onToggleSearch = vm::toggleHistorySearch,
                onUpdateKeyword = vm::updateHistoryKeyword,
                onRunSearch = vm::runHistorySearch,
                onLoadMoreSearch = vm::loadMoreHistorySearch,
                onUpdateDraft = vm::updateDraft,
                onSendText = vm::sendText,
                onSendFiles = vm::sendFiles,
                onReceiveFile = vm::receiveFile,
                onRecall = vm::recallMessage,
                onDelete = vm::deleteMessage,
            )
            activeLocalGroup != null -> LocalGroupThreadView(
                group = activeLocalGroup,
                state = state,
                onBack = vm::closeLocalGroup,
                onEdit = {
                    editingGroup = activeLocalGroup
                    groupEditorVisible = true
                },
                onUpdateInterval = { sec -> vm.updateLocalGroupInterval(activeLocalGroup.id, sec) },
                onUpdateDraft = vm::updateDraft,
                onSendText = vm::sendLocalGroupText,
                onSendFiles = vm::sendLocalGroupFiles,
                onRetryFailed = vm::retryLocalGroupFailed,
                onCancelSend = vm::cancelBroadcast,
            )
            else -> ChatHomeView(
                state = state,
                onClose = onClose,
                onRefresh = vm::refreshAll,
                onCreateLocalGroup = {
                    editingGroup = null
                    groupEditorVisible = true
                },
                onOpenLocalGroup = vm::openLocalGroup,
                onSelectTab = vm::selectTab,
                onOpenConversation = vm::openConversation,
                onOpenFriend = vm::openFriend,
                onOpenGroup = vm::openGroup,
                onSearchKeywordChange = vm::updateSearchKeyword,
                onSearchUsers = vm::searchUsers,
                onSendFriendRequest = vm::sendFriendRequest,
                onAcceptFriendRequest = vm::acceptFriendRequest,
            )
        }

        if (groupEditorVisible) {
            LocalGroupEditorSheet(
                existing = editingGroup,
                candidates = remember(state.conversations, state.friends, state.groups) {
                    vm.availableBroadcastMembers()
                },
                onDismiss = {
                    groupEditorVisible = false
                    editingGroup = null
                },
                onSave = { name, members, intervalSeconds ->
                    if (vm.saveLocalGroup(editingGroup?.id, name, members, intervalSeconds)) {
                        groupEditorVisible = false
                        editingGroup = null
                    }
                },
                onDelete = editingGroup?.let { target ->
                    {
                        vm.deleteLocalGroup(target.id)
                        groupEditorVisible = false
                        editingGroup = null
                    }
                },
            )
        }

        if (state.toast.isNotEmpty()) {
            PageMessage(
                message = state.toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp),
            )
        }
    }
}

@Composable
private fun ChatHomeView(
    state: Pan115ChatUiState,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onCreateLocalGroup: () -> Unit,
    onOpenLocalGroup: (String) -> Unit,
    onSelectTab: (Pan115ChatTab) -> Unit,
    onOpenConversation: (Pan115Conversation) -> Unit,
    onOpenFriend: (Pan115Friend) -> Unit,
    onOpenGroup: (Pan115Group) -> Unit,
    onSearchKeywordChange: (String) -> Unit,
    onSearchUsers: () -> Unit,
    onSendFriendRequest: (String, String) -> Unit,
    onAcceptFriendRequest: (Pan115FriendRequest) -> Unit,
) {
    var requestTarget by remember { mutableStateOf<Pan115Friend?>(null) }

    PageScaffold(
        title = "115 老乡",
        onBack = onClose,
        actions = {
            PageIconButton(onClick = onCreateLocalGroup) {
                Icon(MiuixSymbols.add, "新建本地群发组", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
            PageIconButton(onClick = onRefresh, enabled = !state.loading) {
                Icon(MiuixSymbols.refresh, "刷新", Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        if (state.draftText.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xxs),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
                cornerRadius = 12.dp,
            ) {
                Text(
                    text = "已携带待发送内容（请选择一个老乡或群聊后发送）",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                )
            }
        }

        // 三段切换：会话 / 老乡 / 通知
        val unreadConv = remember(state.conversations) { state.conversations.sumOf { it.unreadCount } }
        val reqCount = state.friendRequests.size
        val unreadNotices = remember(state.noticeChannels) { state.noticeChannels.sumOf { it.unreadCount } }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.md, vertical = Space.xs)
                .clip(RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.secondaryContainer)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Pan115ChatTab.entries.forEach { tab ->
                val selected = state.tab == tab
                val badge = when (tab) {
                    Pan115ChatTab.CONVERSATIONS -> unreadConv
                    Pan115ChatTab.CONTACTS -> reqCount
                    Pan115ChatTab.NOTICES -> unreadNotices
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) MiuixTheme.colorScheme.surface else Color.Transparent)
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val label = if (badge > 0) "${tab.label} ($badge)" else tab.label
                    Text(
                        text = label,
                        fontSize = FontSize.sub,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }

        if (state.loading && state.conversations.isEmpty() && state.friends.isEmpty() && state.notices.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(size = 28.dp)
            }
            return@PageScaffold
        }

        if (state.error.isNotEmpty() && state.conversations.isEmpty() && state.friends.isEmpty() && !(state.tab == Pan115ChatTab.CONVERSATIONS && state.localGroups.isNotEmpty())) {
            Column(
                modifier = Modifier.fillMaxSize().padding(Space.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Spacer(Modifier.height(Space.sm))
                Button(
                    onClick = onRefresh,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
            }
            return@PageScaffold
        }

        when (state.tab) {
            Pan115ChatTab.CONVERSATIONS -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                if (state.localGroups.isNotEmpty()) {
                    item(key = "_local_groups_header") {
                        SectionLabel("本地群发组（${state.localGroups.size}）")
                    }
                    items(state.localGroups, key = { "local_${it.id}" }) { group ->
                        LocalGroupRow(group = group, onClick = { onOpenLocalGroup(group.id) })
                    }
                    if (state.conversations.isNotEmpty()) {
                        item(key = "_conv_header") {
                            SectionLabel("会话")
                        }
                    }
                }
                if (state.conversations.isEmpty()) {
                    if (state.localGroups.isEmpty()) {
                        item {
                            EmptyHint("暂无会话记录", "可在「老乡」选择联系人或点右上角 + 建本地群发组")
                        }
                    } else if (state.error.isNotEmpty()) {
                        item {
                            EmptyHint("线上会话暂不可用", state.error)
                        }
                    }
                } else {
                    items(state.conversations, key = { it.contactId }) { conv ->
                        ConversationRow(conv = conv, onClick = { onOpenConversation(conv) })
                    }
                }
                item { Spacer(Modifier.height(Space.xl).navigationBarsPadding()) }
            }

            Pan115ChatTab.CONTACTS -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Box(Modifier.weight(1f)) {
                            CloudSearch(
                                query = state.searchKeyword,
                                onQueryChange = onSearchKeywordChange,
                                label = "搜索 115 账号或昵称添加老乡",
                                onSearch = { onSearchUsers() },
                            )
                        }
                        Button(
                            onClick = onSearchUsers,
                            enabled = !state.searchLoading && state.searchKeyword.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                        ) {
                            val searchEnabled = !state.searchLoading && state.searchKeyword.isNotBlank()
                            Text(
                                "搜索",
                                color = if (searchEnabled) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                if (state.searchResults.isNotEmpty()) {
                    item { SectionLabel("搜索结果") }
                    items(state.searchResults, key = { "search_${it.uid}" }) { user ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
                            cornerRadius = 14.dp,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(Space.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AvatarView(user.avatar, user.displayName, 40.dp)
                                Spacer(Modifier.width(Space.sm))
                                Column(Modifier.weight(1f)) {
                                    Text(user.displayName, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("ID: ${user.uid}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                TextButton(
                                    text = "加老乡",
                                    onClick = { requestTarget = user },
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    minWidth = 0.dp,
                                )
                            }
                        }
                    }
                }
                if (state.friendRequests.isNotEmpty()) {
                    item { SectionLabel("新老乡申请（${state.friendRequests.size}）") }
                    items(state.friendRequests, key = { "req_${it.uid}" }) { req ->
                        FriendRequestRow(req = req, onAccept = { onAcceptFriendRequest(req) })
                    }
                }
                item { SectionLabel("我的老乡（${state.friends.size}）") }
                if (state.friends.isEmpty()) {
                    item { EmptyHint("暂无老乡", "可以通过上方搜索添加 115 老乡") }
                } else {
                    items(state.friends, key = { "friend_${it.uid}" }) { friend ->
                        FriendRow(friend = friend, onClick = { onOpenFriend(friend) })
                    }
                }
                item { SectionLabel("群聊（${state.groups.size}）") }
                if (state.groups.isEmpty()) {
                    item { EmptyHint("暂无群聊", "加入的 115 群聊会显示在这里") }
                } else {
                    items(state.groups, key = { "group_${it.tid}" }) { group ->
                        GroupRow(group = group, onClick = { onOpenGroup(group) })
                    }
                }
                item { Spacer(Modifier.height(Space.xl).navigationBarsPadding()) }
            }

            Pan115ChatTab.NOTICES -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                if (state.noticeChannels.isNotEmpty()) {
                    item { SectionLabel("通知频道") }
                    items(state.noticeChannels, key = { "ch_${it.id}" }) { ch ->
                        NoticeChannelRow(ch)
                    }
                }
                item { SectionLabel("通知动态") }
                if (state.notices.isEmpty()) {
                    item { EmptyHint("暂无通知", "系统通知与我聊通知会显示在这里") }
                } else {
                    items(state.notices, key = { "${it.category}_${it.id}" }) { item ->
                        NoticeItemRow(item)
                    }
                }
                item { Spacer(Modifier.height(Space.xl).navigationBarsPadding()) }
            }
        }
    }

    requestTarget?.let { target ->
        var greeting by remember(target.uid) { mutableStateOf("你好，交个老乡") }
        AppSheet(onDismiss = { requestTarget = null }) {
            Text("添加老乡：${target.displayName}", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(Space.xs))
            TextField(
                value = greeting,
                onValueChange = { greeting = it },
                label = "验证消息",
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = { requestTarget = null },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        onSendFriendRequest(target.uid, greeting)
                        requestTarget = null
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("发送申请", color = MiuixTheme.colorScheme.onPrimary) }
            }
        }
    }
}

@Composable
private fun ConversationThreadView(
    conv: Pan115Conversation,
    state: Pan115ChatUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadOlder: () -> Unit,
    onToggleSearch: () -> Unit,
    onUpdateKeyword: (String) -> Unit,
    onRunSearch: () -> Unit,
    onLoadMoreSearch: () -> Unit,
    onUpdateDraft: (String) -> Unit,
    onSendText: () -> Unit,
    onSendFiles: (List<PanFile>) -> Unit,
    onReceiveFile: (Pan115ChatMessage, String, String) -> Unit,
    onRecall: (Pan115ChatMessage) -> Unit,
    onDelete: (Pan115ChatMessage) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val searchFocusRequester = remember { FocusRequester() }
    var showSendPicker by remember { mutableStateOf(false) }
    var receiveTarget by remember { mutableStateOf<Pair<Pan115ChatMessage, Pan115ChatFile>?>(null) }
    var menuMessage by remember { mutableStateOf<Pan115ChatMessage?>(null) }

    val trimmedKeyword = state.historyKeyword.trim()
    val showingSearch = state.historySearchOpen && trimmedKeyword.isNotEmpty()
    val searchSynced = state.historySearchQuery == trimmedKeyword
    val waitingForSearch = showingSearch && state.historySearchError.isEmpty() && (state.historySearchLoading || !searchSynced)
    val displayMessages = if (showingSearch) {
        if (searchSynced) state.historySearchResults else emptyList()
    } else {
        state.messages
    }

    LaunchedEffect(state.historySearchOpen) {
        if (state.historySearchOpen) {
            delay(80L)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(state.messages.lastOrNull()?.mid, state.historySearchOpen) {
        if (!state.historySearchOpen && state.messages.isNotEmpty()) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }

    LaunchedEffect(state.historySearchQuery, state.historySearchResults.firstOrNull()?.mid) {
        if (showingSearch && state.historySearchResults.isNotEmpty()) {
            searchListState.scrollToItem(0)
        }
    }

    PageScaffold(
        title = conv.name,
        showTitle = !state.historySearchOpen,
        onBack = onBack,
        actions = {
            PageIconButton(onClick = onToggleSearch) {
                Icon(MiuixSymbols.search, "搜索记录", Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
            PageIconButton(onClick = onRefresh, enabled = !state.messagesLoading) {
                Icon(MiuixSymbols.refresh, "刷新消息", Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurface)
            }
        },
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            if (state.historySearchOpen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = Space.xs, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xxs),
                ) {
                    PageIconButton(onClick = onToggleSearch) {
                        Icon(
                            MiuixSymbols.chevronBackward,
                            "退出搜索",
                            Modifier.size(22.dp),
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                    HgemeCompactSearchInput(
                        value = state.historyKeyword,
                        placeholder = "搜索当前会话记录",
                        onValueChange = onUpdateKeyword,
                        onSearch = onRunSearch,
                        onClear = { onUpdateKeyword("") },
                        focusRequester = searchFocusRequester,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "搜索",
                        onClick = onRunSearch,
                        enabled = !state.historySearchLoading && trimmedKeyword.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.primary,
                            disabledColor = Color.Transparent,
                            disabledTextColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f),
                        ),
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        minWidth = 0.dp,
                    )
                }
                HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    (!showingSearch && state.messagesLoading && displayMessages.isEmpty()) || waitingForSearch -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(size = 26.dp)
                        }
                    }
                    showingSearch && state.historySearchError.isNotEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(Space.xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(state.historySearchError, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Spacer(Modifier.height(Space.xs))
                            Button(
                                onClick = onRunSearch,
                                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                            ) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
                        }
                    }
                    !showingSearch && state.messagesError.isNotEmpty() && displayMessages.isEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(Space.xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(state.messagesError, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Spacer(Modifier.height(Space.xs))
                            Button(
                    onClick = onRefresh,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
                        }
                    }
                    displayMessages.isEmpty() -> {
                        EmptyHint(
                            if (showingSearch) "未找到相关消息" else "暂无消息",
                            if (showingSearch) "换个关键词试试" else "发送第一条文字或 115 网盘文件",
                        )
                    }
                    else -> {
                        LazyColumn(
                            state = if (showingSearch) searchListState else listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                            verticalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            if (showingSearch) {
                                item(key = "_search_summary") {
                                    Text(
                                        text = "「$trimmedKeyword」共匹配 ${displayMessages.size} 条${if (state.historySearchHasMore) "+" else ""}",
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                            } else if (state.hasMoreHistory) {
                                item(key = "_load_older") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        TextButton(
                                            text = if (state.messagesLoading) "正在加载…" else "加载更早消息",
                                            onClick = onLoadOlder,
                                            enabled = !state.messagesLoading,
                                        )
                                    }
                                }
                            }
                            items(displayMessages, key = { it.mid }) { msg ->
                                MessageBubble(
                                    msg = msg,
                                    isGroup = conv.isGroup,
                                    onLongPress = { menuMessage = msg },
                                    onReceiveFile = { file -> receiveTarget = msg to file },
                                )
                            }
                            if (showingSearch && state.historySearchHasMore) {
                                item(key = "_load_more_search") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        TextButton(
                                            text = if (state.historySearchLoadingMore) "正在加载…" else "加载更多结果",
                                            onClick = onLoadMoreSearch,
                                            enabled = !state.historySearchLoadingMore,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                PageIconButton(onClick = { showSendPicker = true }, enabled = !state.sending) {
                    Icon(MiuixSymbols.folder, "发送网盘文件", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                }
                TextField(
                    value = state.draftText,
                    onValueChange = onUpdateDraft,
                    label = "输入消息…",
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                Button(
                    onClick = onSendText,
                    enabled = !state.sending && state.draftText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) {
                    val sendEnabled = !state.sending && state.draftText.isNotBlank()
                    Text(
                        if (state.sending) "发送中" else "发送",
                        color = if (sendEnabled) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }

    if (showSendPicker) {
        Pan115PickFilesSheet(
            title = "选择要发送的 115 文件 / 文件夹",
            folderOnly = false,
            onDismiss = { showSendPicker = false },
            onConfirmFiles = { files ->
                showSendPicker = false
                onSendFiles(files)
            },
            onConfirmFolder = {},
        )
    }

    receiveTarget?.let { (msg, chatFile) ->
        Pan115PickFilesSheet(
            title = "转存「${chatFile.name}」到…",
            folderOnly = true,
            onDismiss = { receiveTarget = null },
            onConfirmFiles = {},
            onConfirmFolder = { folderId ->
                receiveTarget = null
                onReceiveFile(msg, chatFile.snapId, folderId)
            },
        )
    }

    menuMessage?.let { msg ->
        AppSheet(onDismiss = { menuMessage = null }) {
            Text("消息操作", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(Space.xs))
            if (msg.text.isNotBlank()) {
                TextButton(
                    text = "复制文字",
                    onClick = {
                        clipboard.setText(AnnotatedString(msg.text))
                        menuMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (msg.isSelf && !msg.recalled) {
                TextButton(
                    text = "撤回消息",
                    onClick = {
                        menuMessage = null
                        onRecall(msg)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            TextButton(
                text = "删除此消息",
                onClick = {
                    menuMessage = null
                    onDelete(msg)
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.error,
                ),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: Pan115ChatMessage,
    isGroup: Boolean,
    onLongPress: () -> Unit,
    onReceiveFile: (Pan115ChatFile) -> Unit,
) {
    if (msg.type == Pan115ChatMsgType.SYSTEM) {
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(
                text = msg.text,
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isSelf) Alignment.End else Alignment.Start,
    ) {
        if (!msg.isSelf && isGroup && msg.fromName.isNotBlank()) {
            Text(
                text = msg.fromName,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .widthIn(max = 290.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (msg.isSelf) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer,
                )
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            when (msg.type) {
                Pan115ChatMsgType.FILE -> Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    msg.files.forEach { file ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            Icon(
                                if (file.isFolder) MiuixSymbols.folder else MiuixSymbols.document,
                                null,
                                Modifier.size(22.dp),
                                tint = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.primary,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    fontSize = FontSize.sub,
                                    fontWeight = FontWeight.Medium,
                                    color = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (file.isFolder) "文件夹" else formatSize(file.size),
                                    fontSize = FontSize.caption,
                                    color = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                        if (file.snapId.isNotBlank()) {
                            TextButton(
                                text = "转存到网盘",
                                onClick = { onReceiveFile(file) },
                                colors = ButtonDefaults.textButtonColors(
                                    color = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.16f) else MiuixTheme.colorScheme.secondaryContainer,
                                    textColor = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.primary,
                                ),
                                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        }
                    }
                }
                Pan115ChatMsgType.IMAGE -> AsyncImage(
                    model = msg.imageUrl,
                    contentDescription = "图片消息",
                    modifier = Modifier.size(width = 180.dp, height = 180.dp).clip(RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Crop,
                )
                else -> Text(
                    text = msg.text,
                    fontSize = FontSize.sub,
                    color = if (msg.isSelf) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                )
            }
        }
        if (msg.sendTimeMs > 0L) {
            Text(
                text = formatShortDateTime(msg.sendTimeMs),
                fontSize = 10.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun Pan115PickFilesSheet(
    title: String,
    folderOnly: Boolean,
    onDismiss: () -> Unit,
    onConfirmFiles: (List<PanFile>) -> Unit,
    onConfirmFolder: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var crumbs by remember { mutableStateOf(listOf(Crumb("0", "根目录"))) }
    var query by remember { mutableStateOf("") }
    var activeKeyword by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<PanFile>>(emptyList()) }
    var selectedFiles by remember { mutableStateOf<Map<String, PanFile>>(emptyMap()) }
    var nextPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val currentId = crumbs.last().id

    // 输入停顿后自动触发当前目录/全盘递归搜索
    LaunchedEffect(query) {
        val kw = query.trim()
        if (kw == activeKeyword) return@LaunchedEffect
        if (kw.isEmpty()) {
            activeKeyword = ""
            return@LaunchedEffect
        }
        delay(350L)
        activeKeyword = kw
    }

    LaunchedEffect(currentId, activeKeyword, reloadTick) {
        loading = true
        loadingMore = false
        error = ""
        hasMore = false
        nextPage = 1
        val reqFolder = currentId
        val reqKeyword = activeKeyword
        runCatching {
            AppGraph.pan115Files.list(
                parentId = reqFolder,
                page = 1,
                sortKey = SortKey.NAME,
                ascending = true,
                keyword = reqKeyword,
            )
        }.onSuccess { res ->
            if (currentId != reqFolder || activeKeyword != reqKeyword) return@onSuccess
            items = if (folderOnly) res.files.filter { it.isFolder } else res.files
            hasMore = res.hasMore
            nextPage = res.nextPage
            loading = false
            listState.scrollToItem(0)
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (currentId != reqFolder || activeKeyword != reqKeyword) return@onFailure
            error = err.message ?: if (reqKeyword.isNotEmpty()) "搜索文件失败" else "读取目录失败"
            loading = false
        }
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        val reqFolder = currentId
        val reqKeyword = activeKeyword
        val reqPage = nextPage
        loadingMore = true
        scope.launch {
            runCatching {
                AppGraph.pan115Files.list(
                    parentId = reqFolder,
                    page = reqPage,
                    sortKey = SortKey.NAME,
                    ascending = true,
                    keyword = reqKeyword,
                )
            }.onSuccess { res ->
                if (currentId != reqFolder || activeKeyword != reqKeyword) return@onSuccess
                val incoming = if (folderOnly) res.files.filter { it.isFolder } else res.files
                items = (items + incoming).distinctBy { it.id }
                hasMore = res.hasMore
                nextPage = res.nextPage
                loadingMore = false
            }.onFailure { err ->
                if (err is CancellationException) throw err
                if (currentId != reqFolder || activeKeyword != reqKeyword) return@onFailure
                loadingMore = false
            }
        }
    }

    // 必须关闭外层 AppSheet 的 verticalScroll，由内部 LazyColumn 独立承接上下滑动
    AppSheet(onDismiss = onDismiss, scrollable = false) {
        Text(title, fontSize = FontSize.title, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(Space.xs))
        HgemeCompactSearchInput(
            value = query,
            placeholder = if (folderOnly) "搜索目标文件夹" else "搜索 115 文件或文件夹",
            onValueChange = { query = it },
            onSearch = {
                activeKeyword = query.trim()
                reloadTick += 1
            },
            onClear = {
                query = ""
                activeKeyword = ""
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            if (crumbs.size > 1) {
                TextButton(
                    text = "返回上级",
                    onClick = {
                        crumbs = crumbs.dropLast(1)
                        query = ""
                        activeKeyword = ""
                    },
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            Text(
                text = if (activeKeyword.isNotEmpty()) {
                    "搜索「$activeKeyword」· ${crumbs.last().name}"
                } else {
                    crumbs.joinToString(" / ") { it.name }
                },
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(Space.xxs))
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 360.dp),
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(size = 24.dp)
                }
                error.isNotEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
                    Spacer(Modifier.height(Space.xs))
                    TextButton(text = "重试", onClick = { reloadTick += 1 })
                }
                items.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = if (activeKeyword.isNotEmpty()) "未找到匹配项目" else "此目录暂无可选项目",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (hasMore) {
                        Spacer(Modifier.height(Space.xs))
                        TextButton(
                            text = if (loadingMore) "正在加载…" else "继续加载下一页",
                            onClick = { loadMore() },
                            enabled = !loadingMore,
                        )
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it.id }) { file ->
                        val checked = file.id in selectedFiles
                        val toggleSelect = {
                            selectedFiles = if (checked) {
                                selectedFiles - file.id
                            } else {
                                selectedFiles + (file.id to file)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (file.isFolder) {
                                        crumbs = crumbs + Crumb(file.id, file.name)
                                        query = ""
                                        activeKeyword = ""
                                    } else {
                                        toggleSelect()
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (file.isFolder) MiuixSymbols.folder else MiuixSymbols.document,
                                null,
                                Modifier.size(20.dp),
                                tint = if (file.isFolder) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.width(Space.xs))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, fontSize = FontSize.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = if (file.isFolder) "文件夹 · 点名称进入" else formatSize(file.size),
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            if (!folderOnly) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = Space.xs)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (checked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondaryContainer,
                                        )
                                        .clickable(onClick = toggleSelect)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (checked) "已选" else "选择",
                                        fontSize = FontSize.caption,
                                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (checked) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                    if (hasMore) {
                        item(key = "_load_more") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.xs),
                                contentAlignment = Alignment.Center,
                            ) {
                                TextButton(
                                    text = if (loadingMore) "正在加载…" else "加载更多",
                                    onClick = { loadMore() },
                                    enabled = !loadingMore,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (!folderOnly && selectedFiles.isNotEmpty()) {
            val folderCount = selectedFiles.values.count { it.isFolder }
            val fileCount = selectedFiles.size - folderCount
            val summary = buildList {
                if (folderCount > 0) add("$folderCount 个文件夹")
                if (fileCount > 0) add("$fileCount 个文件")
            }.joinToString("、")
            Spacer(Modifier.height(Space.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已选 $summary",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    text = "清空",
                    onClick = { selectedFiles = emptyMap() },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    ),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    minWidth = 0.dp,
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
            if (folderOnly) {
                Button(
                    onClick = { onConfirmFolder(currentId) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) { Text("转存到此目录", color = MiuixTheme.colorScheme.onPrimary) }
            } else {
                Button(
                    onClick = { onConfirmFiles(selectedFiles.values.toList()) },
                    enabled = selectedFiles.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) {
                    Text(
                        "发送 (${selectedFiles.size})",
                        color = if (selectedFiles.isNotEmpty()) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalGroupRow(group: Pan115LocalGroup, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            AvatarView("", group.name, 44.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        group.name,
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    BadgeChip("本地群发")
                    Text("${group.members.size} 人", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = group.lastPreview,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (group.updatedAtMs > 0L) {
                Spacer(Modifier.width(Space.xs))
                Text(formatShortDateTime(group.updatedAtMs), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun LocalGroupThreadView(
    group: Pan115LocalGroup,
    state: Pan115ChatUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onUpdateInterval: (Int) -> Unit,
    onUpdateDraft: (String) -> Unit,
    onSendText: () -> Unit,
    onSendFiles: (List<PanFile>) -> Unit,
    onRetryFailed: (Pan115LocalGroupRecord) -> Unit,
    onCancelSend: () -> Unit,
) {
    var showSendPicker by remember { mutableStateOf(false) }

    LocalGroupThreadContent(
        group = group,
        draftText = state.draftText,
        sending = state.sending,
        broadcastProgress = state.broadcastProgress,
        broadcastFraction = state.broadcastFraction,
        onBack = onBack,
        onEdit = onEdit,
        onUpdateInterval = onUpdateInterval,
        onUpdateDraft = onUpdateDraft,
        onSendText = onSendText,
        onOpenFilePicker = { showSendPicker = true },
        onRetryFailed = onRetryFailed,
        onCancelSend = onCancelSend,
    )

    if (showSendPicker) {
        Pan115PickFilesSheet(
            title = "选择要群发的文件 / 文件夹",
            folderOnly = false,
            onDismiss = { showSendPicker = false },
            onConfirmFiles = { files ->
                showSendPicker = false
                onSendFiles(files)
            },
            onConfirmFolder = {},
        )
    }
}

@Composable
internal fun LocalGroupThreadContent(
    group: Pan115LocalGroup,
    draftText: String,
    sending: Boolean,
    broadcastProgress: String,
    broadcastFraction: Float,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onUpdateInterval: (Int) -> Unit,
    onUpdateDraft: (String) -> Unit,
    onSendText: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onRetryFailed: (Pan115LocalGroupRecord) -> Unit,
    onCancelSend: () -> Unit,
) {
    val listState = rememberLazyListState()
    var intervalSheetOpen by remember { mutableStateOf(false) }

    LaunchedEffect(group.records.size) {
        if (group.records.isNotEmpty()) {
            listState.scrollToItem(group.records.lastIndex)
        }
    }

    PageScaffold(
        title = "${group.name}（${group.members.size}人）",
        onBack = onBack,
        actions = {
            TextButton(
                text = "成员",
                onClick = onEdit,
                enabled = !sending,
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.primary,
                ),
                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                minWidth = 0.dp,
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (broadcastProgress.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MiuixTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = Space.md, vertical = Space.xs),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = broadcastProgress,
                            fontSize = FontSize.caption,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            text = "中止",
                            onClick = onCancelSend,
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.error,
                            ),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            minWidth = 0.dp,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { broadcastFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.primary,
                        ),
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { intervalSheetOpen = true }
                        .padding(horizontal = Space.md, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "防风控间隔：${Pan115BroadcastThrottle.formatIntervalRange(group.safeIntervalSeconds)}随机 · 遇风控自动中止",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "调整",
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = Space.xs),
                    )
                }
                HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (group.records.isEmpty()) {
                    EmptyHint(
                        "本地群发组",
                        "发送文字、115 文件或文件夹，将按 ${Pan115BroadcastThrottle.formatIntervalRange(group.safeIntervalSeconds)}随机间隔逐一送达 ${group.members.size} 位成员（彼此不可见）",
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        items(group.records, key = { it.id }) { record ->
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 290.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MiuixTheme.colorScheme.primary)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    if (record.files.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                                            record.files.forEach { file ->
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                                ) {
                                                    Icon(
                                                        if (file.isFolder) MiuixSymbols.folder else MiuixSymbols.document,
                                                        null,
                                                        Modifier.size(18.dp),
                                                        tint = MiuixTheme.colorScheme.onPrimary,
                                                    )
                                                    Text(
                                                        text = file.name,
                                                        fontSize = FontSize.sub,
                                                        color = MiuixTheme.colorScheme.onPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Text(record.text, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onPrimary)
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                ) {
                                    val statusText = if (record.failed.isEmpty()) {
                                        "已发 ${record.successIds.size}/${record.totalCount} 人"
                                    } else {
                                        "成功 ${record.successIds.size}/${record.totalCount} · 失败 ${record.failed.size}"
                                    }
                                    Text(
                                        text = "${formatShortDateTime(record.timeMs)} · $statusText",
                                        fontSize = 11.sp,
                                        color = if (record.failed.isEmpty()) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.error,
                                    )
                                    if (record.failed.isNotEmpty() && !sending) {
                                        TextButton(
                                            text = "重试失败项",
                                            onClick = { onRetryFailed(record) },
                                            colors = ButtonDefaults.textButtonColors(
                                                color = Color.Transparent,
                                                textColor = MiuixTheme.colorScheme.primary,
                                            ),
                                            insideMargin = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            minWidth = 0.dp,
                                        )
                                    }
                                }
                                if (record.failed.isNotEmpty()) {
                                    val memberNames = group.members.associate { it.contactId to it.name }
                                    val failedDetail = record.failed.entries.joinToString("、") { (id, reason) ->
                                        "${memberNames[id] ?: id}($reason)"
                                    }
                                    Text(
                                        text = "未送达：$failedDetail",
                                        fontSize = 11.sp,
                                        color = MiuixTheme.colorScheme.error,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                PageIconButton(onClick = onOpenFilePicker, enabled = !sending) {
                    Icon(MiuixSymbols.folder, "群发文件或文件夹", Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                }
                TextField(
                    value = draftText,
                    onValueChange = onUpdateDraft,
                    label = "输入群发内容…",
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                Button(
                    onClick = onSendText,
                    enabled = !sending && draftText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                ) {
                    val sendEnabled = !sending && draftText.isNotBlank()
                    Text(
                        if (sending) "发送中" else "群发",
                        color = if (sendEnabled) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }

    if (intervalSheetOpen) {
        AppSheet(onDismiss = { intervalSheetOpen = false }) {
            Text("群发防风控间隔", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "发完每人后随机等待一段再发下一位，降低触发 115 频率风控概率；如遇风控会自动中止剩余成员。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(Space.md))
            BroadcastIntervalChips(
                selectedSeconds = group.safeIntervalSeconds,
                onSelect = { sec ->
                    onUpdateInterval(sec)
                    intervalSheetOpen = false
                },
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "当前：${Pan115BroadcastThrottle.formatIntervalRange(group.safeIntervalSeconds)}随机（多文件分批同步延时 1.2~2 秒）",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            TextButton(
                text = "关闭",
                onClick = { intervalSheetOpen = false },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BroadcastIntervalChips(
    selectedSeconds: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Pan115LocalGroup.INTERVAL_PRESETS.forEach { sec ->
            val selected = selectedSeconds == sec
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MiuixTheme.colorScheme.primary
                        else MiuixTheme.colorScheme.secondaryContainer,
                    )
                    .clickable { onSelect(sec) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (sec == Pan115LocalGroup.DEFAULT_INTERVAL_SECONDS) "${sec}秒·推荐" else "${sec}秒",
                    fontSize = FontSize.caption,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LocalGroupEditorSheet(
    existing: Pan115LocalGroup?,
    candidates: List<Pan115LocalGroupMember>,
    onDismiss: () -> Unit,
    onSave: (String, List<Pan115LocalGroupMember>, Int) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var intervalSeconds by remember(existing?.id) {
        mutableIntStateOf(existing?.safeIntervalSeconds ?: Pan115LocalGroup.DEFAULT_INTERVAL_SECONDS)
    }
    var filter by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var selectedMap by remember(existing?.id) {
        mutableStateOf(existing?.members?.associateBy { it.contactId } ?: emptyMap())
    }

    // 合并已有成员与线上联系人列表（离线时仍可编辑已保存成员）
    val merged = remember(candidates, existing) {
        val map = linkedMapOf<String, Pan115LocalGroupMember>()
        existing?.members?.forEach { map[it.contactId] = it }
        candidates.forEach { map.putIfAbsent(it.contactId, it) }
        map.values.toList()
    }
    val visibleList = remember(merged, filter) {
        val kw = filter.trim()
        if (kw.isEmpty()) merged else merged.filter { it.name.contains(kw, ignoreCase = true) || it.contactId.contains(kw) }
    }

    AppSheet(onDismiss = onDismiss, scrollable = false) {
        Text(
            if (existing == null) "新建本地群发组" else "编辑本地群发组",
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "仅保存在本机；发送时逐一送达成员（彼此不可见）",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(Space.xs))
        TextField(
            value = name,
            onValueChange = { name = it.take(30) },
            label = "群发组名称（如：电影分享组）",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "发送间隔（${Pan115BroadcastThrottle.formatIntervalRange(intervalSeconds)}随机）",
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(4.dp))
        BroadcastIntervalChips(
            selectedSeconds = intervalSeconds,
            onSelect = { intervalSeconds = it },
        )
        Spacer(Modifier.height(Space.xs))
        HgemeCompactSearchInput(
            value = filter,
            placeholder = "筛选老乡或群聊",
            onValueChange = { filter = it },
            onSearch = {},
            onClear = { filter = "" },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.xs))
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 140.dp, max = 300.dp),
        ) {
            if (visibleList.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (merged.isEmpty()) "暂无可选老乡，请先联网刷新会话列表" else "未找到匹配成员",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(visibleList, key = { it.contactId }) { member ->
                        val checked = member.contactId in selectedMap
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedMap = if (checked) {
                                        selectedMap - member.contactId
                                    } else {
                                        selectedMap + (member.contactId to member)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarView(member.avatar, member.name, 34.dp)
                            Spacer(Modifier.width(Space.xs))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(member.name, fontSize = FontSize.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (member.isGroup) BadgeChip("群聊")
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .padding(start = Space.xs)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (checked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (checked) "已选" else "选择",
                                    fontSize = FontSize.caption,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (checked) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
            }
        }
        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            if (onDelete != null) {
                TextButton(
                    text = if (confirmDelete) "确认删除" else "删除",
                    onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.error,
                    ),
                    insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                )
            }
            TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
            val canSave = name.isNotBlank() && selectedMap.isNotEmpty()
            Button(
                onClick = { onSave(name.trim(), selectedMap.values.toList(), intervalSeconds) },
                enabled = canSave,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
            ) {
                Text(
                    "保存 (${selectedMap.size}人)",
                    color = if (canSave) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun ConversationRow(conv: Pan115Conversation, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            AvatarView(conv.avatar, conv.name, 44.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(conv.name, fontSize = FontSize.sub, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (conv.isPinned) BadgeChip("置顶")
                    if (conv.isGroup) BadgeChip("群聊")
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = conv.lastMessagePreview.ifBlank { "点击查看消息记录" },
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Space.xs))
            Column(horizontalAlignment = Alignment.End) {
                if (conv.lastMessageTimeMs > 0L) {
                    Text(formatShortDateTime(conv.lastMessageTimeMs), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                if (conv.unreadCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.error)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = if (conv.unreadCount > 99) "99+" else conv.unreadCount.toString(),
                            fontSize = 10.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRow(friend: Pan115Friend, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            AvatarView(friend.avatar, friend.displayName, 40.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(friend.displayName, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (friend.noteName.isNotBlank() && friend.name.isNotBlank()) {
                    Text(friend.name, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
                }
            }
            Text("发消息", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun FriendRequestRow(req: Pan115FriendRequest, onAccept: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            AvatarView(req.avatar, req.name, 40.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(req.name, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, maxLines = 1)
                if (req.context.isNotBlank()) {
                    Text(req.context, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 2)
                }
            }
            TextButton(
                text = "同意",
                onClick = onAccept,
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.primary,
                    textColor = MiuixTheme.colorScheme.onPrimary,
                ),
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                minWidth = 0.dp,
            )
        }
    }
}

@Composable
private fun GroupRow(group: Pan115Group, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
        onClick = onClick,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            AvatarView(group.avatar, group.name, 40.dp)
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(group.name, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (group.memberCount > 0) {
                    Text("${group.memberCount} 位成员", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            BadgeChip("群聊")
        }
    }
}

@Composable
private fun NoticeChannelRow(ch: Pan115NoticeChannel) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(Space.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ch.title, fontSize = FontSize.sub, fontWeight = FontWeight.Medium)
                if (ch.summary.isNotBlank()) {
                    Text(ch.summary, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 2)
                }
            }
            if (ch.unreadCount > 0) BadgeChip("${ch.unreadCount} 未读")
        }
    }
}

@Composable
private fun NoticeItemRow(item: Pan115NoticeItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(Space.sm)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(item.title, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.timeMs > 0L) {
                    Text(formatShortDateTime(item.timeMs), fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            if (item.content.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.content, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
private fun AvatarView(url: String, fallbackName: String, size: Dp) {
    val initial = fallbackName.trim().firstOrNull()?.toString() ?: "乡"
    if (url.startsWith("http://") || url.startsWith("https://")) {
        AsyncImage(
            model = url,
            contentDescription = fallbackName,
            modifier = Modifier.size(size).clip(CircleShape).background(MiuixTheme.colorScheme.secondaryContainer),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(MiuixTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial, fontSize = FontSize.sub, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontSize = FontSize.caption,
        fontWeight = FontWeight.SemiBold,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(top = Space.xs, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun EmptyHint(title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = Space.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = FontSize.headline, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.xxs))
        Text(subtitle, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
