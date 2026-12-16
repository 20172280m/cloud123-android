package com.cloud123.app.ui.organize

import top.yukonga.miuix.kmp.basic.TabRowWithContour
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.RecognitionWords
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space

/** 完整保留注释、顺序及偏移/组合语法，不把高级规则拆成普通替换后重写。 */
@Composable
fun OrganizeWordRulesScreen(lines: List<String>, mode: String, onBack: () -> Unit, onSave: (List<String>, String) -> Unit) = OrganizeSettingsTheme {
    var text by remember(lines) { mutableStateOf(lines.joinToString("\n")) }
    var selectedMode by remember(mode) { mutableStateOf(mode) }
    var error by remember { mutableStateOf("") }
    var sample by remember { mutableStateOf("Show.S01E01") }
    var result by remember { mutableStateOf("") }
    BackHandler { onBack() }
    fun validate(): List<String>? = try {
        text.lines().also { RecognitionWords.validate(it, selectedMode) }
    } catch (failure: Exception) { error = failure.message ?: "识别词无效"; null }
    PageScaffold(
        title = "识别词",
        onBack = onBack,
        modifier = Modifier.navigationBarsPadding().padding(horizontal = Space.md),
    ) {
        
        TabRowWithContour(
            tabs = listOf("旧版文本", "鸿蒙规则"),
            selectedTabIndex = if (selectedMode == RecognitionWords.HARMONY) 1 else 0,
            maxWidth = 320.dp,
            onTabSelected = {
                selectedMode = if (it == 0) RecognitionWords.LITERAL else RecognitionWords.HARMONY
                result = ""
                error = ""
            },
        )
        Text(if (selectedMode == RecognitionWords.HARMONY)
            "每行一条，# 为注释。替换：原正则 => 新词；屏蔽：原正则；偏移：前标记 <> 后标记 >> EP+1；组合：原正则 => 新词 && 前标记 <> 后标记 >> EP+1。区分大小写，支持捕获组\\1和$1，不支持环视、模式回溯引用或替换前后文引用。切换模式会改变规则含义，请先试算。"
            else "保留旧Android语义：原词 => 新词；单独原词表示屏蔽。忽略大小写、按普通文本替换。切换鸿蒙模式会把原词解释为正则，请先试算。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.caption)
        Spacer(Modifier.height(8.dp))
        TextField(
            value = text,
            onValueChange = { if (it.length <= 512_000) { text = it; result = ""; error = "" } },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = Space.sm),
            label = "每行一条规则",
            useLabelAsPlaceholder = true,
            insideMargin = DpSize(16.dp, 16.dp),
            textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body),
        )
        TextField(
            value = sample,
            onValueChange = { sample = it.take(4096); result = "" },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = "试算原文件名（不含扩展名）",
            useLabelAsPlaceholder = false,
        )
        if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
        if (result.isNotBlank()) Text(result, color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.caption)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                text = "试算",
                onClick = { validate()?.let { rules ->
                try { result = RecognitionWords.apply(sample, rules, selectedMode).ifEmpty { "（空结果）" }; error = "" }
                catch (failure: Exception) { error = failure.message ?: "试算失败" }
            } },
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            Button(
                onClick = { validate()?.let { onSave(it, selectedMode) } },
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { Text("保存", color = MiuixTheme.colorScheme.onPrimary) }
        }
    }
}
