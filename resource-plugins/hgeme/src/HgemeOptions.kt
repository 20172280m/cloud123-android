package com.cloud123.app.ui.resource

import android.net.Uri
import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols as S
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import com.cloud123.app.core.HgemeCredentialStore
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HgemeOptions(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val hgemeBaseUrl = remember(revision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    val hgemeHost = remember(hgemeBaseUrl) {
        runCatching { Uri.parse(hgemeBaseUrl).host }.getOrNull().orEmpty().ifBlank { hgemeBaseUrl }
    }
    val hgemeCredRevision = HgemeCredentialStore.revision
    val hgemeHasCreds = remember(hgemeCredRevision) { HgemeCredentialStore.hasSaved() }
    val hgemeSavedUser = remember(hgemeCredRevision) { HgemeCredentialStore.loadUsername() }
    val hgemeSpeedTesting = HgemeSpeedState.testing
    val hgemeSpeedResults = HgemeSpeedState.results
    var editingPortal by remember { mutableStateOf<String?>(null) }
    var showHgemeSpeedDialog by remember { mutableStateOf(false) }
    var showHgemeCredDialog by remember { mutableStateOf(false) }

    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    Box(Modifier.fillMaxSize()) {
        PluginPreferences(onClose) {
            val nodes = ResourceSourcePrefs.HGEME_MIRRORS
            val current = hgemeBaseUrl.trimEnd('/')
            val preferred = nodes.firstOrNull { it.second.trimEnd('/').equals(current, true) }
                ?: (hgemeHost to hgemeBaseUrl)
            val shortlist = (listOf(preferred) + nodes.drop(1)).distinctBy { it.second }.take(3)
            PluginGroup("节点与镜像", if (hgemeSpeedTesting) "测速中…" else "测速", {
                if (!hgemeSpeedTesting) HgemeSpeedState.start(scope)
            }) {
                shortlist.forEachIndexed { index, (label, url) ->
                    if (index > 0) PluginDivider(16)
                    val ping = hgemeSpeedResults[url]
                    val latency = ping?.latencyMs?.let { "$it ms" } ?: when {
                        ping != null -> "不可用"
                        url == nodes.first().second -> "自动选择"
                        hgemeSpeedTesting -> "测速中…"
                        else -> ""
                    }
                    PluginLine(null, label.substringBefore(" ("), latency, selected = url == preferred.second) {
                        ResourceSourcePrefs.saveHgemeBaseUrl(url)
                    }
                }
                PluginDivider(16)
                PluginLine(S.link, "全部节点与镜像") { showHgemeSpeedDialog = true }
            }
            PluginGroup("登录") {
                PluginLine(S.profileOutline, "账号密码", if (hgemeHasCreds) "已保存" else "未设置",
                    hint = if (hgemeHasCreds) hgemeSavedUser.ifBlank { "已在本机加密保存" } else "切换节点时自动填入登录信息") { showHgemeCredDialog = true }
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
    if (showHgemeSpeedDialog) {
        HgemeSpeedTestDialog(
            activeBase = hgemeBaseUrl,
            speedTesting = hgemeSpeedTesting,
            speedResults = hgemeSpeedResults,
            onRetest = { HgemeSpeedState.start(scope) },
            onSelectNode = { url ->
                ResourceSourcePrefs.saveHgemeBaseUrl(url)
                showHgemeSpeedDialog = false
                val pickedHost = runCatching { Uri.parse(url).host }.getOrNull().orEmpty().ifBlank { url }
                sourceToast = "已切换观影节点：$pickedHost"
            },
            onDismiss = { showHgemeSpeedDialog = false },
            onCustomDomain = {
                showHgemeSpeedDialog = false
                editingPortal = "hgeme"
            },
        )
    }

    if (showHgemeCredDialog) {
        HgemeAccountCredentialDialog(
            onDismiss = { showHgemeCredDialog = false },
            onSaved = {
                showHgemeCredDialog = false
                sourceToast = "已保存观影账号密码，登录页将自动填入"
            },
            onCleared = {
                showHgemeCredDialog = false
                sourceToast = "已清除观影账号密码"
            },
            onError = { msg -> sourceToast = msg },
        )
    }

    val portal = editingPortal
    if (portal != null) {
        val presets = ResourceSourcePrefs.HGEME_MIRRORS
        var url by remember(portal) { mutableStateOf(hgemeBaseUrl) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "观影默认节点设置",
            onDismissRequest = { editingPortal = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = "https://...",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("快捷节点", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.5.sp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presets.forEach { (label, presetUrl) ->
                            ToolbarPill(label.substringBefore(" ("), enabled = true) { url = presetUrl }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { editingPortal = null }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "保存",
                        enabled = isValidHttpUrl,
                        onClick = {
                            ResourceSourcePrefs.saveHgemeBaseUrl(trimmedUrl)
                            editingPortal = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
