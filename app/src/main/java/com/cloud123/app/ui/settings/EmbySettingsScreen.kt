package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.EmbyAuthMode
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.core.EmbySyncMeta
import com.cloud123.app.data.EmbyApi
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.EmbyLibraryView
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EmbySettingsScreen(onClose: () -> Unit) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val credRevision = EmbyCredentialStore.revision
    val savedConfig = remember(credRevision) { EmbyCredentialStore.loadConfig() }
    val syncMeta = remember(credRevision) { EmbyCredentialStore.loadSyncMeta() }
    val syncing = EmbyLibraryManager.syncing
    val syncError = EmbyLibraryManager.syncError

    var serverUrl by remember { mutableStateOf(savedConfig?.serverUrl.orEmpty()) }
    var authMode by remember { mutableStateOf(savedConfig?.authMode ?: EmbyAuthMode.API_KEY) }
    var apiKey by remember { mutableStateOf("") }
    var username by remember { mutableStateOf(savedConfig?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var showLibraryPicker by remember { mutableStateOf(false) }
    var libraryViews by remember(savedConfig?.serverUrl) { mutableStateOf<List<EmbyLibraryView>>(emptyList()) }
    var loadingViews by remember { mutableStateOf(false) }
    var viewsError by remember { mutableStateOf("") }
    var draftLibraryIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun loadViewsForPicker() {
        val cfg = savedConfig ?: return
        loadingViews = true
        viewsError = ""
        scope.launch {
            try {
                val views = EmbyApi.fetchLibraryViews(cfg)
                libraryViews = views
                val allIds = views.map { it.id }.toSet()
                val saved = cfg.selectedLibraryIds.filter { it in allIds }.toSet()
                draftLibraryIds = if (saved.isEmpty()) allIds else saved
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                viewsError = err.message ?: "获取媒体库列表失败"
            } finally {
                loadingViews = false
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    EmbySettingsContent(
        configured = savedConfig != null,
        savedServerName = savedConfig?.serverName.orEmpty(),
        savedServerVersion = savedConfig?.serverVersion.orEmpty(),
        savedServerUrl = savedConfig?.serverUrl.orEmpty(),
        savedAuthMode = savedConfig?.authMode ?: EmbyAuthMode.API_KEY,
        savedUsername = savedConfig?.username.orEmpty(),
        selectedLibraryIds = savedConfig?.selectedLibraryIds.orEmpty(),
        totalKnownLibraries = libraryViews.size,
        syncMeta = syncMeta,
        syncing = syncing,
        syncError = syncError,
        serverUrl = serverUrl,
        onServerUrlChange = { serverUrl = it; formError = "" },
        authMode = authMode,
        onAuthModeChange = { authMode = it; formError = "" },
        apiKey = apiKey,
        onApiKeyChange = { apiKey = it; formError = "" },
        username = username,
        onUsernameChange = { username = it; formError = "" },
        password = password,
        onPasswordChange = { password = it; formError = "" },
        testing = testing,
        formError = formError,
        toast = toast,
        onClose = onClose,
        onOpenLibraryPicker = {
            if (savedConfig == null) return@EmbySettingsContent
            showLibraryPicker = true
            if (libraryViews.isNotEmpty()) {
                val allIds = libraryViews.map { it.id }.toSet()
                val saved = savedConfig.selectedLibraryIds.filter { it in allIds }.toSet()
                draftLibraryIds = if (saved.isEmpty()) allIds else saved
                viewsError = ""
            } else {
                loadViewsForPicker()
            }
        },
        onTestAndSave = {
            if (testing) return@EmbySettingsContent
            val trimmedUrl = serverUrl.trim()
            if (trimmedUrl.isBlank()) {
                formError = "请输入 Emby 服务器地址"
                return@EmbySettingsContent
            }
            testing = true
            formError = ""
            scope.launch {
                try {
                    val result = when (authMode) {
                        EmbyAuthMode.API_KEY -> {
                            val keyToUse = apiKey.trim().ifBlank {
                                if (savedConfig?.authMode == EmbyAuthMode.API_KEY) savedConfig.token else ""
                            }
                            if (keyToUse.isBlank()) throw IllegalArgumentException("请输入 API 密钥")
                            EmbyApi.testApiKey(trimmedUrl, keyToUse)
                        }
                        EmbyAuthMode.PASSWORD -> {
                            val userToUse = username.trim()
                            if (userToUse.isBlank()) throw IllegalArgumentException("请输入用户名")
                            EmbyApi.authenticateByName(trimmedUrl, userToUse, password)
                        }
                    }
                    val ok = EmbyCredentialStore.saveConnection(
                        serverUrl = result.serverUrl,
                        authMode = authMode,
                        token = result.accessToken,
                        username = result.username,
                        userId = result.userId,
                        serverName = result.serverName,
                        serverVersion = result.serverVersion,
                    )
                    if (!ok) {
                        formError = "凭据加密保存失败，请重试"
                        return@launch
                    }
                    serverUrl = result.serverUrl
                    apiKey = ""
                    password = ""
                    val syncRes = EmbyLibraryManager.syncIndex(context)
                    toast = syncRes.fold(
                        onSuccess = { list -> "已连接「${result.serverName}」，已索引 ${list.size} 部影视" },
                        onFailure = { "已连接「${result.serverName}」，片库索引将在稍后重试" },
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    formError = err.message ?: "连接失败，请检查地址与凭据"
                } finally {
                    testing = false
                }
            }
        },
        onSyncNow = {
            if (syncing || testing) return@EmbySettingsContent
            scope.launch {
                val res = EmbyLibraryManager.syncIndex(context)
                toast = res.fold(
                    onSuccess = { list -> "同步完成：共 ${list.size} 部影视" },
                    onFailure = { err -> err.message ?: "同步片库失败" },
                )
            }
        },
        onRequestClear = { confirmClear = true },
    )

    if (showLibraryPicker) {
        EmbyLibraryPickerSheet(
            views = libraryViews,
            selectedIds = draftLibraryIds,
            loading = loadingViews,
            error = viewsError,
            onToggle = { id ->
                draftLibraryIds = if (id in draftLibraryIds) draftLibraryIds - id else draftLibraryIds + id
            },
            onSelectAll = { draftLibraryIds = libraryViews.map { it.id }.toSet() },
            onClearAll = { draftLibraryIds = emptySet() },
            onRetry = { loadViewsForPicker() },
            onDismiss = { showLibraryPicker = false },
            onConfirm = {
                val allIds = libraryViews.map { it.id }.toSet()
                val toSave = if (allIds.isNotEmpty() && draftLibraryIds.containsAll(allIds)) {
                    emptySet()
                } else {
                    draftLibraryIds
                }
                showLibraryPicker = false
                EmbyCredentialStore.saveSelectedLibraryIds(toSave)
                scope.launch {
                    val res = EmbyLibraryManager.syncIndex(context)
                    toast = res.fold(
                        onSuccess = { list ->
                            val scopeLabel = if (toSave.isEmpty()) "全部媒体库" else "${toSave.size} 个媒体库"
                            "已切换为$scopeLabel，共索引 ${list.size} 部影视"
                        },
                        onFailure = { err -> err.message ?: "同步片库失败" },
                    )
                }
            },
        )
    }

    if (confirmClear) {
        OverlayDialog(
            show = true,
            title = "清除 Emby 配置",
            summary = "将清除已保存的服务器地址、加密凭据及本机片库索引缓存，不影响 Emby 服务器本身。",
            onDismissRequest = { confirmClear = false },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "取消",
                    colors = ButtonDefaults.textButtonColors(),
                    onClick = { confirmClear = false },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "确认清除",
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.error.copy(alpha = 0.14f),
                        textColor = MiuixTheme.colorScheme.error,
                    ),
                    onClick = {
                        confirmClear = false
                        EmbyCredentialStore.clearAll()
                        EmbyLibraryManager.clearCache(context)
                        serverUrl = ""
                        apiKey = ""
                        username = ""
                        password = ""
                        formError = ""
                        toast = "已清除 Emby 配置"
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun EmbySettingsContent(
    configured: Boolean,
    savedServerName: String,
    savedServerVersion: String,
    savedServerUrl: String,
    savedAuthMode: EmbyAuthMode,
    savedUsername: String,
    selectedLibraryIds: Set<String> = emptySet(),
    totalKnownLibraries: Int = 0,
    syncMeta: EmbySyncMeta,
    syncing: Boolean,
    syncError: String,
    serverUrl: String,
    onServerUrlChange: (String) -> Unit,
    authMode: EmbyAuthMode,
    onAuthModeChange: (EmbyAuthMode) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    testing: Boolean,
    formError: String,
    toast: String,
    onClose: () -> Unit,
    onOpenLibraryPicker: () -> Unit = {},
    onTestAndSave: () -> Unit,
    onSyncNow: () -> Unit,
    onRequestClear: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val emerald = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    var showSecret by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "Emby 媒体库",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            if (configured) {
                PreferenceGroup("连接与片库索引") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.md, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(emerald),
                            )
                            Text(
                                text = savedServerName.ifBlank { "Emby 服务器" },
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (savedServerVersion.isNotBlank()) {
                                Text(
                                    text = "v$savedServerVersion",
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }

                        val authDesc = when (savedAuthMode) {
                            EmbyAuthMode.API_KEY -> "API 密钥认证"
                            EmbyAuthMode.PASSWORD -> if (savedUsername.isNotBlank()) "账号：$savedUsername" else "账号令牌认证"
                        }
                        Text(
                            text = "$savedServerUrl  ·  $authDesc",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val countLine = if (syncMeta.totalCount > 0) {
                                    "电影 ${syncMeta.movieCount} 部 · 剧集 ${syncMeta.seriesCount} 部"
                                } else {
                                    "尚未建立片库索引"
                                }
                                Text(
                                    text = countLine,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                val timeLine = if (syncMeta.lastSyncAtMs > 0L) {
                                    "上次同步：${formatSyncTime(syncMeta.lastSyncAtMs)}"
                                } else {
                                    "同步后可在资源库海报墙直接显示「在库」角标"
                                }
                                Text(
                                    text = timeLine,
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .clickable(enabled = !syncing && !testing, onClick = onSyncNow)
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (syncing) {
                                    CircularProgressIndicator(
                                        size = 12.dp,
                                        strokeWidth = 1.6.dp,
                                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                            foregroundColor = MiuixTheme.colorScheme.primary,
                                        ),
                                    )
                                } else {
                                    Icon(
                                        MiuixSymbols.refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = MiuixTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = if (syncing) "同步中" else "立即同步",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.primary,
                                )
                            }
                        }

                        val scopeSummary = when {
                            selectedLibraryIds.isEmpty() -> "全部媒体库"
                            totalKnownLibraries > 0 -> "已选 ${selectedLibraryIds.size} / $totalKnownLibraries 个"
                            else -> "已选 ${selectedLibraryIds.size} 个媒体库"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                                .clickable(enabled = !syncing && !testing, onClick = onOpenLibraryPicker)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                MiuixSymbols.filter,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = "索引范围",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = scopeSummary,
                                fontSize = 12.sp,
                                color = if (selectedLibraryIds.isEmpty()) {
                                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                                } else {
                                    MiuixTheme.colorScheme.primary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                MiuixSymbols.chevronForward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
                            )
                        }

                        if (syncError.isNotBlank()) {
                            Text(
                                text = syncError,
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            PreferenceGroup(if (configured) "修改服务器配置" else "连接 Emby 服务器") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "连接后，浏览光影阁、观影、蜜柑计划时可自动提示 Emby 是否已收录及库内版本规格，方便决定是否转存或洗版。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        lineHeight = 17.sp,
                    )

                    TextField(
                        value = serverUrl,
                        onValueChange = onServerUrlChange,
                        label = "地址，如 http://192.168.1.10:8096",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        EmbyAuthMode.entries.forEach { mode ->
                            val selected = mode == authMode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(
                                        if (selected) MiuixTheme.colorScheme.surface
                                        else Color.Transparent,
                                    )
                                    .clickable { onAuthModeChange(mode) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }

                    when (authMode) {
                        EmbyAuthMode.API_KEY -> {
                            TextField(
                                value = apiKey,
                                onValueChange = onApiKeyChange,
                                label = if (configured && savedAuthMode == EmbyAuthMode.API_KEY) {
                                    "已保存密钥（留空保留，输入覆盖）"
                                } else {
                                    "Emby API 密钥"
                                },
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .clickable { showSecret = !showSecret }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            if (showSecret) MiuixSymbols.hide else MiuixSymbols.show,
                                            contentDescription = if (showSecret) "隐藏" else "显示",
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "在 Emby「控制台 → API 密钥」创建，仅加密存本机。",
                                fontSize = 11.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        EmbyAuthMode.PASSWORD -> {
                            TextField(
                                value = username,
                                onValueChange = onUsernameChange,
                                label = "用户名",
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextField(
                                value = password,
                                onValueChange = onPasswordChange,
                                label = "密码（可留空，取决于账号设置）",
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .clickable { showSecret = !showSecret }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Icon(
                                            if (showSecret) MiuixSymbols.hide else MiuixSymbols.show,
                                            contentDescription = if (showSecret) "隐藏" else "显示",
                                            modifier = Modifier.size(18.dp),
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "适合自建服普通账号或公益服，登录仅在本机换取加密访问令牌，不留存明文密码。",
                                fontSize = 11.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }

                    if (formError.isNotBlank()) {
                        Text(
                            text = formError,
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }

                    val canSubmit = !testing && serverUrl.isNotBlank() && when (authMode) {
                        EmbyAuthMode.API_KEY -> apiKey.isNotBlank() || (configured && savedAuthMode == EmbyAuthMode.API_KEY)
                        EmbyAuthMode.PASSWORD -> username.isNotBlank()
                    }
                    Button(
                        onClick = onTestAndSave,
                        enabled = canSubmit,
                        modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                        insideMargin = PaddingValues(horizontal = Space.md, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.primary),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            if (testing) {
                                CircularProgressIndicator(
                                    size = 14.dp,
                                    strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                        foregroundColor = MiuixTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                            Text(
                                text = if (testing) "正在验证并同步片库…" else "测试连接并保存",
                                fontSize = FontSize.sub,
                                fontWeight = FontWeight.Medium,
                                color = if (canSubmit || testing) {
                                    MiuixTheme.colorScheme.onPrimary
                                } else {
                                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                                },
                            )
                        }
                    }
                }
            }

            if (configured) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md),
                    contentAlignment = Alignment.Center,
                ) {
                    TextButton(
                        text = "清除 Emby 配置与本地索引",
                        onClick = onRequestClear,
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.error,
                        ),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}

@Composable
internal fun EmbyLibraryPickerSheet(
    views: List<EmbyLibraryView>,
    selectedIds: Set<String>,
    loading: Boolean,
    error: String,
    onToggle: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppSheet(onDismiss = onDismiss, scrollable = false) {
        EmbyLibraryPickerContent(
            views = views,
            selectedIds = selectedIds,
            loading = loading,
            error = error,
            onToggle = onToggle,
            onSelectAll = onSelectAll,
            onClearAll = onClearAll,
            onRetry = onRetry,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
        )
    }
}

@Composable
internal fun EmbyLibraryPickerContent(
    views: List<EmbyLibraryView>,
    selectedIds: Set<String>,
    loading: Boolean,
    error: String,
    onToggle: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearAll: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    val canConfirm = !loading && error.isBlank() && views.isNotEmpty() && selectedIds.isNotEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "选择索引媒体库",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!loading && error.isBlank() && views.isNotEmpty()) {
                Text(
                    text = "全选",
                    fontSize = 13.sp,
                    color = primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onSelectAll)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text(
                    text = "清空",
                    fontSize = 13.sp,
                    color = muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onClearAll)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        Text(
            text = "仅影响海报墙「在库」角标；详情页仍查全库防漏判。",
            fontSize = 12.sp,
            color = muted,
            lineHeight = 16.sp,
        )

        when {
            loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        size = 16.dp,
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = primary),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("正在读取媒体库…", fontSize = FontSize.sub, color = muted)
                }
            }
            error.isNotBlank() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.error)
                    TextButton(
                        text = "重试",
                        onClick = onRetry,
                        colors = ButtonDefaults.textButtonColors(
                            color = primary.copy(alpha = 0.12f),
                            textColor = primary,
                        ),
                    )
                }
            }
            views.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("未找到可用的影视媒体库", fontSize = FontSize.sub, color = muted)
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.03f)),
                ) {
                    itemsIndexed(views, key = { _, v -> v.id }) { index, view ->
                        val checked = view.id in selectedIds
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggle(view.id) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .then(
                                            if (checked) {
                                                Modifier.background(primary)
                                            } else {
                                                Modifier.border(
                                                    1.4.dp,
                                                    muted.copy(alpha = 0.45f),
                                                    RoundedCornerShape(6.dp),
                                                )
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (checked) {
                                        Icon(
                                            MiuixSymbols.ok,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = MiuixTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                                Text(
                                    text = view.name,
                                    fontSize = 14.sp,
                                    fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = view.typeLabel,
                                    fontSize = 11.5.sp,
                                    color = muted,
                                )
                            }
                            if (index < views.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 46.dp)
                                        .height(0.5.dp)
                                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(),
                modifier = Modifier.weight(1f),
            )
            val confirmLabel = when {
                views.isNotEmpty() && selectedIds.isEmpty() -> "请至少选 1 个"
                views.isNotEmpty() && selectedIds.size == views.size -> "保存全部并同步"
                views.isNotEmpty() -> "保存并同步（${selectedIds.size}）"
                else -> "保存并同步"
            }
            TextButton(
                text = confirmLabel,
                onClick = onConfirm,
                enabled = canConfirm,
                colors = ButtonDefaults.textButtonColors(
                    color = if (canConfirm) primary else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    textColor = if (canConfirm) MiuixTheme.colorScheme.onPrimary else muted,
                ),
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

private fun formatSyncTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
    }.getOrDefault("")
}
