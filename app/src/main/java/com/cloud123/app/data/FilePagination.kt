package com.cloud123.app.data

import com.cloud123.app.model.FilePage
import com.cloud123.app.model.PanFile

/** 分页只能追加新的ID并前进页号；错误时保留已显示内容，不把重复页追加进列表。 */
internal object FilePagination {
    fun append(existing: List<PanFile>, incoming: FilePage, requestedPage: Int): List<PanFile> {
        require(requestedPage in 1..1000 && (!incoming.hasMore || incoming.nextPage > requestedPage)) { "目录分页未前进，请刷新" }
        require(!incoming.hasMore || incoming.files.isNotEmpty() || incoming.filteredWindowEmpty) { "目录分页为空但仍有后续" }
        val ids = existing.map { it.id }.toMutableSet()
        require(incoming.files.all { it.id.isNotBlank() && ids.add(it.id) }) { "目录分页出现重复项目，请刷新，未重复追加" }
        require(existing.size.toLong() + incoming.files.size <= 20_000) { "列表超过20000项，请缩小范围" }
        return existing + incoming.files
    }
}
