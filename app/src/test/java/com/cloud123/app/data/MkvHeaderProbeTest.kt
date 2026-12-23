package com.cloud123.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MkvHeaderProbeTest {

    private fun ebmlElement(id: Long, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeId(out, id)
        writeVintSize(out, payload.size.toLong())
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeId(out: ByteArrayOutputStream, id: Long) {
        val bytes = when {
            id <= 0xFFL -> byteArrayOf(id.toByte())
            id <= 0xFFFFL -> byteArrayOf((id shr 8).toByte(), id.toByte())
            id <= 0xFFFFFFL -> byteArrayOf((id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
            else -> byteArrayOf((id shr 24).toByte(), (id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
        }
        out.write(bytes)
    }

    private fun writeVintSize(out: ByteArrayOutputStream, size: Long) {
        when {
            size < 0x7FL -> out.write((0x80L or size).toInt())
            size < 0x3FFFL -> {
                val v = 0x4000L or size
                out.write((v shr 8).toInt())
                out.write(v.toInt())
            }
            size < 0x1FFFFFL -> {
                val v = 0x200000L or size
                out.write((v shr 16).toInt())
                out.write((v shr 8).toInt())
                out.write(v.toInt())
            }
            else -> {
                val v = 0x10000000L or size
                out.write((v shr 24).toInt())
                out.write((v shr 16).toInt())
                out.write((v shr 8).toInt())
                out.write(v.toInt())
            }
        }
    }

    private fun uintBytes(value: Long): ByteArray {
        if (value == 0L) return byteArrayOf(0)
        val buf = ByteArray(8)
        var v = value
        var idx = 8
        while (v > 0L) {
            buf[--idx] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return buf.copyOfRange(idx, 8)
    }

    private fun float64Bytes(value: Double): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(value).array()

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun sampleInfoAndTracks(): Pair<ByteArray, ByteArray> {
        // Info: TimestampScale = 1,000,000 ns (1ms), Duration = 5400000.0 (90 min)
        val info = ebmlElement(
            0x1549A966L,
            concat(
                ebmlElement(0x2AD7B1L, uintBytes(1_000_000L)),
                ebmlElement(0x4489L, float64Bytes(5_400_000.0)),
            ),
        )

        // Video Track: HEVC 3840x2160 23.976fps HDR10 BT.2020
        val colour = ebmlElement(
            0x55B0L,
            concat(
                ebmlElement(0x55B1L, uintBytes(9)),  // BT.2020
                ebmlElement(0x55BAL, uintBytes(16)), // PQ (ST 2084)
                ebmlElement(0x55BBL, uintBytes(9)),  // BT.2020 primaries
            ),
        )
        val videoTrack = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(1)),
                ebmlElement(0x83L, uintBytes(1)), // video
                ebmlElement(0x86L, "V_MPEGH/ISO/HEVC".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x23E383L, uintBytes(41_708_333L)), // 23.976 fps
                ebmlElement(
                    0xE0L,
                    concat(
                        ebmlElement(0xB0L, uintBytes(3840)),
                        ebmlElement(0xBAL, uintBytes(2160)),
                        colour,
                    ),
                ),
            ),
        )

        // Audio Track 1: TrueHD Atmos 7.1 48kHz English
        val audio1 = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(2)),
                ebmlElement(0x83L, uintBytes(2)), // audio
                ebmlElement(0x86L, "A_TRUEHD".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x22B59CL, "eng".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x536EL, "英语原声 Atmos".toByteArray(Charsets.UTF_8)),
                ebmlElement(0x88L, uintBytes(1)),
                ebmlElement(
                    0xE1L,
                    concat(
                        ebmlElement(0xB5L, float64Bytes(48000.0)),
                        ebmlElement(0x9FL, uintBytes(8)),
                    ),
                ),
            ),
        )

        // Audio Track 2: DTS-HD MA 5.1 国语
        val audio2 = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(3)),
                ebmlElement(0x83L, uintBytes(2)),
                ebmlElement(0x86L, "A_DTS".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x22B59DL, "zh-Hans".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x536EL, "国语配音 DTS-HD MA".toByteArray(Charsets.UTF_8)),
                ebmlElement(0x88L, uintBytes(0)),
                ebmlElement(
                    0xE1L,
                    concat(
                        ebmlElement(0xB5L, float64Bytes(48000.0)),
                        ebmlElement(0x9FL, uintBytes(6)),
                    ),
                ),
            ),
        )

        // Subtitle Track 1: ASS 简中特效
        val sub1 = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(4)),
                ebmlElement(0x83L, uintBytes(17)), // subtitle
                ebmlElement(0x86L, "S_TEXT/ASS".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x22B59DL, "zh-Hans".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x536EL, "简中特效字幕".toByteArray(Charsets.UTF_8)),
                ebmlElement(0x88L, uintBytes(1)),
            ),
        )

        // Subtitle Track 2: PGS 繁中
        val sub2 = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(5)),
                ebmlElement(0x83L, uintBytes(17)),
                ebmlElement(0x86L, "S_HDMV/PGS".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x22B59DL, "zh-Hant".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x536EL, "繁体原盘 PGS".toByteArray(Charsets.UTF_8)),
                ebmlElement(0x88L, uintBytes(0)),
                ebmlElement(0x55AAL, uintBytes(1)), // forced
            ),
        )

        // Subtitle Track 3: SRT 英语
        val sub3 = ebmlElement(
            0xAEL,
            concat(
                ebmlElement(0xD7L, uintBytes(6)),
                ebmlElement(0x83L, uintBytes(17)),
                ebmlElement(0x86L, "S_TEXT/UTF8".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x22B59CL, "eng".toByteArray(Charsets.US_ASCII)),
                ebmlElement(0x88L, uintBytes(0)),
            ),
        )

        val tracks = ebmlElement(0x1654AE6BL, concat(videoTrack, audio1, audio2, sub1, sub2, sub3))
        return info to tracks
    }

    @Test
    fun parsesEmbeddedAudioAndSubtitleTracksFromHeaderPrefix() = runBlocking {
        val ebml = ebmlElement(0x1A45DFA3L, ebmlElement(0x4282L, "matroska".toByteArray(Charsets.US_ASCII)))
        val (info, tracks) = sampleInfoAndTracks()
        val cluster = ebmlElement(0x1F43B675L, ByteArray(128))
        val segment = ebmlElement(0x18538067L, concat(info, tracks, cluster))
        val fileBytes = concat(ebml, segment)

        var rangeCalls = 0
        val meta = MkvHeaderProbe.probe("Movie.2024.2160p.BluRay.REMUX.mkv", MediaMeta.Kind.VIDEO) { start, len ->
            rangeCalls += 1
            val s = start.toInt().coerceIn(0, fileBytes.size)
            val e = (s + len).coerceIn(s, fileBytes.size)
            fileBytes.copyOfRange(s, e)
        }

        assertNotNull(meta)
        assertEquals(1, rangeCalls)
        assertEquals(5_400_000L, meta!!.durationMs)
        assertEquals(3840, meta.width)
        assertEquals(2160, meta.height)
        assertEquals("HEVC", meta.videoCodec)
        assertEquals("HDR10", meta.hdr)
        assertEquals("BT.2020 · PQ", meta.colorInfo)
        assertEquals(2, meta.audioTracks)
        assertEquals(3, meta.subtitleTracks)

        val audio = meta.tracks.filter { !it.subtitle }
        val subs = meta.tracks.filter { it.subtitle }
        assertEquals(2, audio.size)
        assertEquals("英语", audio[0].language)
        assertEquals("英语原声 Atmos", audio[0].title)
        assertEquals("TrueHD Atmos", audio[0].codec)
        assertEquals(8, audio[0].channels)
        assertTrue(audio[0].default)

        assertEquals("简中", audio[1].language)
        assertEquals("DTS-HD MA", audio[1].codec)
        assertEquals(6, audio[1].channels)

        assertEquals(3, subs.size)
        assertEquals("简中", subs[0].language)
        assertEquals("简中特效字幕", subs[0].title)
        assertEquals("ASS", subs[0].codec)
        assertEquals("繁中", subs[1].language)
        assertEquals("PGS", subs[1].codec)
        assertTrue(subs[1].forced)
        assertEquals("英语", subs[2].language)
        assertEquals("SRT", subs[2].codec)
    }

    @Test
    fun followsSeekHeadWhenTracksAreLocatedAfterCluster() = runBlocking {
        val ebml = ebmlElement(0x1A45DFA3L, ebmlElement(0x4282L, "matroska".toByteArray(Charsets.US_ASCII)))
        val (info, tracks) = sampleInfoAndTracks()

        // 把 Cluster 放在前面（超过 256KB），Tracks 放在文件尾部，由 SeekHead 指向其偏移
        val bigCluster = ebmlElement(0x1F43B675L, ByteArray(300 * 1024))
        // 先估算 SeekHead 大小并精确计算 tracks 在 Segment 内的相对偏移
        fun buildSeekHead(tracksPos: Long): ByteArray = ebmlElement(
            0x114D9B74L,
            ebmlElement(
                0x4DBBL,
                concat(
                    ebmlElement(0x53ABL, byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B)),
                    ebmlElement(0x53ACL, uintBytes(tracksPos)),
                ),
            ),
        )
        var seekHead = buildSeekHead(0x100000L)
        val exactTracksPos = seekHead.size.toLong() + info.size.toLong() + bigCluster.size.toLong()
        seekHead = buildSeekHead(exactTracksPos)
        // 确保长度收敛
        val finalTracksPos = seekHead.size.toLong() + info.size.toLong() + bigCluster.size.toLong()
        assertEquals(exactTracksPos, finalTracksPos)

        val segment = ebmlElement(0x18538067L, concat(seekHead, info, bigCluster, tracks))
        val fileBytes = concat(ebml, segment)

        val fetchedOffsets = mutableListOf<Long>()
        val meta = MkvHeaderProbe.probe("TailTracks.mkv", MediaMeta.Kind.VIDEO) { start, len ->
            fetchedOffsets += start
            val s = start.toInt().coerceIn(0, fileBytes.size)
            val e = (s + len).coerceIn(s, fileBytes.size)
            fileBytes.copyOfRange(s, e)
        }

        assertNotNull(meta)
        assertEquals(2, fetchedOffsets.size)
        assertEquals(0L, fetchedOffsets[0])
        assertTrue(fetchedOffsets[1] > 256 * 1024L)
        assertEquals(2, meta!!.audioTracks)
        assertEquals(3, meta.subtitleTracks)
    }

    @Test
    fun returnsNullForNonMatroskaBytes() = runBlocking {
        val meta = MkvHeaderProbe.probe("clip.mp4", MediaMeta.Kind.VIDEO) { _, _ ->
            byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70)
        }
        assertNull(meta)
    }
}
