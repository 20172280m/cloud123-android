package com.cloud123.app.ui.mine

import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceIcon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.CinematicEffect
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.icon.symbol.Music2
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Rocket
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Tags
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Button
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import com.cloud123.app.ui.components.AnchoredActionMenu
import com.cloud123.app.ui.components.AnchoredActionMenuItem
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageScaffold
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.ThemeMode
import top.yukonga.miuix.kmp.icon.symbol.Clear
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.UserProfile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 我的：与鸿蒙 MineView 同版的「资料 + 容量合并卡 + 快捷入口 + 单卡设置列表」。
 * 顶部「我的」18vp 加粗，右侧显示模式按钮；账号资料与容量同卡分区。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MineScreen(
    bottomClearance: Dp,
    onLogout: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit = {},
    onOpenTokenManager: () -> Unit = {},
    onOpenGuangyaTokenManager: () -> Unit = {},
    onOpenGuangyaMultiTransfer: () -> Unit = {},
    onOpenStorageCleanup: () -> Unit = {},
    onOpenShares: () -> Unit = {},
    onOpenSharedLink: () -> Unit = {},
    onOpenOrganize: () -> Unit = {},
    onOpenOrganizeRestore: () -> Unit = onOpenOrganize,
    onOpenBackup: () -> Unit = {},
    onOpenDevices: () -> Unit = {},
    onOpenMount: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenTags: () -> Unit = {},
    onOpenPlaybackSettings: () -> Unit = {},
    onOpenPlaybackHistory: () -> Unit = {},
    onOpenMusic: () -> Unit = {},
    onOpenZy: () -> Unit = {},
    onOpenCommunity: () -> Unit = {},
    onOpenPan115Chat: () -> Unit = {},
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val vm: MineViewModel = viewModel(
        factory = viewModelFactory { initializer { MineViewModel(AppGraph.users) } },
    )
    // Keep only lightweight UI state while hidden; do not compose the settings list.
    val scrollState = rememberScrollState()
    var toast by remember { mutableStateOf("") }
    var appearanceOpen by remember { mutableStateOf(false) }
    if (!active) return

    LaunchedEffect(vm) {
        if (vm.state.profile == null) vm.reload()
    }
    val state = vm.state

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    MineContent(
        state = state,
        bottomClearance = bottomClearance,
        modifier = modifier,
        toast = toast,
        appearanceOpen = appearanceOpen,
        themeMode = AppearanceStore.mode,
        onAppearance = { appearanceOpen = it },
        onMode = { AppearanceStore.select(it) },
        onReload = vm::reload,
        onOpenTrash = onOpenTrash,
        onOpenSettings = onOpenSettings,
        onOpenAccount = onOpenAccount,
        onOpenTokenManager = onOpenTokenManager,
        onOpenGuangyaTokenManager = onOpenGuangyaTokenManager,
        onOpenGuangyaMultiTransfer = onOpenGuangyaMultiTransfer,
        onOpenStorageCleanup = onOpenStorageCleanup,
        onOpenShares = onOpenShares,
        onOpenSharedLink = onOpenSharedLink,
        onOpenOrganize = onOpenOrganize,
        onOpenOrganizeRestore = onOpenOrganizeRestore,
        onOpenBackup = onOpenBackup,
        onOpenDevices = onOpenDevices,
        onOpenMount = onOpenMount,
        onOpenFavorites = onOpenFavorites,
        onOpenTags = onOpenTags,
        onOpenPlaybackSettings = onOpenPlaybackSettings,
        onOpenPlaybackHistory = onOpenPlaybackHistory,
        onOpenMusic = onOpenMusic,
        onOpenZy = onOpenZy,
        onOpenCommunity = onOpenCommunity,
        onOpenPan115Chat = onOpenPan115Chat,
        scrollState = scrollState,
    )
}

private data class SizeParts(val value: String, val unit: String)

private fun sizeParts(text: String): SizeParts {
    val index = text.indexOfFirst { it.isLetter() }
    return if (index <= 0) SizeParts(text, "")
    else SizeParts(text.take(index), text.drop(index))
}

@Composable
internal fun CapacitySection(profile: UserProfile, refreshing: Boolean, onRefresh: () -> Unit) {
    val used = sizeParts(formatSize(profile.spaceUsed))
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        append(used.value)
                        withStyle(SpanStyle(fontSize = FontSize.sub, fontWeight = FontWeight.Medium)) {
                            append(" ${used.unit}")
                        }
                    },
                    fontSize = 24.sp,
                    lineHeight = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    if (profile.spaceTotal > 0) {
                        val remaining = (profile.spaceTotal - profile.spaceUsed).coerceAtLeast(0L)
                        "已用 · 共 ${formatSize(profile.spaceTotal)} · 剩余 ${formatSize(remaining)}"
                    } else {
                        "已用空间"
                    },
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.caption,
                )
            }
            if (profile.growthLevel > 0) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.sm))
                        .background(MiuixTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = Space.sm, vertical = Space.xxs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("成长容量", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Text(
                        "LV${profile.growthLevel}",
                        fontSize = FontSize.callout,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
            Spacer(Modifier.width(Space.xxs))
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(Control.touch),
                enabled = !refreshing,
            ) {
                if (refreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Control.iconMd),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                        size = Control.iconMd,
                    )
                } else {
                    Icon(MiuixSymbols.refresh, "刷新容量", tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(Control.iconLg))
                }
            }
        }
        if (profile.spaceTotal > 0) LinearProgressIndicator(
            progress = profile.usedRatio.coerceIn(0f, 1f),
            modifier = Modifier.fillMaxWidth(),
            height = Space.xxs,
        )
    }
}

@Composable
private fun VipChip(text: String) {
    BadgeChip(text)
}

@Composable
private fun RowScope.QuickEntry(icon: VariableSymbol, label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
        insideMargin = PaddingValues(vertical = Space.sm),
        minWidth = 0.dp,
        minHeight = 32.dp,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            PreferenceIcon(icon)
            Spacer(Modifier.height(Space.xs))
            Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MineContent(
    state: MineUiState,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    toast: String = "",
    appearanceOpen: Boolean = false,
    themeMode: ThemeMode,
    onAppearance: (Boolean) -> Unit,
    onMode: (ThemeMode) -> Unit,
    onReload: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenTokenManager: () -> Unit = {},
    onOpenGuangyaTokenManager: () -> Unit = {},
    onOpenGuangyaMultiTransfer: () -> Unit = {},
    onOpenStorageCleanup: () -> Unit = {},
    onOpenShares: () -> Unit,
    onOpenSharedLink: () -> Unit,
    onOpenOrganize: () -> Unit,
    onOpenOrganizeRestore: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenMount: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenPlaybackSettings: () -> Unit,
    onOpenPlaybackHistory: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenZy: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenPan115Chat: () -> Unit = {},
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    val profile = state.profile
    val panel = Modifier.fillMaxWidth().padding(horizontal = Space.md)
    val currentProvider = profile?.provider ?: com.cloud123.app.AppGraph.provider.current
    val isCloud123 = currentProvider == com.cloud123.app.core.CloudProvider.CLOUD123
    val isGuangya = currentProvider == com.cloud123.app.core.CloudProvider.GUANGYA
    val isPan115 = currentProvider == com.cloud123.app.core.CloudProvider.PAN115

    Box(modifier.fillMaxSize()) {
        PageScaffold(
            title = "我的",
            scrollState = scrollState,
            modifier = Modifier.padding(bottom = bottomClearance),
            actions = {
                com.cloud123.app.ui.components.TopBarProviderSwitcher()
                Spacer(Modifier.width(Space.xs))
                val themeIcon = when (themeMode) {
                    ThemeMode.LIGHT -> MiuixSymbols.displayBrightness
                    ThemeMode.DARK -> MiuixSymbols.sleep
                    ThemeMode.SYSTEM -> MiuixSymbols.theme
                }
                Box {
                    Card(
                        modifier = Modifier.size(Control.topControlSize),
                        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
                        cornerRadius = 40.dp,
                        showIndication = true,
                        onClick = { onAppearance(true) },
                        onLongPress = onOpenSettings,
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = themeIcon,
                                contentDescription = "显示模式：${themeMode.label}",
                                modifier = Modifier.size(20.dp),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    AnchoredActionMenu(
                        expanded = appearanceOpen,
                        onDismissRequest = { onAppearance(false) },
                        title = "显示模式",
                    ) {
                        listOf(
                            ThemeMode.LIGHT to MiuixSymbols.displayBrightness,
                            ThemeMode.DARK to MiuixSymbols.sleep,
                            ThemeMode.SYSTEM to MiuixSymbols.theme,
                        ).forEach { (mode, icon) ->
                            AnchoredActionMenuItem(
                                text = mode.label,
                                icon = icon,
                                selected = themeMode == mode,
                                onClick = {
                                    onAppearance(false)
                                    onMode(mode)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(Space.xs))
                PageIconButton(onClick = onOpenSettings) {
                    Icon(MiuixSymbols.settings, "设置")
                }
            },
        ) {

            Spacer(Modifier.height(Space.xs))

            // 资料 + 容量合并卡
            Card(modifier = panel) {
                Card(
                    modifier = Modifier.fillMaxWidth() ,
                    colors = CardDefaults.defaultColors(color = Color.Transparent),
                    onClick = onOpenAccount,
                    showIndication = true,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary)
                                .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            val avatar = profile?.avatarUrl.orEmpty()
                            if (avatar.isEmpty()) {
                                Icon(
                                    imageVector = MiuixSymbols.profile,
                                    contentDescription = null,
                                    modifier = Modifier.size(34.dp),
                                    tint = MiuixTheme.colorScheme.onPrimary,
                                )
                            } else {
                                AsyncImage(
                                    model = avatar,
                                    contentDescription = "头像",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = profile?.nickname?.takeIf { it.isNotBlank() }
                                    ?: when {
                                        isGuangya -> "光鸭账号"
                                        isPan115 -> "115 账号"
                                        else -> "123 账号"
                                    },
                                fontSize = FontSize.headline,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(Space.xs))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (profile?.isVip == true) {
                                    VipChip(if (profile.vipLevel <= 0 && !profile.isPermanentVip) "VIP" else profile.vipLabel)
                                    val expiry = profile.membershipExpiryText
                                    if (expiry.isNotEmpty()) {
                                        Spacer(Modifier.width(Space.xs))
                                        Text(
                                            text = expiry,
                                            fontSize = FontSize.caption,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = state.accountLabel,
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = MiuixSymbols.chevronForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }

                if (profile != null && (profile.spaceTotal > 0 || profile.spaceUsed > 0)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.md)
                            .height(Control.hairline)
                            .background(MiuixTheme.colorScheme.dividerLine),
                    )
                    CapacitySection(profile, state.loading, onReload)
                }
                if (state.error.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md).padding(bottom = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(state.error, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption, modifier = Modifier.weight(1f))
                        TextButton(
                            text = "重试",
                            onClick = onReload,
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(Space.sm))

            if (isPan115) {
                Card(
                    modifier = panel,
                    onClick = onOpenPan115Chat,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                MiuixSymbols.profile,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MiuixTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.width(Space.sm))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "115 老乡",
                                fontSize = FontSize.headline,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "会话、群聊、文件转存与通知频道",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Text(
                            text = "进入",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.height(Space.sm))
            }

            // 快捷入口独立卡
            Card(modifier = panel) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.xxs),
                ) {
                    QuickEntry(MiuixIcons.Symbol.Favorites, "收藏夹", onClick = onOpenFavorites)
                    QuickEntry(MiuixIcons.Symbol.Tags, "标签", onClick = onOpenTags)
                    QuickEntry(MiuixIcons.Symbol.Share, "分享", onClick = onOpenShares)
                    QuickEntry(MiuixIcons.Symbol.Delete, "回收站", onClick = onOpenTrash)
                }
            }

            if (state.loading && profile == null) {
                Text(
                    text = "正在读取账号信息…",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
                )
            }

            PreferenceGroup("媒体与播放") {
                PreferenceEntry(MiuixIcons.Symbol.Music2, "音乐库", onClick = onOpenMusic)
                if (isCloud123) {
                    PreferenceEntry(MiuixIcons.Symbol.CinematicEffect, "臻影站点", onClick = onOpenZy)
                    PreferenceEntry(MiuixIcons.Symbol.MoreConnections, "社区搜索", onClick = onOpenCommunity)
                }
                PreferenceEntry(MiuixIcons.Symbol.Play, "播放记录", onClick = onOpenPlaybackHistory)
                PreferenceEntry(MiuixIcons.Symbol.Settings, "播放设置", onClick = onOpenPlaybackSettings)
            }
            PreferenceGroup("整理与备份") {
                PreferenceEntry(MiuixIcons.Symbol.Clear, "存储清理", summary = "盘内重复文件查重与空文件夹清理", onClick = onOpenStorageCleanup)
                PreferenceEntry(MiuixIcons.Symbol.Rocket, "秒传与转存", onClick = onOpenSharedLink)
                if (isGuangya) {
                    PreferenceEntry(MiuixIcons.Symbol.Edit, "TOKEN管理", summary = "开发者同步与写入授权 TOKEN", onClick = onOpenGuangyaTokenManager)
                    PreferenceEntry(MiuixIcons.Symbol.Rocket, "多号秒传", summary = "用开发者凭证将文件直传到已授权小号", onClick = onOpenGuangyaMultiTransfer)
                }
                PreferenceEntry(MiuixIcons.Symbol.Lock, "登录凭证管理", summary = "访问令牌、Cookie 导入与多账号切换", onClick = onOpenTokenManager)
                PreferenceEntry(MiuixIcons.Symbol.Ai, "整理设置", onClick = onOpenOrganize)
                PreferenceEntry(MiuixIcons.Symbol.Folder, "整理还原", onClick = onOpenOrganizeRestore)
                PreferenceEntry(MiuixIcons.Symbol.Backup, "备份与还原", onClick = onOpenBackup)
            }
            if (isCloud123) {
                PreferenceGroup("设备与连接") {
                    PreferenceEntry(MiuixIcons.Symbol.Computer, "设备管理", onClick = onOpenDevices)
                    PreferenceEntry(MiuixIcons.Symbol.MoreConnections, "第三方挂载", onClick = onOpenMount)
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomClearance))
        }
    }
}
