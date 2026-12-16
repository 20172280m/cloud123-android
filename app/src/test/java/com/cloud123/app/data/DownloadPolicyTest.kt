package com.cloud123.app.data

import android.app.DownloadManager as DM
import com.cloud123.app.model.PanFile
import org.junit.Assert.*
import org.junit.Test

class DownloadPolicyTest {
    private val file = PanFile("5", "clip.mp4", false, 12, 12, 1, 0, false, "1", "v1", "", "", "", 0, 0, "")

    @Test fun onlyActiveSameVersionRequestsCoalesce() {
        assertTrue(DownloadPolicy.sameRequest(file, file, DM.STATUS_RUNNING))
        assertTrue(DownloadPolicy.sameRequest(file, file, DM.STATUS_PENDING))
        assertFalse(DownloadPolicy.sameRequest(file, file.copy(etag = "v2"), DM.STATUS_RUNNING))
        assertFalse(DownloadPolicy.sameRequest(file, file.copy(size = 11), DM.STATUS_RUNNING))
        for (status in listOf(DM.STATUS_SUCCESSFUL, DM.STATUS_PAUSED, DM.STATUS_FAILED)) {
            assertFalse(DownloadPolicy.sameRequest(file, file, status))
        }
    }

    @Test fun folderWaitsForAllChildrenIncludingLiveVideo() {
        val done = DM.STATUS_SUCCESSFUL
        fun status(child: Int) = DownloadPolicy.folder(2, listOf(done, child)).status
        assertEquals(DM.STATUS_RUNNING, status(DM.STATUS_PENDING))
        assertEquals(DM.STATUS_PAUSED, status(DM.STATUS_PAUSED))
        assertEquals(DM.STATUS_FAILED, status(DM.STATUS_FAILED))
        assertEquals(done, status(done))
        assertEquals(done, DownloadPolicy.folder(0, emptyList()).status)
        assertEquals(DM.STATUS_FAILED, DownloadPolicy.folder(2, listOf(done)).status)
    }

    @Test fun nameAllocationSkipsExistingOutputs() {
        val existing = setOf("clip.mp4", "clip (1).mp4")
        assertEquals("clip (2).mp4", DownloadProtocol.availableName("clip.mp4", existing))
        assertEquals("clip.mp4", DownloadProtocol.availableName("clip.mp4", emptySet()))
    }

    // SHA-256("abc")，使用与导出日志相同的十六进制表述。
    private fun recover(temp: Boolean, finalExists: Boolean, content: String) = content.byteInputStream().use { input ->
        DownloadPolicy.recoverExport(temp, finalExists, 3,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", input) {}
    }

    @Test fun interruptedBeforeRenamePublishesOnlyVerifiedTemporaryFile() {
        assertEquals(DownloadPolicy.ExportRecovery.PUBLISH_TEMP, recover(true, false, "abc"))
        assertTrue(runCatching { recover(true, false, "ab") }.isFailure)
    }

    @Test fun missingReceiptAfterRenameOnlyRecordsExistingFile() {
        assertEquals(DownloadPolicy.ExportRecovery.RECORD_SAVED, recover(false, true, "abc"))
    }

    @Test fun refusesChangedMissingAndAmbiguousDestinations() {
        assertTrue(runCatching { recover(false, true, "xyz") }.isFailure)
        assertTrue(runCatching { recover(false, false, "abc") }.isFailure)
        assertTrue(runCatching { recover(true, true, "abc") }.isFailure)
    }

    @Test fun legacyHttpSuccessStillNeedsSizeAndDigest() {
        val md5 = "900150983cd24fb0d6963f7d28e17f72"
        fun verify(text: String) = DownloadProtocol.verifyLegacy(text.byteInputStream(), 3, md5) {}
        assertTrue(verify("abc"))
        assertFalse(verify("err"))
        assertFalse(verify("ab"))
        assertTrue(runCatching { verify("<html>") }.isFailure)
    }
}
