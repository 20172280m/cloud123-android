package com.cloud123.app.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class AudioTagParserTest {
    private val png = byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,0)
    private fun be(n: Int) = ByteBuffer.allocate(4).putInt(n).array()
    private fun sync(n: Int) = byteArrayOf((n shr 21 and 127).toByte(),(n shr 14 and 127).toByte(),(n shr 7 and 127).toByte(),(n and 127).toByte())
    private fun frame(id: String, value: ByteArray, v4: Boolean = false) = id.toByteArray()+ (if(v4) sync(value.size) else be(value.size)) + byteArrayOf(0,0) + value
    private fun id3(frames: ByteArray, version: Int=3) = "ID3".toByteArray()+byteArrayOf(version.toByte(),0,0)+sync(frames.size)+frames
    private fun le(n: Int) = byteArrayOf(n.toByte(),(n shr 8).toByte(),(n shr 16).toByte(),(n shr 24).toByte())
    private fun comments(vararg tags: String): ByteArray = le(0)+le(tags.size)+tags.fold(byteArrayOf()) { acc,s -> val b=s.toByteArray(); acc+le(b.size)+b }
    private fun picture() = be(3)+be(9)+"image/png".toByteArray()+be(0)+be(1)+be(1)+be(24)+be(0)+be(png.size)+png
    private fun atom(type: String, data: ByteArray) = be(data.size+8)+type.toByteArray(Charsets.ISO_8859_1)+data
    @Test fun readsUtf8Id3AndCover() {
        val data = frame("TIT2",byteArrayOf(3)+"中文标题".toByteArray())+frame("TPE1",byteArrayOf(3)+"歌手".toByteArray())+frame("APIC",byteArrayOf(0)+"image/png".toByteArray()+byteArrayOf(0,3,0)+png)
        val tags=AudioTagParser.parse(id3(data)); assertEquals("中文标题",tags.title); assertEquals("歌手",tags.artist); assertArrayEquals(png,tags.cover)
    }
    @Test fun readsUtf16AndVersion4Sizes() {
        val tags=AudioTagParser.parse(id3(frame("TALB",byteArrayOf(1)+"专辑".toByteArray(Charsets.UTF_16),true),4))
        assertEquals("专辑",tags.album)
    }
    @Test fun truncationDoesNotInventFields() {
        assertEquals("",AudioTagParser.parse(id3(frame("TIT2",byteArrayOf(3)+"title".toByteArray())).dropLast(2).toByteArray()).title)
    }
    @Test fun readsFlacCommentsAndPicture() {
        val c=comments("TITLE=Flac title","TRACKNUMBER=2/9"); val p=picture()
        fun block(type: Int,b: ByteArray)=byteArrayOf(type.toByte(),(b.size shr 16).toByte(),(b.size shr 8).toByte(),b.size.toByte())+b
        val tags=AudioTagParser.parse("fLaC".toByteArray()+block(4,c)+block(134,p))
        assertEquals("Flac title",tags.title); assertEquals("2/9",tags.track); assertArrayEquals(png,tags.cover)
    }
    @Test fun readsOpusTagsAndBase64Picture() {
        val packet="OpusTags".toByteArray()+comments("ARTIST=Opus Artist","METADATA_BLOCK_PICTURE="+java.util.Base64.getEncoder().encodeToString(picture()))
        val header=ByteArray(27); "OggS".toByteArray().copyInto(header); header[26]=1
        val tags=AudioTagParser.parse(header+byteArrayOf(packet.size.toByte())+packet)
        assertEquals("Opus Artist",tags.artist); assertArrayEquals(png,tags.cover)
    }
    @Test fun readsMp4TitleCoverAndTrackInTailWindow() {
        fun data(b: ByteArray)=atom("data",be(1)+be(0)+b)
        val ilst=atom("ilst",atom("©nam",data("MP4 title".toByteArray()))+atom("covr",data(png))+atom("trkn",data(byteArrayOf(0,0,0,3,0,8,0,0))))
        val tail=ByteArray(20)+atom("moov",atom("udta",atom("meta",be(0)+ilst)))
        val tags=AudioTagParser.parse(byteArrayOf(),tail)
        assertEquals("MP4 title",tags.title); assertArrayEquals(png,tags.cover); assertEquals("3/8",tags.track)
    }
    @Test fun id3v1ProvidesFallback() {
        val b=ByteArray(128); "TAG".toByteArray().copyInto(b); "old title".toByteArray().copyInto(b,3); "1999".toByteArray().copyInto(b,93)
        val tags=AudioTagParser.parse(b); assertEquals("old title",tags.title); assertEquals("1999",tags.year)
    }
    @Test fun readsEmbeddedLyricsFromId3UsltAndFlac() {
        val uslt = frame("USLT", byteArrayOf(3)+"chi".toByteArray()+byteArrayOf(0)+"[00:01.00]第一行".toByteArray())
        assertEquals("[00:01.00]第一行", AudioTagParser.parse(id3(uslt)).lyrics)
        val c = comments("LYRICS=[00:02.00]第二行")
        fun block(type: Int,b: ByteArray)=byteArrayOf(type.toByte(),(b.size shr 16).toByte(),(b.size shr 8).toByte(),b.size.toByte())+b
        assertEquals("[00:02.00]第二行", AudioTagParser.parse("fLaC".toByteArray()+block(132,c)).lyrics)
    }
    @Test fun malformedInputDoesNotCrash() { repeat(128) { AudioTagParser.parse(ByteArray(it) { (it*17).toByte() }) } }
    @Test(expected=IllegalArgumentException::class) fun rejectsOversizedWindow() { AudioTagParser.parse(ByteArray(AudioTagParser.WINDOW_BYTES+1)) }
}
