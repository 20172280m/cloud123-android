package com.cloud123.app.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 文本分享链接先暂存，主界面就绪后交给现有分享页处理。 */
object SharedLinkInbox {
    var version by mutableIntStateOf(0)
        private set

    private var pending by mutableStateOf<String?>(null)

    fun offer(link: String) {
        if (link.isBlank()) return
        pending = link
        version++
    }

    fun consume(): String? = pending.also { pending = null }
}