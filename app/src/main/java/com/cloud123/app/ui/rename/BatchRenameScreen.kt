package com.cloud123.app.ui.rename

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.AudioTagRepository
import com.cloud123.app.data.CsvRenameParser
import com.cloud123.app.data.MediaMetaRepository
import com.cloud123.app.data.RenameEngine
import com.cloud123.app.data.RenameFileMeta
import com.cloud123.app.data.RenameHistoryItem
import com.cloud123.app.data.RenameItem
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.data.RenamePreview
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import com.cloud123.app.data.deepCopy
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.FileTypeIcon
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.dockScrim
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.files.NameInputSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.InputStreamReader
import kotlin.coroutines.cancellation.CancellationException

/**
 * 批量重命名：对齐直观的规则内联配置 + 单列规则选择页 + 常用组合 + 实时效果展示。
 */
private data class RenamePreviewState(
    val entries: List<RenamePreview> = emptyList(),
    val error: String = "",
    val ready: Boolean = false,
    val input: List<Any> = emptyList(),
)

private sealed interface RulePickerMode {
    data class ReplaceAt(val index: Int) : RulePickerMode
    data object Append : RulePickerMode
}

private fun defaultInitialRule(): RenameRule = RenameRule(
    type = RenameRuleType.SETNAME,
    seqTarget = "existing",
    position = "suffix",
    start = 1,
    digits = 1,
    separator = "",
)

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
    val rules = remember { mutableStateListOf(defaultInitialRule()) }
    var expandedIndex by remember { mutableIntStateOf(0) }
    var keepExtension by remember { mutableStateOf(true) }
    var pickerMode by remember { mutableStateOf<RulePickerMode?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var presetOpen by remember { mutableStateOf(false) }
    var savePresetOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var skipped by remember { mutableStateOf(setOf<String>()) }
    var overrides by remember { mutableStateOf(mapOf<String, String>()) }
    var editingPreview by remember { mutableStateOf<RenamePreview?>(null) }
    var pendingCsvIndex by remember { mutableIntStateOf(-1) }
    val context = LocalContext.current
    val account = remember { com.cloud123.app.core.AccountStorage.namespace }
    var userPresets by remember { mutableStateOf(RenamePresetStore.presets(context, account)) }
    var historyEntries by remember { mutableStateOf(RenamePresetStore.history(context, account)) }

    var metaByFileId by remember(files) { mutableStateOf<Map<String, RenameFileMeta>>(emptyMap()) }
    var metaLoading by remember { mutableStateOf(false) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val targetIndex = pendingCsvIndex
        pendingCsvIndex = -1
        if (uri == null || targetIndex !in rules.indices) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val label = queryDisplayName(context, uri).ifBlank { "已选 CSV" }
                    val raw = readBoundedUtf8(context, uri, CsvRenameParser.MAX_CSV_CHARS)
                    val rows = CsvRenameParser.parseRows(raw)
                    require(rows.isNotEmpty()) { "CSV 文件为空" }
                    Triple(label, raw, rows.maxOf { it.size })
                }
            }.onSuccess { (label, raw, colCount) ->
                if (targetIndex in rules.indices) {
                    val current = rules[targetIndex]
                    val matchBy = if (colCount <= 1) "order" else current.csvMatchBy
                    val newCol = if (colCount <= 1) 0 else current.csvNewCol.coerceIn(0, colCount - 1)
                    val oldCol = if (colCount <= 1) 0 else current.csvOldCol.coerceIn(0, colCount - 1)
                    rules[targetIndex] = current.copy(
                        type = RenameRuleType.CSV,
                        csvLabel = label,
                        csvRawText = raw,
                        csvMatchBy = matchBy,
                        csvOldCol = oldCol,
                        csvNewCol = newCol,
                    )
                    message = ""
                }
            }.onFailure {
                message = it.message ?: "读取 CSV 失败"
            }
        }
    }

    val ruleSnapshot = rules.toList()
    val needImageMeta = ruleSnapshot.any { it.enabled && it.type == RenameRuleType.IMAGE_META }
    val needMediaMeta = ruleSnapshot.any { it.enabled && it.type == RenameRuleType.MEDIA_META }
    val needAudioTag = ruleSnapshot.any {
        it.enabled && it.type == RenameRuleType.AUDIO_META && it.metaParts.any { p -> p !in setOf("sampleRate", "codec") }
    }
    val needAudioTrack = ruleSnapshot.any {
        it.enabled && it.type == RenameRuleType.AUDIO_META && it.metaParts.any { p -> p in setOf("sampleRate", "codec") }
    }

    LaunchedEffect(files, needImageMeta, needMediaMeta, needAudioTag, needAudioTrack) {
        if (!needImageMeta && !needMediaMeta && !needAudioTag && !needAudioTrack) {
            metaLoading = false
            return@LaunchedEffect
        }
        val targets = files.filter { file ->
            if (file.isFolder) return@filter false
            val category = fileCategoryOf(file.name)
            val existing = metaByFileId[file.id]
            (needImageMeta && category == FileCategory.IMAGE && existing?.image == null) ||
                (needMediaMeta && category in setOf(FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.IMAGE) && existing?.media == null) ||
                (needAudioTag && category == FileCategory.AUDIO && existing?.audio == null) ||
                (needAudioTrack && category == FileCategory.AUDIO && existing?.audioMeta == null)
        }
        if (targets.isEmpty()) {
            metaLoading = false
            return@LaunchedEffect
        }
        metaLoading = true
        try {
            val gate = Semaphore(4)
            val loaded = coroutineScope {
                targets.map { file ->
                    async(Dispatchers.IO) {
                        gate.withPermit {
                            coroutineContext.ensureActive()
                            val cat = fileCategoryOf(file.name)
                            val prev = metaByFileId[file.id] ?: RenameFileMeta()
                            val wantProbe = (needImageMeta && cat == FileCategory.IMAGE && prev.image == null) ||
                                (needAudioTrack && cat == FileCategory.AUDIO && prev.audioMeta == null) ||
                                (needMediaMeta && cat in setOf(FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.IMAGE) && prev.media == null)
                            val probed = if (wantProbe) {
                                when {
                                    cat == FileCategory.IMAGE && prev.image != null -> prev.image
                                    cat == FileCategory.AUDIO && prev.audioMeta != null -> prev.audioMeta
                                    else -> runCatching { MediaMetaRepository.probe(file) }.getOrNull()
                                }
                            } else null
                            val img = if (cat == FileCategory.IMAGE) prev.image ?: probed else prev.image
                            val aud = if (needAudioTag && cat == FileCategory.AUDIO && prev.audio == null) {
                                runCatching { AudioTagRepository.read(file) }.getOrNull()
                            } else prev.audio
                            val audMeta = if (cat == FileCategory.AUDIO) prev.audioMeta ?: probed else prev.audioMeta
                            val media = prev.media ?: probed
                            file.id to RenameFileMeta(image = img, audio = aud, audioMeta = audMeta, media = media)
                        }
                    }
                }.awaitAll()
            }
            metaByFileId = metaByFileId + loaded.toMap()
        } catch (cancel: CancellationException) {
            throw cancel
        } finally {
            metaLoading = false
        }
    }

    val previewInput: List<Any> = listOf(items, ruleSnapshot, keepExtension, folderName, parentFolderName, metaByFileId)
    val previewState by produceState(RenamePreviewState(), items, ruleSnapshot, keepExtension, folderName, parentFolderName, metaByFileId) {
        value = RenamePreviewState()
        val keep = keepExtension
        val meta = metaByFileId
        val result = try {
            withContext(Dispatchers.Default) {
                ruleSnapshot.filter { it.enabled }.forEach {
                    val err = RenameEngine.validate(it)
                    require(err.isEmpty()) { err }
                }
                val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]!!
                RenamePreviewState(
                    entries = RenameEngine.plan(items, ruleSnapshot, keep, folderName, parentFolderName, meta) { job.ensureActive() },
                    ready = true,
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            RenamePreviewState(error = error.message ?: "预览失败", ready = true)
        }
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
        if (active.map { parentById[it.id] to effectiveName(it).trim().lowercase(java.util.Locale.ROOT) }.distinct().size != active.size) {
            return "同一目录存在重名"
        }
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
                    kotlin.coroutines.coroutineContext.ensureActive()
                    progress = "正在重命名 ${done + 1}/${active.size}"
                    try {
                        val snapshot = files.firstOrNull { it.id == row.id } ?: error("文件已从改名列表移除，请重新预览")
                        com.cloud123.app.data.RenameOperations.apply(row, gateway, expected = snapshot) {
                            historyEntries = RenamePresetStore.checkpoint(context, batchTime, row, account)
                        }
                        done++
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        failure = "「${row.oldName}」失败：${error.message}"
                        break
                    }
                }
                if (failure.isEmpty()) {
                    onDone(); onClose()
                } else {
                    message = failure + if (done > 0) "（已完成 $done 项）" else ""
                    onDone()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = error.message ?: "改名失败"
            } finally {
                busy = false
                progress = ""
                historyEntries = RenamePresetStore.history(context, account)
            }
        }
    }

    BackHandler {
        when {
            pickerMode != null -> pickerMode = null
            historyOpen -> historyOpen = false
            !busy -> onClose()
        }
    }

    val changes = changedCount()
    val canExecute = !busy && previewReady && previewState.error.isEmpty() && rules.any { it.enabled } && changes > 0

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "重命名",
            compact = true,
            onBack = { if (!busy) onClose() },
            actions = {
                Box {
                    PageIconButton(onClick = { menuOpen = true }, enabled = !busy) {
                        Icon(MiuixSymbols.more, "更多选项", Modifier.size(22.dp))
                    }
                    if (menuOpen) {
                        OverlayListPopup(show = true, onDismissRequest = { menuOpen = false }) {
                            ListPopupColumn {
                                BasicComponent(
                                    title = "保留原扩展名",
                                    summary = if (keepExtension) "已开启 · 仅改主文件名" else "已关闭 · 修改完整文件名",
                                    onClick = {
                                        keepExtension = !keepExtension
                                        menuOpen = false
                                    },
                                )
                                BasicComponent(
                                    title = "重命名历史",
                                    summary = "查看或一键撤销最近批改",
                                    onClick = {
                                        menuOpen = false
                                        historyOpen = true
                                    },
                                )
                                BasicComponent(
                                    title = "恢复默认规则",
                                    summary = "重置为单条修改名称/序号",
                                    onClick = {
                                        rules.clear()
                                        rules.add(defaultInitialRule())
                                        expandedIndex = 0
                                        overrides = emptyMap()
                                        skipped = emptySet()
                                        message = ""
                                        menuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = Space.xs, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    item(key = "preset_selector") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                            InlineLinkRow(
                                label = "选择常用组合",
                                value = if (userPresets.isEmpty()) "官方推荐" else "常用 / 自定义",
                                enabled = !busy,
                                onClick = { presetOpen = true },
                            )
                        }
                    }

                    itemsIndexed(rules, key = { idx, _ -> "inline_rule_$idx" }) { index, rule ->
                        InlineRuleCard(
                            index = index,
                            totalCount = rules.size,
                            rule = rule,
                            expanded = expandedIndex == index || rules.size == 1,
                            busy = busy,
                            items = items,
                            keepExtension = keepExtension,
                            onToggleExpand = {
                                expandedIndex = if (expandedIndex == index) -1 else index
                            },
                            onChangeRuleType = {
                                if (!busy) pickerMode = RulePickerMode.ReplaceAt(index)
                            },
                            onUpdateRule = { updated ->
                                if (!busy && index in rules.indices) rules[index] = updated
                            },
                            onToggleEnabled = { enabled ->
                                if (!busy && index in rules.indices) rules[index] = rule.copy(enabled = enabled)
                            },
                            onMoveUp = if (index > 0) {
                                {
                                    val moved = rules.removeAt(index)
                                    rules.add(index - 1, moved)
                                    expandedIndex = index - 1
                                }
                            } else null,
                            onMoveDown = if (index < rules.lastIndex) {
                                {
                                    val moved = rules.removeAt(index)
                                    rules.add(index + 1, moved)
                                    expandedIndex = index + 1
                                }
                            } else null,
                            onDelete = if (rules.size > 1) {
                                {
                                    rules.removeAt(index)
                                    expandedIndex = (expandedIndex).coerceIn(0, rules.lastIndex.coerceAtLeast(0))
                                }
                            } else null,
                            onPickCsv = {
                                pendingCsvIndex = index
                                csvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                            },
                        )
                    }

                    item(key = "add_more_rule") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { pickerMode = RulePickerMode.Append }
                                    .heightIn(min = 50.dp)
                                    .padding(horizontal = Space.md, vertical = Space.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF22C55E)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(MiuixSymbols.add, null, modifier = Modifier.size(14.dp), tint = Color.White)
                                }
                                Spacer(Modifier.width(Space.sm))
                                Text("点击继续添加规则", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                            }
                        }
                    }

                    item(key = "save_to_preset") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy && rules.isNotEmpty()) { savePresetOpen = true }
                                    .heightIn(min = 50.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "将规则添加到常用组合",
                                    fontSize = FontSize.body,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    if (message.isNotEmpty()) {
                        item(key = "error_banner") {
                            Text(
                                message,
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = Space.lg, vertical = 2.dp),
                            )
                        }
                    }

                    item(key = "preview_header") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                HorizontalDivider(Modifier.weight(1f), thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                                Text(
                                    "效果展示",
                                    fontSize = FontSize.sub,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(horizontal = Space.sm),
                                )
                                HorizontalDivider(Modifier.weight(1f), thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                when {
                                    metaLoading -> "共 ${files.size} 个文件 · 正在解析媒体参数…"
                                    !previewReady -> "共 ${files.size} 个文件 · 计算预览中…"
                                    previewState.error.isNotEmpty() -> "共 ${files.size} 个文件 · ${previewState.error}"
                                    else -> "共 ${files.size} 个文件 · 将修改 $changes 项"
                                },
                                fontSize = FontSize.caption,
                                color = if (previewState.error.isNotEmpty()) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantActions,
                            )
                        }
                    }

                    items(previews, key = { it.id }) { preview ->
                        val file = remember(files, preview.id) { files.firstOrNull { it.id == preview.id } }
                        EffectPreviewCard(
                            preview = preview,
                            file = file,
                            skipped = preview.id in skipped,
                            effectiveName = effectiveName(preview),
                            onToggleSkip = {
                                if (!busy) skipped = if (preview.id in skipped) skipped - preview.id else skipped + preview.id
                            },
                            onEdit = { if (!busy) editingPreview = preview },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .dockScrim()
                        .navigationBarsPadding()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                ) {
                    Button(
                        onClick = ::execute,
                        enabled = canExecute,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        cornerRadius = 24.dp,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = when {
                                busy -> progress.ifBlank { "处理中…" }
                                changes > 0 -> "确定（修改 $changes 项）"
                                else -> "确定"
                            },
                            color = MiuixTheme.colorScheme.onPrimary,
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        val currentPicker = pickerMode
        if (currentPicker != null) {
            val selectedType = when (currentPicker) {
                is RulePickerMode.ReplaceAt -> rules.getOrNull(currentPicker.index)?.type
                RulePickerMode.Append -> null
            }
            RenameRulePickerScreen(
                selectedType = selectedType,
                onClose = { pickerMode = null },
                onPick = { chosen ->
                    when (currentPicker) {
                        is RulePickerMode.ReplaceAt -> {
                            val idx = currentPicker.index
                            if (idx in rules.indices && rules[idx].type != chosen) {
                                rules[idx] = RenameRule(chosen)
                            }
                            expandedIndex = idx
                        }
                        RulePickerMode.Append -> {
                            rules.add(RenameRule(chosen))
                            expandedIndex = rules.lastIndex
                        }
                    }
                    pickerMode = null
                    message = ""
                },
            )
        }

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
                Text(
                    "选择常用组合",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = Space.xs),
                )
                Text(
                    "选择后将直接应用到当前规则配置，可继续微调。",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(Space.xs))
                if (userPresets.isNotEmpty()) {
                    Text(
                        "我的组合",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(top = Space.xs, bottom = 2.dp),
                    )
                    userPresets.forEach { preset ->
                        BasicComponent(
                            title = preset.name,
                            summary = "${preset.rules.size} 条规则 · 自定义",
                            endActions = {
                                IconButton(
                                    onClick = {
                                        runCatching { RenamePresetStore.removePreset(context, preset.name, account) }
                                            .onSuccess { userPresets = it }
                                            .onFailure { message = it.message.orEmpty() }
                                    },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(MiuixSymbols.delete, "删除组合", tint = MiuixTheme.colorScheme.onSurfaceVariantActions, modifier = Modifier.size(17.dp))
                                }
                            },
                            onClick = {
                                rules.clear()
                                preset.rules.forEach { rules.add(it.deepCopy()) }
                                expandedIndex = 0
                                keepExtension = preset.keepExtension
                                presetOpen = false
                            },
                        )
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
                Text(
                    "常用推荐",
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.padding(top = Space.xs, bottom = 2.dp),
                )
                RENAME_PRESETS.forEach { preset ->
                    BasicComponent(
                        title = preset.name,
                        summary = preset.detail,
                        onClick = {
                            rules.clear()
                            preset.build().forEach { rules.add(it) }
                            expandedIndex = 0
                            presetOpen = false
                        },
                    )
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
        }

        if (savePresetOpen) {
            NameInputSheet(
                title = "将规则添加到常用组合",
                initial = "",
                placeholder = "例如：剧集递增序号 / 照片日期尺寸",
                confirmText = "保存",
                busy = false,
                serverError = "",
                onDismiss = { savePresetOpen = false },
                onConfirm = { name ->
                    runCatching { RenamePresetStore.addPreset(context, name, rules.toList(), keepExtension, account) }
                        .onSuccess { userPresets = it; savePresetOpen = false }
                        .onFailure { message = it.message.orEmpty() }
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
    }
}

@Composable
private fun EffectPreviewCard(
    preview: RenamePreview,
    file: PanFile?,
    skipped: Boolean,
    effectiveName: String,
    onToggleSkip: () -> Unit,
    onEdit: () -> Unit,
) {
    val changed = effectiveName != preview.oldName
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.md)
            .clip(RoundedCornerShape(Radius.md))
            .clickable(onClick = onEdit),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(state = ToggleableState(!skipped), onClick = onToggleSkip)
            Spacer(Modifier.width(Space.xs))
            if (file != null) {
                FileTypeIcon(file = file, size = 34.dp)
            } else {
                FileTypeIcon(fileName = preview.oldName, size = 34.dp)
            }
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BadgeTag("原", MiuixTheme.colorScheme.secondaryContainer, MiuixTheme.colorScheme.onSurfaceVariantActions)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        preview.oldName,
                        fontSize = FontSize.sub,
                        color = if (skipped) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (changed && !skipped) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BadgeTag("新", MiuixTheme.colorScheme.tertiaryContainer, MiuixTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            effectiveName,
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (skipped) {
                    Text("已跳过此项", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(38.dp)) {
                Icon(MiuixSymbols.edit, "微调新名称", modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
        }
    }
}

@Composable
private fun BadgeTag(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = fg)
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")

private fun readBoundedUtf8(context: android.content.Context, uri: Uri, maxChars: Int): String {
    val stream = context.contentResolver.openInputStream(uri) ?: error("无法打开所选 CSV 文件")
    stream.use { input ->
        InputStreamReader(input, Charsets.UTF_8).use { reader ->
            val buf = CharArray(8192)
            val sb = StringBuilder()
            while (true) {
                val read = reader.read(buf)
                if (read <= 0) break
                if (sb.length + read > maxChars) error("CSV 文件过大，请控制在 512 KB 以内")
                sb.append(buf, 0, read)
            }
            return sb.toString()
        }
    }
}
