package com.cloud123.app.ui.files

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.fail
import org.junit.Test

class FileDocFactsSecurityTest {
    @Test fun acceptsOnlyAZeroBasedBoundedRange() {
        val bytes = "<movie/>".toByteArray()
        assertArrayEquals(
            bytes,
            readNfoWindow(206, "bytes 0-${bytes.size - 1}/1000", bytes.size.toLong(), "identity", ByteArrayInputStream(bytes)),
        )
    }

    @Test fun ignoredRangeIsStillHardBounded() {
        val bytes = ByteArray(NFO_MAX_WINDOW_BYTES + 1)
        try {
            readNfoWindow(200, null, -1, null, ByteArrayInputStream(bytes))
            fail("server ignoring Range must not permit unbounded body allocation")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun rejectsWrongRangeAndCompressedBody() {
        val bytes = "1234".toByteArray()
        try { readNfoWindow(206, "bytes 4-7/8", 4, null, ByteArrayInputStream(bytes)); fail("wrong offset") }
        catch (_: IllegalArgumentException) { }
        try { readNfoWindow(200, null, 4, "gzip", ByteArrayInputStream(bytes)); fail("compressed body") }
        catch (_: IllegalArgumentException) { }
    }
}
