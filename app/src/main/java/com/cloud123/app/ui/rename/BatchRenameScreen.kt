package com.cloud123.app.ui.rename

import androidx.compose.runtime.MutableState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import com.cloud123.app.ui.files.NameInputSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.RenameEngine
import com.cloud123.app.data.RenameHistoryItem
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.data.RenameItem
import com.cloud123.app.data.RenamePreview
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

/**
 * 批量重命名：14 类规则链、逐项预览、执行前校验、顺序提交 rename。
 * 规则语义对齐鸿蒙 RenameRule / RenameEngine。
 */
private data class RenamePreviewState(val entries: List<RenamePreview> = emptyList(), val error: String = "", val ready: Boolean = false, val input: List<Any> = emptyList())

@Composable
fun BatchRenameScreen(
    files: List<PanFile>,
    folderName: String,
    parentFolderName: String,
    onClose: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val items = remember(files) {
        files.map { RenameItem(it.id, it.name, it.isFolder, it.createdAt, it.modifiedAt, it.parentId) }
    }
    val rules = remember { mutableStateListOf<RenameRule>() }
    var keepExtension by remember { mutableStateOf(true) }
    var addOpen by remember { mutableStateOf(false) }
    var presetOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RenameRule?>(null) }
    var editingIndex by remember { mutableStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var skipped by remember { mutableStateOf(setOf<String>()) }
    var overrides by remember { mutableStateOf(mapOf<String, String>()) }
    var editingPreview by remember { mutableStateOf<RenamePreview?>(null) }
    val context = LocalContext.current
    val account = remember { com.cloud123.app.core.AccountStorage.namespace }
    var userPresets by remember { mutableStateOf(RenamePresetStore.presets(context, account)) }
    var historyEntries by remember { mutableStateOf(RenamePresetStore.history(context, account)) }
    var savePresetOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }

    val ruleSnapshot = rules.toList()
    val previewInput: List<Any> = listOf(items, ruleSnapshot, keepExtension, folderName, parentFolderName)
    val previewState by produceState(RenamePreviewState(), items, ruleSnapshot, keepExtension, folderName, parentFolderName) {
        value = RenamePreviewState()
        val keep = keepExtension
        val result = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                ruleSnapshot.filter { it.enabled }.forEach { require(RenameEngine.validate(it).isEmpty()) { RenameEngine.validate(it) } }
                val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
                RenamePreviewState(RenameEngine.plan(items, ruleSnapshot, keep, folderName, parentFolderName) { job.ensureActive() }, ready = true)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) { RenamePreviewState(error = error.message ?: "预览失败", ready = true) }
        value = result.copy(input = previewInput)
    }
    val previewReady = previewState.ready && previewState.input == previewInput
    val previews = if (previewReady) previewState.entries else emptyList()

    fun effectiveName(preview: RenamePreview): String = overrides[preview.id] ?: preview.newName
    fun activePreviews(): List<RenamePreview> = previews.filter { it.id !in skipped }
    fun changedCount(): Int = activePreviews().count { effectiveName(it) != it.oldName }

    fun validateAll(): String {
        if (!previewReady) return "正在计算预览，请稍候"
        if (previewState.error.isNotEmpty()) return previewState.error
        rules.filter { it.enabled }.forEach { rule -> RenameEngine.validate(rule).takeIf { it.isNotEmpty() }?.let { return it } }
        val active = activePreviews()
        if (active.isEmpty()) return "至少保留一项待处理"
        val names = active.map { effectiveName(it).trim() }
        if (names.any { it.isEmpty() }) return "重命名后存在空名称"
        val parentById = files.associate { it.id to it.parentId }
        if (active.map { parentById[it.id] to effectiveName(it).trim().lowercase(java.util.Locale.ROOT) }.distinct().size != active.size) return "同一目录存在重名"
        if (names.any { name -> name in setOf(".", "..") || name.any { it in "/\\:*?\"<>|" || it.isISOControl() } }) return "名称包含非法字符"
        if (names.any { it.length > 255 }) return "名称超过 255 个字符"
        return ""
    }

    fun execute() {
        if (busy) return
        val problem = validateAll()
        if (problem.isNotEmpty()) {
            message = problem
            return
        }
        val active = activePreviews().filter { effectiveName(it) != it.oldName }
            .map { preview -> RenameHistoryItem(preview.id, preview.oldName, effectiveName(preview), files.first { it.id == preview.id }.parentId) }
        busy = true
        message = ""
        scope.launch {
            var done = 0
            var failure = ""
            try {
                val batchTime = RenamePresetStore.beginBatch(context, account)
                val gateway = com.cloud123.app.data.RenameOperations.gateway(AppGraph.files)
                for (row in active) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    progress = "正在重命名 ${done + 1}/${active.size}"
                    try {
                        val snapshot = files.firstOrNull { it.id == row.id } ?: error("文件已从改名列表移除，请重新预览")
                        com.cloud123.app.data.RenameOperations.apply(row, gateway, expected = snapshot) {
                            historyEntries = RenamePresetStore.checkpoint(context, batchTime, row, account)
                        }
                        done++
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (error: Exception) { failure = "「${row.oldName}」失败：${error.message}"; break }
                }
                if (failure.isEmpty()) { onDone(); onClose() }
                else { message = failure + if (done > 0) "（已完成 $done 项）" else ""; onDone() }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { message = error.message ?: "改名失败" }
            finally { busy = false; progress = ""; historyEntries = RenamePresetStore.history(context, account) }
        }
    }

    BackHandler { if (!busy) onClose() }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        BatchRenameContent(
            fileCount = files.size,
            rules = rules,
            keepExtension = keepExtension,
            busy = busy,
            progress = progress,
            message = message,
            previewReady = previewReady,
            previewError = previewState.error,
            previews = previews,
            skipped = skipped,
            changes = changedCount(),
            effectiveName = ::effectiveName,
            onClose = onClose,
            execute = ::execute,
            onExtension = { keepExtension = it },
            onHistory = { historyOpen = true },
            onPreset = { presetOpen = true },
            onAdd = { addOpen = true },
            onToggle = { index, rule, enabled -> if (!busy) rules[index] = rule.copy(enabled = enabled) },
            onEdit = { index, rule ->
                if (!busy) {
                    editingIndex = index
                    editing = rule.copy(dateParts = rule.dateParts.toMutableList())
                }
            },
            onDelete = { if (!busy) rules.removeAt(it) },
            onMove = { index, to -> if (!busy) { val r = rules.removeAt(index); rules.add(to, r) } },
            onSkip = { preview ->
                if (!busy) skipped = if (preview.id in skipped) skipped - preview.id else skipped + preview.id
            },
            onEditPreview = { if (!busy) editingPreview = it },
        )

        editingPreview?.let { preview ->
            NameInputSheet(
                title = "修改新名称",
                initial = effectiveName(preview),
                placeholder = "输入最终文件名",
                confirmText = "保存",
                busy = false,
                serverError = "",
                onDismiss = { editingPreview = null },
                onConfirm = { name ->
                    overrides = overrides + (preview.id to name)
                    skipped = skipped - preview.id
                    editingPreview = null
                },
            )
        }

        if (presetOpen) {
        AppSheet(onDismiss = { presetOpen = false }) {
            Text("重命名预设", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(vertical = Space.xs))
            Text("点选后追加到规则链，可继续编辑或调整顺序。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(Space.xs))
            if (userPresets.isNotEmpty()) {
                Text("我的预设", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(top = Space.xs, bottom = 2.dp))
                userPresets.forEach { preset ->
                    BasicComponent(
                        title = preset.name,
                        summary = "${preset.rules.size} 条规则 · 自定义",
                        endActions = {
                            IconButton(
                                onClick = {
                                    runCatching { RenamePresetStore.removePreset(context, preset.name, account) }.onSuccess { userPresets = it }.onFailure { message = it.message.orEmpty() }
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(MiuixSymbols.delete, "删除预设", tint = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.size(17.dp))
                            }
                        },
                        onClick = {
                            preset.rules.forEach { rules.add(it.copy(dateParts = it.dateParts.toMutableList())) }
                            keepExtension = preset.keepExtension
                            presetOpen = false
                        },
                    )
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
            if (rules.isNotEmpty()) {
                BasicComponent(
                    title = "保存当前规则为预设",
                    startAction = { Icon(MiuixSymbols.add, null, Modifier.padding(end = 12.dp), tint = MiuixTheme.colorScheme.primary) },
                    onClick = { presetOpen = false; savePresetOpen = true },
                )
                HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            }
            Text("内置预设", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.padding(top = Space.xs, bottom = 2.dp))
            RENAME_PRESETS.forEach { preset ->
                BasicComponent(
                    title = preset.name,
                    summary = preset.detail,
                    endActions = { Icon(MiuixSymbols.add, "添加") },
                    onClick = {
                        preset.build().forEach { rules.add(it) }
                        presetOpen = false
                    },
                )
                HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
            }
        }
    }

    if (savePresetOpen) {
        NameInputSheet(
            title = "保存为预设",
            initial = "",
            placeholder = "例如：我的动画命名",
            confirmText = "保存",
            busy = false,
            serverError = "",
            onDismiss = { savePresetOpen = false },
            onConfirm = { name ->
                runCatching { RenamePresetStore.addPreset(context, name, rules.toList(), keepExtension, account) }
                    .onSuccess { userPresets = it; savePresetOpen = false }.onFailure { message = it.message.orEmpty() }
            },
        )
    }

    if (historyOpen) {
        RenameHistoryScreen(
            entries = historyEntries,
            onClose = {
                historyOpen = false
                historyEntries = RenamePresetStore.history(context, account)
            },
            onChanged = { historyEntries = RenamePresetStore.history(context, account) },
        )
    }

    if (addOpen) {
            AppSheet(onDismiss = { addOpen = false }) {
                Text("添加规则", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Spacer(Modifier.height(Space.sm))
                RenameRuleType.entries.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        row.forEach { type ->
                            BasicComponent(
                                title = type.label,
                                summary = type.hint,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    addOpen = false
                                    editingIndex = -1
                                    editing = RenameRule(type)
                                },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(Space.xs))
                }
            }
        }

        editing?.let { draft ->
            RuleEditorSheet(
                rule = draft,
                isNew = editingIndex < 0,
                onDismiss = { editing = null },
                onSave = { saved ->
                    if (editingIndex in rules.indices) rules[editingIndex] = saved else rules.add(saved)
                    editing = null
                    editingIndex = -1
                },
            )
        }
    }
}

@Composable
private fun RuleCard(
    index: Int,
    rule: RenameRule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md, vertical = Space.xs)
            .clip(RoundedCornerShape(Radius.md))
            .background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = Space.sm, vertical = Space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(rule.type.label, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                Text(ruleSummary(rule), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle, modifier = Modifier.height(28.dp))
            IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                Icon(
                    MiuixSymbols.edit,
                    "编辑",
                    modifier = Modifier.size(32.dp).padding(6.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    MiuixSymbols.delete,
                    "删除",
                    modifier = Modifier.size(32.dp).padding(6.dp),
                    tint = MiuixTheme.colorScheme.error,
                )
            }
        }
        if (onMoveUp != null || onMoveDown != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs), modifier = Modifier.padding(start = 18.dp)) {
                if (onMoveUp != null) IconButton(onClick = onMoveUp, modifier = Modifier.size(48.dp)) {
                    Icon(
                        MiuixSymbols.expandLess,
                        "上移",
                        modifier = Modifier.size(24.dp).padding(4.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
                if (onMoveDown != null) IconButton(onClick = onMoveDown, modifier = Modifier.size(48.dp)) {
                    Icon(
                        MiuixSymbols.expandMore1,
                        "下移",
                        modifier = Modifier.size(24.dp).padding(4.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }
        }
    }
}

private fun historyTime(at: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))

@Composable
private fun PreviewRow(
    preview: RenamePreview,
    skipped: Boolean,
    effectiveName: String,
    onToggleSkip: () -> Unit,
    onEdit: () -> Unit,
) {
    val changed = effectiveName != preview.oldName
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = Space.xs, end = Space.md, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(state = ToggleableState(!skipped), onClick = { onToggleSkip() })
        Column(Modifier.weight(1f)) {
            Text(
                preview.oldName,
                fontSize = FontSize.caption,
                color = if (skipped) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (changed && !skipped) TextDecoration.LineThrough else TextDecoration.None,
            )
            if (changed && !skipped) {
                Text(effectiveName, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (skipped) {
                Text("已跳过", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
        }
        IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
            Icon(MiuixSymbols.edit, "修改新名称", modifier = Modifier.size(17.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
    }
}

@Composable
private fun RuleEditorSheet(
    rule: RenameRule,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (RenameRule) -> Unit,
) {
    val draft = remember(rule) { mutableStateOf(rule) }
    AppSheet(onDismiss = onDismiss) {
        RuleEditorContent(
            draftState = draft,
            isNew = isNew,
            onDismiss = onDismiss,
            onSave = onSave,
        )
    }
}

private val SEPARATORS = listOf("" to "无", "-" to "破折号", "." to "句号", " " to "空格", "_" to "下划线", "、" to "顿号")
private val DATE_PARTS = listOf("name" to "原文件名", "year" to "年", "month" to "月", "day" to "日", "hour" to "时", "minute" to "分")

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        label = label,
        useLabelAsPlaceholder = false,
    )
}

@Composable
private fun NumberField(label: String, value: Int, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    TextField(
        value = text,
        onValueChange = {
            text = it.filter { ch -> ch.isDigit() }.take(5)
            text.toIntOrNull()?.let(onChange)
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        label = label,
        useLabelAsPlaceholder = false,
    )
}

@Composable
private fun Chips(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 6.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (value, name) ->
            val active = value == selected
            TextButton(
                text = name,
                modifier = Modifier.semantics { this.selected = active },
                onClick = { onSelect(value) },
                colors = ButtonDefaults.textButtonColors(
                    color = if (active) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                    textColor = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                ),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 44.dp,
            )
        }
    }
}

@Composable
private fun MultiChips(label: String, options: List<Pair<String, String>>, selected: List<String>, onChange: (List<String>) -> Unit) {
    Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 6.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (value, name) ->
            val active = value in selected
            TextButton(
                text = name,
                modifier = Modifier.semantics { this.selected = active },
                onClick = { onChange(if (active) selected - value else selected + value) },
                colors = ButtonDefaults.textButtonColors(
                    color = if (active) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                    textColor = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                ),
                insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                minWidth = 0.dp,
                minHeight = 44.dp,
            )
        }
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    SwitchPreference(title = label, checked = checked, onCheckedChange = onChange)
}

private fun ruleSummary(rule: RenameRule): String = when (rule.type) {
    RenameRuleType.REPLACE -> "${if (rule.findMode == "regex") "正则" else "常规"}「${rule.find}」→「${rule.replaceWith}」"
    RenameRuleType.FOLDER -> (if (rule.folderLevel == "grandparent") "上级目录" else "当前目录") + (if (rule.position == "suffix") "加到名称后" else "加到名称前")
    RenameRuleType.SETNAME -> if (rule.newName.isEmpty()) "序号 ${rule.start} 起，${rule.digits} 位" else "统一为「${rule.newName}」+ 序号"
    RenameRuleType.SEPARATOR -> "第 ${rule.at} 位插入「${rule.separator.ifEmpty { "无" }}」"
    RenameRuleType.ADD -> "第 ${rule.at} 位插入「${rule.text}」"
    RenameRuleType.DELETE -> "删除所选字符" + if (rule.delRange) "，区间 ${rule.delFrom}~${rule.delTo}" else ""
    RenameRuleType.MOVE -> "第 ${rule.moveStart} 位移到第 ${rule.moveTo} 位"
    RenameRuleType.CASE -> when (rule.caseMode) {
        "upper" -> "全部大写"; "title" -> "词首大写"; "first" -> "首字母大写"; else -> "全部小写"
    }
    RenameRuleType.CHSC -> when (rule.chscMode) {
        "t2s" -> "繁转简"; "s2tHk" -> "简转繁（港）"; else -> "简转繁（台）"
    }
    RenameRuleType.WIDTH -> when (rule.widthMode) {
        "full2halfEn" -> "全角转半角（英文）"; "full2halfZh" -> "全角转半角（中文）"
        "half2fullEn" -> "半角转全角（英文）"; else -> "半角转全角（中文）"
    }
    RenameRuleType.DATETIME -> "按" + when (rule.dateSource) {
        "now" -> "当前时间"; "modified" -> "修改时间"; else -> "创建时间"
    } + "拼接 " + rule.dateParts.size + " 段"
    RenameRuleType.STRIP_AFFIX -> listOfNotNull(if (rule.stripPrefix) "前缀" else null, if (rule.stripSuffix) "后缀" else null).joinToString("、") + "去除"
    RenameRuleType.SPACE -> when (rule.spaceMode) {
        "all" -> "删除全部空格"; "collapse" -> "压缩空格"; else -> "去首尾空格"
    }
    RenameRuleType.STRIP_RELEASE_GROUP -> "去掉末尾发布组标记"
}

private data class RenamePreset(val name: String, val detail: String, val build: () -> List<RenameRule>)

private val RENAME_PRESETS = listOf(
    RenamePreset("去除发布组", "去掉末尾 [组名] 或 -组名", { listOf(RenameRule(RenameRuleType.STRIP_RELEASE_GROUP)) }),
    RenamePreset("清理空格", "去首尾空格并合并连续空格", {
        listOf(
            RenameRule(RenameRuleType.SPACE, spaceMode = "collapse"),
            RenameRule(RenameRuleType.SPACE, spaceMode = "trim"),
        )
    }),
    RenamePreset("繁转简", "繁体中文转简体", { listOf(RenameRule(RenameRuleType.CHSC, chscMode = "t2s")) }),
    RenamePreset("简转繁", "简体中文转繁体", { listOf(RenameRule(RenameRuleType.CHSC, chscMode = "s2tTw")) }),
    RenamePreset("全角转半角", "全角字母数字转半角", { listOf(RenameRule(RenameRuleType.WIDTH, widthMode = "full2halfEn")) }),
    RenamePreset("词首大写", "英文单词首字母大写", { listOf(RenameRule(RenameRuleType.CASE, caseMode = "title")) }),
)

@Composable
internal fun BatchRenameContent(
    fileCount: Int,
    rules: List<RenameRule>,
    keepExtension: Boolean,
    busy: Boolean,
    progress: String,
    message: String,
    previewReady: Boolean,
    previewError: String,
    previews: List<RenamePreview>,
    skipped: Set<String>,
    changes: Int,
    effectiveName: (RenamePreview) -> String,
    onClose: () -> Unit,
    execute: () -> Unit,
    onExtension: (Boolean) -> Unit,
    onHistory: () -> Unit,
    onPreset: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (Int, RenameRule, Boolean) -> Unit,
    onEdit: (Int, RenameRule) -> Unit,
    onDelete: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onSkip: (RenamePreview) -> Unit,
    onEditPreview: (RenamePreview) -> Unit,
) {
    PageScaffold(
        title = "批量重命名",
        onBack = { if (!busy) onClose() },
        actions = {
            TextButton(
                text = "执行",
                onClick = { execute() },
                enabled = !busy && previewReady && previewError.isEmpty() && rules.isNotEmpty() && changes > 0,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = if (rules.isEmpty() || changes == 0) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.xs)) {
            Text(
                "已选 $fileCount 项 · 将处理 $changes 项",
                fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }

        Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
            SwitchPreference(
                title = "保留原扩展名",
                summary = if (busy) progress else null,
                checked = keepExtension,
                onCheckedChange = onExtension,
                enabled = !busy,
            )
        }

        if (message.isNotEmpty()) {
            Text(
                message,
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
            )
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("规则链", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        text = "历史",
                        onClick = onHistory,
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                    TextButton(
                        text = "预设",
                        onClick = onPreset,
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                    Button(
                        onClick = onAdd,
                        enabled = !busy,
                        modifier = Modifier.height(32.dp),
                        insideMargin = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.sm, vertical = 0.dp),
                    ) {
                        Icon(MiuixSymbols.add, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加规则", fontSize = FontSize.caption)
                    }
                }
            }
            if (rules.isEmpty()) {
                item {
                    Text(
                        "还没有规则。添加「查找替换」「修改名称/序号」等规则后，下方会实时预览新名称。",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                    )
                }
            }
            itemsIndexed(rules, key = { index, _ -> "rule_$index" }, contentType = { _, _ -> "rule" }) { index, rule ->
                RuleCard(
                    index = index,
                    rule = rule,
                    onToggle = { onToggle(index, rule, it) },
                    onEdit = { onEdit(index, rule) },
                    onDelete = { onDelete(index) },
                    onMoveUp = if (index > 0) {
                        { onMove(index, index - 1) }
                    } else null,
                    onMoveDown = if (index < rules.lastIndex) {
                        { onMove(index, index + 1) }
                    } else null,
                )
            }
            item {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
                    thickness = Control.hairline,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                Text(
                    if (!previewReady) "正在计算预览…" else if (previewError.isNotEmpty()) "预览失败：${previewError}" else "预览（${changes} 项将改变，可逐项跳过或改名）",
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
                )
            }
            items(previews, key = { it.id }, contentType = { "preview" }) { preview ->
                PreviewRow(
                    preview = preview,
                    skipped = preview.id in skipped,
                    effectiveName = effectiveName(preview),
                    onToggleSkip = { onSkip(preview) },
                    onEdit = { onEditPreview(preview) },
                )
            }
        }
    }
}

@Composable
internal fun RuleEditorContent(
    draftState: MutableState<RenameRule>,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (RenameRule) -> Unit,
) {
    var draft by draftState
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (isNew) "添加规则" else "编辑规则", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        Text(draft.type.label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
    Spacer(Modifier.height(Space.sm))
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        when (draft.type) {
            RenameRuleType.REPLACE -> {
                Text("正则采用安全子集：支持捕获组和 $1 替换，不支持环视及模式回溯引用。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Chips("查找类型", listOf("normal" to "常规", "regex" to "正则"), draft.findMode) { draft = draft.copy(findMode = it) }
                Field("查找", draft.find) { draft = draft.copy(find = it) }
                Field("替换为", draft.replaceWith) { draft = draft.copy(replaceWith = it) }
                Chips("作用范围", listOf("name" to "主名", "extension" to "扩展名", "full" to "全名"), draft.replaceScope) { draft = draft.copy(replaceScope = it) }
                Chips("替换后大小写", listOf("" to "不改变", "lower" to "小写", "upper" to "大写", "title" to "词首大写", "first" to "首字母大写"), draft.textCase) { draft = draft.copy(textCase = it) }
                SwitchLine("区分大小写", draft.caseSensitive) { draft = draft.copy(caseSensitive = it) }
                SwitchLine("仅替换第一个", draft.firstOnly) { draft = draft.copy(firstOnly = it) }
                SwitchLine("作用于文件", draft.replaceIncludeFiles) { draft = draft.copy(replaceIncludeFiles = it) }
                SwitchLine("作用于文件夹", draft.replaceIncludeFolders) { draft = draft.copy(replaceIncludeFolders = it) }
            }
            RenameRuleType.FOLDER -> {
                Chips("目录层级", listOf("parent" to "当前目录", "grandparent" to "上级目录"), draft.folderLevel) { draft = draft.copy(folderLevel = it) }
                Chips("位置", listOf("prefix" to "名称之前", "suffix" to "名称之后"), draft.position) { draft = draft.copy(position = it) }
                Chips("分隔符", SEPARATORS, draft.separator) { draft = draft.copy(separator = it) }
            }
            RenameRuleType.SETNAME -> {
                Field("名称统一修改为（留空则只用序号）", draft.newName) { draft = draft.copy(newName = it) }
                Chips("序号位置", listOf("prefix" to "名称之前", "suffix" to "名称之后"), draft.position) { draft = draft.copy(position = it) }
                Chips("序号添加到", listOf("new" to "新名称", "existing" to "现有名称"), draft.seqTarget) { draft = draft.copy(seqTarget = it) }
                Chips("分隔符", SEPARATORS, draft.separator) { draft = draft.copy(separator = it) }
                NumberField("开始序号", draft.start) { draft = draft.copy(start = it) }
                NumberField("序号位数（1~5）", draft.digits) { draft = draft.copy(digits = it) }
            }
            RenameRuleType.SEPARATOR -> {
                NumberField("添加到第几位", draft.at) { draft = draft.copy(at = it) }
                Chips("分隔符", SEPARATORS, draft.separator) { draft = draft.copy(separator = it) }
            }
            RenameRuleType.ADD -> {
                Field("添加的字符", draft.text) { draft = draft.copy(text = it) }
                NumberField("添加到第几位", draft.at) { draft = draft.copy(at = it) }
            }
            RenameRuleType.DELETE -> {
                Field("同时删除指定文本（可留空）", draft.find) { draft = draft.copy(find = it) }
                SwitchLine("指定文本仅删第一处", draft.firstOnly) { draft = draft.copy(firstOnly = it) }
                SwitchLine("英文字母", draft.delLetters) { draft = draft.copy(delLetters = it) }
                SwitchLine("数字", draft.delDigits) { draft = draft.copy(delDigits = it) }
                SwitchLine("特殊字符", draft.delSpecial) { draft = draft.copy(delSpecial = it) }
                SwitchLine("序号/编号", draft.delNumbering) { draft = draft.copy(delNumbering = it) }
                SwitchLine("标点符号", draft.delPunct) { draft = draft.copy(delPunct = it) }
                SwitchLine("单位符号", draft.delUnits) { draft = draft.copy(delUnits = it) }
                SwitchLine("箭头符号", draft.delArrows) { draft = draft.copy(delArrows = it) }
                SwitchLine("绘表符号", draft.delDrawing) { draft = draft.copy(delDrawing = it) }
                SwitchLine("删除指定区间", draft.delRange) { draft = draft.copy(delRange = it) }
                if (draft.delRange) {
                    Chips("起点方向", listOf("ltr" to "从左数", "rtl" to "从右数"), draft.delFromDir) { draft = draft.copy(delFromDir = it) }
                    Chips("终点方向", listOf("ltr" to "从左数", "rtl" to "从右数"), draft.delToDir) { draft = draft.copy(delToDir = it) }
                    NumberField("从第几位", draft.delFrom) { draft = draft.copy(delFrom = it) }
                    NumberField("到第几位", draft.delTo) { draft = draft.copy(delTo = it) }
                }
            }
            RenameRuleType.MOVE -> {
                NumberField("移动第几位字符", draft.moveStart) { draft = draft.copy(moveStart = it) }
                NumberField("移动到第几位", draft.moveTo) { draft = draft.copy(moveTo = it) }
            }
            RenameRuleType.CASE -> Chips("转换方式", listOf("lower" to "小写", "upper" to "大写", "title" to "词首大写", "first" to "首字母大写"), draft.caseMode) { draft = draft.copy(caseMode = it) }
            RenameRuleType.CHSC -> Chips("转换方向", listOf("t2s" to "繁转简", "s2tHk" to "简转繁（港）", "s2tTw" to "简转繁（台）"), draft.chscMode) { draft = draft.copy(chscMode = it) }
            RenameRuleType.WIDTH -> Chips("转换方式", listOf("full2halfEn" to "全角转半角（英文）", "full2halfZh" to "全角转半角（中文）", "half2fullEn" to "半角转全角（英文）", "half2fullZh" to "半角转全角（中文）"), draft.widthMode) { draft = draft.copy(widthMode = it) }
            RenameRuleType.DATETIME -> {
                Chips("时间来源", listOf("created" to "创建时间", "modified" to "修改时间", "now" to "当前时间"), draft.dateSource) { draft = draft.copy(dateSource = it) }
                MultiChips("名称组成", DATE_PARTS, draft.dateParts) { draft = draft.copy(dateParts = it.toMutableList()) }
            }
            RenameRuleType.STRIP_AFFIX -> {
                SwitchLine("去除公共前缀", draft.stripPrefix) { draft = draft.copy(stripPrefix = it) }
                SwitchLine("去除公共后缀", draft.stripSuffix) { draft = draft.copy(stripSuffix = it) }
                SwitchLine("同步同目录字幕/旁挂文件", draft.syncCompanions) { draft = draft.copy(syncCompanions = it) }
            }
            RenameRuleType.SPACE -> Chips("整理方式", listOf("trim" to "去首尾", "collapse" to "压缩为一个", "all" to "删除全部"), draft.spaceMode) { draft = draft.copy(spaceMode = it) }
            RenameRuleType.STRIP_RELEASE_GROUP -> Text("去掉末尾 [组名] 或 -组名，内置常见发布组名单。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(Space.xs))
    }
    Spacer(Modifier.height(Space.sm))
    val error = RenameEngine.validate(draft)
    if (error.isNotEmpty()) Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        TextButton(
            text = "取消",
            onClick = onDismiss,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            minWidth = 0.dp,
        )
        Button(
            onClick = { onSave(draft) },
            enabled = error.isEmpty(),
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(if (isNew) "添加" else "保存", color = MiuixTheme.colorScheme.onPrimary)
        }
    }
}
