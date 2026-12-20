package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.HomeNavRules
import com.cloud123.app.core.HomeTab
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.navIcon
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Undo
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 底栏显示自定义设置：自由勾选底部导航栏展示哪些入口（即时生效）。
 * 至少保留 2 个标签并固定显示「我的」，避免隐藏后无法再次进入设置页。
 */
@Composable
internal fun HomeNavSettingsScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val revision = DisplayPrefs.homeNavRevision
    val visibleTabs = remember(revision) { DisplayPrefs.visibleTabs(context) }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "底栏显示",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            SmallTitle("当前底栏预览（${visibleTabs.size}/${HomeTab.entries.size}）")
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.md),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .border(
                                Control.hairline,
                                MiuixTheme.colorScheme.dividerLine,
                                RoundedCornerShape(Radius.pill),
                            )
                            .padding(horizontal = Space.sm, vertical = Space.sm),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        visibleTabs.forEachIndexed { index, item ->
                            val selected = index == 0
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(
                                        if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                                        else MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0f),
                                    )
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = item.navIcon(),
                                    contentDescription = item.label,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.label,
                                    fontSize = FontSize.caption,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Text(
                        text = "切换开关立即更新底部导航栏；隐藏「分享」或「传输」后，仍可从「我的」或文件快捷入口打开。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            PreferenceGroup("选择显示的标签") {
                HomeTab.entries.forEach { tab ->
                    val checked = tab in visibleTabs
                    val canHide = HomeNavRules.canHide(visibleTabs, tab)
                    val summary = when {
                        tab.required -> tab.description
                        checked && !canHide -> "${tab.description}（底栏至少保留 ${HomeNavRules.MIN_VISIBLE} 项）"
                        else -> tab.description
                    }
                    SwitchPreference(
                        title = tab.label,
                        summary = summary,
                        checked = checked,
                        enabled = !tab.required && (!checked || canHide),
                        onCheckedChange = { next -> DisplayPrefs.toggleTab(context, tab, next) },
                    )
                }
            }

            PreferenceGroup("快捷组合") {
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Tune,
                    title = "显示全部标签",
                    summary = "文件 · 媒体库 · 传输 · 分享 · 资源 · 我的",
                    onClick = { DisplayPrefs.setVisibleTabs(context, HomeTab.entries) },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Share,
                    title = "文件 + 分享管理",
                    summary = "文件 · 分享 · 我的",
                    onClick = {
                        DisplayPrefs.setVisibleTabs(
                            context,
                            listOf(HomeTab.FILES, HomeTab.SHARES, HomeTab.MINE),
                        )
                    },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Link,
                    title = "极简模式（经典常用）",
                    summary = "文件 · 传输 · 我的",
                    onClick = {
                        DisplayPrefs.setVisibleTabs(
                            context,
                            listOf(HomeTab.FILES, HomeTab.TRANSFER, HomeTab.MINE),
                        )
                    },
                )
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Undo,
                    title = "恢复默认显示",
                    onClick = { DisplayPrefs.resetVisibleTabs(context) },
                )
            }
        }
    }
}
