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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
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
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.data.pan115.LegacyGroups
import androidx.compose.ui.platform.LocalContext
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.pan115.default115Faces
import com.cloud123.app.data.pan115.canForward
import com.cloud123.app.data.pan115.forwardPreview
import com.cloud123.app.data.pan115.forwardRecipients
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
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.resource.HgemeCompactSearchInput
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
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
 * 一级页：我聊顶部五栏，点击或横滑切换；二级页：聊天详情（历史、搜记录、收发文字与网盘文件、转存文件）。
 */
@Composable
fun Pan115ChatScreen(
    onClose: () -> Unit,
    initialDraftText: String = "",
    modifier: Modifier = Modifier,
) {
    val vm: Pan115ChatViewModel = viewModel(
        key = "pan115_chat_" + AppGraph.pan115Chat.currentUserId(),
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
    val context = LocalContext.current
    val owner = AccountStorage.namespace
    var pendingGroups by remember(owner) { mutableStateOf(0) }
    LaunchedEffect(owner) {
        runCatching { LegacyGroups.count(context) }
            .onSuccess { pendingGroups = it; vm.reloadLocalGroups() }
            .onFailure { vm.reloadLocalGroups("旧群组读取失败，已保留原数据") }
    }
    if (pendingGroups > 0) {
        AppSheet(onDismiss = { pendingGroups = 0 }) {
            Text("旧版群组归属", fontWeight = FontWeight.Bold, fontSize = FontSize.title)
            Text("有 $pendingGroups 个旧版本地群组未关联账号。确认后将群组和群发记录合并到当前 115 账号（${state.selfId}）。选择稍后处理，可切到其他账号再导入。",
                modifier = Modifier.padding(vertical = 16.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "稍后处理", onClick = { pendingGroups = 0 }, modifier = Modifier.weight(1f))
                TextButton(text = "归入当前账号", onClick = {
                    pendingGroups = 0
                    val result = runCatching { LegacyGroups.claim(context, owner) }
                    vm.reloadLocalGroups(if (result.isSuccess) "已合并旧版群组" else "迁移未完成，请重试")
                }, modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
    LaunchedEffect(state.toast) {
        if (state.toast.isNotEmpty()) {
            delay(2000)
            vm.clearToast()
        }
    }

    var groupEditorVisible by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<Pan115LocalGroup?>(null) }

    val homePages = rememberSaveableStateHolder()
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
                onForwardMessage = vm::forwardMessage,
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
            else -> homePages.SaveableStateProvider("home") {
                ChatHomeView(
                    state = state,
                    onClose = onClose,
                    onRefresh = vm::refreshAll,
                    onCreateLocalGroup = {
                        editingGroup = null
                        groupEditorVisible = true
                    },
                    onOpenLocalGroup = vm::openLocalGroup,
                    onDeleteLocalGroup = vm::deleteLocalGroup,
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
internal fun ChatHomeView(
    state: Pan115ChatUiState,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onCreateLocalGroup: () -> Unit,
    onOpenLocalGroup: (String) -> Unit,
    onDeleteLocalGroup: (String) -> Unit,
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

    val tabs = Pan115ChatTab.entries
    val pager = rememberPagerState(initialPage = state.tab.ordinal) { tabs.size }
    val focus = LocalFocusManager.current
    LaunchedEffect(pager.settledPage) {
        val selected = tabs[pager.settledPage]
        if (selected != state.tab) {
            focus.clearFocus()
            onSelectTab(selected)
        }
    }
    val lists = remember(state.conversations, state.groups) { ChatHomeLists(state.conversations, state.groups) }
    val badges = remember(lists, state.noticeChannels, state.friendRequests) {
        mapOf(
            Pan115ChatTab.CONVERSATIONS to lists.all.sumOf { it.unreadCount },
            Pan115ChatTab.DIRECT to lists.direct.sumOf { it.unreadCount },
            Pan115ChatTab.GROUPS to lists.groupChats.sumOf { it.unreadCount },
            Pan115ChatTab.NOTICES to state.noticeChannels.sumOf { it.unreadCount },
            Pan115ChatTab.CONTACTS to state.friendRequests.size,
        )
    }
    var query by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    val background = MiuixTheme.colorScheme.background
    val homeColor = if (background.luminance() < 0.08f) Color(0xFF1E2126) else background
    Column(Modifier.fillMaxSize().background(homeColor).statusBarsPadding().imePadding()) {
        ChatHomeBar(query, { query = it }, onClose, { if (!state.loading) onRefresh() }, onCreateLocalGroup)
        if (query != null) {
            ChatHomeSearch(query.orEmpty().trim(), lists, state, now, onOpenConversation, onOpenGroup, onOpenLocalGroup, onDeleteLocalGroup, onOpenFriend)
            return@Column
        }
        ChatHomeTabs(pager, badges)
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

        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().weight(1f),
            key = { tabs[it].name },
        ) { page ->
            val tab = tabs[page]
            val noData = when (tab) {
                Pan115ChatTab.CONVERSATIONS -> lists.all.isEmpty() && state.localGroups.isEmpty()
                Pan115ChatTab.DIRECT -> lists.direct.isEmpty()
                Pan115ChatTab.GROUPS -> lists.groupChats.isEmpty() && lists.otherGroups.isEmpty()
                Pan115ChatTab.NOTICES -> state.notices.isEmpty() && state.noticeChannels.isEmpty()
                Pan115ChatTab.CONTACTS -> state.friends.isEmpty() && state.friendRequests.isEmpty()
            }
            if (noData && state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(size = 28.dp)
                }
                return@HorizontalPager
            }
            if (noData && tab != Pan115ChatTab.NOTICES && state.error.isNotBlank()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(Space.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Spacer(Modifier.height(Space.sm))
                    Button(onClick = onRefresh, colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary)) {
                        Text("重试", color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
                return@HorizontalPager
            }
            when (tab) {
                Pan115ChatTab.CONVERSATIONS, Pan115ChatTab.DIRECT, Pan115ChatTab.GROUPS ->
                    ChatListPage(tab, lists, state.localGroups, now, onOpenConversation, onOpenGroup, onOpenLocalGroup, onDeleteLocalGroup)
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
                    if (state.noticeError.isNotBlank()) item {
                        Column(Modifier.fillMaxWidth().padding(8.dp)) {
                            Text(state.noticeError, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
                            TextButton(text = "重新加载通知", enabled = !state.loading, onClick = onRefresh)
                        }
                    }
                    if (state.notices.isEmpty() && state.noticeError.isBlank()) {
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
internal fun ConversationThreadView(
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
    onForwardMessage: (Pan115ChatMessage, Pan115Friend, (String?) -> Unit) -> Unit,
    onRecall: (Pan115ChatMessage) -> Unit,
    onDelete: (Pan115ChatMessage) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val searchFocusRequester = remember { FocusRequester() }
    var showSendPicker by remember { mutableStateOf(false) }
    var receiveTarget by remember { mutableStateOf<Pair<Pan115ChatMessage, Pan115ChatFile>?>(null) }
    var forwardTarget by remember(conv.contactId) { mutableStateOf<Pan115ChatMessage?>(null) }
    var showFaces by remember { mutableStateOf(false) }
    var menuMessage by remember(conv.contactId) { mutableStateOf<Pan115ChatMessage?>(null) }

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
            listState.scrollToItem(state.messages.lastIndex + if (state.hasMoreHistory) 1 else 0)
        }
    }

    LaunchedEffect(state.historySearchQuery, state.historySearchResults.firstOrNull()?.mid) {
        if (showingSearch && state.historySearchResults.isNotEmpty()) {
            searchListState.scrollToItem(0)
        }
    }

    PageScaffold(
        title = conv.name,
        compact = true,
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
                                    menuOpen = menuMessage?.mid == msg.mid,
                                    onOpenMenu = { menuMessage = msg },
                                    onDismissMenu = { menuMessage = null },
                                    onCopy = {
                                        if (msg.text.isNotBlank()) clipboard.setText(AnnotatedString(msg.text))
                                        menuMessage = null
                                    },
                                    onRecall = {
                                        menuMessage = null
                                        onRecall(msg)
                                    },
                                    onDelete = {
                                        menuMessage = null
                                        onDelete(msg)
                                    },
                                    onReceiveFile = { file -> receiveTarget = msg to file },
                                    onForwardMessage = { menuMessage = null; forwardTarget = msg },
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
                Box {
                    PageIconButton(onClick = { showFaces = true }) { Text("😊", fontSize = 22.sp) }
                    AnchoredActionMenu(showFaces, { showFaces = false }, "常用表情", width = 260.dp) {
                        default115Faces.keys.chunked(6).forEach { row ->
                            Row { row.forEach { name ->
                                Box(Modifier.size(42.dp).clickable { onUpdateDraft(state.draftText + "[$name]"); showFaces = false },
                                    contentAlignment = Alignment.Center) { ChatFace(default115Faces.getValue(name), name, 33.dp) }
                            } }
                        }
                    }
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

    forwardTarget?.let { msg ->
        val recipients = remember(msg, state.friends, state.conversations, state.selfId) {
            forwardRecipients(msg, state.selfId, state.friends, state.conversations)
        }
        ForwardMessageSheet(msg, recipients, state.sending, onDismiss = { forwardTarget = null }) { friend, done ->
            onForwardMessage(msg, friend, done)
        }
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

}

@Composable
private fun ForwardMessageSheet(
    msg: Pan115ChatMessage,
    friends: List<Pan115Friend>,
    sending: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Pan115Friend, (String?) -> Unit) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Pan115Friend?>(null) }
    val target = selected?.let { choice -> friends.firstOrNull { it.uid == choice.uid } }
    val colors = MiuixTheme.colorScheme
    var error by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }
    val candidates = remember(friends, query) {
        val keyword = query.trim()
        friends.filter { it.uid.contains(keyword) || it.name.contains(keyword, true) || it.noteName.contains(keyword, true) }
    }
    AppSheet(onDismiss = onDismiss, allowDismiss = !submitted) {
        Text("转发给老乡", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
        Text(msg.forwardPreview, fontSize = FontSize.sub, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = colors.onSurfaceVariantSummary, modifier = Modifier.padding(vertical = 10.dp))
        if (msg.type == Pan115ChatMsgType.FILE) {
            Text("整条消息直接转发，无需转存到网盘", fontSize = FontSize.caption, color = colors.primary,
                modifier = Modifier.padding(bottom = 8.dp))
        }
        if (target == null) {
            HgemeCompactSearchInput(value = query, placeholder = "搜索昵称、备注或 115 号",
                onValueChange = { query = it }, onSearch = {}, onClear = { query = "" }, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp)) {
                if (candidates.isEmpty()) item {
                    Text(if (query.isBlank()) "暂无其他可选老乡" else "未找到匹配的老乡", modifier = Modifier.padding(18.dp))
                }
                items(candidates, key = { it.uid }) { friend ->
                    Row(Modifier.fillMaxWidth().clickable { selected = friend }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AvatarView(friend.avatar, friend.displayName, 40.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(friend.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("115 号 ${friend.uid}", fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                        }
                        Icon(MiuixSymbols.chevronForward, null, Modifier.size(16.dp), tint = colors.onSurfaceVariantSummary)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                AvatarView(target.avatar, target.displayName, 44.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(target.displayName, fontWeight = FontWeight.SemiBold)
                    Text("115 号 " + target.uid, fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                }
            }
            error?.let { Text(it, color = colors.error, modifier = Modifier.padding(bottom = 12.dp)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "重新选择", enabled = !submitted, onClick = { selected = null; error = null }, modifier = Modifier.weight(1f))
                Button(onClick = {
                    if (!submitted && !sending) {
                        error = null
                        submitted = true
                        onConfirm(target) { failure ->
                            submitted = false
                            if (failure == null) onDismiss() else error = failure
                        }
                    }
                }, enabled = !sending && !submitted, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = colors.primary)) {
                    Text(if (submitted) "转发中…" else if (sending) "发送中…" else "确认转发", color = colors.onPrimary)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    msg: Pan115ChatMessage, isGroup: Boolean, menuOpen: Boolean,
    onOpenMenu: () -> Unit, onDismissMenu: () -> Unit, onCopy: () -> Unit,
    onRecall: () -> Unit, onDelete: () -> Unit,
    onReceiveFile: (Pan115ChatFile) -> Unit, onForwardMessage: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    if (msg.type == Pan115ChatMsgType.SYSTEM || msg.recalled) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(msg.text, fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
        }
        return
    }
    val mine = msg.isSelf
    val canForward = msg.canForward
    val time = remember(msg.sendTimeMs) { if (msg.sendTimeMs > 0) formatShortDateTime(msg.sendTimeMs) else "" }
    val background = if (mine) androidx.compose.ui.graphics.lerp(colors.surfaceContainer, colors.primary, 0.18f) else colors.surfaceContainer
    val shape = RoundedCornerShape(17.dp, 17.dp, if (mine) 4.dp else 17.dp, if (mine) 17.dp else 4.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (!mine && isGroup && msg.fromName.isNotBlank()) {
            Text(msg.fromName, Modifier.padding(start = 8.dp, bottom = 3.dp), color = colors.primary, fontSize = FontSize.caption)
        }
        Box(Modifier.widthIn(max = 300.dp)) {
            Column(Modifier.clip(shape).background(background).combinedClickable(onClick = onOpenMenu, onLongClick = onOpenMenu)
                .padding(horizontal = 13.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                when (msg.type) {
                    Pan115ChatMsgType.FILE -> {
                        msg.files.forEach { file ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.primary.copy(alpha = 0.10f)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(if (file.isFolder) MiuixSymbols.folderFill else MiuixSymbols.document, null,
                                        Modifier.size(23.dp), tint = if (file.isFolder) Color(0xFFFFBE40) else colors.primary)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, fontSize = FontSize.body, fontWeight = FontWeight.Medium,
                                        maxLines = 3, overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                                    Text(if (file.isFolder) "文件夹" else formatSize(file.size), fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                                }
                                if (file.snapId.isNotBlank()) PageIconButton(onClick = { onReceiveFile(file) }) {
                                    Icon(MiuixSymbols.download, "转存到网盘 · " + file.name, Modifier.size(20.dp), tint = colors.primary)
                                }
                            }
                        }
                        if (canForward) {
                            HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
                            Row(Modifier.fillMaxWidth().clickable(onClick = onForwardMessage).heightIn(min = 40.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Icon(MiuixSymbols.forward, null, Modifier.size(17.dp), tint = colors.primary)
                                Text("转发给老乡", Modifier.padding(start = 7.dp), fontSize = FontSize.sub, color = colors.primary)
                            }
                        }
                    }
                    Pan115ChatMsgType.EMOJI, Pan115ChatMsgType.IMAGE -> {
                        val sticker = msg.type == Pan115ChatMsgType.EMOJI
                        val url = if (sticker) msg.emojiUrl else msg.imageUrl
                        if (sticker) ChatFace(url, msg.text, 90.dp)
                        else {
                            var failed by remember(url) { mutableStateOf(false) }
                            if (failed) Text(msg.text, color = colors.onSurface)
                            else AsyncImage(model = url, contentDescription = msg.text, onError = { failed = true },
                                modifier = Modifier.size(182.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit)
                        }
                    }
                    else -> if (msg.inlineFaces.isNotEmpty()) ChatInlineFaces(msg.inlineFaces)
                        else Text(msg.text, fontSize = FontSize.body, lineHeight = 23.sp, color = colors.onSurface)
                }
                if (time.isNotEmpty()) Text(time, Modifier.align(Alignment.End), fontSize = 10.sp, color = colors.onSurfaceVariantSummary)
            }
            AnchoredActionMenu(menuOpen, onDismissMenu, "消息操作", width = 202.dp) {
                if (time.isNotEmpty()) {
                    Text(time, Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                    HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
                }
                if (canForward) AnchoredActionMenuItem("转发给老乡", MiuixSymbols.forward, onForwardMessage)
                msg.files.singleOrNull()?.takeIf { it.snapId.isNotBlank() }?.let { file ->
                    AnchoredActionMenuItem("转存到网盘", MiuixSymbols.download, { onDismissMenu(); onReceiveFile(file) })
                }
                if (msg.text.isNotBlank()) AnchoredActionMenuItem(if (msg.files.isEmpty()) "复制文字" else "复制文件名", MiuixSymbols.copy, onCopy)
                if (mine) AnchoredActionMenuItem("撤回消息", MiuixSymbols.undo, onRecall)
                AnchoredActionMenuItem("删除此消息", MiuixSymbols.delete, onDelete, danger = true)
            }
        }
    }
}

@Composable
private fun LocalGroupRow(group: Pan115LocalGroup, onOpen: (String) -> Unit, onDelete: (String) -> Unit) {
    var confirmDelete by remember(group.id) { mutableStateOf(false) }
    if (confirmDelete) {
        val colors = MiuixTheme.colorScheme
        AppSheet(onDismiss = { confirmDelete = false }) {
            Text("删除本地群发组？", fontSize = FontSize.title, fontWeight = FontWeight.Bold)
            Text("将从本机删除「${group.name}」及其群发记录。老乡、115 群聊和已发送的消息都会保留。",
                modifier = Modifier.padding(vertical = 16.dp), color = colors.onSurfaceVariantSummary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", onClick = { confirmDelete = false }, modifier = Modifier.weight(1f))
                TextButton(text = "确认删除", onClick = {
                    confirmDelete = false
                    onDelete(group.id)
                }, modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColors(textColor = colors.error))
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = 14.dp,
        onClick = { onOpen(group.id) },
        onLongPress = { confirmDelete = true },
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
private fun ChatListPage(
    tab: Pan115ChatTab,
    lists: ChatHomeLists,
    localGroups: List<Pan115LocalGroup>,
    now: Long,
    onOpenConversation: (Pan115Conversation) -> Unit,
    onOpenGroup: (Pan115Group) -> Unit,
    onOpenLocalGroup: (String) -> Unit,
    onDeleteLocalGroup: (String) -> Unit,
) {
    val chats = when (tab) {
        Pan115ChatTab.CONVERSATIONS -> lists.all
        Pan115ChatTab.DIRECT -> lists.direct
        Pan115ChatTab.GROUPS -> lists.groupChats
        else -> return
    }
    val showLocal = tab == Pan115ChatTab.CONVERSATIONS && localGroups.isNotEmpty()
    val showJoined = tab == Pan115ChatTab.GROUPS && lists.otherGroups.isNotEmpty()
    LazyColumn(Modifier.fillMaxSize()) {
        if (showLocal) {
            item { Box(Modifier.padding(horizontal = Space.md)) { SectionLabel("本地群发组（${localGroups.size}）") } }
            items(localGroups, key = { "local_${it.id}" }) { group ->
                Box(Modifier.padding(horizontal = Space.md, vertical = Space.xxs)) {
                    LocalGroupRow(group, onOpenLocalGroup, onDeleteLocalGroup)
                }
            }
        }
        items(chats, key = { "chat_${it.contactId}" }) { conv ->
            ConversationRow(conv, now) { onOpenConversation(conv) }
        }
        if (showJoined) {
            if (chats.isNotEmpty()) item {
                Box(Modifier.padding(horizontal = Space.md)) { SectionLabel("其他已加入的群聊") }
            }
            items(lists.otherGroups, key = { "group_${it.contactId}" }) { group ->
                GroupRow(group) { onOpenGroup(group) }
            }
        }
        if (chats.isEmpty() && !showLocal && !showJoined) item {
            when (tab) {
                Pan115ChatTab.DIRECT -> EmptyHint("暂无单聊", "在「老乡」选择联系人开始聊天")
                Pan115ChatTab.GROUPS -> EmptyHint("暂无群聊", "加入的 115 群聊会显示在这里")
                else -> EmptyHint("暂无会话记录", "可在「老乡」选择联系人，或从右上角更多菜单新建群发组")
            }
        }
        item { Spacer(Modifier.height(Space.xl).navigationBarsPadding()) }
    }
}

@Composable
private fun ChatHomeSearch(
    keyword: String,
    lists: ChatHomeLists,
    state: Pan115ChatUiState,
    now: Long,
    onOpenConversation: (Pan115Conversation) -> Unit,
    onOpenGroup: (Pan115Group) -> Unit,
    onOpenLocalGroup: (String) -> Unit,
    onDeleteLocalGroup: (String) -> Unit,
    onOpenFriend: (Pan115Friend) -> Unit,
) {
    fun String.matchesQuery() = contains(keyword, ignoreCase = true)
    val chats = lists.all.filter { it.name.matchesQuery() || it.contactId.matchesQuery() || it.lastMessagePreview.matchesQuery() }
    val ids = chats.mapTo(mutableSetOf()) { it.contactId }
    val friends = state.friends.filter { it.uid !in ids && (it.displayName.matchesQuery() || it.name.matchesQuery() || it.uid.matchesQuery()) }
    val groups = lists.otherGroups.filter { it.name.matchesQuery() || it.tid.matchesQuery() }
    val local = state.localGroups.filter { it.name.matchesQuery() }
    val scroll = rememberLazyListState()
    LaunchedEffect(keyword) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = scroll) {
        items(chats, key = { "chat_${it.contactId}" }) { conv ->
            ConversationRow(conv, now) { onOpenConversation(conv) }
        }
        items(local, key = { "local_${it.id}" }) { group ->
            Box(Modifier.padding(horizontal = Space.md, vertical = Space.xxs)) {
                LocalGroupRow(group, onOpenLocalGroup, onDeleteLocalGroup)
            }
        }
        items(groups, key = { "group_${it.contactId}" }) { group ->
            GroupRow(group) { onOpenGroup(group) }
        }
        items(friends, key = { "friend_${it.uid}" }) { friend ->
            Box(Modifier.padding(horizontal = Space.md, vertical = Space.xxs)) {
                FriendRow(friend) { onOpenFriend(friend) }
            }
        }
        if (chats.isEmpty() && friends.isEmpty() && groups.isEmpty() && local.isEmpty()) item {
            EmptyHint("暂无匹配结果", "添加新老乡请前往「老乡」页")
        }
        item { Spacer(Modifier.height(Space.xl).navigationBarsPadding()) }
    }
}

@Composable
private fun ConversationRow(conv: Pan115Conversation, now: Long, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val muted = colors.onSurfaceVariantSummary
    ChatRowLayout(conv.avatar, conv.name, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(conv.name, fontSize = 16.sp, lineHeight = 22.sp, color = colors.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (conv.isPinned) Icon(MiuixSymbols.pin, "置顶", Modifier.size(14.dp), tint = muted)
                if (conv.isGroup) Text("群聊", fontSize = 11.sp, color = muted)
            }
            Text(chatTimeLabel(conv.lastMessageTimeMs, now), fontSize = 12.sp, color = muted, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = conv.lastMessagePreview.ifBlank { "点击查看消息记录" },
                fontSize = 14.sp, lineHeight = 20.sp, color = muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (conv.unreadCount > 0) {
                Spacer(Modifier.width(Space.xs))
                Box(Modifier.background(if (conv.isMuted) muted else colors.error, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 1.dp)) {
                    Text(if (conv.unreadCount > 99) "99+" else conv.unreadCount.toString(),
                        fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ChatRowLayout(avatar: String, name: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = Space.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarView(avatar, name, 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().padding(end = Space.lg, top = 13.dp, bottom = 13.dp)) {
                content()
            }
            Box(Modifier.fillMaxWidth().height(Control.hairline).background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
        }
    }
}

@Composable
private fun FriendRow(friend: Pan115Friend, action: String = "发消息", onClick: () -> Unit) {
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
            Text(action, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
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
    ChatRowLayout(group.avatar, group.name, onClick) {
        Text(group.name, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            if (group.memberCount > 0) "${group.memberCount} 位成员" else "群聊",
            fontSize = 14.sp, lineHeight = 20.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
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
                if (item.category.isNotBlank() && item.title != item.category) {
                    BadgeChip(item.category)
                    Spacer(Modifier.width(6.dp))
                }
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
