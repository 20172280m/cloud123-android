package com.cloud123.app.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Display

internal data class RefreshModeCandidate(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

/** 显示刷新率选择纯逻辑：在同分辨率下选择最高刷新率显示模式。 */
internal object RefreshRatePolicy {
    fun selectHighestMode(
        modes: List<RefreshModeCandidate>,
        currentWidth: Int,
        currentHeight: Int,
        currentModeId: Int = 0,
    ): RefreshModeCandidate? {
        if (modes.isEmpty()) return null
        val sameResolution = if (currentWidth > 0 && currentHeight > 0) {
            modes.filter { it.width == currentWidth && it.height == currentHeight }
        } else {
            emptyList()
        }
        val pool = sameResolution.ifEmpty { modes }
        val maxRate = pool.maxOf { it.refreshRate }
        return pool.firstOrNull { it.modeId == currentModeId && it.refreshRate >= maxRate - 0.1f }
            ?: pool.maxByOrNull { it.refreshRate }
    }
}

/** 窗口高刷控制器：开启后请求锁定屏幕当前分辨率下的最高刷新率，关闭则恢复系统自适应。 */
internal object DisplayRefreshController {
    tailrec fun findActivity(context: Context?): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }

    private fun activeDisplay(activity: Activity): Display? =
        if (Build.VERSION.SDK_INT >= 30) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }

    fun maxSupportedRefreshHz(context: Context?): Float {
        val activity = findActivity(context) ?: return 0f
        val display = activeDisplay(activity) ?: return 0f
        val active = display.mode
        val candidates = display.supportedModes.map {
            RefreshModeCandidate(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate)
        }
        return RefreshRatePolicy.selectHighestMode(
            modes = candidates,
            currentWidth = active.physicalWidth,
            currentHeight = active.physicalHeight,
            currentModeId = active.modeId,
        )?.refreshRate ?: active.refreshRate
    }

    fun apply(activity: Activity?, forceHighRefresh: Boolean) {
        val act = activity ?: return
        val window = act.window ?: return
        val attrs = window.attributes
        if (!forceHighRefresh) {
            if (attrs.preferredDisplayModeId != 0 || attrs.preferredRefreshRate != 0f) {
                attrs.preferredDisplayModeId = 0
                attrs.preferredRefreshRate = 0f
                window.attributes = attrs
            }
            return
        }
        val display = activeDisplay(act) ?: return
        val active = display.mode
        val candidates = display.supportedModes.map {
            RefreshModeCandidate(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate)
        }
        val best = RefreshRatePolicy.selectHighestMode(
            modes = candidates,
            currentWidth = active.physicalWidth,
            currentHeight = active.physicalHeight,
            currentModeId = active.modeId,
        ) ?: return
        if (attrs.preferredDisplayModeId != best.modeId || attrs.preferredRefreshRate != best.refreshRate) {
            attrs.preferredDisplayModeId = best.modeId
            attrs.preferredRefreshRate = best.refreshRate
            window.attributes = attrs
        }
    }
}
