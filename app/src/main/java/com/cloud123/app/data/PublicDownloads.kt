package com.cloud123.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.util.Locale

/**
 * 默认保存到公共 Download/123云盘（与官方一致），无需选目录。
 * 给了所有文件访问权限（MANAGE_EXTERNAL_STORAGE）后直接读写该目录，不走目录授权；
 * 未给时 Android 10+ 回退 MediaStore.Downloads，旧系统写公共 Download 目录。
 */
internal object PublicDownloads {
    const val RELATIVE_DIR = "Download/123云盘"
    const val DESTINATION = "mediastore:$RELATIVE_DIR"

    /** 是否已给所有文件访问权限（Android 11+）；旧系统看存储权限由系统弹窗处理。 */
    /** Android 11 以下没有该权限概念，视为无需弹授权（默认下载走 MediaStore/旧存储权限）。 */
    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    fun hasDirectFilesystemAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    private fun useDirectFile(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager())

    fun mimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun relativePath(subDirs: List<String>): String =
        (listOf(RELATIVE_DIR) + subDirs).joinToString("/")

    /** 在 Download/123云盘[/subDirs] 新建一个待写入条目（IS_PENDING），返回 uri 与实际文件名（系统可能自动改名防重）。 */
    fun createPending(context: Context, subDirs: List<String>, displayName: String): Pair<Uri, String> {
        if (!useDirectFile()) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType(displayName))
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath(subDirs))
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("无法在 $RELATIVE_DIR 创建文件")
            val actual = queryDisplayName(context, uri) ?: displayName
            return uri to actual
        }
        val dir = publicDir(subDirs)
        val name = DownloadProtocol.availableName(displayName, dir.list()?.toSet().orEmpty())
        val file = File(dir, name)
        check(file.createNewFile()) { "无法在 $RELATIVE_DIR 创建文件" }
        return Uri.fromFile(file) to name
    }

    fun writePending(context: Context, uri: Uri, source: File, checkActive: () -> Unit) {
        val out = if (uri.scheme == "file") {
            java.io.FileOutputStream(File(uri.path!!))
        } else {
            context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入 $RELATIVE_DIR")
        }
        out.use { output ->
            source.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
                output.flush()
            }
        }
    }

    /** 写入完成，取消 pending 让文件管理器可见。 */
    fun publish(context: Context, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            context.contentResolver.update(uri, values, null, null)
        }
    }

    fun delete(context: Context, uri: Uri) {
        runCatching {
            if (uri.scheme == "file") File(uri.path!!).delete()
            else context.contentResolver.delete(uri, null, null)
        }
    }

    /** 一步导出（更新包等）：新建、写入、发布，失败清理。 */
    fun export(context: Context, source: File, displayName: String): Uri {
        val (uri, _) = createPending(context, emptyList(), displayName)
        try {
            writePending(context, uri, source) {}
            publish(context, uri)
            return uri
        } catch (error: Exception) {
            delete(context, uri)
            throw error
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun publicDir(subDirs: List<String>): File {
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(base, (listOf("123云盘") + subDirs).joinToString(File.separator))
        check(dir.isDirectory || dir.mkdirs()) { "无法创建 $RELATIVE_DIR，请授予存储权限后重试" }
        return dir
    }
}
