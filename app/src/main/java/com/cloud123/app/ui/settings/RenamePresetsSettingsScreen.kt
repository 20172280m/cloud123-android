package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.data.UserRenamePreset
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceIcon
import com.cloud123.app.ui.files.NameInputSheet
import com.cloud123.app.ui.rename.RENAME_PRESETS
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 跨云盘共享的批量重命名「常用组合」管理页。
 * 123云盘与光鸭云盘共用同一份预设；重命名撤回记录仍按各云盘账号独立保留。
 */
@Composable
fun RenamePresetsSettingsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val account = remember { AccountStorage.namespace }
    var presets by remember { mutableStateOf(RenamePresetStore.presets(context, account)) }
    var inspecting by remember { mutableStateOf<UserRenamePreset?>(null) }
    var renaming by remember { mutableStateOf<UserRenamePreset?>(null) }
    var renameError by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }

    BackHandler { onClose() }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1800)
            toast = ""
        }
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "重命名常用组合",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            Spacer(Modifier.height(Space.xs))
            Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                BasicComponent(
                    title = "跨网盘共用命名预设",
                    summary = "在 123云盘 或 光鸭云盘 的批量重命名中保存的常用组合，切换网盘后均可直接使用；撤回记录仍按各云盘账号隔离。",
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Info, MiuixTheme.colorScheme.primary) },
                )
            }

            PreferenceGroup("我的常用组合（${presets.size}）") {
                if (presets.isEmpty()) {
                    BasicComponent(
                        title = "暂未保存自定义组合",
                        summary = "可在任意云盘多选文件 → 重命名 → 将规则添加到常用组合",
                    )
                } else {
                    presets.forEach { preset ->
                        val ruleNames = preset.rules.joinToString(" → ") { it.type.label }
                        val extLabel = if (preset.keepExtension) "保留原扩展名" else "含扩展名"
                        PreferenceEntry(
                            symbol = MiuixIcons.Symbol.Edit,
                            title = preset.name,
                            value = "${preset.rules.size} 条",
                            summary = "$extLabel · $ruleNames",
                            onClick = { inspecting = preset },
                        )
                    }
                }
            }

            PreferenceGroup("官方推荐组合（内置共用）") {
                RENAME_PRESETS.forEach { builtin ->
                    BasicComponent(
                        title = builtin.name,
                        summary = builtin.detail,
                    )
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }

    inspecting?.let { preset ->
        OverlayDialog(
            show = true,
            title = preset.name,
            onDismissRequest = { inspecting = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (preset.keepExtension) "扩展名处理：保留原扩展名" else "扩展名处理：修改完整文件名",
                        fontSize = FontSize.sub,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    preset.rules.forEachIndexed { index, rule ->
                        Text(
                            text = "${index + 1}. ${rule.type.label}${if (!rule.enabled) "（已停用）" else ""}",
                            fontSize = FontSize.sub,
                            color = MiuixTheme.colorScheme.onSurface,
                            lineHeight = 20.sp,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "重命名",
                            onClick = {
                                inspecting = null
                                renameError = ""
                                renaming = preset
                            },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "删除",
                            onClick = {
                                inspecting = null
                                runCatching { RenamePresetStore.removePreset(context, preset.name, account) }
                                    .onSuccess {
                                        presets = it
                                        toast = "已删除「${preset.name}」"
                                    }
                                    .onFailure { toast = it.message ?: "删除失败" }
                            },
                            colors = ButtonDefaults.textButtonColors(
                                color = MiuixTheme.colorScheme.error,
                                textColor = MiuixTheme.colorScheme.onPrimary,
                            ),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            text = "关闭",
                            onClick = { inspecting = null },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    renaming?.let { target ->
        NameInputSheet(
            title = "重命名常用组合",
            initial = target.name,
            placeholder = "输入新名称",
            confirmText = "保存",
            busy = false,
            serverError = renameError,
            onDismiss = {
                renaming = null
                renameError = ""
            },
            onConfirm = { newName ->
                runCatching { RenamePresetStore.renamePreset(context, target.name, newName, account) }
                    .onSuccess {
                        presets = it
                        renaming = null
                        renameError = ""
                        toast = "已更新组合名称"
                    }
                    .onFailure { renameError = it.message ?: "重命名失败" }
            },
        )
    }
}
