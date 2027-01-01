package com.cloud123.app.ui.resource

import android.net.Uri
import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols as S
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
) {
    val revision = ResourceSourcePrefs.revision
    val sources = remember(revision) { ResourceSourcePrefs.loadAll() }
    val whatsLinkBaseUrl = remember(revision) { ResourceSourcePrefs.loadWhatsLinkBaseUrl() }
    var editingSource by remember { mutableStateOf<ResourceSource?>(null) }
    var addingCustom by remember { mutableStateOf(false) }
    var showWhatsLinkDialog by remember { mutableStateOf(false) }
    var sitePage by remember { mutableStateOf<Boolean?>(null) }
    var reset by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ResourceSource?>(null) }
    var sourceToast by remember { mutableStateOf("") }

    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) {
            kotlinx.coroutines.delay(RESOURCE_TOAST_MS)
            sourceToast = ""
        }
    }

    Box(Modifier.fillMaxSize()) {
        val builtIns = sources.filter { it.builtIn }
        val custom = sources.filterNot { it.builtIn }
        if (sitePage != null) {
            val builtIn = sitePage == true
            val list = if (builtIn) builtIns else custom
            BackHandler { sitePage = null }
            PluginSurface(if (builtIn) "内置站点" else "自定义站点", { sitePage = null }, action = {
                if (!builtIn) PluginAction(S.add, "添加站点") { addingCustom = true }
            }) {
                if (list.isEmpty()) PluginGroup("自定义站点") {
                    PluginLine(S.add, "添加站点", hint = "支持 HTML 网页和 RSS 订阅源") { addingCustom = true }
                } else PluginGroup("已启用 " + list.count { it.enabled } + " 个，共 " + list.size + " 个") {
                    list.forEachIndexed { i, src ->
                        if (i != 0) PluginDivider(16)
                        PluginLine(null, src.name, hint = src.searchUrlTemplate.ifBlank { src.baseUrl }.substringAfter("://"),
                            checked = src.enabled, onToggle = { on ->
                                if (builtIn) ResourceSourcePrefs.updateBuiltIn(src.id, src.baseUrl, on)
                                else ResourceSourcePrefs.saveCustomSource(src.copy(enabled = on))
                            }) { editingSource = src }
                        if (ResourceSourcePrefs.hasSiteVerification(src.baseUrl)) {
                            Text("清除验证缓存", fontSize = 13.sp, color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    ResourceSourcePrefs.clearSiteVerification(src.baseUrl)
                                    sourceToast = "已清除 " + src.name + " 验证缓存"
                                }.padding(horizontal = 16.dp, vertical = 9.dp))
                        }
                        if (!builtIn) Text("删除站点", fontSize = 13.sp, color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.clickable { deleteTarget = src }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }
                if (builtIn) PluginNote("点站点名称可修改镜像域名。")
            }
        } else PluginPreferences(onClose) {
            PluginGroup("搜索站点") {
                PluginLine(S.gridView, "内置站点", builtIns.count { it.enabled }.toString() + " / " + builtIns.size + " 已启用",
                    hint = "启停站点、修改镜像和清除验证缓存") { sitePage = true }
                PluginDivider()
                PluginLine(S.addFolder, "自定义站点", hint = "添加 HTML 网页或 RSS 订阅源") { sitePage = false }
                PluginDivider()
                PluginLine(S.undo, "恢复默认域名") { reset = true }
            }
            PluginGroup("磁力内容预览") {
                PluginLine(S.image, "WhatsLink 接口", hint = whatsLinkBaseUrl) { showWhatsLinkDialog = true }
            }
        }
        if (reset || deleteTarget != null) {
            fun dismiss() { reset = false; deleteTarget = null }
            OverlayDialog(show = true, title = if (reset) "恢复默认域名？" else "删除站点？", onDismissRequest = ::dismiss) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(if (reset) "恢复内置搜索站点的默认域名和启停状态，保留自定义站点和其他插件配置。" else "将移除「" + deleteTarget?.name + "」。")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(text = "取消", onClick = ::dismiss, modifier = Modifier.weight(1f))
                        TextButton(text = "确认", onClick = {
                            if (reset) ResourceSourcePrefs.resetMagnetSites()
                            else deleteTarget?.let { ResourceSourcePrefs.deleteCustomSource(it.id) }
                            dismiss()
                        }, modifier = Modifier.weight(1f))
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
