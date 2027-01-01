package com.cloud123.app.ui.resource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetGridTest {
    @Test fun fiveScreenshotsUseThreeFullWidthRowsAndAPair() {
        val layout = magnetGrid(5, width = 348f, height = 651f, gap = 4f)
        assertEquals(2, layout.columns)
        assertEquals(listOf(2, 2, 2, 1, 1), (0..4).map(layout::span))
        val totalHeight = (layout.contentWidth * 3 + (layout.contentWidth - 4) / 2) / layout.ratio + 12f
        assertEquals(651f, totalHeight, 1f)
    }

    @Test fun portraitKeepsSmallSetsLargeAndLongListsCompact() {
        fun spans(n: Int) = magnetGrid(n, 380f, 740f, 4f).let { (0 until n).map(it::span) }
        assertEquals(listOf(2), spans(1))
        assertEquals(listOf(2, 2, 2), spans(3))
        assertEquals(listOf(2, 2, 1, 1), spans(4))
        assertEquals(listOf(2, 2, 1, 1, 1, 1), spans(6))
        assertEquals(listOf(2, 2) + List(6) { 1 }, spans(8))
        assertEquals(listOf(2) + List(12) { 1 }, spans(13))
    }

    @Test fun extraWideRowsOnlyWhenTheyFitOnATallPhone() {
        fun spans(n: Int, height: Float) = magnetGrid(n, 399f, height, 4f).let { (0 until n).map(it::span) }
        assertEquals(listOf(2, 2, 2) + List(4) { 1 }, spans(7, 804f))
        assertEquals(listOf(2) + List(6) { 1 }, spans(7, 665f))
        assertEquals(listOf(2, 2) + List(6) { 1 }, spans(8, 804f))
        assertEquals(List(8) { 1 }, spans(8, 560f))
        assertEquals(List(2) { 2 } + List(8) { 1 }, spans(10, 804f))
        assertEquals(List(12) { 1 }, spans(12, 804f))
    }

    @Test fun wideScreensShowFiveImagesInTwoBalancedRows() {
        val layout = magnetGrid(5, 760f, 310f, 4f)
        assertEquals(6, layout.columns)
        assertEquals(listOf(3, 3, 2, 2, 2), (0..4).map(layout::span))
    }

    @Test fun landscapeFitsBothRowsWithoutShrinkingLongLists() {
        val layout = magnetGrid(5, 902f, 304f, 4f)
        val top = (layout.contentWidth - 4) / 2 / layout.ratio
        val bottom = (layout.contentWidth - 8) / 3 / layout.ratio
        assertEquals(304f, top + bottom + 4, 1f)
        assertEquals(902f, magnetGrid(24, 902f, 304f, 4f).contentWidth, 0f)
    }

    @Test fun resizingAndOddCountsNeverLeavePartialRowsOrFlattenFrames() {
        for ((w,h) in listOf(310f to 330f, 348f to 710f, 800f to 425f, 0f to 0f)) {
            for (count in 1..120) {
                val layout = magnetGrid(count, w, h, 4f)
                var used = 0
                repeat(count) { index ->
                    val span = layout.span(index)
                    assertTrue(span in 1..layout.columns - used)
                    used = (used + span) % layout.columns
                }
                assertEquals(0, used)
                assertTrue(layout.ratio in 1.6f..2.1f)
            }
        }
    }
}
