package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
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
    openPluginImportSignal: Int = 0,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val mikanBaseUrl = remember(revision) { ResourceSourcePrefs.loadMikanBaseUrl() }
    val hgemeBaseUrl = remember(revision) { ResourceSourcePrefs.loadHgemeBaseUrl() }
    var editingPortal by remember { mutableStateOf<String?>(null) }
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
            PreferenceGroup("蜜柑计划") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingPortal = "mikan" }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("镜像域名", color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("番剧封面墙 ›", color = MiuixTheme.colorScheme.primary, fontSize = 12.sp)
                    }
                    Text(mikanBaseUrl, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        val isMikan = portal == "mikan"
        val presets = if (isMikan) ResourceSourcePrefs.MIKAN_MIRRORS else ResourceSourcePrefs.HGEME_MIRRORS
        var url by remember(portal) { mutableStateOf(if (isMikan) mikanBaseUrl else hgemeBaseUrl) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = if (isMikan) "蜜柑计划域名设置" else "观影默认节点设置",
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
                            if (isMikan) { ResourceSourcePrefs.saveMikanBaseUrl(trimmedUrl); com.cloud123.app.data.MikanApi.clearPreferredBase() }
                            else ResourceSourcePrefs.saveHgemeBaseUrl(trimmedUrl)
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
