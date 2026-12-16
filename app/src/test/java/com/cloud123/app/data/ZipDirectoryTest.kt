package com.cloud123.app.data

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ZipDirectoryTest {
    private fun zip(name: String = "测试/你好.txt"): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { z -> z.putNextEntry(ZipEntry(name)); z.write("hello".toByteArray()); z.closeEntry() }
        return output.toByteArray()
    }
    private fun put32(bytes: ByteArray, offset: Int, value: Long) {
        repeat(4) { bytes[offset + it] = (value shr (it * 8)).toByte() }
    }
    private fun put64(bytes: ByteArray, offset: Int, value: Long) {
        repeat(8) { bytes[offset + it] = (value shr (it * 8)).toByte() }
    }
    @Test fun parsesUtf8CentralDirectory() {
        val bytes = zip()
        val end = ZipDirectory.endRecord(bytes)
        val location = ZipDirectory.location(bytes, end)
        val listing = ZipDirectory.entries(bytes.copyOfRange(location.offset.toInt(), (location.offset + location.size).toInt()), 100)
        assertTrue(listing.complete)
        assertFalse(listing.truncated)
        assertEquals("测试/你好.txt", listing.entries.single().name)
        assertEquals(5L, listing.entries.single().uncompressedSize)
        assertFalse(listing.entries.single().encrypted)
        assertEquals(java.util.zip.CRC32().apply { update("hello".toByteArray()) }.value, listing.entries.single().crc32)
    }
    @Test fun rejectsFakeEndSignatureInComment() {
        val bytes = zip()
        val comment = ByteArray(30)
        put32(comment, 0, 0x06054b50)
        val end = ZipDirectory.endRecord(bytes)
        bytes[end + 20] = comment.size.toByte()
        val combined = bytes + comment
        assertEquals(end, ZipDirectory.endRecord(combined))
    }
    @Test fun readsLargeZip64Location() {
        val record = ByteArray(56)
        put32(record, 0, 0x06064b50); put64(record, 4, 44)
        put64(record, 32, 100_000); put64(record, 40, 1000); put64(record, 48, 6_000_000_000)
        val location = ZipDirectory.zip64Location(record)
        assertEquals(6_000_000_000L, location.offset)
        assertEquals(100_000L, location.count)
    }
    @Test fun parsesZip64EntryExtraFields() {
        val cd = ByteArray(46 + 5 + 28)
        put32(cd, 0, 0x02014b50); put32(cd, 20, 0xffffffff); put32(cd, 24, 0xffffffff); put32(cd, 42, 0xffffffff)
        cd[28] = 5; cd[30] = 28
        "a.txt".toByteArray().copyInto(cd, 46)
        cd[51] = 1; cd[53] = 24
        put64(cd, 55, 7_000_000_000); put64(cd, 63, 6_000_000_000); put64(cd, 71, 5_000_000_000)
        val listing = ZipDirectory.entries(cd, 10)
        assertTrue(listing.complete)
        val entry = listing.entries.single()
        assertEquals(7_000_000_000L, entry.uncompressedSize)
        assertEquals(6_000_000_000L, entry.compressedSize)
        assertEquals(5_000_000_000L, entry.localHeaderOffset)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsTruncatedDirectory() { ZipDirectory.entries(byteArrayOf(1, 2, 3), 10) }
    @Test(expected = IllegalArgumentException::class) fun rejectsMissingZip64Extra() {
        val cd = ByteArray(46); put32(cd, 0, 0x02014b50); put32(cd, 20, 0xffffffff)
        ZipDirectory.entries(cd, 10)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnsigned64Overflow() {
        val bytes = ByteArray(8) { 0xff.toByte() }; ZipDirectory.u64(bytes, 0)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsMultiDisk() {
        val bytes = zip(); val end = ZipDirectory.endRecord(bytes); bytes[end + 4] = 1
        ZipDirectory.location(bytes, end)
    }
    @Test fun reportsEntryLimitTruncation() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { z -> repeat(5) { z.putNextEntry(ZipEntry("$it.txt")); z.closeEntry() } }
        val bytes = output.toByteArray(); val l = ZipDirectory.location(bytes, ZipDirectory.endRecord(bytes))
        val listing = ZipDirectory.entries(bytes.copyOfRange(l.offset.toInt(), (l.offset + l.size).toInt()), 2)
        assertEquals(2, listing.entries.size)
        assertFalse(listing.complete)
        assertTrue(listing.truncated)
    }
}
