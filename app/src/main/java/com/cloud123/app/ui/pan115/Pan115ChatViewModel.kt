package com.cloud123.app.ui.pan115

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.data.pan115.Pan115ChatBackend
import com.cloud123.app.data.pan115.Pan115ChatMessage
import com.cloud123.app.data.pan115.Pan115Conversation
import com.cloud123.app.data.pan115.Pan115Friend
import com.cloud123.app.data.pan115.Pan115FriendRequest
import com.cloud123.app.data.pan115.Pan115Group
import com.cloud123.app.data.pan115.Pan115NoticeChannel
import com.cloud123.app.data.pan115.Pan115NoticeItem
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class Pan115ChatTab(val label: String) {
    CONVERSATIONS("会话"),
    CONTACTS("老乡"),
    NOTICES("通知"),
}

data class Pan115ChatUiState(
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
    val historySearchResults: List<Pan115ChatMessage> = emptyList(),
    val historySearchLoading: Boolean = false,
)

class Pan115ChatViewModel(
    private val backend: Pan115ChatBackend,
    initialDraftText: String = "",
) : ViewModel() {
    var state by mutableStateOf(Pan115ChatUiState(draftText = initialDraftText))
        private set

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
        viewModelScope.launch {
            state = state.copy(loading = true, error = "")
            try {
                coroutineScope {
                    val convDef = async { runCatching { backend.listConversations() } }
                    val friendDef = async { runCatching { backend.listFriends() } }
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

                    val mergedNotices = (sysRes.getOrDefault(emptyList()) + genRes.getOrDefault(emptyList()))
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

                    state = state.copy(
                        loading = false,
                        error = errMsg,
                        conversations = convRes.getOrDefault(state.conversations),
                        friends = friendRes.getOrDefault(state.friends),
                        groups = groupRes.getOrDefault(state.groups),
                        friendRequests = reqRes.getOrDefault(state.friendRequests),
                        noticeChannels = chRes.getOrDefault(state.noticeChannels),
                        notices = mergedNotices,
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
        viewModelScope.launch {
            runCatching { backend.acceptFriendRequest(req.uid) }
                .onSuccess {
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
        state = state.copy(
            activeConversation = conv,
            messages = emptyList(),
            messagesLoading = true,
            messagesError = "",
            hasMoreHistory = false,
            historySearchOpen = false,
            historyKeyword = "",
            historySearchResults = emptyList(),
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
        state = state.copy(
            activeConversation = null,
            messages = emptyList(),
            messagesError = "",
            historySearchOpen = false,
            historyKeyword = "",
            historySearchResults = emptyList(),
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

    private fun loadHistory(contactId: String, loadOlder: Boolean) {
        viewModelScope.launch {
            state = state.copy(messagesLoading = true, messagesError = "")
            val oldestMid = if (loadOlder) state.messages.firstOrNull()?.mid ?: "0" else "0"
            runCatching { backend.getHistory(contactId = contactId, startMid = "0", endMid = oldestMid, limit = 25) }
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
        val next = !state.historySearchOpen
        state = state.copy(
            historySearchOpen = next,
            historyKeyword = if (next) state.historyKeyword else "",
            historySearchResults = if (next) state.historySearchResults else emptyList(),
        )
    }

    fun updateHistoryKeyword(text: String) {
        state = state.copy(historyKeyword = text)
    }

    fun runHistorySearch() {
        val conv = state.activeConversation ?: return
        val kw = state.historyKeyword.trim()
        if (kw.isEmpty()) {
            state = state.copy(historySearchResults = emptyList())
            return
        }
        viewModelScope.launch {
            state = state.copy(historySearchLoading = true)
            runCatching { backend.searchHistory(conv.contactId, kw) }
                .onSuccess { list ->
                    state = state.copy(historySearchLoading = false, historySearchResults = list)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(historySearchLoading = false, toast = err.userMessage("搜索记录失败"))
                }
        }
    }

    fun sendText() {
        val conv = state.activeConversation ?: return
        val text = state.draftText.trim()
        if (text.isEmpty() || state.sending) return
        viewModelScope.launch {
            state = state.copy(sending = true)
            runCatching { backend.sendText(conv.contactId, text) }
                .onSuccess {
                    state = state.copy(sending = false, draftText = "", toast = "已发送")
                    loadHistory(conv.contactId, loadOlder = false)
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
                .onSuccess {
                    state = state.copy(sending = false, toast = "已发送 ${files.size} 项文件")
                    loadHistory(conv.contactId, loadOlder = false)
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    state = state.copy(sending = false, toast = err.userMessage("发送文件失败"))
                }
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
