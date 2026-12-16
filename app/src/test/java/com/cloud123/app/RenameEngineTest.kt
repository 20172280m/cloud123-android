package com.cloud123.app

import com.cloud123.app.data.RenameEngine
import com.cloud123.app.data.RenameItem
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import org.junit.Assert.assertEquals
import org.junit.Test

class RenameEngineTest {
    private val items = listOf(
        RenameItem("1", "Show.S01E01.1080p-GROUP.mkv", false, 0, 0),
        RenameItem("2", "Show.S01E02.1080p-GROUP.mkv", false, 0, 0),
    )

    @Test
    fun replaceKeepsExtension() {
        val rule = RenameRule(RenameRuleType.REPLACE, find = "Show", replaceWith = "剧名")
        val plan = RenameEngine.plan(items, listOf(rule), true, "", "")
        assertEquals("剧名.S01E01.1080p-GROUP.mkv", plan[0].newName)
    }

    @Test
    fun sequenceAndStripAffix() {
        val seq = RenameRule(RenameRuleType.SETNAME, newName = "第", start = 1, digits = 2, separator = "")
        val plan = RenameEngine.plan(items, listOf(seq, RenameRule(RenameRuleType.STRIP_RELEASE_GROUP)), true, "", "")
        assertEquals("第01.mkv", plan[0].newName)
        assertEquals("第02.mkv", plan[1].newName)
    }

    @Test
    fun folderPrefix() {
        val rule = RenameRule(RenameRuleType.FOLDER, folderLevel = "parent", position = "prefix", separator = "-")
        val plan = RenameEngine.plan(items, listOf(rule), true, "媒体库", "")
        assertEquals("媒体库-Show.S01E01.1080p-GROUP.mkv", plan[0].newName)
    }

    @Test
    fun deleteDigitsAndRange() {
        val rule = RenameRule(RenameRuleType.DELETE, delDigits = true)
        val plan = RenameEngine.plan(listOf(RenameItem("1", "A1B2.mkv", false, 0, 0)), listOf(rule), true, "", "")
        assertEquals("AB.mkv", plan[0].newName)
    }
}
