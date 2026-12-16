package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class MotionPhotoTest {
    private fun jpeg(xmp: String): ByteArray {
        val payload = ("http://ns.adobe.com/xap/1.0/\u0000" + xmp).toByteArray(Charsets.ISO_8859_1)
        val length = payload.size + 2
        return byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe1.toByte(), (length shr 8).toByte(), length.toByte()) + payload +
            byteArrayOf(0xff.toByte(), 0xd9.toByte())
    }
    @Test fun readsLegacyXmpTailLength() {
        val image = jpeg("<rdf:Description GCamera:MicroVideoOffset=\"32\"/>")
        assertEquals(MotionPhoto.Parts(image.size.toLong(), image.size.toLong(), 32), MotionPhoto.inspect(image, image.size + 32L))
    }
    @Test fun readsContainerTailLength() {
        val image = jpeg("<Container:Item Item:Mime='video/mp4' Item:Semantic='MotionPhoto' Item:Length='32'/>")
        assertEquals(32L, MotionPhoto.inspect(image, image.size + 32L)?.videoBytes)
    }
    @Test fun conflictingOffsetsAreNotGuessed() {
        val image = jpeg("<rdf:Description Camera:MicroVideoOffset='32' GCamera:MicroVideoOffset='33'/>")
        assertNull(MotionPhoto.inspect(image, 1024))
    }
    @Test fun rejectsArbitraryStringsOutsideApp1() {
        val text = "GCamera:MicroVideoOffset='32'".toByteArray()
        assertNull(MotionPhoto.inspect(byteArrayOf(0xff.toByte(), 0xd8.toByte()) + text, 1024))
        assertNull(MotionPhoto.inspect(text, 1024))
    }
    @Test fun rejectsOversizedAndBrokenLengths() {
        assertNull(MotionPhoto.inspect(jpeg("<x Camera:MicroVideoOffset='999999999'/>") , 2_000_000_000))
        assertNull(MotionPhoto.inspect(jpeg("<x Camera:MicroVideoOffset='-20'/>") , 1024))
        assertNull(MotionPhoto.inspect(jpeg("<x Camera:MicroVideoOffset='32'/>") , 32))
        assertNull(MotionPhoto.inspect(byteArrayOf(-1,-40,-1,-31,127,127), 1024))
    }
    @Test fun requiresFtypWithBoundedBoxSize() {
        val ftyp = byteArrayOf(0,0,0,24) + "ftypisom".toByteArray() + ByteArray(12)
        assertTrue(MotionPhoto.validVideoHeader(ftyp, 24))
        assertFalse(MotionPhoto.validVideoHeader(ftyp, 16))
        assertFalse(MotionPhoto.validVideoHeader("unrelated video file".toByteArray(), 200))
    }
    @Test fun intervalStreamNeverConsumesVideoWhenHashingImage() {
        val raw = ByteArrayInputStream(byteArrayOf(1,2,3,4,5))
        val input = MotionPhoto.bounded(raw, 3)
        assertEquals(1, input.read())
        val buffer = ByteArray(8)
        assertEquals(2, input.read(buffer))
        assertArrayEquals(byteArrayOf(2,3), buffer.copyOf(2))
        assertEquals(-1, input.read())
        assertEquals(0, input.read(buffer, 0, 0))
        assertEquals(4, raw.read())
    }
    @Test fun intervalSkipIsBounded() {
        val raw = ByteArrayInputStream(ByteArray(10))
        val input = MotionPhoto.bounded(raw, 3)
        assertEquals(0L, input.skip(-1))
        assertEquals(3L, input.skip(100))
        assertEquals(7, raw.available())
        assertEquals(-1, input.read())
    }
}
