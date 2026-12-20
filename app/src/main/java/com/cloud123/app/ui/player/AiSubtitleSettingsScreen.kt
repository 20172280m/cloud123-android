package com.cloud123.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.AiSubtitleConfig
import com.cloud123.app.core.AiSubtitlePrefs
import com.cloud123.app.core.PlayerLanguage
import com.cloud123.app.core.PlayerSettings
import com.cloud123.app.data.AiSubtitleTranslator
import com.cloud123.app.data.AiTranslationOptions
import com.cloud123.app.data.SubtitleCleaner
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val AI_TARGET_LANGS = listOf(
    PlayerLanguage.ZH,
    PlayerLanguage.EN,
    PlayerLanguage.JA,
    PlayerLanguage.KO,
)

private const val PREVIEW_SAMPLE_RAW = "Uh, [laughs] well, hello there!"

/**
 * AI 字幕翻译独立设置页：
 * 支持自定义 OpenAI 兼容接口（BYOK）、常用服务商一键填充、双语/仅译文、去除语气词与去除听障词（SDH）开关及实时预览测试。
 */
@Composable
fun AiSubtitleSettingsScreen(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    val initialConfig = remember { AiSubtitlePrefs.load() }
    var baseUrl by remember { mutableStateOf(initialConfig.baseUrl) }
    var apiKey by remember { mutableStateOf(initialConfig.apiKey) }
    var model by remember { mutableStateOf(initialConfig.model) }
    var showApiKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf("") }
    var testError by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    BackHandler { onClose() }

    // 读 revision 让即时开关切换后重组
    val unused = revision
    val enabled = PlayerSettings.aiSubtitleEnabled
    val bilingual = PlayerSettings.aiSubtitleBilingual
    val removeFillers = PlayerSettings.aiSubtitleRemoveFillers
    val removeSdh = PlayerSettings.aiSubtitleRemoveSdh
    val targetLang = PlayerSettings.aiSubtitleTargetLang

    fun saveConfig(): AiSubtitleConfig {
        val next = AiSubtitleConfig(baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = model.trim())
        AiSubtitlePrefs.save(next)
        return next
    }

    AiSubtitleSettingsContent(
        onClose = onClose,
        enabled = enabled,
        onEnabledChange = {
            PlayerSettings.aiSubtitleEnabled = it
            revision += 1
        },
        bilingual = bilingual,
        onBilingualChange = {
            PlayerSettings.aiSubtitleBilingual = it
            revision += 1
        },
        targetLang = targetLang,
        onTargetLangChange = {
            PlayerSettings.aiSubtitleTargetLang = it
            revision += 1
        },
        removeFillers = removeFillers,
        onRemoveFillersChange = {
            PlayerSettings.aiSubtitleRemoveFillers = it
            revision += 1
        },
        removeSdh = removeSdh,
        onRemoveSdhChange = {
            PlayerSettings.aiSubtitleRemoveSdh = it
            revision += 1
        },
        baseUrl = baseUrl,
        onBaseUrlChange = { baseUrl = it },
        apiKey = apiKey,
        onApiKeyChange = { apiKey = it },
        model = model,
        onModelChange = { model = it },
        showApiKey = showApiKey,
        onToggleShowApiKey = { showApiKey = !showApiKey },
        testing = testing,
        testMessage = testMessage,
        testError = testError,
        toast = toast,
        onApplyPreset = { presetId ->
            val preset = AiSubtitlePrefs.PRESETS.firstOrNull { it.id == presetId } ?: return@AiSubtitleSettingsContent
            baseUrl = preset.baseUrl
            model = preset.defaultModel
            toast = "已填入 ${preset.label} 预设"
        },
        onSave = {
            saveConfig()
            toast = "已保存 AI 字幕接口配置"
        },
        onTest = {
            if (testing) return@AiSubtitleSettingsContent
            val saved = saveConfig()
            testing = true
            testError = false
            testMessage = "正在测试连接并翻译示例句…"
            scope.launch {
                try {
                    val result = AiSubtitleTranslator.testConnection(
                        config = saved,
                        options = AiTranslationOptions(
                            targetLang = targetLang,
                            removeFillers = removeFillers,
                            removeSdh = removeSdh,
                        ),
                    )
                    testError = false
                    testMessage = "连接成功：$result"
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    testError = true
                    testMessage = error.message ?: "连接失败"
                } finally {
                    testing = false
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiSubtitleSettingsContent(
    onClose: () -> Unit,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    bilingual: Boolean,
    onBilingualChange: (Boolean) -> Unit,
    targetLang: PlayerLanguage,
    onTargetLangChange: (PlayerLanguage) -> Unit,
    removeFillers: Boolean,
    onRemoveFillersChange: (Boolean) -> Unit,
    removeSdh: Boolean,
    onRemoveSdhChange: (Boolean) -> Unit,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    model: String,
    onModelChange: (String) -> Unit,
    showApiKey: Boolean,
    onToggleShowApiKey: () -> Unit,
    testing: Boolean,
    testMessage: String,
    testError: Boolean,
    toast: String,
    onApplyPreset: (String) -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
) {
    val cleanedPreview = remember(removeFillers, removeSdh) {
        SubtitleCleaner.cleanSubtitleText(PREVIEW_SAMPLE_RAW, removeFillers, removeSdh)
    }
    val displayModes = listOf("双语对照（译文在上）", "仅译文")
    val langItems = AI_TARGET_LANGS.map { it.label }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "AI 字幕翻译",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            if (toast.isNotBlank()) {
                PageMessage(message = toast, modifier = Modifier.padding(horizontal = Space.md))
            }

            PreferenceGroup("翻译与过滤") {
                SwitchPreference(
                    title = "开启 AI 字幕翻译",
                    summary = "翻译内封/外挂/本地文本字幕；PGS 位图字幕暂不支持",
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
                OverlayDropdownPreference(
                    title = "显示模式",
                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
                    items = displayModes,
                    selectedIndex = if (bilingual) 0 else 1,
                    onSelectedIndexChange = { idx -> onBilingualChange(idx == 0) },
                )
                OverlayDropdownPreference(
                    title = "目标语言",
                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
                    items = langItems,
                    selectedIndex = AI_TARGET_LANGS.indexOf(targetLang).coerceAtLeast(0),
                    onSelectedIndexChange = { idx ->
                        AI_TARGET_LANGS.getOrNull(idx)?.let(onTargetLangChange)
                    },
                )
                SwitchPreference(
                    title = "去除语气词",
                    summary = "过滤 uh / um / er / hmm / 呃 / 嗯 / 啊 等口头填充词",
                    checked = removeFillers,
                    onCheckedChange = onRemoveFillersChange,
                )
                SwitchPreference(
                    title = "去除听障词（SDH）",
                    summary = "过滤 [音乐] / (笑声) / ♪ / 说话人标签 等辅助描述",
                    checked = removeSdh,
                    onCheckedChange = onRemoveSdhChange,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.sm)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(Space.sm),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("清洗规则预览", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp)
                    Text("原文：$PREVIEW_SAMPLE_RAW", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    Text(
                        text = "送译：${cleanedPreview.ifBlank { "（整句已过滤）" }}",
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            PreferenceGroup("OpenAI 兼容接口（BYOK）") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Text("快捷预设", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        AiSubtitlePrefs.PRESETS.forEach { preset ->
                            val active = baseUrl.trim().equals(preset.baseUrl, ignoreCase = true)
                            Text(
                                text = preset.label,
                                color = if (active) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainer)
                                    .clickable { onApplyPreset(preset.id) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Base URL", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                        TextField(
                            value = baseUrl,
                            onValueChange = onBaseUrlChange,
                            label = "https://api.deepseek.com/v1",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "API Key（本地 Ollama 可留空）",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (showApiKey) "隐藏 Key" else "显示 Key",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable(onClick = onToggleShowApiKey).padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        TextField(
                            value = apiKey,
                            onValueChange = onApiKeyChange,
                            label = "sk-...",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("模型名称", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                        TextField(
                            value = model,
                            onValueChange = onModelChange,
                            label = "deepseek-chat / gpt-4o-mini",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        TextButton(
                            text = "保存配置",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onSave,
                        )
                        TextButton(
                            text = if (testing) "测试中…" else "测试连接",
                            enabled = !testing,
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onTest,
                        )
                    }

                    if (testing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                            Text(testMessage, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                        }
                    } else if (testMessage.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(
                                    if (testError) MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                                    else MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                                )
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(
                                text = testMessage,
                                color = if (testError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }

                    Text(
                        text = "未填写 API 时，开启「AI 字幕翻译」仍会按上方开关执行本地语气词与听障词清洗；译文仅保存在本机缓存目录，API Key 不随常规备份导出。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}
