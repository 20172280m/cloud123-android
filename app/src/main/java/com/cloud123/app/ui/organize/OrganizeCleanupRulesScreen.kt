package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.OrganizePrefs
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

/** 清理规则：排除词、丢弃后缀、整理后删除空源目录。口径对齐鸿蒙 `OrganizeCleanupRulesPage`。 */
@Composable
fun OrganizeCleanupRulesScreen(
    config: OrganizePrefs.Config,
    onBack: () -> Unit,
    onSave: (List<String>, List<String>, Boolean) -> Unit,
) = OrganizeSettingsTheme {
    var excludeWords by remember { mutableStateOf(config.excludeWords) }
    var suffixes by remember { mutableStateOf(config.dropSuffixes) }
    var cleanup by remember { mutableStateOf(config.cleanupSourceFolders) }
    BackHandler { onBack() }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "清理规则",
            onBack = onBack,
            modifier = Modifier.navigationBarsPadding(),
        ) {
            
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = Space.md, end = Space.md, top = Space.sm, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                EditorSectionTitle("跳过这些文件", "名字带这些词的文件整个跳过")
                EditorCard {
                    CleanTagEditor(
                        tags = excludeWords,
                        placeholder = "输入要跳过的词，如 预告",
                        emptyHint = "还没有排除词，所有文件都会参与整理。",
                        normalize = { it },
                        onAdd = { raw ->
                            val next = excludeWords.toMutableList()
                            splitPasteWords(raw).forEach { if (it !in next) next += it }
                            excludeWords = next
                        },
                        onRemove = { excludeWords = excludeWords - it },
                    )
                }

                EditorSectionTitle("丢弃这些后缀", "这些小文件整理时进回收站，可找回")
                EditorCard {
                    CleanTagEditor(
                        tags = suffixes,
                        placeholder = "输入后缀，如 srt",
                        emptyHint = "没有忽略的后缀，所有小文件都会跟着搬。",
                        normalize = { it.lowercase().trimStart('.') },
                        onAdd = { raw ->
                            val next = suffixes.toMutableList()
                            splitPasteWords(raw).forEach { part ->
                                val value = part.lowercase().trimStart('.')
                                if (value.isNotEmpty() && value !in next) next += value
                            }
                            suffixes = next
                        },
                        onRemove = { suffixes = suffixes - it },
                    )
                }

                EditorCard {
                    SwitchPreference(
                        checked = cleanup,
                        onCheckedChange = { cleanup = it },
                        title = "整理后删除空源目录",
                        summary = "搬空的文件夹自动进回收站，可随时还原。",
                        titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.onSurface),
                        switchColors = SwitchDefaults.switchColors(
                            checkedThumbColor = MiuixTheme.colorScheme.onPrimary,
                            checkedTrackColor = MiuixTheme.colorScheme.primary,
                            uncheckedThumbColor = MiuixTheme.colorScheme.surface,
                            uncheckedTrackColor = MiuixTheme.colorScheme.secondaryContainer,
                        ),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        MiuixSymbols.info,
                        null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        "改动要点「保存」才生效。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }

        Box(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = Space.sm),
        ) {
            Button(
                onClick = { onSave(excludeWords, suffixes, cleanup) },
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { Text("保存", color = MiuixTheme.colorScheme.onPrimary) }
        }
    }
}

@Composable
private fun EditorSectionTitle(title: String, detail: String) {
    SmallTitle(title)
    Text(detail, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        modifier = Modifier.padding(start = Space.lg, bottom = Space.xs))
}

@Composable
private fun EditorCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(Space.md),
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CleanTagEditor(
    tags: List<String>,
    placeholder: String,
    emptyHint: String,
    normalize: (String) -> String,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    fun commit() {
        val raw = draft.trim()
        if (raw.isNotEmpty()) {
            onAdd(normalize(raw))
            draft = ""
        }
    }

    if (tags.isEmpty()) {
        Text(emptyHint, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
            maxItemsInEachRow = 4,
        ) {
            tags.forEach { tag ->
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(tag, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(2.dp))
                    IconButton(onClick = { onRemove(tag) }, modifier = Modifier.size(Control.touch)) {
                        Icon(
                            MiuixSymbols.close1,
                            "删除 $tag",
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(Space.sm))
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .border(1.dp, MiuixTheme.colorScheme.outline, RoundedCornerShape(Radius.md))
            .padding(start = Space.md, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.weight(1f),
            label = placeholder,
            useLabelAsPlaceholder = true,
            singleLine = true,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
        )
        TextButton(
            text = "添加",
            onClick = { commit() },
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
                disabledColor = Color.Transparent,
            ),
            insideMargin = PaddingValues(horizontal = Space.sm, vertical = 10.dp),
            minWidth = 0.dp,
            minHeight = 34.dp,
        )
    }
}

private fun splitPasteWords(raw: String): List<String> =
    raw.split(Regex("[\\s,，、;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
