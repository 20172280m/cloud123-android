package com.cloud123.app.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * 轻量级 MKV / WebM (Matroska EBML) 容器头部解析器：
 * 仅按需读取文件头部（及 SeekHead 指向的 Info / Tracks 偏移段），
 * 无需下载视频正文，也不依赖设备系统 MediaExtractor 对 TrueHD / DTS-HD / PGS / ASS 的支持，
 * 可完整提取全部内封视频、音轨与字幕轨道元数据。
 */
internal object MkvHeaderProbe {
    const val INITIAL_RANGE_BYTES = 256 * 1024
    const val MAX_SECTION_RANGE_BYTES = 256 * 1024

    // EBML / Matroska 元素 ID（按规范保留 VINT 标记位）
    private const val ID_EBML = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEK_HEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEK_ID = 0x53ABL
    private const val ID_SEEK_POSITION = 0x53ACL
    private const val ID_INFO = 0x1549A966L
    private const val ID_TIMESTAMP_SCALE = 0x2AD7B1L
    private const val ID_DURATION = 0x4489L
    private const val ID_TRACKS = 0x1654AE6BL
    private const val ID_CLUSTER = 0x1F43B675L

    // TrackEntry 字段
    private const val ID_TRACK_ENTRY = 0xAEL
    private const val ID_TRACK_NUMBER = 0xD7L
    private const val ID_TRACK_TYPE = 0x83L
    private const val ID_FLAG_DEFAULT = 0x88L
    private const val ID_FLAG_FORCED = 0x55AAL
    private const val ID_DEFAULT_DURATION = 0x23E383L
    private const val ID_NAME = 0x536EL
    private const val ID_LANGUAGE = 0x22B59CL
    private const val ID_LANGUAGE_BCP47 = 0x22B59DL
    private const val ID_CODEC_ID = 0x86L
    private const val ID_CODEC_NAME = 0x258688L
    private const val ID_BLOCK_ADDITION_MAPPING = 0x41E4L
    private const val ID_BLOCK_ADD_ID_TYPE = 0x41E7L

    // Video 字段
    private const val ID_VIDEO = 0xE0L
    private const val ID_PIXEL_WIDTH = 0xB0L
    private const val ID_PIXEL_HEIGHT = 0xBAL
    private const val ID_COLOUR = 0x55B0L
    private const val ID_MATRIX_COEFFICIENTS = 0x55B1L
    private const val ID_TRANSFER_CHARACTERISTICS = 0x55BAL
    private const val ID_PRIMARIES = 0x55BBL

    // Audio 字段
    private const val ID_AUDIO = 0xE1L
    private const val ID_SAMPLING_FREQUENCY = 0xB5L
    private const val ID_CHANNELS = 0x9FL

    fun isMatroskaName(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext == "mkv" || ext == "mka" || ext == "mks" || ext == "webm"
    }

    /** 检查字节前缀是否包含 EBML 魔数（0x1A 0x45 0xDF 0xA3）。 */
    fun hasEbmlMagic(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            (bytes[0].toInt() and 0xFF) == 0x1A &&
            (bytes[1].toInt() and 0xFF) == 0x45 &&
            (bytes[2].toInt() and 0xFF) == 0xDF &&
            (bytes[3].toInt() and 0xFF) == 0xA3

    /**
     * 通过按需 Range 拉取函数解析 MKV 头部信息。
     * @param fetchRange 参数为 (startInclusive, maxLength)，返回实际读到的字节数组。
     */
    suspend fun probe(
        fileName: String,
        kind: MediaMeta.Kind,
        fetchRange: suspend (start: Long, length: Int) -> ByteArray,
    ): MediaMeta? {
        val head = fetchRange(0L, INITIAL_RANGE_BYTES)
        if (!hasEbmlMagic(head)) return null

        val segmentInfo = locateSegment(head) ?: return null
        val segmentDataStart = segmentInfo.dataOffset

        var infoData: InfoSection? = null
        var tracksData: List<RawTrack>? = null
        val seekOffsets = LinkedHashMap<Long, Long>()

        // 1. 扫描首段中已存在的顶层元素（SeekHead / Info / Tracks）
        var pos = segmentDataStart.toInt()
        val limit = head.size
        while (pos < limit) {
            val header = readElementHeader(head, pos, limit) ?: break
            val contentStart = header.dataOffset
            val contentEnd = if (header.unknownSize) limit else minOf(limit.toLong(), contentStart.toLong() + header.size).toInt()
            val fullInHead = !header.unknownSize && (contentStart.toLong() + header.size) <= limit.toLong()

            when (header.id) {
                ID_SEEK_HEAD -> {
                    if (fullInHead) {
                        parseSeekHead(head, contentStart, contentEnd, seekOffsets)
                    }
                }
                ID_INFO -> {
                    if (fullInHead) {
                        infoData = parseInfo(head, contentStart, contentEnd)
                    }
                }
                ID_TRACKS -> {
                    if (fullInHead) {
                        tracksData = parseTracks(head, contentStart, contentEnd)
                    }
                }
                ID_CLUSTER -> {
                    // 到达正文 Cluster 后停止继续扫首段，必要时通过 SeekHead 精准跳转
                    break
                }
            }
            if (header.unknownSize || header.size < 0L) break
            val next = contentStart.toLong() + header.size
            if (next <= pos.toLong() || next > limit.toLong()) break
            pos = next.toInt()
        }

        // 2. 若 Tracks 或 Info 位于文件后面（常见于部分混流工具把 Tracks 放在文件尾），按 SeekHead 精准 Range 拉取
        if (tracksData == null) {
            val relPos = seekOffsets[ID_TRACKS]
            if (relPos != null && relPos >= 0L) {
                val absPos = segmentDataStart + relPos
                val section = fetchRange(absPos, MAX_SECTION_RANGE_BYTES)
                val header = readElementHeader(section, 0, section.size)
                if (header != null && header.id == ID_TRACKS) {
                    val end = if (header.unknownSize) section.size else minOf(section.size.toLong(), header.dataOffset.toLong() + header.size).toInt()
                    tracksData = parseTracks(section, header.dataOffset, end)
                }
            }
        }
        if (infoData == null) {
            val relPos = seekOffsets[ID_INFO]
            if (relPos != null && relPos >= 0L) {
                val absPos = segmentDataStart + relPos
                val section = fetchRange(absPos, 64 * 1024)
                val header = readElementHeader(section, 0, section.size)
                if (header != null && header.id == ID_INFO) {
                    val end = if (header.unknownSize) section.size else minOf(section.size.toLong(), header.dataOffset.toLong() + header.size).toInt()
                    infoData = parseInfo(section, header.dataOffset, end)
                }
            }
        }

        val parsedTracks = tracksData.orEmpty()
        if (parsedTracks.isEmpty() && infoData == null) return null

        return buildMediaMeta(
            kind = kind,
            fileName = fileName,
            info = infoData,
            rawTracks = parsedTracks,
        )
    }

    private data class SegmentLocation(val dataOffset: Long)
    private data class ElementHeader(val id: Long, val size: Long, val dataOffset: Int, val unknownSize: Boolean)
    private data class InfoSection(val timestampScaleNs: Long, val durationUnits: Double)
    private data class RawTrack(
        val number: Int,
        val type: Int,
        val codecId: String,
        val codecName: String,
        val name: String,
        val language: String,
        val languageBcp47: String,
        val defaultFlag: Boolean,
        val forcedFlag: Boolean,
        val defaultDurationNs: Long,
        val width: Int,
        val height: Int,
        val channels: Int,
        val sampleRate: Int,
        val transferCharacteristics: Int,
        val primaries: Int,
        val matrixCoefficients: Int,
        val isDolbyVision: Boolean,
    )

    private fun locateSegment(bytes: ByteArray): SegmentLocation? {
        var pos = 0
        val limit = bytes.size
        while (pos < limit) {
            val header = readElementHeader(bytes, pos, limit) ?: return null
            if (header.id == ID_SEGMENT) {
                return SegmentLocation(dataOffset = header.dataOffset.toLong())
            }
            if (header.id == ID_EBML) {
                if (header.unknownSize) return null
                val next = header.dataOffset.toLong() + header.size
                if (next <= pos.toLong() || next > limit.toLong()) return null
                pos = next.toInt()
            } else {
                if (header.unknownSize) return null
                val next = header.dataOffset.toLong() + header.size
                if (next <= pos.toLong() || next > limit.toLong()) return null
                pos = next.toInt()
            }
        }
        return null
    }

    private fun parseSeekHead(bytes: ByteArray, start: Int, end: Int, out: MutableMap<Long, Long>) {
        var pos = start
        while (pos < end) {
            val header = readElementHeader(bytes, pos, end) ?: break
            val contentEnd = if (header.unknownSize) end else minOf(end.toLong(), header.dataOffset.toLong() + header.size).toInt()
            if (header.id == ID_SEEK) {
                var seekId = -1L
                var seekPos = -1L
                var sub = header.dataOffset
                while (sub < contentEnd) {
                    val sh = readElementHeader(bytes, sub, contentEnd) ?: break
                    val subEnd = if (sh.unknownSize) contentEnd else minOf(contentEnd.toLong(), sh.dataOffset.toLong() + sh.size).toInt()
                    when (sh.id) {
                        ID_SEEK_ID -> seekId = readUnsignedInt(bytes, sh.dataOffset, subEnd)
                        ID_SEEK_POSITION -> seekPos = readUnsignedInt(bytes, sh.dataOffset, subEnd)
                    }
                    if (subEnd <= sub) break
                    sub = subEnd
                }
                if (seekId > 0L && seekPos >= 0L && !out.containsKey(seekId)) {
                    out[seekId] = seekPos
                }
            }
            if (contentEnd <= pos) break
            pos = contentEnd
        }
    }

    private fun parseInfo(bytes: ByteArray, start: Int, end: Int): InfoSection {
        var scale = 1_000_000L // Matroska 规范默认 1ms = 1,000,000 ns
        var duration = 0.0
        var pos = start
        while (pos < end) {
            val header = readElementHeader(bytes, pos, end) ?: break
            val contentEnd = if (header.unknownSize) end else minOf(end.toLong(), header.dataOffset.toLong() + header.size).toInt()
            when (header.id) {
                ID_TIMESTAMP_SCALE -> {
                    val parsed = readUnsignedInt(bytes, header.dataOffset, contentEnd)
                    if (parsed > 0L) scale = parsed
                }
                ID_DURATION -> {
                    duration = readFloat(bytes, header.dataOffset, contentEnd)
                }
            }
            if (contentEnd <= pos) break
            pos = contentEnd
        }
        return InfoSection(timestampScaleNs = scale, durationUnits = duration)
    }

    private fun parseTracks(bytes: ByteArray, start: Int, end: Int): List<RawTrack> {
        val result = mutableListOf<RawTrack>()
        var pos = start
        while (pos < end) {
            val header = readElementHeader(bytes, pos, end) ?: break
            val contentEnd = if (header.unknownSize) end else minOf(end.toLong(), header.dataOffset.toLong() + header.size).toInt()
            if (header.id == ID_TRACK_ENTRY) {
                parseTrackEntry(bytes, header.dataOffset, contentEnd, result.size + 1)?.let { result += it }
            }
            if (contentEnd <= pos) break
            pos = contentEnd
        }
        return result
    }

    private fun parseTrackEntry(bytes: ByteArray, start: Int, end: Int, fallbackNumber: Int): RawTrack? {
        var number = fallbackNumber
        var type = 0
        var codecId = ""
        var codecName = ""
        var name = ""
        var language = ""
        var languageBcp47 = ""
        var defaultFlag = true // Matroska 规范：FlagDefault 默认值为 1
        var forcedFlag = false
        var defaultDurationNs = 0L
        var width = 0
        var height = 0
        var channels = 0
        var sampleRate = 0
        var transfer = 0
        var primaries = 0
        var matrix = 0
        var isDolbyVision = false

        var pos = start
        while (pos < end) {
            val header = readElementHeader(bytes, pos, end) ?: break
            val contentEnd = if (header.unknownSize) end else minOf(end.toLong(), header.dataOffset.toLong() + header.size).toInt()
            when (header.id) {
                ID_TRACK_NUMBER -> number = readUnsignedInt(bytes, header.dataOffset, contentEnd).toInt()
                ID_TRACK_TYPE -> type = readUnsignedInt(bytes, header.dataOffset, contentEnd).toInt()
                ID_FLAG_DEFAULT -> defaultFlag = readUnsignedInt(bytes, header.dataOffset, contentEnd) != 0L
                ID_FLAG_FORCED -> forcedFlag = readUnsignedInt(bytes, header.dataOffset, contentEnd) != 0L
                ID_DEFAULT_DURATION -> defaultDurationNs = readUnsignedInt(bytes, header.dataOffset, contentEnd)
                ID_NAME -> name = readUtf8(bytes, header.dataOffset, contentEnd)
                ID_LANGUAGE -> language = readAscii(bytes, header.dataOffset, contentEnd)
                ID_LANGUAGE_BCP47 -> languageBcp47 = readAscii(bytes, header.dataOffset, contentEnd)
                ID_CODEC_ID -> codecId = readAscii(bytes, header.dataOffset, contentEnd)
                ID_CODEC_NAME -> codecName = readUtf8(bytes, header.dataOffset, contentEnd)
                ID_BLOCK_ADDITION_MAPPING -> {
                    var sub = header.dataOffset
                    while (sub < contentEnd) {
                        val sh = readElementHeader(bytes, sub, contentEnd) ?: break
                        val subEnd = if (sh.unknownSize) contentEnd else minOf(contentEnd.toLong(), sh.dataOffset.toLong() + sh.size).toInt()
                        if (sh.id == ID_BLOCK_ADD_ID_TYPE) {
                            val addType = readUnsignedInt(bytes, sh.dataOffset, subEnd)
                            // 'dvcC' = 0x64766343, 'dvvC' = 0x64767643
                            if (addType == 0x64766343L || addType == 0x64767643L) isDolbyVision = true
                        }
                        if (subEnd <= sub) break
                        sub = subEnd
                    }
                }
                ID_VIDEO -> {
                    var sub = header.dataOffset
                    while (sub < contentEnd) {
                        val sh = readElementHeader(bytes, sub, contentEnd) ?: break
                        val subEnd = if (sh.unknownSize) contentEnd else minOf(contentEnd.toLong(), sh.dataOffset.toLong() + sh.size).toInt()
                        when (sh.id) {
                            ID_PIXEL_WIDTH -> width = readUnsignedInt(bytes, sh.dataOffset, subEnd).toInt()
                            ID_PIXEL_HEIGHT -> height = readUnsignedInt(bytes, sh.dataOffset, subEnd).toInt()
                            ID_COLOUR -> {
                                var cPos = sh.dataOffset
                                while (cPos < subEnd) {
                                    val ch = readElementHeader(bytes, cPos, subEnd) ?: break
                                    val cEnd = if (ch.unknownSize) subEnd else minOf(subEnd.toLong(), ch.dataOffset.toLong() + ch.size).toInt()
                                    when (ch.id) {
                                        ID_MATRIX_COEFFICIENTS -> matrix = readUnsignedInt(bytes, ch.dataOffset, cEnd).toInt()
                                        ID_TRANSFER_CHARACTERISTICS -> transfer = readUnsignedInt(bytes, ch.dataOffset, cEnd).toInt()
                                        ID_PRIMARIES -> primaries = readUnsignedInt(bytes, ch.dataOffset, cEnd).toInt()
                                    }
                                    if (cEnd <= cPos) break
                                    cPos = cEnd
                                }
                            }
                        }
                        if (subEnd <= sub) break
                        sub = subEnd
                    }
                }
                ID_AUDIO -> {
                    var sub = header.dataOffset
                    while (sub < contentEnd) {
                        val sh = readElementHeader(bytes, sub, contentEnd) ?: break
                        val subEnd = if (sh.unknownSize) contentEnd else minOf(contentEnd.toLong(), sh.dataOffset.toLong() + sh.size).toInt()
                        when (sh.id) {
                            ID_SAMPLING_FREQUENCY -> sampleRate = readFloat(bytes, sh.dataOffset, subEnd).toInt()
                            ID_CHANNELS -> channels = readUnsignedInt(bytes, sh.dataOffset, subEnd).toInt()
                        }
                        if (subEnd <= sub) break
                        sub = subEnd
                    }
                }
            }
            if (contentEnd <= pos) break
            pos = contentEnd
        }

        if (type == 0) return null
        return RawTrack(
            number = number,
            type = type,
            codecId = codecId,
            codecName = codecName,
            name = name,
            language = language,
            languageBcp47 = languageBcp47,
            defaultFlag = defaultFlag,
            forcedFlag = forcedFlag,
            defaultDurationNs = defaultDurationNs,
            width = width,
            height = height,
            channels = channels,
            sampleRate = sampleRate,
            transferCharacteristics = transfer,
            primaries = primaries,
            matrixCoefficients = matrix,
            isDolbyVision = isDolbyVision,
        )
    }

    private fun buildMediaMeta(
        kind: MediaMeta.Kind,
        fileName: String,
        info: InfoSection?,
        rawTracks: List<RawTrack>,
    ): MediaMeta {
        val durationMs = if (info != null && info.durationUnits > 0.0 && info.timestampScaleNs > 0L) {
            ((info.durationUnits * info.timestampScaleNs) / 1_000_000.0).toLong().coerceAtLeast(0L)
        } else 0L

        var width = 0
        var height = 0
        var videoCodec = ""
        var frameRate = 0f
        var hdr = ""
        var colorInfo = ""

        var audioCodec = ""
        var sampleRate = 0
        var channels = 0
        var audioCount = 0
        var subtitleCount = 0
        val tracks = mutableListOf<MediaTrack>()

        for ((idx, raw) in rawTracks.withIndex()) {
            when (raw.type) {
                1 -> { // Video
                    if (width == 0) {
                        width = raw.width
                        height = raw.height
                        videoCodec = mapVideoCodec(raw.codecId)
                        if (raw.defaultDurationNs > 0L) {
                            frameRate = (1_000_000_000.0 / raw.defaultDurationNs.toDouble()).toFloat()
                        }
                        hdr = mapHdr(raw.isDolbyVision, raw.transferCharacteristics, fileName)
                        colorInfo = mapColorInfo(raw.primaries, raw.matrixCoefficients, raw.transferCharacteristics)
                    }
                }
                2 -> { // Audio
                    audioCount += 1
                    val codec = mapAudioCodec(raw.codecId, raw.codecName, raw.name)
                    val langRaw = raw.languageBcp47.ifBlank { raw.language }
                    tracks += MediaTrack(
                        index = idx,
                        subtitle = false,
                        language = MediaTrack.language(langRaw),
                        title = raw.name,
                        codec = codec,
                        channels = raw.channels,
                        sampleRate = raw.sampleRate,
                        bitrate = 0,
                        default = raw.defaultFlag,
                        forced = raw.forcedFlag,
                    )
                    if (audioCodec.isEmpty()) {
                        audioCodec = codec
                        sampleRate = raw.sampleRate
                        channels = raw.channels
                    }
                }
                17 -> { // Subtitle
                    subtitleCount += 1
                    val codec = mapSubtitleCodec(raw.codecId)
                    val langRaw = raw.languageBcp47.ifBlank { raw.language }
                    tracks += MediaTrack(
                        index = idx,
                        subtitle = true,
                        language = MediaTrack.language(langRaw),
                        title = raw.name,
                        codec = codec,
                        channels = 0,
                        sampleRate = 0,
                        bitrate = 0,
                        default = raw.defaultFlag,
                        forced = raw.forcedFlag,
                    )
                }
            }
        }

        val channelLabel = when (channels) {
            1 -> "1.0"
            2 -> "2.0"
            4 -> "4.0"
            6 -> "5.1"
            8 -> "7.1"
            else -> ""
        }
        val formattedAudioCodec = if (audioCodec.isNotEmpty() && channelLabel.isNotEmpty()) {
            "$audioCodec $channelLabel"
        } else {
            audioCodec
        }

        val ext = fileName.substringAfterLast('.', "").uppercase(Locale.ROOT)
        return MediaMeta(
            kind = kind,
            durationMs = durationMs,
            width = width,
            height = height,
            videoCodec = videoCodec,
            audioCodec = formattedAudioCodec,
            frameRate = frameRate,
            sampleRate = sampleRate,
            channels = channels,
            audioTracks = audioCount,
            subtitleTracks = subtitleCount,
            container = ext.ifEmpty { "MKV" },
            hdr = hdr,
            colorInfo = colorInfo,
            tracks = tracks,
        )
    }

    private fun mapVideoCodec(codecId: String): String {
        val upper = codecId.uppercase(Locale.US)
        return when {
            upper.contains("HEVC") || upper.contains("H265") -> "HEVC"
            upper.contains("AVC") || upper.contains("H264") -> "AVC"
            upper.contains("AV1") -> "AV1"
            upper.contains("VP9") -> "VP9"
            upper.contains("VP8") -> "VP8"
            upper.contains("MPEG2") -> "MPEG-2"
            upper.contains("MPEG4") -> "MPEG4"
            upper.contains("VVC") -> "VVC"
            else -> codecId.removePrefix("V_").substringBefore('/')
        }
    }

    private fun mapAudioCodec(codecId: String, codecName: String, trackName: String): String {
        val upper = codecId.uppercase(Locale.US)
        val extra = "$codecName $trackName".uppercase(Locale.US)
        return when {
            upper.contains("TRUEHD") -> if ("ATMOS" in extra) "TrueHD Atmos" else "TrueHD"
            upper.contains("MLP") -> "MLP"
            upper.contains("DTS/EXPRESS") -> "DTS Express"
            upper.contains("DTS/LOSSLESS") -> "DTS-HD MA"
            upper.contains("DTS") -> when {
                "DTS-HD MA" in extra || "DTS-HD.MA" in extra -> "DTS-HD MA"
                "DTS-HD" in extra || "DTSHD" in extra -> "DTS-HD"
                "DTS:X" in extra || "DTSX" in extra -> "DTS:X"
                else -> "DTS"
            }
            upper.contains("EAC3") -> if ("ATMOS" in extra) "E-AC-3 Atmos" else "E-AC-3"
            upper.contains("AC3") -> "AC-3"
            upper.contains("AAC") -> "AAC"
            upper.contains("FLAC") -> "FLAC"
            upper.contains("OPUS") -> "Opus"
            upper.contains("VORBIS") -> "Vorbis"
            upper.contains("PCM") -> "PCM"
            upper.contains("MPEG/L3") -> "MP3"
            upper.contains("MPEG/L2") -> "MP2"
            else -> codecId.removePrefix("A_").substringBefore('/')
        }
    }

    private fun mapSubtitleCodec(codecId: String): String {
        val upper = codecId.uppercase(Locale.US)
        return when {
            upper == "S_TEXT/ASS" -> "ASS"
            upper == "S_TEXT/SSA" -> "SSA"
            upper == "S_TEXT/UTF8" || upper == "S_TEXT/ASCII" -> "SRT"
            upper == "S_TEXT/WEBVTT" -> "WebVTT"
            upper == "S_HDMV/PGS" -> "PGS"
            upper == "S_HDMV/TEXTST" -> "TextST"
            upper == "S_VOBSUB" -> "VobSub"
            upper == "S_DVBSUB" -> "DVB"
            else -> codecId.removePrefix("S_").substringAfter('/', codecId.removePrefix("S_"))
        }
    }

    private fun mapHdr(isDolbyVision: Boolean, transfer: Int, fileName: String): String {
        if (isDolbyVision) return "杜比视界"
        return when (transfer) {
            16 -> "HDR10" // SMPTE ST 2084 (PQ)
            18 -> "HLG"   // ARIB STD-B67
            1, 6, 14, 15 -> "SDR"
            else -> {
                val upper = fileName.uppercase(Locale.US)
                when {
                    Regex("(?<![A-Z0-9])(DOVI|DV|DOLBY\\.?VISION)(?![A-Z0-9])").containsMatchIn(upper) -> "杜比视界"
                    Regex("(?<![A-Z0-9])HDR10\\+?(?![A-Z0-9])").containsMatchIn(upper) -> "HDR10"
                    else -> ""
                }
            }
        }
    }

    private fun mapColorInfo(primaries: Int, matrix: Int, transfer: Int): String {
        val std = when {
            primaries == 9 || matrix == 9 -> "BT.2020"
            primaries == 1 || matrix == 1 -> "BT.709"
            primaries == 5 || matrix == 5 -> "BT.601 PAL"
            primaries == 6 || matrix == 6 -> "BT.601 NTSC"
            else -> ""
        }
        val tr = when (transfer) {
            16 -> "PQ"
            18 -> "HLG"
            1, 6, 14, 15 -> "SDR"
            else -> ""
        }
        return listOf(std, tr).filter { it.isNotEmpty() }.distinct().joinToString(" · ")
    }

    private fun readElementHeader(bytes: ByteArray, offset: Int, limit: Int): ElementHeader? {
        if (offset >= limit) return null
        val idRes = readVint(bytes, offset, limit, maskMarker = false, maxLen = 4) ?: return null
        val sizeRes = readVint(bytes, idRes.nextOffset, limit, maskMarker = true, maxLen = 8) ?: return null
        val allOnes = (1L shl (7 * sizeRes.length)) - 1L
        val unknown = sizeRes.value == allOnes
        return ElementHeader(
            id = idRes.value,
            size = if (unknown) -1L else sizeRes.value,
            dataOffset = sizeRes.nextOffset,
            unknownSize = unknown,
        )
    }

    private data class VintResult(val value: Long, val length: Int, val nextOffset: Int)

    private fun readVint(bytes: ByteArray, offset: Int, limit: Int, maskMarker: Boolean, maxLen: Int): VintResult? {
        if (offset >= limit) return null
        val first = bytes[offset].toInt() and 0xFF
        if (first == 0) return null
        var length = 1
        var mask = 0x80
        while (length <= maxLen && (first and mask) == 0) {
            mask = mask ushr 1
            length += 1
        }
        if (length > maxLen || offset + length > limit) return null
        var value = (if (maskMarker) (first and (mask - 1)) else first).toLong()
        for (i in 1 until length) {
            value = (value shl 8) or (bytes[offset + i].toInt() and 0xFF).toLong()
        }
        return VintResult(value = value, length = length, nextOffset = offset + length)
    }

    private fun readUnsignedInt(bytes: ByteArray, start: Int, end: Int): Long {
        val len = (end - start).coerceIn(0, 8)
        var v = 0L
        for (i in 0 until len) {
            v = (v shl 8) or (bytes[start + i].toInt() and 0xFF).toLong()
        }
        return v
    }

    private fun readFloat(bytes: ByteArray, start: Int, end: Int): Double {
        val len = end - start
        return when (len) {
            4 -> ByteBuffer.wrap(bytes, start, 4).order(ByteOrder.BIG_ENDIAN).float.toDouble()
            8 -> ByteBuffer.wrap(bytes, start, 8).order(ByteOrder.BIG_ENDIAN).double
            else -> 0.0
        }
    }

    private fun readUtf8(bytes: ByteArray, start: Int, end: Int): String {
        if (end <= start) return ""
        return String(bytes, start, end - start, Charsets.UTF_8).trimEnd('\u0000').trim()
    }

    private fun readAscii(bytes: ByteArray, start: Int, end: Int): String {
        if (end <= start) return ""
        return String(bytes, start, end - start, Charsets.US_ASCII).trimEnd('\u0000').trim()
    }
}
