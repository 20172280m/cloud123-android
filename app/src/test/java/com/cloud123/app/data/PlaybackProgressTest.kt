package com.cloud123.app.data

import com.cloud123.app.ui.player.SubtitleClock
import com.cloud123.app.model.PanFile
import org.junit.Assert.*
import org.junit.Test

class PlaybackProgressTest {
    private val movie = PlaybackRecord(etag = "m", durationMs = 3_600_000)

    @Test fun playerIdentityChangesWhenSameFileIdGetsNewContent() {
        val file = PanFile("42", "episode.mkv", false, 100, 100, 10, 0, false, "0", "etag-a", "", "", "", 0, 0, "")
        assertNotEquals(playbackFileIdentity(file), playbackFileIdentity(file.copy(etag = "etag-b")))
        // A rename does not change the identity when the content etag is stable.
        assertEquals(playbackFileIdentity(file), playbackFileIdentity(file.copy(name = "renamed.mkv", modifiedAt = 99)))
        val withoutEtag = file.copy(etag = "")
        assertNotEquals(playbackFileIdentity(withoutEtag), playbackFileIdentity(withoutEtag.copy(size = 101)))
    }

    @Test fun preservesOpeningAndClosingPositionsWithoutAdvancement() {
        for (pos in listOf(12_000L, 3_570_000L)) {
            val row = movie.copy(positionMs = pos, introSeconds = 80)
            val progress = PlaybackProgress(row)
            assertEquals(pos, progress.startMs)
            assertEquals(row, progress.snapshot(row, 0, -1, 90, false, false))
            assertEquals(row, progress.snapshot(row, pos, movie.durationMs, 90, true, false))
        }
    }

    @Test fun rewatchClearsFinishedAndPersistsNewPosition() {
        val watched = movie.copy(finished = true)
        val progress = PlaybackProgress(watched)
        assertEquals(watched, progress.snapshot(watched, 0, -1, 90, false, false))
        val replayed = progress.snapshot(watched, 1_200_000, movie.durationMs, 90, true, false)
        assertFalse(replayed.finished)
        assertEquals(1_200_000L, PlaybackProgress(replayed).startMs)
    }

    @Test fun honorsExplicitSeekToZeroAndEndWithUnknownDuration() {
        val row = movie.copy(positionMs = 240_000L)
        val progress = PlaybackProgress(row)
        val zero = progress.snapshot(row, 0, -1, 100, false, false, explicitSeek = true)
        assertEquals(0L, zero.positionMs)
        assertFalse(zero.finished)
        assertTrue(progress.snapshot(row, 0, -1, 100, false, true).finished)
    }

    @Test fun respectsCompletionPreferenceAndLastMinuteOnShortMedia() {
        val row = movie.copy(durationMs = 50_000, positionMs = 20_000)
        val progress = PlaybackProgress(row)
        assertEquals(20_000L, progress.startMs)
        assertEquals(45_000L, progress.snapshot(row, 45_000, 50_000, 100, true, false).positionMs)
        assertTrue(progress.snapshot(row, 45_000, 50_000, 90, true, false).finished)
    }

    @Test fun introSkipAtStartHonorsSwitchesAndIntroStart() {
        val marked = movie.copy(introSeconds = 80)
        // 自动+立即都开：起播直接跳过片头。
        assertEquals(80_000L, PlaybackProgress(marked, skipIntroAtStart = true).startMs)
        // 关掉任一开关：从头播，不被标记顶到片头之后。
        assertEquals(0L, PlaybackProgress(marked, skipIntroAtStart = false).startMs)
        // 片头有开始时间：从头播（片头前正片不跳），到开始处再由心跳自动跳。
        val lateIntro = movie.copy(introStartSeconds = 228, introSeconds = 246)
        assertEquals(0L, PlaybackProgress(lateIntro, skipIntroAtStart = true).startMs)
    }

    @Test fun positiveDelayReadsEarlierCuesAndNegativeDelayReadsAhead() {
        val clock = SubtitleClock(500)
        assertEquals(9_500_000L, clock.positionUs(10_000_000))
        clock.setDelay(-250)
        assertEquals(10_250_000L, clock.positionUs(10_000_000))
        clock.setDelay(0)
        assertEquals(10_000_000L, clock.positionUs(10_000_000))
    }
}
