package com.cloud123.app.model

import com.cloud123.app.core.CloudProvider

data class ProviderFilterOption(
    val filter: FileTypeFilter,
    val label: String,
)

/**
 * 各网盘服务端真实支持的文件类型筛选能力（单一数据源，供存储主页、全部文件筛选菜单、搜索页与 ViewModel 共用）：
 * - 123云盘：服务端 `fileTypes[]` 15 类；
 * - 115网盘：服务端 8 类（外加文件页「星标文件」视角）；
 * - 百度网盘：服务端 `categorylist` 7 类（图片/视频/音频/文档/应用/种子/其他）；
 * - 光鸭云盘：服务端 `fileTypes` 4 类（图片/视频/音频/文档）；
 * - 夸克网盘 / PikPak：服务端无全盘文件类型筛选接口，返回空列表。
 */
object ProviderFileFilters {
    private val CLOUD123_CATEGORIES = listOf(
        ProviderFilterOption(FileTypeFilter.FOLDER, "文件夹"),
        ProviderFilterOption(FileTypeFilter.DOCUMENT, "文档"),
        ProviderFilterOption(FileTypeFilter.IMAGE, "图片"),
        ProviderFilterOption(FileTypeFilter.VIDEO, "视频"),
        ProviderFilterOption(FileTypeFilter.AUDIO, "音频"),
        ProviderFilterOption(FileTypeFilter.APPLICATION, "程序"),
        ProviderFilterOption(FileTypeFilter.ARCHIVE, "压缩包"),
        ProviderFilterOption(FileTypeFilter.DISC, "光盘"),
        ProviderFilterOption(FileTypeFilter.TORRENT, "种子"),
        ProviderFilterOption(FileTypeFilter.SUBTITLE, "字幕"),
        ProviderFilterOption(FileTypeFilter.GAME, "游戏"),
        ProviderFilterOption(FileTypeFilter.DESIGN, "设计"),
        ProviderFilterOption(FileTypeFilter.SYSTEM, "系统"),
        ProviderFilterOption(FileTypeFilter.CODE, "代码"),
        ProviderFilterOption(FileTypeFilter.OTHER, "其他"),
    )

    // 123 首页卡片直接露出最高频 7 类，其余 8 类收进「更多」面板，与 115 的两行卡片节奏一致。
    private val CLOUD123_HOME_PRIMARY = listOf(
        FileTypeFilter.IMAGE,
        FileTypeFilter.VIDEO,
        FileTypeFilter.AUDIO,
        FileTypeFilter.DOCUMENT,
        FileTypeFilter.FOLDER,
        FileTypeFilter.ARCHIVE,
        FileTypeFilter.TORRENT,
    )

    private val PAN115_CATEGORIES = listOf(
        ProviderFilterOption(FileTypeFilter.AUDIO, "音频"),
        ProviderFilterOption(FileTypeFilter.BOOK, "书籍"),
        ProviderFilterOption(FileTypeFilter.DOCUMENT, "文档"),
        ProviderFilterOption(FileTypeFilter.IMAGE, "图片"),
        ProviderFilterOption(FileTypeFilter.VIDEO, "视频"),
        ProviderFilterOption(FileTypeFilter.APPLICATION, "软件"),
        ProviderFilterOption(FileTypeFilter.ARCHIVE, "压缩包"),
        ProviderFilterOption(FileTypeFilter.OTHER, "其他"),
    )

    private val BAIDU_CATEGORIES = listOf(
        ProviderFilterOption(FileTypeFilter.IMAGE, "图片"),
        ProviderFilterOption(FileTypeFilter.VIDEO, "视频"),
        ProviderFilterOption(FileTypeFilter.AUDIO, "音频"),
        ProviderFilterOption(FileTypeFilter.DOCUMENT, "文档"),
        ProviderFilterOption(FileTypeFilter.APPLICATION, "应用"),
        ProviderFilterOption(FileTypeFilter.TORRENT, "种子"),
        ProviderFilterOption(FileTypeFilter.OTHER, "其他"),
    )

    private val GUANGYA_CATEGORIES = listOf(
        ProviderFilterOption(FileTypeFilter.IMAGE, "图片"),
        ProviderFilterOption(FileTypeFilter.VIDEO, "视频"),
        ProviderFilterOption(FileTypeFilter.AUDIO, "音频"),
        ProviderFilterOption(FileTypeFilter.DOCUMENT, "文档"),
    )

    /** 服务端支持的全盘文件类型分类（不含 115 星标文件等非类型视角）。 */
    fun categoriesFor(provider: CloudProvider): List<ProviderFilterOption> = when (provider) {
        CloudProvider.CLOUD123 -> CLOUD123_CATEGORIES
        CloudProvider.PAN115 -> PAN115_CATEGORIES
        CloudProvider.BAIDU -> BAIDU_CATEGORIES
        CloudProvider.GUANGYA -> GUANGYA_CATEGORIES
        CloudProvider.QUARK, CloudProvider.PIKPAK -> emptyList()
    }

    /** 全部文件页筛选弹窗选项（115 额外包含「星标文件」）。 */
    fun fileMenuOptionsFor(provider: CloudProvider): List<ProviderFilterOption> = when (provider) {
        CloudProvider.PAN115 -> PAN115_CATEGORIES + ProviderFilterOption(FileTypeFilter.STARRED, "星标文件")
        else -> categoriesFor(provider)
    }

    /** 存储主页空间卡内直接展示的分类快捷入口；若数量少于全量分类，由卡片在末位展示「更多」展开全量。 */
    fun homeCategoriesFor(provider: CloudProvider): List<ProviderFilterOption> = when (provider) {
        CloudProvider.CLOUD123 -> CLOUD123_HOME_PRIMARY.mapNotNull { target ->
            CLOUD123_CATEGORIES.firstOrNull { it.filter == target }
        }
        else -> categoriesFor(provider)
    }

    fun hasMoreHomeCategories(provider: CloudProvider): Boolean =
        categoriesFor(provider).size > homeCategoriesFor(provider).size

    fun supportsFileTypeFilter(provider: CloudProvider): Boolean =
        categoriesFor(provider).isNotEmpty()

    fun supports(provider: CloudProvider, filter: FileTypeFilter): Boolean =
        fileMenuOptionsFor(provider).any { it.filter == filter }

    fun labelFor(provider: CloudProvider, filter: FileTypeFilter): String =
        fileMenuOptionsFor(provider).firstOrNull { it.filter == filter }?.label ?: filter.label
}
