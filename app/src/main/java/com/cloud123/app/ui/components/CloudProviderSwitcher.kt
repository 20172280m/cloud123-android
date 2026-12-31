package com.cloud123.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.R
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@DrawableRes
internal fun providerBrandDrawableRes(provider: CloudProvider): Int = when (provider) {
    CloudProvider.CLOUD123 -> R.drawable.ic_brand
    CloudProvider.GUANGYA -> R.drawable.ic_brand_guangya
    CloudProvider.PAN115 -> R.drawable.ic_brand_pan115
    CloudProvider.BAIDU -> R.drawable.ic_brand_baidu
    CloudProvider.PIKPAK -> R.drawable.ic_brand_pikpak
    CloudProvider.QUARK -> R.drawable.ic_brand_quark
}

/** 各网盘统一品牌图标（支持登录页大图标、顶栏胶囊与下拉切换菜单）。 */
@Composable
internal fun ProviderBrandIcon(
    provider: CloudProvider,
    size: Dp,
    cornerRadius: Dp = size * 0.24f,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(providerBrandDrawableRes(provider)),
        contentDescription = provider.displayName,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius)),
    )
}

/** 紧凑型多网盘切换分段栏：确保全部 6 个网盘在窄屏手机上同屏完整显示，不被横向滚动裁切。 */
@Composable
internal fun CompactProviderTabBar(
    selectedProvider: CloudProvider,
    onSelectProvider: (CloudProvider) -> Unit,
    modifier: Modifier = Modifier,
    providers: List<CloudProvider> = CloudProvider.entries,
) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.onSurface.copy(alpha = 0.055f))
            .border(0.5.dp, colors.outline.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        providers.forEach { item ->
            val selected = item == selectedProvider
            val bgColor by animateColorAsState(
                targetValue = if (selected) colors.surface else Color.Transparent,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                label = "providerTabBg",
            )
            val labelColor by animateColorAsState(
                targetValue = if (selected) colors.onSurface else colors.onSurfaceVariantSummary,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                label = "providerTabText",
            )
            Box(
                modifier = Modifier
                    .weight(if (item == CloudProvider.PIKPAK) 1.24f else 0.95f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(bgColor)
                    .clickable(onClick = { if (!selected) onSelectProvider(item) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.shortLabel,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * 顶栏网盘切换胶囊，置于首页各主 Tab 顶部工具条，支持在「123 / 光鸭 / 115 / 百度 / PikPak / 夸克」之间一键切换。
 * 各套登录凭据独立保留，切换数据源时不会踢掉其他网盘的账号。
 */
@Composable
internal fun TopBarProviderSwitcher(
    modifier: Modifier = Modifier,
    onBeforeSwitch: (CloudProvider) -> Unit = {},
) {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val authPan115 by AppGraph.pan115Auth.state.collectAsStateWithLifecycle()
    val authBaidu by AppGraph.baiduAuth.state.collectAsStateWithLifecycle()
    val authPikPak by AppGraph.pikpakAuth.state.collectAsStateWithLifecycle()
    val authQuark by AppGraph.quarkAuth.state.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Box(modifier = modifier) {
        Card(
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
            cornerRadius = 18.dp,
            showIndication = true,
            onClick = { expanded = true },
        ) {
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProviderBrandIcon(
                    provider = activeProvider,
                    size = 18.dp,
                    cornerRadius = 5.dp,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = activeProvider.shortLabel,
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(2.dp))
                val arrowRotation by animateFloatAsState(
                    targetValue = if (expanded) -90f else 90f,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                    label = "providerArrowRotation",
                )
                Icon(
                    imageVector = MiuixSymbols.chevronForward,
                    contentDescription = null,
                    modifier = Modifier
                        .size(13.dp)
                        .rotate(arrowRotation),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        }

        AnchoredActionMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            title = "切换网盘数据源",
            width = 240.dp,
        ) {
            CloudProvider.entries.forEach { target ->
                val signedIn = when (target) {
                    CloudProvider.CLOUD123 -> auth123 is AuthState.LoggedIn
                    CloudProvider.GUANGYA -> authGuangya is AuthState.LoggedIn
                    CloudProvider.PAN115 -> authPan115 is AuthState.LoggedIn
                    CloudProvider.BAIDU -> authBaidu is AuthState.LoggedIn
                    CloudProvider.PIKPAK -> authPikPak is AuthState.LoggedIn
                    CloudProvider.QUARK -> authQuark is AuthState.LoggedIn
                }
                AnchoredActionMenuItem(
                    text = if (signedIn) target.displayName else "${target.displayName}（未登录）",
                    icon = MiuixSymbols.cloudFill,
                    selected = target == activeProvider,
                    leading = {
                        ProviderBrandIcon(
                            provider = target,
                            size = 20.dp,
                            cornerRadius = 5.dp,
                        )
                    },
                    onClick = {
                        expanded = false
                        if (target != activeProvider) {
                            onBeforeSwitch(target)
                            scope.launch { AppGraph.switchProvider(target) }
                        }
                    },
                )
            }
        }
    }
}
