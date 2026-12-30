package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** 主界面底栏可选/固定页面标签。顺序即底栏展示顺序。 */
enum class HomeTab(
    val id: String,
    val label: String,
    val description: String,
    val required: Boolean = false,
) {
    FILES("files", "存储", "全部文件、传输任务、分享管理与常用功能"),
    MEDIA_LIBRARY("media", "媒体库", "海报墙、剧集分组、演职员与刮削"),
    TRANSFER("transfer", "传输", "上传、下载与磁力离线下载管理"),
    SHARES("shares", "分享", "分享管理、转存次数统计与外链转存"),
    RESOURCES("resources", "资源库", "蜜柑番剧、hgeme 镜像与磁力搜索，跨盘离线保存"),
    MINE("mine", "我的", "账号空间、收藏标签、回收站与设置（固定保留）", required = true);

    companion object {
        val dockTabs = listOf(FILES, MEDIA_LIBRARY, RESOURCES, MINE)
        fun fromId(id: String): HomeTab? = entries.firstOrNull { it.id == id }
    }
}

/** 底栏标签显隐的纯规则逻辑，便于单元测试与跨视图复用。 */
object HomeNavRules {
    const val MIN_VISIBLE = 2
    val DEFAULT_TABS: List<HomeTab> = HomeTab.dockTabs

    fun normalize(rawIds: Iterable<String>): List<HomeTab> {
        val selectedIds = rawIds.mapTo(mutableSetOf()) {
            when (val id = it.trim()) {
                HomeTab.TRANSFER.id, HomeTab.SHARES.id -> HomeTab.FILES.id
                else -> id
            }
        }
        val result = HomeTab.dockTabs.filter { it.required || it.id in selectedIds }.toMutableList()
        if (result.size < MIN_VISIBLE) {
            for (candidate in HomeTab.dockTabs) {
                if (candidate !in result) {
                    result += candidate
                    if (result.size >= MIN_VISIBLE) break
                }
            }
        }
        val ordered = result.toSet()
        return HomeTab.dockTabs.filter { it in ordered }
    }

    fun normalizeTabs(tabs: Iterable<HomeTab>): List<HomeTab> = normalize(tabs.map { it.id })

    fun decode(raw: String?): List<HomeTab> {
        if (raw == null) return DEFAULT_TABS
        val tokens = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return DEFAULT_TABS
        return normalize(tokens)
    }

    fun encode(tabs: Iterable<HomeTab>): String = normalizeTabs(tabs).joinToString(",") { it.id }

    fun canHide(current: List<HomeTab>, tab: HomeTab): Boolean =
        tab in DEFAULT_TABS && !tab.required && (tab !in current || normalizeTabs(current).size > MIN_VISIBLE)

    fun toggle(current: List<HomeTab>, target: HomeTab, visible: Boolean): List<HomeTab> {
        val base = normalizeTabs(current)
        if (target.required || target !in DEFAULT_TABS) return base
        if (visible) return normalizeTabs(base + target)
        val reduced = base.filterNot { it == target }
        return if (reduced.size < MIN_VISIBLE) base else normalizeTabs(reduced)
    }

    fun fallbackTab(current: HomeTab, visibleTabs: List<HomeTab>): HomeTab {
        val safe = normalizeTabs(visibleTabs)
        return if (current in safe) current else safe.firstOrNull { it != HomeTab.MINE } ?: safe.first()
    }

    fun validateSerialized(raw: String) {
        val tokens = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        require(tokens.isNotEmpty() && tokens.size <= 16) { "底栏显示配置不能为空" }
        require(tokens.all { token -> HomeTab.fromId(token) != null }) { "底栏显示配置包含未知标签" }
        val normalized = normalize(tokens)
        require(normalized.size >= MIN_VISIBLE && HomeTab.MINE in normalized) { "底栏至少需要保留两个标签且包含「我的」" }
    }
}

/**
 * 显示偏好：包含「文件页保险箱入口」与「底栏自定义显示标签」。
 * 保险箱入口默认开启，长按底部「文件」页签切换并给触感反馈（对齐鸿蒙版）。
 */
object DisplayPrefs {
    private const val PREFS = "cloud123_display_prefs"
    const val KEY_SAFE_BOX_ENTRY = "safe_box_entry_visible"
    const val KEY_HOME_NAV_TABS = "home_nav_tabs"
    const val KEY_FORCE_HIGH_REFRESH = "force_high_refresh_rate"

    /** 每次底栏可见项修改后递增，驱动宿主即时重绘而无需重启。 */
    var homeNavRevision by mutableIntStateOf(0)
        private set

    /** 每次高刷开关变更或还原配置后递增，驱动 Activity 即时更新窗口刷新率。 */
    var highRefreshRevision by mutableIntStateOf(0)
        private set

    fun safeBoxEntryVisible(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SAFE_BOX_ENTRY, true)

    fun setSafeBoxEntryVisible(context: Context, visible: Boolean): Boolean {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SAFE_BOX_ENTRY, visible).apply()
        return visible
    }

    fun forceHighRefreshRate(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_FORCE_HIGH_REFRESH, false)

    fun setForceHighRefreshRate(context: Context, enabled: Boolean): Boolean {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FORCE_HIGH_REFRESH, enabled).apply()
        highRefreshRevision++
        return enabled
    }

    fun visibleTabs(prefs: SharedPreferences): List<HomeTab> =
        HomeNavRules.decode(prefs.getString(KEY_HOME_NAV_TABS, null))

    fun visibleTabs(context: Context): List<HomeTab> =
        visibleTabs(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    fun setVisibleTabs(prefs: SharedPreferences, tabs: List<HomeTab>): List<HomeTab> {
        val normalized = HomeNavRules.normalizeTabs(tabs)
        prefs.edit().putString(KEY_HOME_NAV_TABS, HomeNavRules.encode(normalized)).apply()
        return normalized
    }

    fun setVisibleTabs(context: Context, tabs: List<HomeTab>): List<HomeTab> {
        val normalized = setVisibleTabs(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), tabs)
        homeNavRevision++
        return normalized
    }

    fun toggleTab(context: Context, tab: HomeTab, visible: Boolean): List<HomeTab> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = HomeNavRules.toggle(visibleTabs(prefs), tab, visible)
        setVisibleTabs(prefs, next)
        homeNavRevision++
        return next
    }

    fun resetVisibleTabs(context: Context): List<HomeTab> {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_HOME_NAV_TABS).apply()
        homeNavRevision++
        return HomeNavRules.DEFAULT_TABS
    }

    fun notifyHomeNavChanged() {
        homeNavRevision++
        highRefreshRevision++
    }
}
