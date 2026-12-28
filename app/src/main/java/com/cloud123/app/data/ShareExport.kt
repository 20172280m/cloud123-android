package com.cloud123.app.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import java.io.File

/**
 * 分享 CSV 落盘：Android 10+ 直接写系统「下载」目录（MediaStore，免权限）；
 * 旧系统回退到应用外部目录，返回给 UI 的路径用于提示。
 */
object ShareExport {
    const val FILE_NAME = "123pan_my_shares.csv"
    const val GUANGYA_FILE_NAME = "guangya_my_shares.csv"
    const val PAN115_FILE_NAME = "pan115_my_shares.csv"
    const val BAIDU_FILE_NAME = "baidu_my_shares.csv"
    const val PIKPAK_FILE_NAME = "pikpak_my_shares.csv"
    const val QUARK_FILE_NAME = "quark_my_shares.csv"

    fun fileNameFor(provider: CloudProvider): String = when (provider) {
        CloudProvider.CLOUD123 -> FILE_NAME
        CloudProvider.GUANGYA -> GUANGYA_FILE_NAME
        CloudProvider.PAN115 -> PAN115_FILE_NAME
        CloudProvider.BAIDU -> BAIDU_FILE_NAME
        CloudProvider.PIKPAK -> PIKPAK_FILE_NAME
        CloudProvider.QUARK -> QUARK_FILE_NAME
    }

    fun writeToDownloads(
        context: Context,
        content: String,
        fileName: String = fileNameFor(AppGraph.provider.current),
    ): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法创建下载文件")
            resolver.openOutputStream(uri)?.use { output -> output.write(bytes) }
                ?: throw IllegalStateException("无法写入下载文件")
            return "下载/$fileName"
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file.absolutePath
    }
}
