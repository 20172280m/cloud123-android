package com.cloud123.app.ui.pan115

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.data.pan115.Pan115Conversation
import com.cloud123.app.data.pan115.Pan115Group
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import com.cloud123.app.ui.resource.HgemeCompactSearchInput
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Preserve pinned and recent order. Joined groups need not have any message history. */
internal class ChatHomeLists(conversations: List<Pan115Conversation>, groups: List<Pan115Group>) {
    val all = conversations.distinctBy { it.contactId }
    val direct = all.filterNot { it.isGroup || it.isSystem || it.contactId.startsWith("N") }
    val groupChats = all.filter { it.isGroup && !it.isSystem }
    val otherGroups: List<Pan115Group>

    init {
        val seen = groupChats.mapTo(mutableSetOf()) { it.contactId }
        otherGroups = groups.filter { seen.add(it.contactId) }
    }
}

internal fun chatTimeLabel(timestamp: Long, now: Long): String {
    if (timestamp <= 0) return ""
    val minutes = (now - timestamp) / 60_000
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes}分钟前"
        minutes < 1440 -> "${minutes / 60}小时前"
        minutes < 7 * 1440 -> "${minutes / 1440}天前"
        else -> formatShortDateTime(timestamp).substringBefore(' ')
    }
}

@Composable
private fun ChatBarButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun ChatHomeBar(
    query: String?,
    onQueryChange: (String?) -> Unit,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onCreateLocalGroup: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var more by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    BackHandler(enabled = query != null) { onQueryChange(null) }
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        if (query == null) {
            ChatBarButton(MiuixSymbols.chevronBackward, "返回", onClose, Modifier.align(Alignment.CenterStart))
            Text("我聊", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                ChatBarButton(MiuixSymbols.search, "搜索会话", { onQueryChange("") })
                Box {
                    ChatBarButton(MiuixSymbols.more, "更多", { more = true })
                    AnchoredActionMenu(more, { more = false }, "我聊操作") {
                        AnchoredActionMenuItem("刷新", MiuixSymbols.refresh, { more = false; onRefresh() })
                        AnchoredActionMenuItem("新建本地群发组", MiuixSymbols.add, { more = false; onCreateLocalGroup() })
                    }
                }
            }
        } else {
            val requester = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth().padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ChatBarButton(MiuixSymbols.chevronBackward, "退出搜索", { onQueryChange(null) })
                HgemeCompactSearchInput(
                    value = query, placeholder = "搜索会话、群聊或老乡", onValueChange = onQueryChange,
                    onSearch = { focus.clearFocus() }, onClear = { onQueryChange("") },
                    modifier = Modifier.weight(1f), focusRequester = requester,
                )
            }
            LaunchedEffect(requester) { requester.requestFocus() }
        }
    }
}

@Composable
internal fun ChatHomeTabs(pager: PagerState, badges: Map<Pan115ChatTab, Int>) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val colors = MiuixTheme.colorScheme
    val tabs = Pan115ChatTab.entries
    Row(
        Modifier.fillMaxWidth().selectableGroup().scrollable(
            state = pager,
            orientation = Orientation.Horizontal,
            reverseDirection = LocalLayoutDirection.current == LayoutDirection.Ltr,
            flingBehavior = PagerDefaults.flingBehavior(state = pager),
        ).drawBehind {
            val cell = size.width / tabs.size
            val x = cell * (pager.currentPage + pager.currentPageOffsetFraction + 0.5f)
            val center = if (layoutDirection == LayoutDirection.Ltr) x else size.width - x
            val width = 29.dp.toPx().coerceAtMost(cell)
            val height = 3.dp.toPx()
            drawRect(Color(0xFF297FFF), Offset(center - width / 2, size.height - height), Size(width, height))
        },
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = pager.currentPage == index
            val count = badges[tab] ?: 0
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .selectable(selected = selected, role = Role.Tab) {
                        focus.clearFocus()
                        scope.launch { pager.animateScrollToPage(index) }
                    }
                    .semantics {
                        if (count > 0) stateDescription = if (tab == Pan115ChatTab.CONTACTS) "${count}条申请" else "${count}条未读"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tab.label, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onSurface else colors.onSurface.copy(alpha = 0.68f),
                    maxLines = 1, modifier = Modifier.padding(vertical = 10.dp),
                )
                if (count > 0) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp).clearAndSetSemantics { }
                        .background(colors.error, CircleShape).defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                        .padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                        Text(if (count > 99) "99+" else count.toString(), fontSize = 10.sp, lineHeight = 12.sp,
                            color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}
