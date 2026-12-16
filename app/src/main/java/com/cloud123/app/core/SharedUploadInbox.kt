package com.cloud123.app.core

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 别的应用通过分享（ACTION_SEND/SEND_MULTIPLE）或打开方式（ACTION_VIEW）
 * 选 123云盘时，文件先放这里；登录后的主界面消费并快捷上传到根目录。
 */
object SharedUploadInbox {
    var version by mutableIntStateOf(0)
        private set

    private val pending = mutableListOf<Uri>()

    fun offer(uris: List<Uri>) {
        val fresh = uris.filter { it.toString().isNotBlank() }
        if (fresh.isEmpty()) return
        pending += fresh
        version++
    }

    fun take(): List<Uri> {
        val result = pending.toList()
        pending.clear()
        return result
    }
}
