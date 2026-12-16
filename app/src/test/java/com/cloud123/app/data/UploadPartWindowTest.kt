package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class UploadPartWindowTest {
    @Test fun usesExclusiveOneBasedEndAndSkipsConfirmed() {
        assertEquals(listOf(UploadPartWindow.Window(1,9,listOf(1,2,3,4,5,6,7)), UploadPartWindow.Window(9,11,listOf(8,9))),UploadPartWindow.windows(10,setOf(0)).toList())
    }
    @Test fun omitsFullyConfirmedWindow() {
        assertEquals(listOf(UploadPartWindow.Window(9,10,listOf(8))),UploadPartWindow.windows(9,(0..7).toSet()).toList())
        assertTrue(UploadPartWindow.windows(1,setOf(0)).none())
    }
    @Test(expected=IllegalArgumentException::class) fun boundsTotalPartCount() {UploadPartWindow.windows(Int.MAX_VALUE,emptySet()).toList()}
    @Test fun progressIncludesInflightAndNeverDoubleCountsRetry() {
        val tracker=UploadProgressTracker(25,10,setOf(0))
        assertEquals(15,tracker.progress(1,5).bytes)
        assertEquals(18,tracker.progress(2,3).bytes)
        assertEquals(13,tracker.progress(1,0).bytes)
        assertEquals(23,tracker.complete(1).bytes)
        assertEquals(23,tracker.complete(1).bytes)
        assertEquals(25,tracker.complete(2).bytes)
        assertEquals(25,tracker.progress(2,4).bytes)
        assertEquals(3,tracker.snapshot().completed)
    }
    @Test fun progressClampsAndSequencesReports() {
        val tracker=UploadProgressTracker(2,10,emptySet())
        val a=tracker.progress(0,Long.MAX_VALUE);val b=tracker.progress(0,-1)
        assertEquals(2,a.bytes);assertEquals(0,b.bytes);assertTrue(a.revision<b.revision)
    }
    @Test fun onlyExplicitExpiryTriggersRebuild() {
        assertTrue(UploadResumePlan.explicitlyExpired("NoSuchUpload: multipart upload does not exist"))
        assertTrue(UploadResumePlan.explicitlyExpired("上传会话已过期，请重试"))
        for(message in listOf("HTTP 404","HTTP 403","无访问权限","上传失败","连接超时","session error"))assertFalse(UploadResumePlan.explicitlyExpired(message))
    }
}
