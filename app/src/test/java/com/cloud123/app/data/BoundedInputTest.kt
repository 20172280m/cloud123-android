package com.cloud123.app.data

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class BoundedInputTest {
    @Test fun acceptsExactLimitAndEmptyBody() {
        assertArrayEquals(byteArrayOf(1, 2, 3), BoundedInput.read(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3))
        assertEquals(0, BoundedInput.read(ByteArrayInputStream(byteArrayOf()), 1).size)
    }
    @Test fun unknownLengthCannotReadPastLimitPlusOne() {
        var count = 0
        val endless = object : InputStream() {
            override fun read(): Int { count++; return 0 }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                count += length; buffer.fill(0, offset, offset + length); return length
            }
        }
        try { BoundedInput.read(endless, 10); fail("must reject") } catch (_: IllegalArgumentException) { }
        assertEquals(11, count)
    }
    @Test fun cancellationCheckRunsBeforeReading() {
        var reads = 0
        val input = object : InputStream() { override fun read(): Int { reads++; return -1 } }
        try { BoundedInput.read(input, 10) { throw CancellationException() }; fail("must cancel") }
        catch (_: CancellationException) { }
        assertEquals(0, reads)
    }
}
