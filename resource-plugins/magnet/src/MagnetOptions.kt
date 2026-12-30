package com.cloud123.app.ui.resource

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.UUID

@Composable
internal fun MagnetOptions(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
    openPluginImportSignal: Int = 0,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val sources = remember(revision) { ResourceSourcePrefs.loadAll() }
    val whatsLinkBaseUrl = remember(revision) { ResourceSourcePrefs.loadWhatsLinkBaseUrl() }
    var editingSource by remember { mutableStateOf<ResourceSource?>(null) }
    var addingCustom by remember { mutableStateOf(false) }
    var showWhatsLinkDialog by remember { mutableStateOf(false) }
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
            actions = {
                PageIconButton(onClick = { addingCustom = true }) {
                    Icon(MiuixSymbols.add, "添加自定义站点")
                }
            },
        ) {
            MagnetSettingsEntry { showMagnetSettings = true }
            PreferenceGroup("磁力内容预览") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showWhatsLinkDialog = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "WhatsLink 接口",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text("编辑 ›", color = MiuixTheme.colorScheme.primary, fontSize = 12.sp)
                    }
                    Text(
                        whatsLinkBaseUrl,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            PreferenceGroup("磁力搜索内置站点（可点击修改镜像域名）") {
                sources.filter { it.builtIn }.forEach { src ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingSource = src }
                            .padding(horizontal = Space.md, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(src.name, color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(
                                text = if (src.enabled) "已启用" else "已停用",
                                color = if (src.enabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = src.baseUrl,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (ResourceSourcePrefs.hasSiteVerification(src.baseUrl)) {
                                Text(
                                    text = "已保存验证 · 清除",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier
                                        .clickable {
                                            ResourceSourcePrefs.clearSiteVerification(src.baseUrl)
                                            sourceToast = "已清除 ${src.name} 验证缓存"
                                        }
                                        .padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            val customs = sources.filter { !it.builtIn }
            if (customs.isNotEmpty()) {
                PreferenceGroup("自定义站点") {
                    customs.forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingSource = src }
                                .padding(horizontal = Space.md, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(src.name, color = MiuixTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    src.searchUrlTemplate.ifBlank { src.baseUrl },
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                "删除",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 12.5.sp,
                                modifier = Modifier
                                    .clickable { ResourceSourcePrefs.deleteCustomSource(src.id) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = "添加自定义站源",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = { addingCustom = true },
                )
                TextButton(
                    text = "恢复默认域名",
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = { ResourceSourcePrefs.resetBuiltIns() },
                )
            }

            Text(
                text = "说明：初版仅内置常规/动漫公共站点（未内置成人索引站）。若部分站点在当前网络不可达或触发 Cloudflare / 人机验证，可点击对应站点更换镜像域名，或使用搜索页的「浏览器」。",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = Space.md),
            )
            Spacer(Modifier.height(Space.md))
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
    if (showWhatsLinkDialog) {
        var url by remember { mutableStateOf(whatsLinkBaseUrl) }
        val trimmed = url.trim()
        val valid = trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "WhatsLink 预览接口",
            onDismissRequest = { showWhatsLinkDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    "用于在保存磁力弹窗中按需查询文件名、大小与预览截图",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                )
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = ResourceSourcePrefs.DEFAULT_WHATSLINK_URL,
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        "恢复默认",
                        onClick = {
                            ResourceSourcePrefs.saveWhatsLinkBaseUrl(ResourceSourcePrefs.DEFAULT_WHATSLINK_URL)
                            showWhatsLinkDialog = false
                            sourceToast = "已恢复默认 WhatsLink 接口"
                        },
                        colors = ButtonDefaults.textButtonColors(),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        "保存",
                        enabled = valid,
                        onClick = {
                            ResourceSourcePrefs.saveWhatsLinkBaseUrl(trimmed)
                            showWhatsLinkDialog = false
                            sourceToast = "已保存 WhatsLink 接口"
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    val editing = editingSource
    if (editing != null) {
        var url by remember(editing.id) { mutableStateOf(if (editing.builtIn) editing.baseUrl else editing.searchUrlTemplate.ifBlank { editing.baseUrl }) }
        var enabled by remember(editing.id) { mutableStateOf(editing.enabled) }
        val trimmedUrl = url.trim()
        val isValidHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true) ||
            trimmedUrl.startsWith("https://", ignoreCase = true)
        OverlayDialog(
            show = true,
            title = "编辑站源：${editing.name}",
            onDismissRequest = { editingSource = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                SwitchPreference(
                    title = "启用该站点",
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (editing.builtIn) "站点域名（镜像地址）" else "搜索 URL 模板（含 {q} 或 {query}）",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                    )
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        label = "https://...",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isValidHttpUrl && trimmedUrl.isNotEmpty()) {
                        Text(
                            "地址必须以 http:// 或 https:// 开头",
                            color = MiuixTheme.colorScheme.error,
                            fontSize = 11.sp,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { editingSource = null }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "保存",
                        enabled = isValidHttpUrl,
                        onClick = {
                            if (editing.builtIn) {
                                ResourceSourcePrefs.updateBuiltIn(editing.id, trimmedUrl, enabled)
                            } else {
                                val hasPlaceholder = "{q}" in trimmedUrl || "{query}" in trimmedUrl
                                val parsedBase = runCatching {
                                    val u = Uri.parse(trimmedUrl)
                                    if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                                        "${u.scheme}://${u.host}"
                                    } else {
                                        trimmedUrl.substringBefore('?').trimEnd('/')
                                    }
                                }.getOrDefault(trimmedUrl.substringBefore('?').trimEnd('/'))
                                ResourceSourcePrefs.saveCustomSource(
                                    editing.copy(
                                        baseUrl = parsedBase,
                                        searchUrlTemplate = if (hasPlaceholder) trimmedUrl else "",
                                        enabled = enabled,
                                    ),
                                )
                            }
                            editingSource = null
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (addingCustom) {
        var name by remember { mutableStateOf("") }
        var template by remember { mutableStateOf("") }
        var isRss by remember { mutableStateOf(false) }
        OverlayDialog(
            show = true,
            title = "添加自定义站源",
            onDismissRequest = { addingCustom = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("站点名称", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    TextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "例如：我的 RSS 站",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("搜索地址模板（支持 {q} 和 {page}）", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    TextField(
                        value = template,
                        onValueChange = { template = it },
                        label = "https://example.com/search?q={q}&page={page}",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OverlayDropdownPreference(
                    title = "解析格式",
                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
                    items = listOf("HTML 网页（提取磁力/Hash）", "RSS XML（解析 enclosure/infoHash）"),
                    selectedIndex = if (isRss) 1 else 0,
                    onSelectedIndexChange = { isRss = it == 1 },
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton("取消", onClick = { addingCustom = false }, colors = ButtonDefaults.textButtonColors(), modifier = Modifier.weight(1f))
                    TextButton(
                        "添加",
                        enabled = name.isNotBlank() && (
                            template.trim().startsWith("http://", ignoreCase = true) ||
                                template.trim().startsWith("https://", ignoreCase = true)
                            ),
                        onClick = {
                            val cleanTpl = template.trim()
                            val cleanBase = runCatching {
                                val u = Uri.parse(cleanTpl)
                                "${u.scheme}://${u.host}"
                            }.getOrDefault(cleanTpl)
                            ResourceSourcePrefs.saveCustomSource(
                                ResourceSource(
                                    id = "custom-${UUID.randomUUID().toString().take(8)}",
                                    name = name.trim(),
                                    baseUrl = cleanBase,
                                    parser = if (isRss) ResourceSiteParser.GENERIC_RSS else ResourceSiteParser.GENERIC_HTML,
                                    enabled = true,
                                    builtIn = false,
                                    searchUrlTemplate = cleanTpl,
                                ),
                            )
                            addingCustom = false
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
