package com.cloud123.app.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class UploadStreamsTest {
    @Test fun zeroSkipStillAdvancesExactly() {
        val input = object : ByteArrayInputStream("0123456789".toByteArray()) { override fun skip(n: Long) = 0L }
        UploadStreams.skipFully(input, 5)
        assertEquals('5'.code, input.read())
    }
    @Test(expected = IOException::class) fun skipBeyondEofFails() { UploadStreams.skipFully(ByteArrayInputStream(byteArrayOf(1)), 3) }
    @Test(expected = IOException::class) fun incompletePartFails() { UploadStreams.copyExactly(ByteArrayInputStream(byteArrayOf(1)), 3) { _, _ -> } }
    @Test fun readsOnlyRequestedRange() {
        val input = ByteArrayInputStream("0123456789".toByteArray()); val output = ByteArrayOutputStream()
        UploadStreams.skipFully(input, 2)
        UploadStreams.copyExactly(input, 4) { bytes, count -> output.write(bytes, 0, count) }
        assertEquals("2345", output.toString("UTF-8"))
        assertEquals('6'.code, input.read())
    }
    @Test fun boundsMemoryAndReportsFinalProgress() {
        val input = ByteArrayInputStream(ByteArray(1024 * 1024)); var total = 0; var progress = 0L
        UploadStreams.copyExactly(input, 1024L * 1024, progress = { progress = it }) { bytes, count -> assertTrue(bytes.size <= 65536); total += count }
        assertEquals(1024 * 1024, total); assertEquals(total.toLong(), progress)
    }
    @Test(expected = IllegalStateException::class) fun honorsCancellationCheck() {
        UploadStreams.copyExactly(ByteArrayInputStream(ByteArray(20)), 20, { error("cancelled") }) { _, _ -> }
    }
}
