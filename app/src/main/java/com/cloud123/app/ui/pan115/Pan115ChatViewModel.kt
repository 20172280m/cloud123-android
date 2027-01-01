package com.cloud123.app.ui.pan115

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.data.pan115.displaySmileys
import com.cloud123.app.data.pan115.encode115Faces
import com.cloud123.app.data.pan115.collectFriends
import com.cloud123.app.data.pan115.afterSend
import com.cloud123.app.data.pan115.forwardPreview
import com.cloud123.app.data.pan115.forwardRecipients
import com.cloud123.app.data.pan115.pendingFriendRequests
import com.cloud123.app.data.pan115.Pan115BroadcastThrottle
import com.cloud123.app.data.pan115.Pan115ChatBackend
import com.cloud123.app.data.pan115.Pan115ChatMessage
import com.cloud123.app.data.pan115.Pan115Conversation
import com.cloud123.app.data.pan115.Pan115Friend
import com.cloud123.app.data.pan115.Pan115FriendRequest
import com.cloud123.app.data.pan115.Pan115Group
import com.cloud123.app.data.pan115.Pan115LocalGroup
import com.cloud123.app.data.pan115.Pan115LocalGroupFileItem
import com.cloud123.app.data.pan115.Pan115LocalGroupMember
import com.cloud123.app.data.pan115.Pan115LocalGroupRecord
import com.cloud123.app.data.pan115.Pan115LocalGroupStore
import com.cloud123.app.data.pan115.Pan115NoticeChannel
import com.cloud123.app.data.pan115.Pan115NoticeItem
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Pan115ChatTab(val label: String) {
    CONVERSATIONS("全部"),
    DIRECT("单聊"),
    GROUPS("群聊"),
    NOTICES("通知"),
    CONTACTS("老乡"),
}

data class Pan115ChatUiState(
    val selfId: String = "",
    val tab: Pan115ChatTab = Pan115ChatTab.CONVERSATIONS,
    val loading: Boolean = false,
    val error: String = "",
    val toast: String = "",
    val conversations: List<Pan115Conversation> = emptyList(),
    val friends: List<Pan115Friend> = emptyList(),
    val groups: List<Pan115Group> = emptyList(),
    val friendRequests: List<Pan115FriendRequest> = emptyList(),
    val noticeChannels: List<Pan115NoticeChannel> = emptyList(),
    val notices: List<Pan115NoticeItem> = emptyList(),
    val noticeError: String = "",
    val searchKeyword: String = "",
    val searchLoading: Boolean = false,
    val searchResults: List<Pan115Friend> = emptyList(),
    // 二级会话详情
    val activeConversation: Pan115Conversation? = null,
    val messages: List<Pan115ChatMessage> = emptyList(),
    val messagesLoading: Boolean = false,
    val hasMoreHistory: Boolean = false,
    val messagesError: String = "",
    val draftText: String = "",
    val sending: Boolean = false,
    val historySearchOpen: Boolean = false,
    val historyKeyword: String = "",
    val historySearchQuery: String = "",
    val historySearchResults: List<Pan115ChatMessage> = emptyList(),
    val historySearchLoading: Boolean = false,
    val historySearchLoadingMore: Boolean = false,
    val historySearchError: String = "",
    val historySearchCursor: String? = null,
    val historySearchHasMore: Boolean = false,
    // 本地群发组
    val localGroups: List<Pan115LocalGroup> = emptyList(),
    val activeLocalGroupId: String? = null,
    val broadcastProgress: String = "",
    val broadcastFraction: Float = 0f,
) {
    val activeLocalGroup: Pan115LocalGroup?
        get() = activeLocalGroupId?.let { id -> localGroups.firstOrNull { it.id == id } }
}

class Pan115ChatViewModel(
    private val backend: Pan115ChatBackend,
    initialDraftText: String = "",
    private val localGroupStore: Pan115LocalGroupStore? = null,
) : ViewModel() {
    var state by mutableStateOf(
        Pan115ChatUiState(
            selfId = backend.currentUserId(),
            draftText = initialDraftText,
            localGroups = localGroupStore?.load().orEmpty(),
        ),
    )
        private set

    private var historySearchJob: Job? = null
    private var historySearchSeq: Int = 0
    private var broadcastJob: Job? = null
    private var historyJob: Job? = null
    private var refreshJob: Job? = null
    private val acceptedRequests = mutableSetOf<String>()
    private val accepting = mutableSetOf<String>()
    private var sendRevision = 0L

    init {
        refreshAll()
    }

    fun selectTab(tab: Pan115ChatTab) {
        state = state.copy(tab = tab)
    }

    fun clearToast() {
        state = state.copy(toast = "")
    }

    fun updateDraft(text: String) {
        state = state.copy(draftText = text)
    }

    fun updateSearchKeyword(text: String) {
        state = state.copy(searchKeyword = text)
    }

    fun refreshAll() {
        refreshJob?.cancel()
        val beforeSend = sendRevision
        refreshJob = viewModelScope.launch {
            state = state.copy(loading = true, error = "")
            try {
                coroutineScope {
                    val convDef = async { runCatching { backend.listConversations() } }
                    val friendDef = async { runCatching { collectFriends(fetch = backend::listFriends) } }
                    val groupDef = async { runCatching { backend.listGroups() } }
                    val reqDef = async { runCatching { backend.listFriendRequests() } }
                    val chDef = async { runCatching { backend.listNoticeChannels() } }
                    val sysNoticeDef = async { runCatching { backend.listSystemNotices() } }
                    val genNoticeDef = async { runCatching { backend.listGeneralNotices() } }

                    val convRes = convDef.await()
                    val friendRes = friendDef.await()
                    val groupRes = groupDef.await()
                    val reqRes = reqDef.await()
                    val chRes = chDef.await()
                    val sysRes = sysNoticeDef.await()
                    val genRes = genNoticeDef.await()

                    val mergedNotices = (sysRes.getOrElse { state.notices.filter { it.category == "系统通知" } } +
                        genRes.getOrElse { state.notices.filter { it.category == "我聊通知" } })
                        .distinctBy { "${it.category}:${it.id}" }
                        .sortedByDescending { it.timeMs }

                    val firstError = listOf(convRes, friendRes, groupRes, reqRes, chRes)
                        .firstNotNullOfOrNull { it.exceptionOrNull() }
                    val errMsg = if (
                        convRes.isFailure && friendRes.isFailure && groupRes.isFailure && chRes.isFailure
                    ) {
                        firstError?.userMessage("加载 115 老乡失败，请重试").orEmpty()
                    } else {
                        ""
                    }

                    val friends = friendRes.getOrDefault(state.friends).distinctBy { it.uid }
                    state = state.copy(
                        loading = false,
                        error = errMsg,
                        conversations = if (beforeSend == sendRevision) convRes.getOrDefault(state.conversations) else state.conversations,
                        friends = friends,
                        groups = groupRes.getOrDefault(state.groups),
                        friendRequests = pendingFriendRequests(reqRes.getOrDefault(state.friendRequests), friends, acceptedRequests),
                        noticeChannels = chRes.getOrDefault(state.noticeChannels),
                        notices = mergedNotices,
                        noticeError = listOfNotNull(
                            sysRes.exceptionOrNull()?.let { "系统通知加载失败 · " + it.userMessage("请重试") },
                            genRes.exceptionOrNull()?.let { "我聊通知加载失败 · " + it.userMessage("请重试") },
                        ).joinToString("\n"),
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                state = state.copy(loading = false, error = err.userMessage("加载 115 老乡失败"))
            }
        }
    }

    fun searchUsers() {
        val kw = state.searchKeyword.trim()
        if (kw.isEmpty()) {
            state = state.copy(searchResults = emptyList())
            return
        }
        viewModelScope.launch {
            state = state.copy(searchLoading = true)
            runCatching { backend.searchUsers(kw) }
                .onSuccess { list ->
                    state = state.copy(
                        searchLoading = false,
                        searchResults = list,
                        toast = if (list.isEmpty()) "未找到匹配的老乡" else "",
                    )
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(searchLoading = false, toast = err.userMessage("搜索用户失败"))
                }
        }
    }

    fun sendFriendRequest(fid: String, greeting: String) {
        viewModelScope.launch {
            runCatching { backend.sendFriendRequest(fid = fid, context = greeting) }
                .onSuccess { state = state.copy(toast = "已发送老乡申请") }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(toast = err.userMessage("发送申请失败"))
                }
        }
    }

    fun acceptFriendRequest(req: Pan115FriendRequest) {
        if (req.uid in acceptedRequests || state.friendRequests.none { it.uid == req.uid } || !accepting.add(req.uid)) return
        viewModelScope.launch {
            runCatching { backend.acceptFriendRequest(req.uid) }
                .also { accepting.remove(req.uid) }
                .onSuccess {
                    acceptedRequests += req.uid
                    state = state.copy(
                        friendRequests = state.friendRequests.filterNot { it.uid == req.uid },
                        toast = "已同意「${req.name}」的申请",
                    )
                    refreshAll()
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(toast = err.userMessage("处理申请失败"))
                }
        }
    }

    fun openConversation(conv: Pan115Conversation) {
        historySearchJob?.cancel()
        historySearchSeq += 1
        state = state.copy(
            activeConversation = conv,
            activeLocalGroupId = null,
            messages = emptyList(),
            messagesLoading = true,
            messagesError = "",
            hasMoreHistory = false,
            historySearchOpen = false,
            historyKeyword = "",
            historySearchQuery = "",
            historySearchResults = emptyList(),
            historySearchLoading = false,
            historySearchLoadingMore = false,
            historySearchError = "",
            historySearchCursor = null,
            historySearchHasMore = false,
        )
        loadHistory(conv.contactId, loadOlder = false)
    }

    fun openFriend(friend: Pan115Friend) {
        val existing = state.conversations.firstOrNull { it.contactId == friend.uid }
        openConversation(
            existing ?: Pan115Conversation(
                contactId = friend.uid,
                name = friend.displayName,
                avatar = friend.avatar,
                isGroup = false,
            ),
        )
    }

    fun openGroup(group: Pan115Group) {
        val existing = state.conversations.firstOrNull { it.contactId == group.contactId }
        openConversation(
            existing ?: Pan115Conversation(
                contactId = group.contactId,
                name = group.name,
                avatar = group.avatar,
                isGroup = true,
            ),
        )
    }

    fun closeConversation() {
        historyJob?.cancel()
        historySearchJob?.cancel()
        historySearchSeq += 1
        state = state.copy(
            activeConversation = null,
            messages = emptyList(),
            messagesError = "",
            historySearchOpen = false,
            historyKeyword = "",
            historySearchQuery = "",
            historySearchResults = emptyList(),
            historySearchLoading = false,
            historySearchLoadingMore = false,
            historySearchError = "",
            historySearchCursor = null,
            historySearchHasMore = false,
        )
    }

    fun refreshActiveConversation() {
        val conv = state.activeConversation ?: return
        loadHistory(conv.contactId, loadOlder = false)
    }

    fun loadOlderMessages() {
        val conv = state.activeConversation ?: return
        if (state.messagesLoading || !state.hasMoreHistory) return
        loadHistory(conv.contactId, loadOlder = true)
    }

    private fun loadHistory(contactId: String, loadOlder: Boolean, expectedMid: String = "") {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            state = state.copy(messagesLoading = true, messagesError = "")
            val oldestMid = if (loadOlder) state.messages.firstOrNull()?.mid ?: "0" else "0"
            runCatching {
                var page = backend.getHistory(contactId = contactId, endMid = oldestMid)
                if (expectedMid.isNotBlank() && page.first.none { it.mid == expectedMid }) {
                    delay(500)
                    page = backend.getHistory(contactId = contactId)
                }
                page
            }
                .onSuccess { (incoming, hasMore) ->
                    if (state.activeConversation?.contactId != contactId) return@onSuccess
                    val merged = if (loadOlder) {
                        (incoming + state.messages).distinctBy { it.mid }
                            .sortedWith(compareBy<Pan115ChatMessage> { it.sendTimeMs }.thenBy { it.mid.toLongOrNull() ?: 0L })
                    } else {
                        incoming
                    }
                    state = state.copy(
                        messages = merged,
                        hasMoreHistory = hasMore,
                        messagesLoading = false,
                    )
                    if (!loadOlder) {
                        val newestMid = merged.lastOrNull()?.mid.orEmpty()
                        if (newestMid.isNotBlank()) backend.markRead(contactId, newestMid)
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    if (state.activeConversation?.contactId != contactId) return@onFailure
                    state = state.copy(messagesLoading = false, messagesError = err.userMessage("加载消息失败"))
                }
        }
    }

    fun toggleHistorySearch() {
        historySearchJob?.cancel()
        historySearchSeq += 1
        val next = !state.historySearchOpen
        state = state.copy(
            historySearchOpen = next,
            historyKeyword = if (next) state.historyKeyword else "",
            historySearchQuery = if (next) state.historySearchQuery else "",
            historySearchResults = if (next) state.historySearchResults else emptyList(),
            historySearchLoading = false,
            historySearchLoadingMore = false,
            historySearchError = "",
            historySearchCursor = if (next) state.historySearchCursor else null,
            historySearchHasMore = if (next) state.historySearchHasMore else false,
        )
    }

    fun updateHistoryKeyword(text: String) {
        historySearchJob?.cancel()
        historySearchSeq += 1
        val kw = text.trim()
        if (kw.isEmpty()) {
            state = state.copy(
                historyKeyword = text,
                historySearchQuery = "",
                historySearchResults = emptyList(),
                historySearchLoading = false,
                historySearchLoadingMore = false,
                historySearchError = "",
                historySearchCursor = null,
                historySearchHasMore = false,
            )
            return
        }
        state = state.copy(
            historyKeyword = text,
            historySearchError = "",
        )
        val seq = historySearchSeq
        historySearchJob = viewModelScope.launch {
            delay(350L)
            if (seq == historySearchSeq && state.historySearchOpen) {
                executeHistorySearch(loadMore = false)
            }
        }
    }

    fun runHistorySearch() {
        historySearchJob?.cancel()
        historySearchSeq += 1
        executeHistorySearch(loadMore = false)
    }

    fun loadMoreHistorySearch() {
        if (state.historySearchLoading || state.historySearchLoadingMore || !state.historySearchHasMore) return
        if (state.historySearchCursor.isNullOrBlank()) return
        executeHistorySearch(loadMore = true)
    }

    private fun executeHistorySearch(loadMore: Boolean) {
        val conv = state.activeConversation ?: return
        val kw = if (loadMore) state.historySearchQuery else state.historyKeyword.trim()
        if (kw.isEmpty()) {
            state = state.copy(
                historySearchQuery = "",
                historySearchResults = emptyList(),
                historySearchLoading = false,
                historySearchLoadingMore = false,
                historySearchError = "",
                historySearchCursor = null,
                historySearchHasMore = false,
            )
            return
        }
        val reqSeq = if (loadMore) historySearchSeq else {
            historySearchSeq += 1
            historySearchSeq
        }
        val cursor = if (loadMore) state.historySearchCursor else null
        state = if (loadMore) {
            state.copy(historySearchLoadingMore = true)
        } else {
            state.copy(
                historySearchQuery = kw,
                historySearchLoading = true,
                historySearchLoadingMore = false,
                historySearchError = "",
                historySearchResults = emptyList(),
                historySearchCursor = null,
                historySearchHasMore = false,
            )
        }
        historySearchJob = viewModelScope.launch {
            runCatching { backend.searchHistoryPage(conv.contactId, kw, cursor = cursor) }
                .onSuccess { page ->
                    if (reqSeq != historySearchSeq || state.activeConversation?.contactId != conv.contactId || !state.historySearchOpen) {
                        return@onSuccess
                    }
                    val merged = if (loadMore) {
                        (state.historySearchResults + page.messages).distinctBy { it.mid }
                    } else {
                        page.messages
                    }
                    state = state.copy(
                        historySearchQuery = kw,
                        historySearchResults = merged,
                        historySearchLoading = false,
                        historySearchLoadingMore = false,
                        historySearchError = "",
                        historySearchCursor = page.nextCursor,
                        historySearchHasMore = page.hasMore,
                    )
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    if (reqSeq != historySearchSeq || state.activeConversation?.contactId != conv.contactId || !state.historySearchOpen) {
                        return@onFailure
                    }
                    if (loadMore) {
                        state = state.copy(
                            historySearchLoadingMore = false,
                            toast = err.userMessage("加载更多搜索结果失败"),
                        )
                    } else {
                        state = state.copy(
                            historySearchLoading = false,
                            historySearchLoadingMore = false,
                            historySearchError = err.userMessage("搜索记录失败"),
                        )
                    }
                }
        }
    }

    private fun recordSent(conv: Pan115Conversation, preview: String, mid: String) {
        sendRevision++
        state = state.copy(conversations = state.conversations.afterSend(conv, preview, System.currentTimeMillis()))
        if (state.activeConversation?.contactId == conv.contactId) {
            loadHistory(conv.contactId, loadOlder = false, expectedMid = mid)
        }
    }

    fun sendText() {
        val conv = state.activeConversation ?: return
        val text = state.draftText.trim()
        if (text.isEmpty() || state.sending) return
        viewModelScope.launch {
            state = state.copy(sending = true)
            runCatching { backend.sendText(conv.contactId, text) }
                .onSuccess { mid ->
                    val unchanged = state.activeConversation?.contactId == conv.contactId && state.draftText.trim() == text
                    state = state.copy(sending = false, draftText = if (unchanged) "" else state.draftText, toast = "已发送")
                    recordSent(conv, displaySmileys(encode115Faces(text)), mid)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(sending = false, toast = err.userMessage("发送失败"))
                }
        }
    }

    fun sendFiles(files: List<PanFile>) {
        val conv = state.activeConversation ?: return
        if (files.isEmpty() || state.sending) return
        viewModelScope.launch {
            state = state.copy(sending = true)
            runCatching { backend.sendFiles(conv.contactId, files) }
                .onSuccess { mid ->
                    val summary = formatSelectionSummary(files)
                    state = state.copy(sending = false, toast = "已发送 $summary")
                    recordSent(conv, "[文件] " + (files.singleOrNull()?.name ?: summary), mid)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(sending = false, toast = err.userMessage("发送文件失败"))
                }
        }
    }

    // —— 本地群发组 ——

    fun reloadLocalGroups(message: String = "") {
        val store = localGroupStore ?: return
        state = state.copy(localGroups = store.load(), toast = store.storageError.ifBlank { message })
    }

    fun availableBroadcastMembers(): List<Pan115LocalGroupMember> {
        val map = linkedMapOf<String, Pan115LocalGroupMember>()
        state.friends.forEach { f ->
            if (!isSystemContact(f.uid)) {
                map[f.uid] = Pan115LocalGroupMember(
                    contactId = f.uid,
                    name = f.displayName,
                    avatar = f.avatar,
                    isGroup = false,
                )
            }
        }
        state.groups.forEach { g ->
            val cid = g.contactId
            if (!isSystemContact(cid)) {
                map[cid] = Pan115LocalGroupMember(
                    contactId = cid,
                    name = g.name,
                    avatar = g.avatar,
                    isGroup = true,
                )
            }
        }
        state.conversations.forEach { c ->
            if (!c.isSystem && !isSystemContact(c.contactId)) {
                map.putIfAbsent(
                    c.contactId,
                    Pan115LocalGroupMember(
                        contactId = c.contactId,
                        name = c.name,
                        avatar = c.avatar,
                        isGroup = c.isGroup,
                    ),
                )
            }
        }
        return map.values.toList()
    }

    fun openLocalGroup(groupId: String) {
        state = state.copy(
            activeConversation = null,
            activeLocalGroupId = groupId,
            messages = emptyList(),
            messagesError = "",
            historySearchOpen = false,
        )
    }

    fun closeLocalGroup() {
        cancelBroadcast()
        state = state.copy(activeLocalGroupId = null, broadcastProgress = "", broadcastFraction = 0f)
    }

    fun saveLocalGroup(
        existingId: String?,
        name: String,
        members: List<Pan115LocalGroupMember>,
        intervalSeconds: Int = Pan115LocalGroup.DEFAULT_INTERVAL_SECONDS,
    ): Boolean {
        val store = localGroupStore ?: return false
        return runCatching {
            val next = store.saveGroup(
                existingId = existingId,
                name = name,
                members = members,
                intervalSeconds = intervalSeconds,
            )
            val err = store.storageError
            state = state.copy(
                localGroups = next,
                toast = err.ifBlank { if (existingId == null) "已创建本地群发组" else "已更新群发组" },
            )
            err.isBlank()
        }.getOrElse { err ->
            state = state.copy(toast = err.message ?: "保存群发组失败")
            false
        }
    }

    fun updateLocalGroupInterval(groupId: String, intervalSeconds: Int) {
        val store = localGroupStore ?: return
        val next = store.updateInterval(groupId, intervalSeconds)
        val range = Pan115BroadcastThrottle.formatIntervalRange(intervalSeconds)
        state = state.copy(
            localGroups = next,
            toast = store.storageError.ifBlank { "群发间隔已设为 $range 随机" },
        )
    }

    fun deleteLocalGroup(groupId: String) {
        val store = localGroupStore ?: return
        val next = store.deleteGroup(groupId)
        val closing = state.activeLocalGroupId == groupId
        if (closing) cancelBroadcast()
        state = state.copy(
            localGroups = next,
            activeLocalGroupId = if (closing) null else state.activeLocalGroupId,
            toast = store.storageError.ifBlank { "已删除本地群发组" },
        )
    }

    fun sendLocalGroupText() {
        val group = state.activeLocalGroup ?: return
        val text = state.draftText.trim()
        if (text.isEmpty() || state.sending) return
        val record = Pan115LocalGroupRecord(
            text = text,
            timeMs = System.currentTimeMillis(),
            totalCount = group.members.size,
        )
        runBroadcast(
            group = group,
            targets = group.members,
            baseRecord = record,
            files = emptyList(),
            clearDraftOnStart = true,
            sendOne = { member, _ -> backend.sendText(member.contactId, text) },
        )
    }

    fun sendLocalGroupFiles(files: List<PanFile>) {
        val group = state.activeLocalGroup ?: return
        if (files.isEmpty() || state.sending) return
        val record = Pan115LocalGroupRecord(
            files = files.map(Pan115LocalGroupFileItem::fromPanFile),
            timeMs = System.currentTimeMillis(),
            totalCount = group.members.size,
        )
        runBroadcast(
            group = group,
            targets = group.members,
            baseRecord = record,
            files = files,
            clearDraftOnStart = false,
            sendOne = { member, resolved ->
                if (resolved != null) {
                    backend.sendResolvedFiles(member.contactId, resolved)
                } else {
                    backend.sendFiles(member.contactId, files)
                }
            },
        )
    }

    fun retryLocalGroupFailed(record: Pan115LocalGroupRecord) {
        val group = state.activeLocalGroup ?: return
        if (record.failed.isEmpty() || state.sending) return
        val memberById = group.members.associateBy { it.contactId }
        val targets = record.failed.keys.map { id ->
            memberById[id] ?: Pan115LocalGroupMember(contactId = id, name = id)
        }
        val files = record.files.map(Pan115LocalGroupFileItem::toPanFile)
        runBroadcast(
            group = group,
            targets = targets,
            baseRecord = record,
            files = files,
            clearDraftOnStart = false,
            sendOne = { member, resolved ->
                if (resolved != null) {
                    backend.sendResolvedFiles(member.contactId, resolved)
                } else if (files.isNotEmpty()) {
                    backend.sendFiles(member.contactId, files)
                } else {
                    backend.sendText(member.contactId, record.text)
                }
            },
        )
    }

    fun cancelBroadcast() {
        broadcastJob?.cancel()
        broadcastJob = null
    }

    private fun runBroadcast(
        group: Pan115LocalGroup,
        targets: List<Pan115LocalGroupMember>,
        baseRecord: Pan115LocalGroupRecord,
        files: List<PanFile>,
        clearDraftOnStart: Boolean,
        sendOne: suspend (Pan115LocalGroupMember, List<Pair<PanFile, String>>?) -> Unit,
    ) {
        val store = localGroupStore ?: return
        if (targets.isEmpty()) return
        state = state.copy(
            sending = true,
            draftText = if (clearDraftOnStart) "" else state.draftText,
            broadcastProgress = "准备发送给 ${targets.size} 位成员…",
            broadcastFraction = 0f,
        )
        broadcastJob = viewModelScope.launch {
            var latestSuccess = baseRecord.successIds.toSet()
            val latestFailed = linkedMapOf<String, String>()
            baseRecord.failed.forEach { (id, reason) ->
                if (targets.none { it.contactId == id }) latestFailed[id] = reason
            }
            var resolvedFilesSnapshot: List<Pan115LocalGroupFileItem>? = null
            var abortedByRisk = false
            try {
                val outcome = Pan115BroadcastThrottle.execute(
                    targets = targets,
                    baseSuccessIds = baseRecord.successIds.toSet(),
                    preservedFailures = baseRecord.failed,
                    intervalSeconds = group.safeIntervalSeconds,
                    files = files,
                    resolveFiles = { list -> backend.resolveFilesPickCodes(list) },
                    formatError = { err -> err.userMessage("发送失败") },
                    sendOne = sendOne,
                    onProgress = { text, fraction ->
                        state = state.copy(broadcastProgress = text, broadcastFraction = fraction)
                    },
                    onSnapshot = { curSuccess, curFailed, curFiles ->
                        latestSuccess = curSuccess
                        latestFailed.clear()
                        latestFailed.putAll(curFailed)
                        if (curFiles != null) resolvedFilesSnapshot = curFiles
                    },
                )
                latestSuccess = outcome.successIds.toSet()
                latestFailed.clear()
                latestFailed.putAll(outcome.failed)
                resolvedFilesSnapshot = outcome.resolvedFiles
                abortedByRisk = outcome.abortedByRiskControl
            } catch (cancel: CancellationException) {
                targets.forEach { m ->
                    if (m.contactId !in latestSuccess && m.contactId !in latestFailed) {
                        latestFailed[m.contactId] = "已取消"
                    }
                }
                throw cancel
            } finally {
                val updatedRecord = baseRecord.copy(
                    files = resolvedFilesSnapshot ?: baseRecord.files,
                    timeMs = System.currentTimeMillis(),
                    totalCount = maxOf(baseRecord.totalCount, latestSuccess.size + latestFailed.size),
                    successIds = latestSuccess.toList(),
                    failed = latestFailed.toMap(),
                )
                val nextGroups = store.upsertRecord(group.id, updatedRecord)
                val toast = when {
                    abortedByRisk -> "触发 115 风控/频繁限制，已自动中止剩余发送（可冷却后点重试）"
                    latestFailed.isEmpty() -> "已群发给 ${latestSuccess.size} 位成员"
                    else -> "群发完成：成功 ${latestSuccess.size}，失败/未发 ${latestFailed.size}"
                }
                state = state.copy(
                    localGroups = nextGroups,
                    sending = false,
                    broadcastProgress = "",
                    broadcastFraction = 0f,
                    toast = toast,
                )
                broadcastJob = null
            }
        }
    }

    private fun isSystemContact(contactId: String): Boolean =
        contactId.isBlank() || contactId == "S" || contactId == "0" || contactId.startsWith("SYS", ignoreCase = true)

    private fun formatSelectionSummary(files: List<PanFile>): String {
        val folderCount = files.count { it.isFolder }
        val fileCount = files.size - folderCount
        return buildList {
            if (folderCount > 0) add("$folderCount 个文件夹")
            if (fileCount > 0) add("$fileCount 个文件")
        }.joinToString("、").ifBlank { "${files.size} 项" }
    }

    fun forwardMessage(msg: Pan115ChatMessage, friend: Pan115Friend, done: (String?) -> Unit) {
        val error = when {
            state.sending -> "另一条消息正在发送，请稍候"
            state.selfId.isBlank() || state.selfId != backend.currentUserId() -> "115 账号已变化，请重新打开老乡"
            state.activeConversation?.contactId != msg.contactId -> "请回到原会话再转发"
            forwardRecipients(msg, state.selfId, state.friends, state.conversations).none { it.uid == friend.uid } ->
                "未找到这位老乡，请刷新后重试"
            else -> null
        }
        if (error != null) return done(error)
        state = state.copy(sending = true)
        viewModelScope.launch {
            val failure = try {
                backend.forwardMessage(msg, friend.uid)
                recordSent(Pan115Conversation(friend.uid, friend.displayName, friend.avatar), msg.forwardPreview, "")
                state = state.copy(toast = "已转发给「${friend.displayName}」")
                null
            } catch (err: Exception) {
                err.userMessage("转发失败，请检查目标会话")
            } finally {
                state = state.copy(sending = false)
            }
            done(failure)
        }
    }

    fun receiveFile(msg: Pan115ChatMessage, snapId: String, targetFolderId: String) {
        val conv = state.activeConversation ?: return
        viewModelScope.launch {
            runCatching {
                backend.receiveFiles(
                    contactId = conv.contactId,
                    mid = msg.mid,
                    snapIds = listOf(snapId),
                    targetFolderId = targetFolderId,
                )
            }.onSuccess {
                state = state.copy(toast = "已转存到 115 网盘")
            }.onFailure { err ->
                if (err is CancellationException) throw err
                state = state.copy(toast = err.userMessage("转存失败"))
            }
        }
    }

    fun recallMessage(msg: Pan115ChatMessage) {
        val conv = state.activeConversation ?: return
        viewModelScope.launch {
            runCatching { backend.recallMessage(conv.contactId, msg.mid) }
                .onSuccess {
                    state = state.copy(toast = "已撤回")
                    loadHistory(conv.contactId, loadOlder = false)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(toast = err.userMessage("撤回失败"))
                }
        }
    }

    fun deleteMessage(msg: Pan115ChatMessage) {
        val conv = state.activeConversation ?: return
        viewModelScope.launch {
            runCatching { backend.deleteMessages(conv.contactId, listOf(msg.mid)) }
                .onSuccess {
                    state = state.copy(
                        messages = state.messages.filterNot { it.mid == msg.mid },
                        toast = "已删除",
                    )
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(toast = err.userMessage("删除失败"))
                }
        }
    }
}
