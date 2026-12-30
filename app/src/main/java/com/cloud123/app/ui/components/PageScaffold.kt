package com.cloud123.app.ui.components

import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import com.cloud123.app.ui.theme.HeaderStyle
import com.cloud123.app.ui.theme.LocalAppearance
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.PullToRefresh
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import com.cloud123.app.ui.resource.DetailEasePush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.DialogLayout

/** One scroll connection per page. Multi-select and search can supply their own header. */
@Composable
internal fun PageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    showTitle: Boolean = true,
    compact: Boolean = false,
    embedded: Boolean = false,
    scrollState: ScrollState? = null,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    if (embedded) {
        Column(Modifier.fillMaxSize().then(modifier).imePadding(), horizontalAlignment = horizontalAlignment) {
            if (showTitle) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface)
                actions()
            }
            content()
        }
        return
    }
    val behavior = MiuixScrollBehavior()
    val appearance = LocalAppearance.current
    val glass = showTitle && appearance.header == HeaderStyle.GLASS
    // Only record content that can actually travel behind the bar. Pages with a fixed
    // subheader or an independent lazy grid keep their existing viewport and scroll owner.
    val backdrop = if (glass && scrollState != null && appearance.blur && isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else null
    val navigation: @Composable () -> Unit = {
        if (onBack != null) PageIconButton(onClick = onBack) {
            Icon(MiuixSymbols.chevronBackward, "返回")
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        popupHost = {},
        topBar = {
            if (glass) {
                GlassTopAppBar(
                    title = title,
                    scrollBehavior = behavior,
                    backdrop = backdrop,
                    progressiveBlur = backdrop != null,
                    expandable = !compact,
                    navigationIcon = navigation,
                    actions = actions,
                )
            } else if (showTitle && compact) {
                SmallTopAppBar(
                    title = title,
                    titlePadding = 16.dp,
                    scrollBehavior = behavior,
                    navigationIcon = navigation,
                    actions = actions,
                )
            } else if (showTitle) {
                TopAppBar(
                    title = title,
                    scrollBehavior = behavior,
                    navigationIcon = navigation,
                    actions = actions,
                )
            }
        },
    ) { insets ->
        val viewport = Modifier.fillMaxSize()
            .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
            .then(if (showTitle) Modifier.nestedScroll(behavior.nestedScrollConnection) else Modifier.statusBarsPadding())
            .then(if (scrollState != null) Modifier.verticalScroll(scrollState) else Modifier)
            .imePadding()
        Column(
            modifier = viewport.padding(insets).then(modifier),
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}

/** 各页负责请求与分页；下拉手势、状态提示和重复触发保护统一处理。 */
@Composable
internal fun PagePullToRefresh(
    refreshing: Boolean,
    failed: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    PullToRefresh(
        modifier = Modifier.fillMaxSize(),
        isRefreshing = refreshing,
        onRefresh = { if (!refreshing) onRefresh() },
        refreshTexts = remember(failed) {
            listOf("下拉刷新", "松开刷新", "正在刷新…", if (failed) "刷新失败" else "刷新完成")
        },
        content = content,
    )
}

/** GlassIconButton has no enabled argument in rc06. Use a non-clickable Miuix button when busy. */
@Composable
internal fun PageIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (enabled && LocalAppearance.current.header == HeaderStyle.GLASS) {
        GlassIconButton(onClick = onClick, modifier = modifier, content = content)
    } else {
        IconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
    }
}

/** The full-screen host owns its visibility state until disposal. */
@Composable
private fun rememberPopupVisibility(): MutableState<Boolean> {
    val visible = remember { mutableStateOf(true) }
    DisposableEffect(visible) { onDispose { visible.value = false } }
    return visible
}

/** Keep previews, subpages and any nested dialogs in the same Miuix host and z-order. */
@Composable
internal fun FullScreenLayer(onClose: (() -> Unit)?, content: @Composable () -> Unit) {
    val visible = rememberPopupVisibility()
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "fullScreenLayerAlpha",
    )
    val offsetY by animateFloatAsState(
        targetValue = if (entered) 0f else 36f,
        animationSpec = tween(durationMillis = 240, easing = DetailEasePush),
        label = "fullScreenLayerOffset",
    )
    DialogLayout(visible = visible, enableWindowDim = false) {
        BackHandler(enabled = visible.value) { onClose?.invoke() }
        top.yukonga.miuix.kmp.basic.Surface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = alpha
                    this.translationY = offsetY
                },
            color = MiuixTheme.colorScheme.background,
            content = content,
        )
    }
}
