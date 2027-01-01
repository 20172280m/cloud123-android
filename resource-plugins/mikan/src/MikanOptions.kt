package com.cloud123.app.ui.resource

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
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MikanOptions(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
) {
    val revision = ResourceSourcePrefs.revision
    val mikanBaseUrl = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    var editingPortal by remember { mutableStateOf<String?>(null) }

    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    Box(Modifier.fillMaxSize()) {
        PluginPreferences(onClose) {
            PluginGroup("番剧封面墙") {
                PluginLine(S.link, "镜像域名", mikanBaseUrl.substringAfter("://")) { editingPortal = "mikan" }
            }
            PluginGroup("快捷节点") {
                ResourceSourcePrefs.MIKAN_MIRRORS.forEachIndexed { index, (name, url) ->
                    if (index > 0) PluginDivider(16)
                    PluginLine(null, name.substringBefore(" (").removePrefix("蜜柑"), hint = url.substringAfter("://"),
                        selected = mikanBaseUrl.trimEnd('/').equals(url.trimEnd('/'), true)) {
                        ResourceSourcePrefs.saveMikanBaseUrl(url)
                        com.cloud123.app.data.MikanApi.clearPreferredBase()
                    }
                }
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
    val portal = editingPortal
    if (portal != null) {
        val presets = ResourceSourcePrefs.MIKAN_MIRRORS
        var url by remember(portal) { mutableStateOf(mikanBaseUrl) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "蜜柑计划域名设置",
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
                            ResourceSourcePrefs.saveMikanBaseUrl(trimmedUrl)
                            com.cloud123.app.data.MikanApi.clearPreferredBase()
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
