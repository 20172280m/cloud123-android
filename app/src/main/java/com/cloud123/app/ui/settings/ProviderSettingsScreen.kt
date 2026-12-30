package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.imageLoader
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.DisplayPrefs
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.core.ProviderPrefs
import com.cloud123.app.data.FolderSizeStore
import com.cloud123.app.data.PublicDownloads
import com.cloud123.app.data.UploadConflictPolicy
import com.cloud123.app.ui.components.AllFilesAccessDialog
import com.cloud123.app.ui.components.DirectFolderPicker
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceIcon
import com.cloud123.app.ui.files.FolderListingStore
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.CinematicEffect
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.FolderFill
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Rocket
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 单个云盘的独立设置页：
 * 管理该云盘的登录切换、账号安全、独立媒体库根目录、传输与显示偏好及专属功能入口。
 */
@Composable
fun ProviderSettingsScreen(
    provider: CloudProvider,
    onClose: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenTokenManager: () -> Unit = onOpenAccount,
    onOpenGuangyaTokenManager: () -> Unit = {},
    onOpenGuangyaMultiTransfer: () -> Unit = {},
    onOpenDevices: () -> Unit,
    onOpenMount: () -> Unit,
    onOpenZy: () -> Unit,
    onSafeBoxEntryChanged: (Boolean) -> Unit,
    onLogoutActive: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val authState by AppGraph.authFor(provider).state.collectAsStateWithLifecycle()
    val isCurrent = activeProvider == provider
    val loggedIn = authState is AuthState.LoggedIn
    val account = remember(provider, activeProvider, authState) {
        AppGraph.verifiedNamespace(provider)
    }

    var organizeConfig by remember(account) {
        mutableStateOf(account?.let { OrganizePrefs.load(context, it) })
    }
    var conflictPolicy by remember(provider) {
        mutableStateOf(ProviderPrefs.uploadConflictPolicy(context, provider))
    }
    var safeBoxVisible by remember { mutableStateOf(DisplayPrefs.safeBoxEntryVisible(context)) }
    var flashUploadEnabled by remember(provider) {
        mutableStateOf(ProviderPrefs.guangyaFlashUploadEnabled(context))
    }
    var pickerOpen by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var clearingCache by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    var destinationLabel by remember(account, isCurrent) {
        mutableStateOf(if (isCurrent && loggedIn) AppGraph.downloads.destinationLabel() else PublicDownloads.RELATIVE_DIR)
    }
    var isDefaultDestination by remember(account, isCurrent) {
        mutableStateOf(if (isCurrent && loggedIn) AppGraph.downloads.isDefaultDestination() else true)
    }
    var showAllFilesDialog by remember { mutableStateOf(false) }
    var showDirectDestinationPicker by remember { mutableStateOf(false) }
    var pendingDestinationPick by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingDestinationPick &&
                PublicDownloads.hasDirectFilesystemAccess()
            ) {
                pendingDestinationPick = false
                showDirectDestinationPicker = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val destinationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { AppGraph.downloads.setDestination(uri) }
                destinationLabel = AppGraph.downloads.destinationLabel()
                isDefaultDestination = AppGraph.downloads.isDefaultDestination()
                toast = result.fold(
                    { "已更新${provider.displayName}保存目录" },
                    { it.message ?: "保存目录授权失败" },
                )
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    BackHandler(enabled = !pickerOpen && !showDirectDestinationPicker) { onClose() }

    if (pickerOpen) {
        OrganizeFolderPicker(
            title = "${provider.displayName} · 媒体库根目录",
            selectedId = organizeConfig?.rootId.orEmpty(),
            provider = provider,
            onClose = { pickerOpen = false },
            onPick = { id, name ->
                val targetAccount = account ?: return@OrganizeFolderPicker
                val currentCfg = organizeConfig ?: OrganizePrefs.load(context, targetAccount)
                val changed = id != currentCfg.rootId
                runCatching {
                    OrganizePrefs.save(context, currentCfg.copy(rootId = id, rootName = name), targetAccount)
                    if (changed) {
                        if (isCurrent) {
                            if (AppGraph.mediaLibraryScan.state.value.scanning) AppGraph.mediaLibraryScan.cancel()
                            AppGraph.mediaLibraryStore.clear()
                        } else {
                            android.util.AtomicFile(AccountStorage.mediaLibraryFile(context, targetAccount)).delete()
                        }
                    }
                }.onSuccess {
                    organizeConfig = OrganizePrefs.load(context, targetAccount)
                    pickerOpen = false
                    toast = "已保存${provider.displayName}媒体库目录"
                }.onFailure {
                    toast = it.message ?: "保存目录失败"
                }
            },
        )
        return
    }

    if (showAllFilesDialog) {
        AllFilesAccessDialog(
            reason = "自选${provider.displayName}下载保存目录",
            onDismiss = { showAllFilesDialog = false },
            onAuthorize = { pendingDestinationPick = true },
            onContinueWithout = {
                pendingDestinationPick = false
                destinationLauncher.launch(null)
            },
        )
    }

    if (showDirectDestinationPicker) {
        DirectFolderPicker(
            title = "选择${provider.displayName}下载目录",
            onDismiss = { showDirectDestinationPicker = false },
            onSelect = { directory ->
                showDirectDestinationPicker = false
                scope.launch {
                    val result = withContext(Dispatchers.IO) { AppGraph.downloads.setDirectDestination(directory) }
                    destinationLabel = AppGraph.downloads.destinationLabel()
                    isDefaultDestination = AppGraph.downloads.isDefaultDestination()
                    toast = result.fold(
                        { "已更新${provider.displayName}保存目录" },
                        { it.message ?: "保存目录不可用" },
                    )
                }
            },
        )
    }

    if (confirmLogout) {
        OverlayDialog(
            show = true,
            title = "退出${provider.displayName}登录",
            onDismissRequest = { confirmLogout = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = if (isCurrent) {
                        "退出将清除${provider.displayName}当前账号的上传/下载断点记录，另一网盘登录状态不受影响。"
                    } else {
                        "将清除${provider.displayName}的本机登录凭证与未完成断点，当前正在使用的网盘不受影响。"
                    },
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "取消",
                            onClick = { confirmLogout = false },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "退出登录",
                            onClick = {
                                confirmLogout = false
                                if (isCurrent) {
                                    onLogoutActive()
                                } else {
                                    scope.launch {
                                        val failures = AppGraph.logoutProvider(provider)
                                        toast = if (failures.isEmpty()) {
                                            "已退出${provider.displayName}登录"
                                        } else {
                                            "已退出登录，部分清理未完成：${failures.joinToString("；")}"
                                        }
                                    }
                                }
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "${provider.displayName}设置",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            PreferenceGroup("账号与状态") {
                val statusLabel = when {
                    isCurrent && loggedIn -> "当前使用中 · 已登录"
                    loggedIn -> "已登录（未激活）"
                    else -> "未登录"
                }
                BasicComponent(
                    title = provider.displayName,
                    summary = statusLabel,
                    startAction = {
                        Icon(
                            imageVector = MiuixSymbols.cloudFill,
                            contentDescription = null,
                            tint = if (provider == CloudProvider.GUANGYA) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onBackground
                            },
                        )
                    },
                )
                if (!isCurrent) {
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Rocket,
                        title = if (loggedIn) "切换到${provider.displayName}" else "切换到${provider.displayName}并登录",
                        summary = if (loggedIn) "保留双方会话，立即切换数据源" else "切换到该网盘并打开登录页面",
                        onClick = {
                            if (!switching) {
                                switching = true
                                scope.launch {
                                    try {
                                        val failures = AppGraph.switchProvider(provider)
                                        if (failures.isNotEmpty()) {
                                            toast = "切换完成，部分清理未完成：${failures.joinToString("；")}"
                                        }
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } finally {
                                        switching = false
                                    }
                                }
                            }
                        },
                    )
                }
                if (provider == CloudProvider.CLOUD123 && loggedIn) {
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Lock,
                        title = "账号与安全",
                        summary = if (isCurrent) "头像、昵称、手机换绑、密码与实名" else "请先切换到123云盘后管理账号资料",
                        onClick = {
                            if (isCurrent) onOpenAccount()
                            else toast = "请先切换到123云盘后再打开账号与安全"
                        },
                    )
                }
                if (provider == CloudProvider.GUANGYA && loggedIn) {
                    BasicComponent(
                        title = "光鸭账号说明",
                        summary = "支持扫码、短信验证码及 Token 导入登录；光鸭网页协议暂不支持修改昵称、密码或绑定手机",
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                }
                if (provider == CloudProvider.GUANGYA) {
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Edit,
                        title = "TOKEN管理",
                        summary = "新建、复制与删除光鸭写入授权 TOKEN，查看开发者凭证",
                        onClick = onOpenGuangyaTokenManager,
                    )
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Rocket,
                        title = "多号秒传",
                        summary = "配置开发者凭证与小号接收 TOKEN，将文件直接秒传给已授权小号",
                        onClick = onOpenGuangyaMultiTransfer,
                    )
                }
                if (provider == CloudProvider.BAIDU && loggedIn) {
                    BasicComponent(
                        title = "百度网盘说明",
                        summary = "采用网页/客户端 Cookie 协议（BDUSS + STOKEN），支持目录管理、在线播放、上传下载、分享与转存，无离线任务",
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                }
                if (provider == CloudProvider.QUARK && loggedIn) {
                    BasicComponent(
                        title = "夸克网盘说明",
                        summary = "采用网页/PC Cookie 协议（__pus / __puus），支持扫码、内置网页与 Cookie 导入登录、目录管理、在线播放（大文件自动回退 HLS）、上传下载、分享与转存，暂不支持磁力离线",
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                }
                if (provider == CloudProvider.PIKPAK && loggedIn) {
                    BasicComponent(
                        title = "PikPak 说明",
                        summary = "基于 MIT 开源 pikpak-kotlin SDK 接入，支持密码/设备授权/Token 登录、目录管理、在线播放、下载、GCID 秒传上传、磁力离线与分享转存",
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                }
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.Lock,
                    title = "${provider.shortLabel} 登录凭证管理",
                    summary = when (provider) {
                        CloudProvider.PAN115 -> "查看 Cookie 凭证、校验有效性、导出备份或导入多账号"
                        CloudProvider.BAIDU -> "查看 BDUSS / STOKEN Cookie 凭证、校验有效性、导出备份或导入多账号"
                        CloudProvider.QUARK -> "查看 __pus / __puus Cookie 凭证、校验有效性、导出备份或导入多账号"
                        CloudProvider.GUANGYA -> "查看访问令牌、校验有效性、手动续期或导入多账号凭证"
                        CloudProvider.PIKPAK -> "查看 OAuth 令牌、校验有效性、手动续期或导入多账号凭证"
                        CloudProvider.CLOUD123 -> "查看访问令牌、校验有效性、导出备份或导入多账号凭证"
                    },
                    onClick = onOpenTokenManager,
                )
                if (loggedIn) {
                    BasicComponent(
                        title = "退出${provider.displayName}登录",
                        onClick = { confirmLogout = true },
                        titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.error),
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Power, MiuixTheme.colorScheme.error) },
                    )
                }
            }

            PreferenceGroup("独立目录与传输") {
                val rootSummary = when {
                    !loggedIn -> "未登录，登录后可设置该网盘独立媒体库目录"
                    account == null -> "请先切换到${provider.displayName}完成一次账号校验后再选目录"
                    else -> organizeConfig?.rootLabel ?: "未选择"
                }
                PreferenceEntry(
                    symbol = MiuixIcons.Symbol.FolderFill,
                    title = "媒体库根目录",
                    value = if (account != null) organizeConfig?.rootLabel.orEmpty() else "",
                    summary = if (account != null) "仅作用于${provider.displayName}，与另一网盘互不覆盖" else rootSummary,
                    onClick = {
                        when {
                            !loggedIn -> toast = "请先登录${provider.displayName}"
                            account == null -> toast = "请先切换到${provider.displayName}完成账号校验"
                            else -> pickerOpen = true
                        }
                    },
                )

                if (isCurrent && loggedIn) {
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Download,
                        title = "下载保存目录",
                        value = destinationLabel,
                        summary = "当前${provider.displayName}下载默认导出位置",
                        onClick = {
                            if (PublicDownloads.hasDirectFilesystemAccess()) showDirectDestinationPicker = true
                            else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) showAllFilesDialog = true
                            else destinationLauncher.launch(null)
                        },
                    )
                    if (!isDefaultDestination) {
                        BasicComponent(
                            title = "恢复默认下载目录",
                            summary = PublicDownloads.RELATIVE_DIR,
                            startAction = { PreferenceIcon(MiuixIcons.Symbol.Download) },
                            onClick = {
                                runCatching { AppGraph.downloads.clearDestination() }
                                    .onSuccess {
                                        destinationLabel = AppGraph.downloads.destinationLabel()
                                        isDefaultDestination = true
                                        toast = "已恢复默认目录 ${PublicDownloads.RELATIVE_DIR}"
                                    }
                                    .onFailure { toast = it.message ?: "恢复默认目录失败" }
                            },
                        )
                    }
                } else {
                    BasicComponent(
                        title = "下载保存目录",
                        summary = if (loggedIn) "切换到${provider.displayName}后可修改或恢复默认目录" else "登录后可为${provider.displayName}单独配置保存目录",
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Download) },
                    )
                }

                if (provider == CloudProvider.CLOUD123) {
                    val policies = UploadConflictPolicy.entries
                    OverlayDropdownPreference(
                        title = "默认上传同名处理",
                        items = policies.map { it.label },
                        selectedIndex = policies.indexOf(conflictPolicy).coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            val picked = policies[index]
                            runCatching {
                                ProviderPrefs.setUploadConflictPolicy(context, CloudProvider.CLOUD123, picked)
                            }.onSuccess {
                                conflictPolicy = picked
                                toast = "123云盘默认上传冲突策略已设为「${picked.label}」"
                            }.onFailure {
                                toast = it.message ?: "保存失败"
                            }
                        },
                    )
                }

                if (provider == CloudProvider.GUANGYA) {
                    SwitchPreference(
                        title = "大文件秒传校验（GCID / CID）",
                        summary = "上传大于 1MB 文件时先校验服务端秒传；关闭后直接分片上传至 OSS",
                        checked = flashUploadEnabled,
                        onCheckedChange = { enabled ->
                            runCatching {
                                ProviderPrefs.setGuangyaFlashUploadEnabled(context, enabled)
                            }.onSuccess {
                                flashUploadEnabled = enabled
                            }.onFailure {
                                toast = it.message ?: "保存失败"
                            }
                        },
                    )
                }
            }

            if (provider == CloudProvider.CLOUD123) {
                PreferenceGroup("123云盘专属功能") {
                    SwitchPreference(
                        title = "文件页显示保险箱入口",
                        summary = "关闭后隐藏文件列表顶部的保险箱卡片（也可长按底栏「文件」切换）",
                        checked = safeBoxVisible,
                        onCheckedChange = { visible ->
                            val next = DisplayPrefs.setSafeBoxEntryVisible(context, visible)
                            safeBoxVisible = next
                            onSafeBoxEntryChanged(next)
                        },
                    )
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.Computer,
                        title = "设备管理",
                        summary = if (isCurrent && loggedIn) "查看或下线 123云盘已登录终端" else "需在 123云盘登录激活状态下使用",
                        onClick = {
                            if (isCurrent && loggedIn) onOpenDevices()
                            else toast = "请先切换并登录123云盘"
                        },
                    )
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.MoreConnections,
                        title = "第三方挂载",
                        summary = if (isCurrent && loggedIn) "管理 WebDAV / 挂载目录" else "需在 123云盘登录激活状态下使用",
                        onClick = {
                            if (isCurrent && loggedIn) onOpenMount()
                            else toast = "请先切换并登录123云盘"
                        },
                    )
                    PreferenceEntry(
                        symbol = MiuixIcons.Symbol.CinematicEffect,
                        title = "臻影站点",
                        summary = if (isCurrent && loggedIn) "配置 123云盘臻影联动与目标目录" else "需在 123云盘登录激活状态下使用",
                        onClick = {
                            if (isCurrent && loggedIn) onOpenZy()
                            else toast = "请先切换并登录123云盘"
                        },
                    )
                }
            } else {
                val (protocolTitle, supportSummary, limitSummary) = when (provider) {
                    CloudProvider.GUANGYA -> Triple(
                        "光鸭云盘协议说明",
                        "扫码/短信登录、目录浏览与分类、GCID/CID 秒传、OSS 分片上传、磁力/HTTP/.torrent 离线、分享转存与秒传包导入导出",
                        "不提供保险箱、设备管理与第三方挂载；回收站仅支持「还原」与「清空回收站」，不支持单条彻底删除",
                    )
                    CloudProvider.PAN115 -> Triple(
                        "115网盘协议说明",
                        "扫码/Cookie 登录、目录浏览与搜索、回收站、增删改查、在线播放、下载、磁力离线选目录、分享转存、老乡聊天与在线 ED2K 计算",
                        "支持文件上传，暂不支持保险箱、设备管理与第三方挂载",
                    )
                    CloudProvider.BAIDU -> Triple(
                        "百度网盘协议说明",
                        "扫码/短信/网页/Cookie 登录（BDUSS + STOKEN）、目录浏览与搜索、回收站、增删改查、在线播放（支持 HLS 转码流）、下载、我的分享与他人分享转存",
                        "支持文件上传，暂不支持磁力离线下载、保险箱、设备管理与第三方挂载",
                    )
                    CloudProvider.PIKPAK -> Triple(
                        "PikPak 协议说明",
                        "密码/设备授权/Token 登录、目录浏览与搜索、回收站、增删改查、在线播放、下载、GCID 秒传上传、磁力离线与云端秒离预览、分享转存",
                        "不提供保险箱、设备管理与第三方挂载",
                    )
                    CloudProvider.QUARK -> Triple(
                        "夸克网盘协议说明",
                        "扫码/内置网页/Cookie 导入登录（__pus / __puus）、目录浏览与搜索、回收站、增删改查、下载、在线播放（大文件自动回退 HLS 转码流）、我的分享与 pan.quark.cn/s/... 分享转存",
                        "支持文件上传，公开网页/PC 协议暂不支持磁力离线下载；不提供保险箱、设备管理与第三方挂载",
                    )
                    CloudProvider.CLOUD123 -> Triple("", "", "")
                }
                PreferenceGroup(protocolTitle) {
                    BasicComponent(
                        title = "支持能力",
                        summary = supportSummary,
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                    BasicComponent(
                        title = "平台限制",
                        summary = limitSummary,
                        startAction = { PreferenceIcon(MiuixIcons.Symbol.Info) },
                    )
                }
            }

            PreferenceGroup("本云盘缓存") {
                BasicComponent(
                    title = "清理${provider.displayName}目录缓存",
                    summary = "清空该云盘的目录列表与递归体积缓存，不影响图片缓存或另一网盘数据",
                    enabled = !clearingCache,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Clear) },
                    onClick = {
                        if (clearingCache) return@BasicComponent
                        val targetAccount = account
                        if (targetAccount == null) {
                            toast = if (loggedIn) "切换到${provider.displayName}完成校验后可清理" else "当前未登录${provider.displayName}"
                            return@BasicComponent
                        }
                        clearingCache = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    FolderSizeStore.clear(targetAccount)
                                    FolderListingStore.cache.invalidateAccount(targetAccount)
                                    context.imageLoader.memoryCache?.clear()
                                }
                                toast = "已清理${provider.displayName}目录缓存"
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (error: Exception) {
                                toast = error.message ?: "缓存清理失败"
                            } finally {
                                clearingCache = false
                            }
                        }
                    },
                )
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}
