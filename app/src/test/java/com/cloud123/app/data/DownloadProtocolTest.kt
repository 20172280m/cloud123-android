package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class DownloadProtocolTest {
    @Test fun rangeMustMatchOffsetAndExactRemainingLength() {
        assertEquals(DownloadProtocol.Body(true,100,60),DownloadProtocol.validate(206,"bytes 40-99/100",60,"identity",40,100))
    }
    @Test fun ignoresRangeMeansRestartNotAppend() {
        assertEquals(DownloadProtocol.Body(false,100,100),DownloadProtocol.validate(200,null,100,null,40,100))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsWrongRangeStart() {DownloadProtocol.validate(206,"bytes 0-99/100",100,null,40,100)}
    @Test(expected=IllegalArgumentException::class) fun rejectsWrongTotal() {DownloadProtocol.validate(206,"bytes 40-199/200",160,null,40,100)}
    @Test(expected=IllegalArgumentException::class) fun rejectsWrongBodyLength() {DownloadProtocol.validate(206,"bytes 40-99/100",50,null,40,100)}
    @Test(expected=IllegalArgumentException::class) fun rejectsCompressedResponse() {DownloadProtocol.validate(200,null,100,"gzip",0,100)}
    @Test(expected=IllegalArgumentException::class) fun rejectsChangedFileSizeOnFullResponse() {DownloadProtocol.validate(200,null,90,null,40,100)}
    @Test fun unknownSizeRequiresResponseLengthBeforeWriting() {
        assertEquals(DownloadProtocol.Body(false, 0, 0), DownloadProtocol.validate(200, null, 0, null, 0, 0))
        assertEquals(DownloadProtocol.Body(false, 10, 10), DownloadProtocol.validate(200, null, 10, null, 0, 0))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsUnknownSizeChunkedFullResponse() {
        DownloadProtocol.validate(200, null, -1, null, 0, 0)
    }
    @Test fun unknownMetadataCanUseServerConfirmedRangeLength() {
        assertEquals(DownloadProtocol.Body(false, 10, 10), DownloadProtocol.validate(206, "bytes 0-9/10", 10, null, 0, 0))
    }
    @Test fun sanitizesNamesAndPreservesExtensionsOnCollision() {
        assertEquals("未命名",DownloadProtocol.safeSegment(".."))
        assertEquals("a_b_c_d",DownloadProtocol.safeSegment("a/b\\c\nd"))
        assertEquals("video (2).mkv",DownloadProtocol.alternate("video.mkv",2))
        assertEquals("Folder (1)",DownloadProtocol.alternate("Folder",1))
    }
    @Test fun refusesExistingOutputUriEvenWhenProviderReturnsItForCreate() {
        DownloadProtocol.requireNewOutput(setOf("content://old"), "content://new")
        try { DownloadProtocol.requireNewOutput(setOf("content://old"), "content://old"); fail("must reject") }
        catch (_: IllegalArgumentException) { }
    }

}
