package com.cloud123.app.ui

import com.cloud123.app.core.FillMode
import com.cloud123.app.data.FastlinkResultItem
import com.cloud123.app.data.ShareRecord
import com.cloud123.app.model.UserProfile
import com.cloud123.app.ui.files.copyable
import com.cloud123.app.ui.mine.MineUiState
import com.cloud123.app.ui.player.PlayerMenu
import com.cloud123.app.ui.player.PlayerUi
import com.cloud123.app.ui.player.TrackOption
import com.cloud123.app.ui.player.cornerOverlayLayout
import com.cloud123.app.ui.player.nextQuickFillMode
import com.cloud123.app.ui.player.playerTechSummary
import com.cloud123.app.ui.player.shouldShowRightEdgeActions
import com.cloud123.app.ui.player.subtitleSelectionIndex
import com.cloud123.app.ui.search.SearchUiState
import com.cloud123.app.ui.search.forQuery
import com.cloud123.app.ui.search.withPaginationError
import com.cloud123.app.ui.share.ShareSortMode
import com.cloud123.app.ui.share.ShareStatusFilter
import com.cloud123.app.ui.share.filterAndSortShares
import com.cloud123.app.ui.share.summarizeShares
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontendRegressionTest {
    @Test fun accountLabelPreservesLoadedProfile() {
        val state = MineUiState(profile = UserProfile())
        assertEquals("普通用户", state.accountLabel)
        assertEquals("普通用户", state.copy(loading = true).accountLabel)
        assertEquals("普通用户", state.copy(error = "刷新失败").accountLabel)
        assertEquals("正在获取账号信息…", MineUiState(loading = true).accountLabel)
        assertEquals("账号信息暂不可用", MineUiState().accountLabel)
    }

    @Test fun onlySuccessfulFastlinksCanBeCopied() {
        val row = FastlinkResultItem("图片", "link", "口令")
        assertTrue(row.copyable)
        assertFalse(row.copy(error = "失败").copyable)
        assertFalse(row.copy(copyText = " ").copyable)
        assertFalse(row.copy(link = "").copyable)
    }

    @Test fun subtitlesHaveOneSelectionOrOff() {
        val track = TrackOption("zh", "中文", "", 3, 0, 0, "zh", true, false)
        val tracks = listOf(track.copy(selected = false), track, track)
        assertEquals(1, subtitleSelectionIndex(tracks, false))
        assertEquals(-1, subtitleSelectionIndex(tracks, true))
        assertEquals(-1, subtitleSelectionIndex(tracks.take(1), false))
        assertEquals(-1, subtitleSelectionIndex(emptyList(), false))
    }

    @Test fun networkExceptionsAreLocalized() {
        assertEquals("网络连接失败，请检查网络后重试", UnknownHostException("host").userMessage("失败"))
        assertEquals("连接超时，请稍后重试", SocketTimeoutException().userMessage("失败"))
        assertEquals("加载失败", "java.lang.IllegalStateException: Not initialized".displayMessage("加载失败"))
        assertEquals("加载失败", "错误 https://example.invalid/".displayMessage("加载失败"))
        assertEquals("验证码已过期", "验证码已过期".displayMessage("加载失败"))
        assertEquals("文件已移动", java.io.FileNotFoundException("/data/file").userMessage("文件已移动"))
        assertEquals("文件超过预览上限", java.io.IOException("文件超过预览上限").userMessage("预览失败"))
    }

    @Test fun changingSearchQueryDropsStaleResultsAndErrors() {
        val old = SearchUiState(
            query = "旧关键词",
            loading = true,
            searched = true,
            hasMore = true,
            error = "旧错误",
            paginationError = "旧分页错误",
        )
        val next = old.forQuery("新关键词")
        assertEquals("新关键词", next.query)
        assertTrue(next.results.isEmpty())
        assertFalse(next.loading)
        assertFalse(next.searched)
        assertFalse(next.hasMore)
        assertEquals("", next.error)
        assertEquals("", next.paginationError)
    }

    @Test fun pageFailureKeepsTheCursorRetryable() {
        val failed = SearchUiState(loading = true, hasMore = true).withPaginationError("连接超时")
        assertFalse(failed.loading)
        assertTrue(failed.hasMore)
        assertEquals("连接超时", failed.paginationError)
        assertEquals("", failed.error)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotDisplayedAsAnError() {
        CancellationException().userMessage("失败")
    }

    @Test fun shareSummaryAndSortingOrderBySavesAndStatus() {
        val records = listOf(
            ShareRecord("1", "A", "k1", "", 1, 100L, expired = false, previewCount = 10, downloadCount = 2, saveCount = 5),
            ShareRecord("2", "B", "k2", "abcd", 2, 200L, expired = true, previewCount = 30, downloadCount = 8, saveCount = 25),
            ShareRecord("3", "C", "k3", "", 3, 150L, expired = false, previewCount = 5, downloadCount = 1, saveCount = 12),
        )
        val metrics = summarizeShares(records)
        assertEquals(3, metrics.totalCount)
        assertEquals(2, metrics.activeCount)
        assertEquals(42L, metrics.totalSaves)
        assertEquals(11L, metrics.totalDownloads)
        assertEquals(45L, metrics.totalPreviews)

        val activeMostSaved = filterAndSortShares(records, ShareStatusFilter.ACTIVE, ShareSortMode.MOST_SAVED)
        assertEquals(listOf("3", "1"), activeMostSaved.map { it.shareId })

        val expiredOnly = filterAndSortShares(records, ShareStatusFilter.EXPIRED, ShareSortMode.NEWEST)
        assertEquals(listOf("2"), expiredOnly.map { it.shareId })
    }

    @Test fun quickFillToggleAndAnchoredOverlayBounds() {
        assertEquals(FillMode.CROP, nextQuickFillMode(FillMode.FIT))
        assertEquals(FillMode.FIT, nextQuickFillMode(FillMode.CROP))
        assertEquals(FillMode.FIT, nextQuickFillMode(FillMode.STRETCH))

        val landscape = cornerOverlayLayout(914f, 411f)
        val landscapeAreaRatio = (landscape.widthDp * landscape.maxHeightDp) / (914f * 411f)
        assertTrue(landscapeAreaRatio in 0.16f..0.30f)
        assertEquals(88f, landscape.bottomPaddingDp)

        val portrait = cornerOverlayLayout(411f, 914f)
        val portraitAreaRatio = (portrait.widthDp * portrait.maxHeightDp) / (411f * 914f)
        assertTrue(portraitAreaRatio in 0.22f..0.38f)
        assertEquals(104f, portrait.bottomPaddingDp)

        // 旋转按钮已并入右上角胶囊栏，右侧边悬浮态应始终保持关闭避免遮挡
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.AUDIO))
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.SUBTITLE))
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.SPEED))
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.SETTINGS))
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.INTRO_OUTRO_QUICK))
        assertFalse(shouldShowRightEdgeActions(PlayerMenu.NONE))
    }

    @Test fun subtitleCardUsesOnlyTheSpaceAbovePortraitControls() {
        // The parent already reserved the complete control bar, including the navigation area.
        val normal = cornerOverlayLayout(411f, 914f - 180f, abovePortraitControls = true)
        assertEquals(0f, normal.bottomPaddingDp)
        assertTrue(normal.maxHeightDp in 430f..470f)
        assertEquals(cornerOverlayLayout(411f, 914f).widthDp, normal.widthDp)

        // On a short screen the remaining region may be wider than it is tall.
        val short = cornerOverlayLayout(400f, 554f - 192f, abovePortraitControls = true)
        assertEquals(0f, short.bottomPaddingDp)
        assertTrue(short.maxHeightDp in 240f..298f)
        assertEquals(cornerOverlayLayout(400f, 554f).widthDp, short.widthDp)
    }

    @Test fun formatsCompactPlayerTechSummary() {
        val ui = PlayerUi().apply {
            container = "video/x-matroska"
            videoCodec = "hev1.1.6.L120"
            bitrateKbps = 36_100
            frameRate = 24f
        }
        assertEquals("EXO  MKV  36.1 Mbps  24 fps", playerTechSummary(ui, "movie.mkv", hwdec = true))

        val fallback = PlayerUi().apply {
            videoCodec = "avc1.640028"
            frameRate = 23.976f
        }
        assertEquals("EXO·SW  MP4  H264  24 fps", playerTechSummary(fallback, "clip.mp4", hwdec = false))

        val decimalFps = PlayerUi().apply {
            videoCodec = "av01.0.04M.08"
            frameRate = 59.94f
        }
        assertEquals("EXO  MP4  AV1  59.94 fps", playerTechSummary(decimalFps, "high.mp4", hwdec = true))
    }
}
