package com.cloud123.app

import com.cloud123.app.data.*
import org.junit.Assert.*
import org.junit.Test

class RenameEngineBoundaryTest {
    private fun plan(name: String, rule: RenameRule, keep: Boolean = true) = RenameEngine.plan(listOf(RenameItem("1", name, false, 0, 0)), listOf(rule), keep, "", "").single().newName
    @Test fun replacementUpdatesExtensionAndChainedRulesUseNewExtension() {
        assertEquals("movie.mp4", plan("movie.mkv", RenameRule(RenameRuleType.REPLACE, find = "mkv", replaceWith = "mp4", replaceScope = "extension")))
        assertEquals("movie.mp4", plan("movie.mkv", RenameRule(RenameRuleType.REPLACE, find = ".mkv", replaceWith = ".mp4", replaceScope = "full")))
        val rules = listOf(RenameRule(RenameRuleType.REPLACE, find = "mkv", replaceWith = "mp4", replaceScope = "extension"), RenameRule(RenameRuleType.REPLACE, find = "mp4", replaceWith = "mov", replaceScope = "extension"))
        assertEquals("movie.mov", RenameEngine.plan(listOf(RenameItem("1", "movie.mkv", false, 0, 0)), rules, true, "", "").single().newName)
    }
    @Test fun disablingKeepExtensionTreatsWholeNameAsInputInsteadOfDroppingExtension() {
        assertEquals("MOVIE.MKV", plan("movie.mkv", RenameRule(RenameRuleType.CASE, caseMode = "upper"), false))
        assertEquals("movie.mp4", plan("movie.mkv", RenameRule(RenameRuleType.REPLACE, find = "mkv", replaceWith = "mp4", replaceScope = "extension"), false))
    }
    @Test fun unicodePositionsNeverSplitSurrogatePairs() {
        assertEquals("A😀XB.txt", plan("A😀B.txt", RenameRule(RenameRuleType.ADD, at = 3, text = "X")))
        assertEquals("😀AB.txt", plan("A😀B.txt", RenameRule(RenameRuleType.MOVE, moveStart = 2, moveTo = 1)))
        assertEquals("AB.txt", plan("A😀B.txt", RenameRule(RenameRuleType.DELETE, delRange = true, delFrom = 2, delTo = 2)))
    }
    @Test fun deletionUsesInclusiveEndsAndDirection() {
        assertEquals("ade.txt", plan("abcde.txt", RenameRule(RenameRuleType.DELETE, delRange = true, delFrom = 2, delTo = 3)))
        assertEquals("abc.txt", plan("abcde.txt", RenameRule(RenameRuleType.DELETE, delRange = true, delFrom = 2, delTo = 1, delFromDir = "rtl", delToDir = "rtl")))
        assertEquals("ab.txt", plan("a1b1.txt", RenameRule(RenameRuleType.DELETE, find = "1")))
    }
    @Test fun sequenceHonorsPrefixAndSuffixAndAvoidsIntegerOverflow() {
        assertEquals("01-Name.mkv", plan("old.mkv", RenameRule(RenameRuleType.SETNAME, newName = "Name", separator = "-", position = "prefix")))
        assertEquals("Name-01.mkv", plan("old.mkv", RenameRule(RenameRuleType.SETNAME, newName = "Name", separator = "-", position = "suffix")))
        val items = listOf(RenameItem("1", "a.txt", false, 0, 0), RenameItem("2", "b.txt", false, 0, 0))
        val output = RenameEngine.plan(items, listOf(RenameRule(RenameRuleType.SETNAME, start = Int.MAX_VALUE)), true, "", "")
        assertEquals("2147483648.txt", output.last().newName)
    }
    @Test fun widthModesKeepEnglishAndChinesePunctuationSeparate() {
        assertEquals("ABC，12.txt", plan("ＡＢＣ，１２.txt", RenameRule(RenameRuleType.WIDTH, widthMode = "full2halfEn")))
        assertEquals("ＡＢＣ,１２.txt", plan("ＡＢＣ，１２.txt", RenameRule(RenameRuleType.WIDTH, widthMode = "full2halfZh")))
        assertEquals("ABC，12.txt", plan("ABC,12.txt", RenameRule(RenameRuleType.WIDTH, widthMode = "half2fullZh")))
    }
    @Test fun commonAffixesKeepNumberTokensAndSyncOnlySameParentCompanions() {
        val items = listOf(RenameItem("1", "Show.01.WEB.mkv", false, 0, 0, "p"), RenameItem("2", "Show.02.WEB.mkv", false, 0, 0, "p"), RenameItem("3", "Show.01.WEB.zh.srt", false, 0, 0, "p"))
        val result = RenameEngine.plan(items, listOf(RenameRule(RenameRuleType.STRIP_AFFIX, syncCompanions = true)), true, "", "")
        assertEquals(listOf("01.mkv", "02.mkv", "01.zh.srt"), result.map { it.newName })
        val words = listOf(RenameItem("a", "Show01.mkv", false, 0, 0), RenameItem("b", "Show02.mkv", false, 0, 0))
        assertEquals(words.map { it.name }, RenameEngine.plan(words, listOf(RenameRule(RenameRuleType.STRIP_AFFIX)), true, "", "").map { it.newName })
    }
    @Test fun folderFullNameReplacementPreservesDotsWithoutInventingExtension() {
        val folder = RenameItem("1", "Show.Season1", true, 0, 0)
        val replace = RenameRule(RenameRuleType.REPLACE, find = "Show", replaceWith = "Series", replaceScope = "full")
        assertEquals("Series.Season1", RenameEngine.plan(listOf(folder), listOf(replace), true, "", "").single().newName)
        assertEquals(folder.name, RenameEngine.plan(listOf(folder), listOf(replace.copy(replaceScope = "extension")), true, "", "").single().newName)
    }

    @Test fun planChecksCancellationBeforeEachItem() {
        val items = (1..100).map { RenameItem("$it", "a.txt", false, 0, 0) }
        var checks = 0
        try {
            RenameEngine.plan(items, listOf(RenameRule(RenameRuleType.ADD, text = "x")), true, "", "") {
                if (++checks == 7) throw kotlinx.coroutines.CancellationException("stop")
            }
            fail("cancel")
        } catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(7, checks)
    }

}
