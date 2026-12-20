package com.cloud123.app.data

import android.content.Context
import android.net.Uri
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CachedOnlineSubtitle(
    val id: String,
    val name: String,
    val format: String,
    val sourceLabel: String,
    val language: String,
    val filePath: String,
    val savedAt: Long,
) {
    fun toPanFile(): PanFile = PanFile(
        id = id,
        name = name,
        isFolder = false,
        size = File(filePath).length().coerceAtLeast(0L),
        downloadSize = 0L,
        modifiedAt = savedAt,
        createdAt = savedAt,
        isSystem = false,
        parentId = "",
        etag = "",
        s3KeyFlag = "",
        downloadUrl = Uri.fromFile(File(filePath)).toString(),
        thumbnail = "",
        directLink = 0,
        liveSize = 0L,
        liveLink = "",
    )
}

/**
 * 在线字幕本机缓存：按视频标识（etag / fileId）隔离存储在 cacheDir/online_subtitles/<hash>/。
 * 下次播放同一视频时自动恢复挂载，不改动网盘目录。
 */
object OnlineSubtitleCache {
    private const val DIR_NAME = "online_subtitles"
    private const val INDEX_FILE = "index.json"

    private fun videoDir(context: Context, fileKey: String): File {
        val root = File(context.applicationContext.cacheDir, DIR_NAME)
        val hash = sha256Hex(fileKey.ifBlank { "default" }).take(24)
        return File(root, hash).apply { mkdirs() }
    }

    suspend fun loadForVideo(context: Context, fileKey: String): List<CachedOnlineSubtitle> = withContext(Dispatchers.IO) {
        val dir = videoDir(context, fileKey)
        val index = File(dir, INDEX_FILE)
        if (!index.exists()) return@withContext emptyList()
        runCatching {
            val arr = JSONArray(index.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("filePath").trim()
                    if (path.isEmpty() || !isInsideDir(dir, File(path))) continue
                    val file = File(path)
                    if (!file.isFile || file.length() <= 0L) continue
                    add(
                        CachedOnlineSubtitle(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            format = obj.optString("format"),
                            sourceLabel = obj.optString("sourceLabel"),
                            language = obj.optString("language"),
                            filePath = path,
                            savedAt = obj.optLong("savedAt"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun save(
        context: Context,
        fileKey: String,
        displayName: String,
        format: String,
        sourceLabel: String,
        language: String,
        utf8Bytes: ByteArray,
    ): CachedOnlineSubtitle = withContext(Dispatchers.IO) {
        val dir = videoDir(context, fileKey)
        val cleanFormat = OnlineSubtitleService.normalizeFormat(format) ?: "srt"
        val safeBase = sanitizeFileName(displayName.substringBeforeLast('.', displayName)).take(60).ifBlank { "subtitle" }
        val keyHash = sha256Hex("$sourceLabel|$displayName|$cleanFormat").take(8)
        val fileName = "${safeBase}_$keyHash.$cleanFormat"
        val target = File(dir, fileName)
        if (!isInsideDir(dir, target)) error("非法的缓存文件名")
        val tmp = File(dir, "$fileName.tmp")
        tmp.writeBytes(utf8Bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(utf8Bytes)
            tmp.delete()
        }

        val entryId = "online-$keyHash"
        val savedName = if (displayName.endsWith(".$cleanFormat", ignoreCase = true)) {
            displayName
        } else {
            "$displayName.$cleanFormat"
        }
        val entry = CachedOnlineSubtitle(
            id = entryId,
            name = savedName,
            format = cleanFormat,
            sourceLabel = sourceLabel,
            language = language,
            filePath = target.absolutePath,
            savedAt = System.currentTimeMillis(),
        )
        val existing = loadForVideo(context, fileKey).filterNot { it.id == entryId }
        val updated = existing + entry
        writeIndex(dir, updated)
        entry
    }

    private fun writeIndex(dir: File, items: List<CachedOnlineSubtitle>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("format", item.format)
                    .put("sourceLabel", item.sourceLabel)
                    .put("language", item.language)
                    .put("filePath", item.filePath)
                    .put("savedAt", item.savedAt),
            )
        }
        val index = File(dir, INDEX_FILE)
        val tmp = File(dir, "$INDEX_FILE.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(index)) {
            index.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5._-]+"), "_")
            .trim('_', '.', ' ')

    private fun isInsideDir(dir: File, file: File): Boolean = runCatching {
        val dirPath = dir.canonicalPath + File.separator
        file.canonicalPath.startsWith(dirPath)
    }.getOrDefault(false)

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
