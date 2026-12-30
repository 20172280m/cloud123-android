package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.ExtSourcePlugin
import com.cloud123.app.data.ExtSourcePluginEngine
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CatalogOptions(
    bottomClearance: Dp = 0.dp,
    onClose: () -> Unit,
    openPluginImportSignal: Int = 0,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val extCatalogEnabled = remember(revision) { ResourceSourcePrefs.isExtCatalogEnabled() }
    val extCatalogName = remember(revision) { ResourceSourcePrefs.loadExtCatalogName() }
    val extCatalogBaseUrl = remember(revision) { ResourceSourcePrefs.loadExtCatalogBaseUrl() }
    var showExtPluginDialog by remember { mutableStateOf(false) }
    LaunchedEffect(openPluginImportSignal) {
        if (openPluginImportSignal > 0) showExtPluginDialog = true
    }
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
            PreferenceGroup("扩展片库") {
                val extAutoTranslate = remember(revision) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
                val extImageXorDecode = remember(revision) { ResourceSourcePrefs.isExtImageXorDecodeEnabled() }
                val extPluginRaw = remember(revision) { ResourceSourcePrefs.loadExtPluginJson() }
                val extPluginEnabled = remember(revision) { ResourceSourcePrefs.isExtPluginEnabled() }
                val extPlugin = remember(extPluginRaw) {
                    if (extPluginRaw.isBlank()) null
                    else runCatching { ExtSourcePluginEngine.parse(extPluginRaw) }.getOrNull()
                }
                SwitchPreference(
                    title = "启用扩展片库板块",
                    summary = "开启后在资源库顶部显示插件片库板块，站点参数全部由已导入插件提供",
                    checked = extCatalogEnabled,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtCatalogEnabled(it)
                        sourceToast = if (it) "已开启「$extCatalogName」板块" else "已关闭扩展片库板块"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showExtPluginDialog = true }
                        .padding(horizontal = Space.md, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "数据源插件（站点参数由此导入）",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (extPlugin == null) "导入 ›" else "管理 ›",
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        text = when {
                            extPlugin == null -> "未导入 · 导入后自动接管站点域名、接口、图床与解码"
                            extPluginEnabled -> "已启用 · ${extPlugin.summaryText}"
                            else -> "已停用 · ${extPlugin.summaryText}"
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
                SwitchPreference(
                    title = "自动翻译外文标题",
                    summary = "优先复用「AI 字幕」配置，未配置时回退免费翻译并本地缓存",
                    checked = extAutoTranslate,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtTitleAutoTranslate(it)
                        sourceToast = if (it) "已开启自动翻译外文标题" else "已关闭自动翻译外文标题"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                SwitchPreference(
                    title = "自动解码单字节混淆图片",
                    summary = "仅作用于扩展片库：返回非标准图片字节时按首字节 XOR 尝试解码",
                    checked = extImageXorDecode,
                    onCheckedChange = {
                        ResourceSourcePrefs.saveExtImageXorDecodeEnabled(it)
                        sourceToast = if (it) "已开启单字节混淆图片解码" else "已关闭单字节混淆图片解码"
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                if (extPlugin != null) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = Space.md),
                        thickness = Control.hairline,
                        color = MiuixTheme.colorScheme.dividerLine,
                    )
                    Text(
                        text = buildString {
                            append("插件接口与图床已接管：")
                            append(extPlugin.baseUrl)
                        },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = 6.dp),
                    )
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
    if (showExtPluginDialog) {
        val savedRaw = remember(revision) { ResourceSourcePrefs.loadExtPluginJson() }
        val savedUrl = remember(revision) { ResourceSourcePrefs.loadExtPluginUrl() }
        val savedEnabled = remember(revision) { ResourceSourcePrefs.isExtPluginEnabled() }
        val savedPlugin = remember(savedRaw) {
            if (savedRaw.isBlank()) null
            else runCatching { ExtSourcePluginEngine.parse(savedRaw) }.getOrNull()
        }
        var importMode by remember { mutableIntStateOf(if (savedUrl.isNotBlank()) 1 else 0) }
        var jsonInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf(savedUrl) }
        var pluginBusy by remember { mutableStateOf(false) }
        var pluginError by remember { mutableStateOf("") }

        fun applyImportedPlugin(plugin: ExtSourcePlugin, sourceUrl: String) {
            ResourceSourcePrefs.saveExtPluginJson(plugin.rawJson)
            ResourceSourcePrefs.saveExtPluginUrl(sourceUrl)
            ResourceSourcePrefs.saveExtPluginEnabled(true)
            ResourceSourcePrefs.saveExtCatalogEnabled(true)
            ResourceSourcePrefs.saveExtCatalogName(plugin.name)
            ResourceSourcePrefs.saveExtCatalogBaseUrl(plugin.baseUrl)
            ResourceSourcePrefs.saveExtImageMirrorPrefix(plugin.image.mirrorPrefix)
            ResourceSourcePrefs.saveExtImageXorDecodeEnabled(plugin.image.xorDecode)
            showExtPluginDialog = false
            sourceToast = "已导入并启用「${plugin.name}」"
        }

        val docLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            pluginBusy = true
            pluginError = ""
            scope.launch {
                val parsed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                            com.cloud123.app.data.BoundedInput.read(
                                input,
                                ExtSourcePluginEngine.MAX_PLUGIN_BYTES.toLong(),
                            ) {}
                        } ?: error("无法读取所选文件")
                        ExtSourcePluginEngine.parse(bytes.toString(Charsets.UTF_8))
                    }
                }
                pluginBusy = false
                parsed.onSuccess { applyImportedPlugin(it, "") }
                    .onFailure { pluginError = it.message ?: "插件文件解析失败" }
            }
        }

        OverlayDialog(
            show = true,
            title = "数据源插件",
            onDismissRequest = { if (!pluginBusy) showExtPluginDialog = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                if (savedPlugin != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.sm))
                            .background(MiuixTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                savedPlugin.summaryText,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (savedEnabled) "已启用" else "已停用",
                                color = if (savedEnabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Text(
                            savedPlugin.baseUrl,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "端点：${savedPlugin.endpointCoverageLabel}",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(
                                if (savedEnabled) "停用" else "启用",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    ResourceSourcePrefs.saveExtPluginEnabled(!savedEnabled)
                                    sourceToast = if (!savedEnabled) "已启用插件" else "已停用插件，恢复网页模式"
                                },
                            )
                            if (savedUrl.isNotBlank()) {
                                Text(
                                    if (pluginBusy) "更新中…" else "更新订阅",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable(enabled = !pluginBusy) {
                                        pluginBusy = true
                                        pluginError = ""
                                        scope.launch {
                                            val res = runCatching { ExtSourcePluginEngine.fetchPluginFromUrl(savedUrl) }
                                            pluginBusy = false
                                            res.onSuccess { applyImportedPlugin(it, savedUrl) }
                                                .onFailure { pluginError = it.message ?: "更新订阅失败" }
                                        }
                                    },
                                )
                            }
                            Text(
                                "移除",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(enabled = !pluginBusy) {
                                    ResourceSourcePrefs.clearExtPlugin()
                                    sourceToast = "已移除数据源插件"
                                },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("粘贴 JSON", "订阅链接", "本地文件").forEachIndexed { idx, label ->
                        val selected = importMode == idx
                        Text(
                            text = label,
                            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(
                                    if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else MiuixTheme.colorScheme.secondaryContainer,
                                )
                                .clickable(enabled = !pluginBusy) {
                                    importMode = idx
                                    pluginError = ""
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                when (importMode) {
                    0 -> TextField(
                        value = jsonInput,
                        onValueChange = { jsonInput = it; pluginError = "" },
                        label = "粘贴 schemaVersion=1 的 JSON 插件内容",
                        useLabelAsPlaceholder = true,
                        singleLine = false,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 108.dp, max = 180.dp),
                    )
                    1 -> TextField(
                        value = urlInput,
                        onValueChange = { urlInput = it; pluginError = "" },
                        label = "https://example.test/plugin.json",
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else -> TextButton(
                        text = if (pluginBusy) "读取中…" else "选择本地 .json 插件文件",
                        enabled = !pluginBusy,
                        onClick = {
                            docLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (pluginError.isNotBlank()) {
                    Text(
                        text = pluginError,
                        color = MiuixTheme.colorScheme.error,
                        fontSize = 12.sp,
                    )
                }

                Text(
                    text = "复制空白插件模板",
                    color = MiuixTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable {
                            clipboard.setText(AnnotatedString(ExtSourcePluginEngine.TEMPLATE_JSON))
                            sourceToast = "已复制空白插件模板"
                        }
                        .padding(vertical = 2.dp),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        "关闭",
                        enabled = !pluginBusy,
                        onClick = { showExtPluginDialog = false },
                        colors = ButtonDefaults.textButtonColors(),
                        modifier = Modifier.weight(1f),
                    )
                    if (importMode != 2) {
                        TextButton(
                            if (pluginBusy) "导入中…" else "导入并启用",
                            enabled = !pluginBusy && (if (importMode == 0) jsonInput.isNotBlank() else urlInput.isNotBlank()),
                            onClick = {
                                pluginError = ""
                                if (importMode == 0) {
                                    runCatching { ExtSourcePluginEngine.parse(jsonInput) }
                                        .onSuccess { applyImportedPlugin(it, "") }
                                        .onFailure { pluginError = it.message ?: "插件 JSON 解析失败" }
                                } else {
                                    val cleanUrl = urlInput.trim()
                                    pluginBusy = true
                                    scope.launch {
                                        val res = runCatching { ExtSourcePluginEngine.fetchPluginFromUrl(cleanUrl) }
                                        pluginBusy = false
                                        res.onSuccess { applyImportedPlugin(it, cleanUrl) }
                                            .onFailure { pluginError = it.message ?: "拉取插件失败" }
                                    }
                                }
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
