package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import com.cloud123.app.ui.theme.MiuixSymbols as S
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
internal fun CatalogOptions(onClose: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val revision = ResourceSourcePrefs.revision
    val savedRaw = remember(revision) { ResourceSourcePrefs.loadExtPluginJson() }
    val savedUrl = remember(revision) { ResourceSourcePrefs.loadExtPluginUrl() }
    val savedEnabled = remember(revision) { ResourceSourcePrefs.isExtPluginEnabled() }
    val savedPlugin = remember(savedRaw) { runCatching { ExtSourcePluginEngine.parse(savedRaw) }.getOrNull() }
    var importMode by remember { mutableIntStateOf(-1) }
    var pluginBusy by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var sourceToast by remember { mutableStateOf("") }
    var pluginError by remember { mutableStateOf("") }
    LaunchedEffect(sourceToast) {
        if (sourceToast.isNotEmpty()) { android.widget.Toast.makeText(context, sourceToast, android.widget.Toast.LENGTH_SHORT).show(); sourceToast = "" }
    }
    BackHandler { if (!pluginBusy) onClose() }
    fun applyImportedPlugin(plugin: ExtSourcePlugin, sourceUrl: String) {
        ResourceSourcePrefs.saveExtPluginJson(plugin.rawJson)
        ResourceSourcePrefs.saveExtPluginUrl(sourceUrl)
        ResourceSourcePrefs.saveExtPluginEnabled(true)
        ResourceSourcePrefs.saveExtCatalogEnabled(true)
        ResourceSourcePrefs.saveExtCatalogName(plugin.name)
        ResourceSourcePrefs.saveExtCatalogBaseUrl(plugin.baseUrl)
        ResourceSourcePrefs.saveExtImageMirrorPrefix(plugin.image.mirrorPrefix)
        ResourceSourcePrefs.saveExtImageXorDecodeEnabled(plugin.image.xorDecode)
        importMode = -1
        pluginError = ""
        sourceToast = "已导入并启用「" + plugin.name + "」"
    }
    fun fetch(url: String) {
        pluginBusy = true
        pluginError = ""
        scope.launch {
            try { applyImportedPlugin(ExtSourcePluginEngine.fetchPluginFromUrl(url), url) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { pluginError = e.message ?: "拉取插件失败" }
            finally { pluginBusy = false }
        }
    }
    PluginSurface("数据源插件", { if (!pluginBusy) onClose() }) {
        if (savedPlugin != null) {
            PluginGroup("当前站源") {
                PluginLine(S.gridView, "启用数据源", hint = savedPlugin.summaryText, checked = savedEnabled) {
                    if (!pluginBusy) ResourceSourcePrefs.saveExtPluginEnabled(!savedEnabled)
                }
                if (savedUrl.isNotBlank()) {
                    PluginDivider()
                    PluginLine(S.refresh, if (pluginBusy) "更新中…" else "更新订阅", enabled = !pluginBusy) { fetch(savedUrl) }
                }
                PluginDivider()
                PluginLine(S.remove1, "移除数据源", enabled = !pluginBusy) { remove = true }
            }
            PluginNote(savedPlugin.baseUrl + "\n" + savedPlugin.endpointCoverageLabel)
        }
        PluginGroup("导入数据源") {
            listOf("粘贴 JSON", "订阅链接", "本地文件").forEachIndexed { i, label ->
                if (i > 0) PluginDivider()
                PluginLine(listOf(S.paste, S.link, S.folder)[i], label, enabled = !pluginBusy) { importMode = i; pluginError = "" }
            }
        }
        if (pluginError.isNotEmpty() && importMode < 0) PluginNote(pluginError, error = true)
    }
    if (remove) OverlayDialog(show = true, title = "移除数据源？", onDismissRequest = { remove = false }) {
        Column {
            Text("移除当前站源配置，之后需重新导入。")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { remove = false })
                TextButton(text = "移除", modifier = Modifier.weight(1f), onClick = {
                    ResourceSourcePrefs.clearExtPlugin(); remove = false; pluginError = ""
                })
            }
        }
    }
    if (importMode >= 0) {
        var jsonInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf(savedUrl) }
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
            title = listOf("粘贴 JSON", "订阅链接", "本地文件")[importMode],
            onDismissRequest = { if (!pluginBusy) importMode = -1 },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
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
                        onClick = { importMode = -1 },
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
                                    fetch(urlInput.trim())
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
