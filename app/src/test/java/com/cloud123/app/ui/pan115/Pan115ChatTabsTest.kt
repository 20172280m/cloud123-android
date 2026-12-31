package com.cloud123.app.ui.pan115

import com.cloud123.app.data.pan115.Pan115Conversation
import com.cloud123.app.data.pan115.Pan115Group
import org.junit.Assert.assertEquals
import org.junit.Test

class Pan115ChatTabsTest {
    @Test
    fun opensOnAllAndSwipesInOfficialOrder() {
        assertEquals(listOf("全部", "单聊", "群聊", "通知", "老乡"), Pan115ChatTab.entries.map { it.label })
        assertEquals(Pan115ChatTab.entries.first(), Pan115ChatUiState().tab)
    }

    @Test
    fun filteredPagesKeepPinnedOrderAndExcludeChannelsFromDirectChats() {
        val pinned = Pan115Conversation("11", "置顶", isPinned = true, unreadCount = 1)
        val group = Pan115Conversation("T17", "共享群", isGroup = true, unreadCount = 2)
        val recent = Pan115Conversation("22", "最近", unreadCount = 3)
        val rows = listOf(pinned, group, Pan115Conversation("N52", "通知"),
            Pan115Conversation("S", "系统", isSystem = true), recent)
        val pages = ChatHomeLists(rows + pinned, emptyList())
        assertEquals(rows, pages.all)
        assertEquals(listOf(pinned, recent), pages.direct)
        assertEquals(listOf(group), pages.groupChats)
        assertEquals(4, pages.direct.sumOf { it.unreadCount })
        assertEquals(6, pages.all.sumOf { it.unreadCount })
    }

    @Test
    fun joinedGroupsWithoutHistoryAreShownOnce() {
        val joined = Pan115Group("23", "新群")
        val pages = ChatHomeLists(
            listOf(Pan115Conversation("T17", "已聊", isGroup = true)),
            listOf(Pan115Group("17", "已聊"), joined, Pan115Group("T23", "重复")),
        )
        assertEquals(listOf(joined), pages.otherGroups)
    }

    @Test
    fun chatTimeUsesShortRelativeLabels() {
        val now = 1_800_000_000_000L
        assertEquals("", chatTimeLabel(0, now))
        assertEquals("刚刚", chatTimeLabel(now + 1000, now))
        assertEquals("1分钟前", chatTimeLabel(now - 60000, now))
        assertEquals("2小时前", chatTimeLabel(now - 7_200_000, now))
        assertEquals("6天前", chatTimeLabel(now - 6 * 86_400_000, now))
    }
}
