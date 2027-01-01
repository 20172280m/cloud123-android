package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols as S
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
) {
    val context = LocalContext.current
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

    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    Box(Modifier.fillMaxSize()) {
        PluginPreferences(onClose) {
            PluginGroup("访问") {
                val status = when {
                    LumenCredentialStore.isGuestMode() -> "游客模式"
                    lumenHasCreds -> "已登录"
                    else -> "未登录"
                }
                PluginLine(S.profileOutline, "账号与站点", status,
                    hint = lumenBaseUrl.ifBlank { "修改站点地址或使用口令登录" }) {
                    lumenAccountError = ""
                    showLumenAccountDialog = true
                }
            }
            PluginGroup("123 云盘转存") {
                LumenDefaultTransferSettingsBlock(
                    folderCount = lumenFolderCount,
                    folderSlotNames = lumenFolderSlots.map { it?.second.orEmpty() },
                    onFolderCountChange = { LumenCredentialStore.saveTargetFolderCount(it) },
                    onPickFolderAt = { slotIdx ->
                        if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
                            sourceToast = "请先登录 123 云盘后再选择保存目录"
                        } else lumenPickerSlotIndex = slotIdx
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
