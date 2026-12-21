package com.cloud123.app.data

import android.content.Context
import android.net.Uri
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * AI 字幕翻译的本地磁盘 + 内存缓存，以及外挂/本地字幕正文读取（自动兼容 UTF-8 与 GB18030/GBK）。
 */
object AiSubtitleCache {
    private const val DIR_NAME = "ai_subtitles"
    private const val MAX_SUBTITLE_BYTES = 4 * 1024 * 1024

    private fun cacheFile(
        context: Context,
        fileIdentity: String,
        trackKey: String,
        options: AiTranslationOptions,
        model: String,
    ): File {
        val dir = File(context.applicationContext.cacheDir, DIR_NAME).apply { mkdirs() }
        val rawKey = listOf(
            fileIdentity,
            trackKey,
            options.targetLang.key,
            options.removeFillers,
            options.removeSdh,
            model.trim(),
        ).joinToString("|")
        val hash = sha256Hex(rawKey).take(32)
        return File(dir, "$hash.json")
    }

    suspend fun loadMap(
        context: Context,
        fileIdentity: String,
        trackKey: String,
        options: AiTranslationOptions,
        model: String,
    ): ConcurrentHashMap<String, String> = withContext(Dispatchers.IO) {
        val map = ConcurrentHashMap<String, String>()
        val file = cacheFile(context, fileIdentity, trackKey, options, model)
        if (!file.exists()) return@withContext map
        runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = obj.optString(k)
            }
        }
        map
    }

    suspend fun saveMap(
        context: Context,
        fileIdentity: String,
        trackKey: String,
        options: AiTranslationOptions,
        model: String,
        map: Map<String, String>,
    ) = withContext(Dispatchers.IO) {
        if (map.isEmpty()) return@withContext
        val file = cacheFile(context, fileIdentity, trackKey, options, model)
        runCatching {
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                val replaced = file.delete() && tmp.renameTo(file)
                if (!replaced) {
                    tmp.delete()
                    error("写入 AI 字幕缓存失败")
                }
            }
        }
    }

    suspend fun loadSubtitleText(context: Context, urlOrUri: String): String = withContext(Dispatchers.IO) {
        val trimmed = urlOrUri.trim()
        if (trimmed.isEmpty()) return@withContext ""
        val bytes = if (trimmed.startsWith("content://") || trimmed.startsWith("file://")) {
            val uri = Uri.parse(trimmed)
            context.contentResolver.openInputStream(uri)?.use { input ->
                readBoundedStream(input)
            } ?: ByteArray(0)
        } else {
            val req = Request.Builder().url(trimmed).build()
            CancellableHttp.use(AppGraph.http.newCall(req)) { res, _ ->
                if (!res.isSuccessful) error("下载字幕失败（HTTP ${res.code}）")
                val body = res.body ?: return@use ByteArray(0)
                body.byteStream().use { readBoundedStream(it) }
            }
        }
        decodeTextWithFallback(bytes)
    }

    private fun readBoundedStream(input: InputStream, maxBytes: Int = MAX_SUBTITLE_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            if (out.size() + read > maxBytes) error("字幕文件超过 4MB 上限")
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    internal fun decodeTextWithFallback(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrElse {
            runCatching {
                Charset.forName("GB18030").decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrElse { String(bytes, Charsets.UTF_8) }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val hex = (byte.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }
}
