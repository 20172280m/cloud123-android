package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.text.style.TextOverflow
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private data class FixedEntry(
    val id: String,
    val groupKey: String,
    val group: String,
    val standard: String,
    val aliases: List<String>,
) {
    fun serialize(): String = listOf(groupKey, group, standard, aliases.joinToString(",")).joinToString("\u001F")
}

private data class FixedGroup(val key: String, val label: String, val hint: String, val entries: MutableList<FixedEntry>)

private val GROUP_HINTS = linkedMapOf(
    "videoFormat" to "把不同画质写法统一成一个名称。",
    "mediaSource" to "统一平台、网站或片源名称的写法。",
    "resourceType" to "统一 WEB-DL、BluRay、Remux 等资源类型。",
    "dolbyVision" to "统一 DoVi、Dolby Vision 与 P5 / P8 / P8.1 这类档位写法。",
    "dynamicRange" to "统一 HDR10+、HDR10、HDR Vivid、HDR 等写法。SDR 不再单独标注。",
    "videoCodec" to "统一 H.264、H.265 等编码写法。",
    "audioCodec" to "统一音频编码名称；声道和 Atmos 信息会继续保留。",
    "highQuality" to "统一 HQ、EDR 这类高规格标记的写法。",
    "originalEdition" to "统一地区码和版本标记（导演剪辑版、CC、REPACK 等）。",
)

/** 固定映射：把片名里的各种别名统一成标准写法。对齐鸿蒙 `OrganizeFixedMappingsPage`。 */
@Composable
fun OrganizeFixedMappingsScreen(
    entries: List<String>,
    onBack: () -> Unit,
    onSave: (List<String>) -> Unit,
) = OrganizeSettingsTheme {
    val groups = remember {
        val map = LinkedHashMap<String, FixedGroup>()
        entries.forEachIndexed { index, line ->
            val parts = line.split('\u001F')
            if (parts.size >= 3) {
                val key = parts[0]
                val group = map.getOrPut(key) { FixedGroup(key, parts[1], GROUP_HINTS[key].orEmpty(), mutableStateListOf()) }
                group.entries.add(
                    FixedEntry(
                        id = "$key-$index",
                        groupKey = key,
                        group = parts[1],
                        standard = parts[2],
                        aliases = parts.getOrNull(3).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                    ),
                )
            }
        }
        map.values.toList()
    }
    var openKey by remember { mutableStateOf("") }
    var editId by remember { mutableStateOf("") }
    var editStandard by remember { mutableStateOf("") }
    var editAliases by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    BackHandler { if (openKey.isNotEmpty()) openKey = "" else onBack() }

    val activeGroup = groups.firstOrNull { it.key == openKey }
    val activeEntry = activeGroup?.entries?.firstOrNull { it.id == editId }

    fun startEdit(entry: FixedEntry) {
        editId = entry.id
        editStandard = entry.standard
        editAliases = entry.aliases.joinToString(", ")
        error = ""
    }

    fun commit(): Boolean {
        val group = activeGroup ?: return true
        val entry = activeEntry ?: return true
        val standard = editStandard.trim()
        val aliases = editAliases.split(',', '，', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (standard.isEmpty()) { error = "标准写法不能为空"; return false }
        if (aliases.isEmpty()) { error = "至少要有一个别名"; return false }
        val duplicated = aliases.firstOrNull { alias ->
            groups.any { g -> g.entries.any { e -> e.id != entry.id && e.aliases.any { it.equals(alias, true) } } }
        }
        if (duplicated != null) { error = "别名「$duplicated」已在别的映射里用过"; return false }
        val index = group.entries.indexOfFirst { it.id == entry.id }
        if (index >= 0) group.entries[index] = entry.copy(standard = standard, aliases = aliases)
        editId = ""
        error = ""
        return true
    }

    fun save() {
        if (editId.isNotEmpty() && !commit()) return
        onSave(groups.flatMap { g -> g.entries.map { it.serialize() } })
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = activeGroup?.label ?: "固定映射",
            onBack = { if (openKey.isNotEmpty()) openKey = "" else onBack() },
        ) {

            if (activeGroup == null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.tertiaryContainer).padding(Space.md),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(MiuixSymbols.info, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Space.xs))
                        Column {
                            Text("这些写法会被改写", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "左边是整理后的写法，右边是文件名里能认出的写法。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.sm, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                if (activeGroup == null) {
                    itemsIndexed(groups, key = { _, group -> group.key }) { _, group ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            ArrowPreference(
                                title = group.label,
                                summary = group.hint.takeIf { it.isNotEmpty() },
                                endActions = { Text("${group.entries.size} 条", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { openKey = group.key },
                            )
                        }
                    }
                } else {
                    itemsIndexed(activeGroup.entries, key = { _, entry -> entry.id }) { index, entry ->
                        if (entry.id == editId) {
                            EntryEditor(
                                standard = editStandard,
                                aliases = editAliases,
                                error = error,
                                onStandard = { editStandard = it; error = "" },
                                onAliases = { editAliases = it; error = "" },
                                onDelete = {
                                    activeGroup.entries.removeAt(index)
                                    editId = ""
                                    error = ""
                                },
                                onDone = { commit() },
                            )
                        } else {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                ArrowPreference(
                                    title = entry.standard,
                                    summary = entry.aliases.joinToString(" / "),
                                    onClick = { startEdit(entry) },
                                    enabled = editId.isEmpty(),
                                )
                            }
                        }
                    }
                    item {
                        TextButton(
                            text = "加一条",
                            onClick = {
                                val draft = FixedEntry(
                                    id = "${activeGroup.key}-new-${System.currentTimeMillis()}",
                                    groupKey = activeGroup.key,
                                    group = activeGroup.label,
                                    standard = "",
                                    aliases = emptyList(),
                                )
                                activeGroup.entries.add(draft)
                                startEdit(draft)
                            },
                            modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                            enabled = editId.isEmpty(),
                            insideMargin = PaddingValues(horizontal = 8.dp),
                            minWidth = 0.dp,
                            minHeight = 32.dp,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = Space.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(Radius.lg))
                    .clip(RoundedCornerShape(Radius.lg))
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "保存",
                    onClick = { save() },
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@Composable
private fun EntryEditor(
    standard: String,
    aliases: String,
    error: String,
    onStandard: (String) -> Unit,
    onAliases: (String) -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        FieldBox("标准写法，如：HDR10", standard, onStandard)
        FieldBox("别名，用逗号分隔，如：HDR10, HDR 10", aliases, onAliases)
        if (error.isNotEmpty()) Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                text = "删除",
                onClick = onDelete,
                modifier = Modifier.height(36.dp),
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.error.copy(alpha = 0.12f),
                    textColor = MiuixTheme.colorScheme.error,
                ),
                insideMargin = PaddingValues(horizontal = Space.md),
                minWidth = 0.dp,
                minHeight = 32.dp,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                text = "完成",
                onClick = onDone,
                modifier = Modifier.height(36.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.md),
                minWidth = 0.dp,
            )
        }
    }
}

@Composable
private fun FieldBox(hint: String, value: String, onChange: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = hint,
        useLabelAsPlaceholder = true,
        singleLine = true,
        insideMargin = DpSize(12.dp, 10.dp),
        textStyle = TextStyle(fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
    )
}
