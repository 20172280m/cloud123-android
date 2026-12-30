package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.LumenApi
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.files.CloudFolderPickerSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun LumenOptions(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
    openPluginImportSignal: Int = 0,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val lumenRevision = LumenCredentialStore.revision
    val lumenHasCreds = remember(lumenRevision) { LumenCredentialStore.hasCredentials() }
    val lumenBaseUrl = remember(lumenRevision) { LumenCredentialStore.loadBaseUrl() }
    val lumenFolderCount = remember(lumenRevision) { LumenCredentialStore.loadTargetFolderCount() }
    val lumenFolderSlots = remember(lumenRevision, lumenFolderCount) {
        LumenCredentialStore.loadTargetFolderSlots(lumenFolderCount)
    }
    var showLumenAccountDialog by remember { mutableStateOf(false) }
    var lumenAccountBusy by remember { mutableStateOf(false) }
    var lumenAccountError by remember { mutableStateOf("") }
    var lumenPickerSlotIndex by remember { mutableIntStateOf(-1) }
    var showMagnetSettings by remember { mutableStateOf(false) }
    var showEmbySettings by remember { mutableStateOf(false) }
    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    if (showMagnetSettings) {
        Box(Modifier.fillMaxSize().padding(bottom = bottomClearance)) {
            MagnetSettingsScreen(forPlayback = false, onClose = { showMagnetSettings = false }) {
                showMagnetSettings = false
                sourceToast = "磁力设置已保存"
            }
        }
        return
    }
    if (showEmbySettings) {
        com.cloud123.app.ui.settings.EmbySettingsScreen(onClose = { showEmbySettings = false })
        return
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "站源设置",
            onBack = onClose,
            compact = true,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            MagnetSettingsEntry { showMagnetSettings = true }
            PreferenceGroup("光影阁") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            lumenAccountError = ""
                            showLumenAccountDialog = true
                        }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "账号与站点",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = when {
                                LumenCredentialStore.isGuestMode() -> "游客模式 ›"
                                lumenHasCreds -> "已登录 ›"
                                else -> "未登录 ›"
                            },
                            color = if (lumenHasCreds) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = if (lumenHasCreds) {
                            "$lumenBaseUrl · 点击更新口令、站点或退出"
                        } else {
                            "$lumenBaseUrl · 点击输入访问口令登录"
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                LumenDefaultTransferSettingsBlock(
                    folderCount = lumenFolderCount,
                    folderSlotNames = lumenFolderSlots.map { it?.second.orEmpty() },
                    onFolderCountChange = { count ->
                        LumenCredentialStore.saveTargetFolderCount(count)
                        sourceToast = "光影阁默认同时转存目录已设为 $count 个"
                    },
                    onPickFolderAt = { slotIdx ->
                        if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                            sourceToast = "请先登录 123 云盘后再选择保存目录"
                        } else {
                            lumenPickerSlotIndex = slotIdx
                        }
                    },
                )
            }
        }

        if (sourceToast.isNotEmpty()) {
            CompactToastPill(
                message = sourceToast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = Space.md, end = Space.md, bottom = bottomClearance + 14.dp),
            )
        }
    }
    if (lumenPickerSlotIndex >= 0) {
        val slotIdx = lumenPickerSlotIndex
        CloudFolderPickerSheet(
            title = if (slotIdx == 0) "选择光影阁默认保存目录" else "选择光影阁保存目录 ${slotIdx + 1}",
            confirmText = if (slotIdx == 0) "设为默认目录" else "设为目录 ${slotIdx + 1}",
            backend = AppGraph.cloud123Files,
            onDismiss = { lumenPickerSlotIndex = -1 },
            onPick = { id, name ->
                sourceToast = saveLumenFolderSlotChecked(slotIdx, id, name)
            },
        )
    }

    if (showLumenAccountDialog) {
        LumenAccountSiteDialog(
            loggedIn = lumenHasCreds,
            busy = lumenAccountBusy,
            errorText = lumenAccountError,
            onDismiss = {
                showLumenAccountDialog = false
                lumenAccountError = ""
            },
            onSave = { newUrl, newPass ->
                lumenAccountError = ""
                if (newPass.isNotBlank()) {
                    lumenAccountBusy = true
                    scope.launch {
                        runCatching { LumenApi.login(newPass, newUrl) }
                            .onSuccess {
                                lumenAccountBusy = false
                                LumenApi.clearMemoryCache(context)
                                showLumenAccountDialog = false
                                sourceToast = if (lumenHasCreds) "已更新光影阁口令" else "已登录光影阁"
                            }
                            .onFailure { err ->
                                if (err is CancellationException) throw err
                                lumenAccountBusy = false
                                lumenAccountError = err.message ?: "登录失败，请检查站点地址与访问口令"
                            }
                    }
                } else {
                    LumenCredentialStore.saveBaseUrl(newUrl)
                    showLumenAccountDialog = false
                    sourceToast = "已保存光影阁站点地址"
                }
            },
            onLogout = {
                lumenAccountBusy = true
                lumenAccountError = ""
                scope.launch {
                    runCatching {
                        LumenApi.logout()
                        LumenApi.clearMemoryCache(context)
                    }
                    lumenAccountBusy = false
                    showLumenAccountDialog = false
                    sourceToast = "已清除光影阁口令与登录态"
                }
            },
        )
    }

}
