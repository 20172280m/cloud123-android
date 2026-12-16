package com.cloud123.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 不使用会吞查询异常并返回空数组的 DocumentFile.listFiles/findFile 判断写入冲突。 */
internal object SafDocuments {
    data class Child(val uri: Uri, val name: String, val directory: Boolean)
    suspend fun children(context: Context, parent: Uri, checkActive: () -> Unit = {}): List<Child> = coroutineScope {
        val signal = android.os.CancellationSignal()
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { signal.cancel() }
        }
        try {
            val id = DocumentsContract.getDocumentId(parent)
            val query = DocumentsContract.buildChildDocumentsUriUsingTree(parent, id)
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
            val rows = mutableListOf<Child>()
            val ids = mutableSetOf<String>()
            checkActive()
            val cursor = context.contentResolver.query(query, columns, null, null, null, signal) ?: error("保存目录查询失败，未创建或覆盖文件")
            cursor.use {
                val idColumn = it.getColumnIndexOrThrow(columns[0])
                val nameColumn = it.getColumnIndexOrThrow(columns[1])
                val typeColumn = it.getColumnIndexOrThrow(columns[2])
                while (it.moveToNext()) {
                    checkActive()
                    require(rows.size < 20_000) { "保存目录超过20000项，请选择较小的子目录" }
                    val childId = it.getString(idColumn)
                    val name = it.getString(nameColumn)
                    val type = it.getString(typeColumn)
                    require(!childId.isNullOrBlank() && name != null && type != null && ids.add(childId)) { "保存目录返回无效或重复项目" }
                    rows += Child(DocumentsContract.buildDocumentUriUsingTree(parent, childId), name, type == DocumentsContract.Document.MIME_TYPE_DIR)
                }
                require(!it.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false)) { "保存目录仍在加载，请稍后重试" }
                require(it.extras.getString(DocumentsContract.EXTRA_ERROR).isNullOrBlank()) { "保存目录查询失败，未创建或覆盖文件" }
            }
            rows
        } finally { watcher.cancel() }
    }
    fun create(context: Context, parent: Uri, name: String, directory: Boolean): Uri =
        DocumentsContract.createDocument(context.contentResolver, parent,
            if (directory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream", name)
            ?: error("无法创建下载${if (directory) "目录" else "文件"}")
}
