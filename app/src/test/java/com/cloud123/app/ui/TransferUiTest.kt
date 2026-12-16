package com.cloud123.app.ui

import android.app.DownloadManager
import com.cloud123.app.data.DownloadSnapshot
import com.cloud123.app.data.UploadPhase
import com.cloud123.app.data.UploadTask
import com.cloud123.app.ui.transfer.TransferSection
import com.cloud123.app.ui.transfer.section
import com.cloud123.app.ui.transfer.transferSizeLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferUiTest {
    @Test fun onlyFinishedUploadsAreDone() {
        val task = UploadTask(1, "file", 128, "0")
        for (phase in UploadPhase.entries) {
            val expected = when (phase) {
                UploadPhase.DONE -> TransferSection.DONE
                UploadPhase.PAUSED, UploadPhase.CONFLICT, UploadPhase.ERROR -> TransferSection.ATTENTION
                else -> TransferSection.ACTIVE
            }
            assertEquals(phase.label, expected, task.copy(phase = phase).section)
        }
    }

    @Test fun downloadsKeepPausedFailedAndUncheckedTasksOutOfActive() {
        val task = DownloadSnapshot(1, "file", 128, 64, DownloadManager.STATUS_RUNNING, 0, "")
        assertEquals(TransferSection.ACTIVE, task.section)
        assertEquals(TransferSection.ACTIVE, task.copy(status = DownloadManager.STATUS_PENDING).section)
        assertEquals(TransferSection.ATTENTION, task.copy(status = DownloadManager.STATUS_PAUSED).section)
        assertEquals(TransferSection.ATTENTION, task.copy(status = DownloadManager.STATUS_FAILED).section)
        assertEquals(TransferSection.ATTENTION, task.copy(legacyFinished = true).section)
        assertEquals(TransferSection.DONE, task.copy(legacyFinished = true, status = DownloadManager.STATUS_SUCCESSFUL).section)
    }

    @Test fun unknownTotalShowsOnlyTheBytesTransferred() {
        assertEquals("已传输 512B", transferSizeLabel(512, -1))
        assertEquals("已传输 0B", transferSizeLabel(0, 0))
        assertEquals("512B / 1.00KB", transferSizeLabel(512, 1024))
    }
}
