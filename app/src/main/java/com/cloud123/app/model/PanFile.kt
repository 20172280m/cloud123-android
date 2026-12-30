package com.cloud123.app.model

/** 文件领域模型，字段与鸿蒙端 model/PanFile.ets 对齐。 */
data class PanFile(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long,
    val downloadSize: Long,
    val modifiedAt: Long,
    val createdAt: Long,
    val isSystem: Boolean,
    val parentId: String,
    val etag: String,
    val s3KeyFlag: String,
    val downloadUrl: String,
    val thumbnail: String,
    val directLink: Int,
    val liveSize: Long,
    val liveLink: String,
    /** 回收站条目的删除时间（普通列表为 0）。 */
    val trashedAt: Long = 0,
    /** 文件夹递归大小；未统计完成时为 null，列表显示「—」。 */
    val folderSize: Long? = null,
    val folderFileCount: Long? = null,
    val folderDirCount: Long? = null,
    /** 显式回收站标记，不能只依赖删除时间。 */
    val trashed: Boolean = false,
    val cloudPinned: Boolean = false,
    val cloudStarred: Boolean = false,
)

data class FilePage(
    val files: List<PanFile>,
    val hasMore: Boolean,
    val nextPage: Int,
    // 上游没有对应的类型索引，本次读取的几页暂时没有匹配项，允许从下一页继续。
    val filteredWindowEmpty: Boolean = false,
)

/** 服务端排序维度；orderByOf 映射到 file/list/new 的 orderBy。 */
enum class SortKey(val label: String, val orderBy: String) {
    MODIFIED("修改时间", "update_time"),
    CREATED("创建时间", "create_time"),
    NAME("名称", "file_name"),
    SIZE("大小", "size"),
}

/** 类型筛选，数值与网页端 fileTypes[] 一致。 */
enum class FileTypeFilter(val value: Int, val label: String) {
    IMAGE(1, "图片"),
    VIDEO(2, "视频"),
    AUDIO(3, "音频"),
    DOCUMENT(4, "文档"),
    FOLDER(5, "文件夹"),
    ARCHIVE(6, "压缩包"),
    OTHER(7, "其他"),
    APPLICATION(8, "程序"),
    DISC(9, "光盘"),
    TORRENT(10, "种子"),
    SUBTITLE(11, "字幕"),
    GAME(12, "游戏"),
    DESIGN(13, "设计"),
    SYSTEM(14, "系统"),
    CODE(15, "代码"),
    BOOK(16, "书籍"),
    STARRED(17, "星标文件"),
}

/** 面包屑层级。根目录固定 id=0。 */
data class Crumb(val id: String, val name: String)

fun rootCrumb(): Crumb = Crumb("0", "根目录")

/** 跨目录直达导航目标（用于查重/搜索/详情页点击位置直达目标目录并恢复完整面包屑）。 */
data class FolderNavigationTarget(
    val folderId: String,
    val folderName: String = "",
    val crumbs: List<Crumb> = emptyList(),
)

private val SYSTEM_FOLDER_NAMES = listOf("保险箱", "我的123备份")

fun isSystemFolder(name: String): Boolean = SYSTEM_FOLDER_NAMES.contains(name)
