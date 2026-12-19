package com.cloud123.app.ui.rename

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.data.CsvRenameParser
import com.cloud123.app.data.RenameEngine
import com.cloud123.app.data.RenameItem
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val RENAME_SEPARATORS = listOf(
    "" to "无",
    "-" to "破折号 (-)",
    "_" to "下划线 (_)",
    " - " to "短横空格 ( - )",
    "." to "句号 (.)",
    " " to "空格",
    "、" to "顿号 (、)",
)

internal val DATE_PART_OPTIONS = listOf(
    "name" to "原文件名",
    "year" to "年",
    "month" to "月",
    "day" to "日",
    "hour" to "时",
    "minute" to "分",
)

internal val IMAGE_META_OPTIONS = listOf(
    "resolution" to "分辨率",
    "capturedDate" to "拍摄日期",
    "capturedDateTime" to "拍摄时间",
    "camera" to "相机型号",
    "lens" to "镜头",
    "focal" to "焦距",
    "aperture" to "光圈",
    "exposure" to "快门",
    "iso" to "ISO",
    "width" to "宽度",
    "height" to "高度",
    "format" to "格式",
)

internal val AUDIO_META_OPTIONS = listOf(
    "artist" to "歌手",
    "title" to "歌名",
    "album" to "专辑",
    "track" to "音轨号",
    "disc" to "碟号",
    "year" to "年份",
    "genre" to "流派",
    "albumArtist" to "专辑艺人",
    "sampleRate" to "采样率",
    "codec" to "编码",
)

internal val MEDIA_META_OPTIONS = listOf(
    "resolutionTag" to "清晰度",
    "resolution" to "分辨率",
    "videoCodec" to "视频编码",
    "hdr" to "HDR",
    "fps" to "帧率",
    "audioCodec" to "音频编码",
    "channels" to "声道",
    "sampleRate" to "采样率",
    "duration" to "时长",
    "audioTracks" to "音轨数",
    "subtitleTracks" to "字幕轨",
    "audioLang" to "音轨语言",
    "subtitleLang" to "字幕语言",
    "container" to "容器格式",
    "colorInfo" to "色彩空间",
    "capturedDate" to "拍摄日期",
)

internal val PRIMARY_RULE_TYPES = listOf(
    RenameRuleType.SETNAME,
    RenameRuleType.REPLACE,
    RenameRuleType.SEPARATOR,
    RenameRuleType.ADD,
    RenameRuleType.DELETE,
    RenameRuleType.MOVE,
    RenameRuleType.CASE,
    RenameRuleType.CHSC,
    RenameRuleType.IMAGE_META,
    RenameRuleType.AUDIO_META,
    RenameRuleType.MEDIA_META,
    RenameRuleType.WIDTH,
    RenameRuleType.FOLDER,
    RenameRuleType.DATETIME,
    RenameRuleType.CSV,
)

internal val EXTRA_RULE_TYPES = listOf(
    RenameRuleType.STRIP_AFFIX,
    RenameRuleType.SPACE,
    RenameRuleType.STRIP_RELEASE_GROUP,
)

internal data class RenamePreset(val name: String, val detail: String, val build: () -> List<RenameRule>)

internal val RENAME_PRESETS = listOf(
    RenamePreset("添加递增序号", "保留现有文件名，在末尾追加两位序号", {
        listOf(RenameRule(RenameRuleType.SETNAME, seqTarget = "existing", position = "suffix", start = 1, digits = 2, separator = "_"))
    }),
    RenamePreset("去除发布组", "去掉末尾 [组名] 或 -组名", {
        listOf(RenameRule(RenameRuleType.STRIP_RELEASE_GROUP))
    }),
    RenamePreset("按拍摄日期+分辨率", "给照片追加拍摄日期和分辨率", {
        listOf(RenameRule(RenameRuleType.IMAGE_META, metaMode = "append", position = "suffix", separator = "_", metaParts = mutableListOf("capturedDate", "resolution")))
    }),
    RenamePreset("按歌手 - 歌名", "使用音频 ID3 标签重命名音乐文件", {
        listOf(RenameRule(RenameRuleType.AUDIO_META, metaMode = "replace", separator = " - ", metaParts = mutableListOf("artist", "title")))
    }),
    RenamePreset("提取媒体信息后缀", "提取视频清晰度、编码与 HDR 等实际参数追加到末尾", {
        listOf(RenameRule(RenameRuleType.MEDIA_META, metaMode = "append", position = "suffix", separator = ".", metaParts = mutableListOf("resolutionTag", "videoCodec", "hdr")))
    }),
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
internal fun RenameRulePickerScreen(
    selectedType: RenameRuleType?,
    onClose: () -> Unit,
    onPick: (RenameRuleType) -> Unit,
) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "重命名规则",
            compact = true,
            onBack = onClose,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Space.xs, bottom = Space.xl),
            ) {
                item {
                    Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        PRIMARY_RULE_TYPES.forEachIndexed { index, type ->
                            RulePickerRow(
                                label = type.label,
                                selected = type == selectedType,
                                onClick = { onPick(type) },
                            )
                            if (index < PRIMARY_RULE_TYPES.lastIndex) {
                                RuleDivider()
                            }
                        }
                    }
                }
                item {
                    Text(
                        "更多整理规则",
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(start = Space.lg, top = Space.md, bottom = Space.xs),
                    )
                    Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                        EXTRA_RULE_TYPES.forEachIndexed { index, type ->
                            RulePickerRow(
                                label = type.label,
                                selected = type == selectedType,
                                onClick = { onPick(type) },
                            )
                            if (index < EXTRA_RULE_TYPES.lastIndex) {
                                RuleDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RulePickerRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = FontSize.body,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = MiuixSymbols.ok,
                contentDescription = "已选中",
                modifier = Modifier.size(20.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun RuleDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = Space.md),
        thickness = Control.hairline,
        color = MiuixTheme.colorScheme.dividerLine,
    )
}

@Composable
internal fun InlineRuleCard(
    index: Int,
    totalCount: Int,
    rule: RenameRule,
    expanded: Boolean,
    busy: Boolean,
    items: List<RenameItem>,
    keepExtension: Boolean,
    onToggleExpand: () -> Unit,
    onChangeRuleType: () -> Unit,
    onUpdateRule: (RenameRule) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onPickCsv: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xxs)) {
        if (totalCount > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Space.md, end = Space.xs, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "规则 ${index + 1}",
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).clickable(onClick = onToggleExpand),
                )
                Switch(checked = rule.enabled, onCheckedChange = { if (!busy) onToggleEnabled(it) }, modifier = Modifier.height(26.dp))
                if (onMoveUp != null) {
                    IconButton(onClick = { if (!busy) onMoveUp() }, modifier = Modifier.size(34.dp)) {
                        Icon(MiuixSymbols.expandLess, "上移", modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
                if (onMoveDown != null) {
                    IconButton(onClick = { if (!busy) onMoveDown() }, modifier = Modifier.size(34.dp)) {
                        Icon(MiuixSymbols.expandMore1, "下移", modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                }
                if (onDelete != null) {
                    IconButton(onClick = { if (!busy) onDelete() }, modifier = Modifier.size(34.dp)) {
                        Icon(MiuixSymbols.delete, "删除规则", modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.error)
                    }
                }
            }
            RuleDivider()
        }

        InlineLinkRow(
            label = "重命名规则",
            value = rule.type.label,
            enabled = !busy,
            onClick = onChangeRuleType,
        )

        if (expanded) {
            InlineRuleBody(
                ruleKey = "${index}_${rule.type.name}",
                rule = rule,
                busy = busy,
                items = items,
                keepExtension = keepExtension,
                onUpdate = onUpdateRule,
                onPickCsv = onPickCsv,
            )
            val err = RenameEngine.validate(rule)
            if (err.isNotEmpty()) {
                Text(
                    err,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
                )
            }
        } else {
            Text(
                ruleSummary(rule),
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpand).padding(horizontal = Space.md, vertical = Space.xs),
            )
        }
    }
}

@Composable
private fun InlineRuleBody(
    ruleKey: String,
    rule: RenameRule,
    busy: Boolean,
    items: List<RenameItem>,
    keepExtension: Boolean,
    onUpdate: (RenameRule) -> Unit,
    onPickCsv: () -> Unit,
) {
    when (rule.type) {
        RenameRuleType.SETNAME -> {
            RuleDivider()
            InlineTextRow("名称统一修改为", "最多输入255字符", rule.newName, !busy) { onUpdate(rule.copy(newName = it)) }
            RuleDivider()
            InlineOptionPickerRow(
                label = "序号添加到",
                value = rule.seqTarget,
                options = listOf("existing" to "现有项目名称", "new" to "新名称"),
                enabled = !busy,
            ) { onUpdate(rule.copy(seqTarget = it)) }
            RuleDivider()
            InlineOptionPickerRow(
                label = "序号位置",
                value = rule.position,
                options = listOf("suffix" to "名称之后", "prefix" to "名称之前"),
                enabled = !busy,
            ) { onUpdate(rule.copy(position = it)) }
            RuleDivider()
            InlineNumberRow("开始序号", rule.start, suffix = "", min = 1, max = 99999, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(start = it))
            }
            RuleDivider()
            InlineNumberRow("序号最少为", rule.digits, suffix = "位", min = 1, max = 5, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(digits = it.coerceIn(1, 5)))
            }
            RuleDivider()
            InlineOptionPickerRow("分隔符", rule.separator, RENAME_SEPARATORS, !busy) {
                onUpdate(rule.copy(separator = it))
            }
        }

        RenameRuleType.REPLACE -> {
            RuleDivider()
            InlineOptionPickerRow(
                label = "查找方式",
                value = rule.findMode,
                options = listOf("normal" to "常规查找", "regex" to "正则表达式"),
                enabled = !busy,
            ) { onUpdate(rule.copy(findMode = it)) }
            RuleDivider()
            InlineTextRow("查找内容", "输入要查找的文本", rule.find, !busy) { onUpdate(rule.copy(find = it)) }
            RuleDivider()
            InlineTextRow("替换为", "留空表示删除", rule.replaceWith, !busy) { onUpdate(rule.copy(replaceWith = it)) }
            RuleDivider()
            InlineOptionPickerRow(
                label = "作用范围",
                value = rule.replaceScope,
                options = listOf("name" to "主名", "extension" to "扩展名", "full" to "全名"),
                enabled = !busy,
            ) { onUpdate(rule.copy(replaceScope = it)) }
            RuleDivider()
            InlineOptionPickerRow(
                label = "替换后大小写",
                value = rule.textCase,
                options = listOf("" to "不改变", "lower" to "全部小写", "upper" to "全部大写", "title" to "词首大写", "first" to "首字母大写"),
                enabled = !busy,
            ) { onUpdate(rule.copy(textCase = it)) }
            RuleDivider()
            SwitchPreference(title = "区分大小写", checked = rule.caseSensitive, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(caseSensitive = it)) })
            RuleDivider()
            SwitchPreference(title = "仅替换第一个", checked = rule.firstOnly, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(firstOnly = it)) })
            RuleDivider()
            SwitchPreference(title = "作用于文件", checked = rule.replaceIncludeFiles, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(replaceIncludeFiles = it)) })
            RuleDivider()
            SwitchPreference(title = "作用于文件夹", checked = rule.replaceIncludeFolders, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(replaceIncludeFolders = it)) })
        }

        RenameRuleType.SEPARATOR -> {
            RuleDivider()
            InlineNumberRow("添加到第几位", rule.at, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(at = it))
            }
            RuleDivider()
            InlineOptionPickerRow("分隔符", rule.separator, RENAME_SEPARATORS, !busy) { onUpdate(rule.copy(separator = it)) }
        }

        RenameRuleType.ADD -> {
            RuleDivider()
            InlineTextRow("添加字符", "输入要插入的文本", rule.text, !busy) { onUpdate(rule.copy(text = it)) }
            RuleDivider()
            InlineNumberRow("添加到第几位", rule.at, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(at = it))
            }
        }

        RenameRuleType.DELETE -> {
            RuleDivider()
            InlineTextRow("删除指定文本", "可选，留空按类别删", rule.find, !busy) { onUpdate(rule.copy(find = it)) }
            if (rule.find.isNotEmpty()) {
                RuleDivider()
                SwitchPreference(title = "指定文本仅删第一处", checked = rule.firstOnly, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(firstOnly = it)) })
            }
            RuleDivider()
            InlineMultiChipsRow(
                label = "按字符类别删除",
                options = listOf(
                    "letters" to "英文字母",
                    "digits" to "数字",
                    "special" to "特殊字符",
                    "numbering" to "序号/编号",
                    "punct" to "标点符号",
                    "units" to "单位符号",
                    "arrows" to "箭头符号",
                    "drawing" to "绘表符号",
                ),
                selected = buildList {
                    if (rule.delLetters) add("letters")
                    if (rule.delDigits) add("digits")
                    if (rule.delSpecial) add("special")
                    if (rule.delNumbering) add("numbering")
                    if (rule.delPunct) add("punct")
                    if (rule.delUnits) add("units")
                    if (rule.delArrows) add("arrows")
                    if (rule.delDrawing) add("drawing")
                },
                enabled = !busy,
            ) { next ->
                onUpdate(
                    rule.copy(
                        delLetters = "letters" in next,
                        delDigits = "digits" in next,
                        delSpecial = "special" in next,
                        delNumbering = "numbering" in next,
                        delPunct = "punct" in next,
                        delUnits = "units" in next,
                        delArrows = "arrows" in next,
                        delDrawing = "drawing" in next,
                    ),
                )
            }
            RuleDivider()
            SwitchPreference(title = "按位置区间删除", checked = rule.delRange, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(delRange = it)) })
            if (rule.delRange) {
                RuleDivider()
                InlineOptionPickerRow("起点方向", rule.delFromDir, listOf("ltr" to "从左数", "rtl" to "从右数"), !busy) { onUpdate(rule.copy(delFromDir = it)) }
                RuleDivider()
                InlineNumberRow("起始位置", rule.delFrom, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) { onUpdate(rule.copy(delFrom = it)) }
                RuleDivider()
                InlineOptionPickerRow("终点方向", rule.delToDir, listOf("ltr" to "从左数", "rtl" to "从右数"), !busy) { onUpdate(rule.copy(delToDir = it)) }
                RuleDivider()
                InlineNumberRow("结束位置", rule.delTo, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) { onUpdate(rule.copy(delTo = it)) }
            }
        }

        RenameRuleType.MOVE -> {
            RuleDivider()
            InlineNumberRow("移动第几位字符", rule.moveStart, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(moveStart = it))
            }
            RuleDivider()
            InlineNumberRow("移动到第几位", rule.moveTo, suffix = "位", min = 1, max = 999, enabled = !busy, resetKey = ruleKey) {
                onUpdate(rule.copy(moveTo = it))
            }
        }

        RenameRuleType.CASE -> {
            RuleDivider()
            InlineOptionPickerRow(
                label = "转换方式",
                value = rule.caseMode,
                options = listOf("lower" to "全部小写", "upper" to "全部大写", "title" to "词首大写", "first" to "首字母大写"),
                enabled = !busy,
            ) { onUpdate(rule.copy(caseMode = it)) }
        }

        RenameRuleType.CHSC -> {
            RuleDivider()
            InlineOptionPickerRow(
                label = "转换方向",
                value = rule.chscMode,
                options = listOf("t2s" to "繁体转简体", "s2tTw" to "简体转繁体（台）", "s2tHk" to "简体转繁体（港）"),
                enabled = !busy,
            ) { onUpdate(rule.copy(chscMode = it)) }
        }

        RenameRuleType.WIDTH -> {
            RuleDivider()
            InlineOptionPickerRow(
                label = "转换方式",
                value = rule.widthMode,
                options = listOf(
                    "full2halfEn" to "全角转半角（英文）",
                    "full2halfZh" to "全角转半角（中文）",
                    "half2fullEn" to "半角转全角（英文）",
                    "half2fullZh" to "半角转全角（中文）",
                ),
                enabled = !busy,
            ) { onUpdate(rule.copy(widthMode = it)) }
        }

        RenameRuleType.IMAGE_META -> InlineMetaRuleFields(
            rule = rule,
            replaceLabel = "仅按参数命名",
            chipsTitle = "选择图像参数（按点击顺序拼接）",
            options = IMAGE_META_OPTIONS,
            appendFirst = true,
            busy = busy,
            onUpdate = onUpdate,
        )

        RenameRuleType.AUDIO_META -> InlineMetaRuleFields(
            rule = rule,
            replaceLabel = "仅按音频标签命名",
            chipsTitle = "选择音频参数（按点击顺序拼接）",
            options = AUDIO_META_OPTIONS,
            appendFirst = false,
            busy = busy,
            onUpdate = onUpdate,
        )

        RenameRuleType.MEDIA_META -> InlineMetaRuleFields(
            rule = rule,
            replaceLabel = "仅按媒体信息命名",
            chipsTitle = "选择媒体参数（按点击顺序拼接，支持视频/音频/图像）",
            options = MEDIA_META_OPTIONS,
            appendFirst = true,
            busy = busy,
            onUpdate = onUpdate,
        )

        RenameRuleType.FOLDER -> {
            RuleDivider()
            InlineOptionPickerRow("目录层级", rule.folderLevel, listOf("parent" to "当前目录", "grandparent" to "上级目录"), !busy) {
                onUpdate(rule.copy(folderLevel = it))
            }
            RuleDivider()
            InlineOptionPickerRow("添加位置", rule.position, listOf("prefix" to "名称之前", "suffix" to "名称之后"), !busy) {
                onUpdate(rule.copy(position = it))
            }
            RuleDivider()
            InlineOptionPickerRow("分隔符", rule.separator, RENAME_SEPARATORS, !busy) { onUpdate(rule.copy(separator = it)) }
        }

        RenameRuleType.DATETIME -> {
            RuleDivider()
            InlineOptionPickerRow(
                label = "时间来源",
                value = rule.dateSource,
                options = listOf("created" to "创建时间", "modified" to "修改时间", "now" to "当前时间"),
                enabled = !busy,
            ) { onUpdate(rule.copy(dateSource = it)) }
            RuleDivider()
            InlineMultiChipsRow("名称组成（按点击顺序拼接）", DATE_PART_OPTIONS, rule.dateParts, !busy) {
                onUpdate(rule.copy(dateParts = it.toMutableList()))
            }
        }

        RenameRuleType.CSV -> {
            val summary = remember(rule.csvRawText, rule.csvSkipHeader, rule.csvMatchBy, rule.csvOldCol, rule.csvNewCol, items, keepExtension) {
                CsvRenameParser.summarize(rule.csvRawText, rule, items, keepExtension)
            }
            RuleDivider()
            InlineLinkRow(
                label = "CSV 文件",
                value = if (rule.csvRawText.isBlank()) "未选择，点击导入" else "${rule.csvLabel.ifBlank { "已导入 CSV" }} (${summary.totalRows}行 · 匹配${summary.matchedCount}项)",
                enabled = !busy,
                onClick = onPickCsv,
            )
            RuleDivider()
            InlineOptionPickerRow(
                label = "匹配方式",
                value = rule.csvMatchBy,
                options = listOf(
                    "stem" to "按原主名（不含扩展名）",
                    "full" to "按完整原文件名",
                    "id" to "按云盘文件 ID",
                    "order" to "按列表顺序逐行对应",
                ),
                enabled = !busy,
            ) { onUpdate(rule.copy(csvMatchBy = it)) }
            RuleDivider()
            SwitchPreference(title = "首行为表头（跳过第 1 行）", checked = rule.csvSkipHeader, enabled = !busy, onCheckedChange = {
                onUpdate(rule.copy(csvSkipHeader = it))
            })
            if (summary.columnCount > 0) {
                val colOptions = summary.columnLabels.mapIndexed { idx, label -> idx.toString() to label }
                if (rule.csvMatchBy != "order") {
                    RuleDivider()
                    InlineOptionPickerRow("匹配原名列", rule.csvOldCol.toString(), colOptions, !busy) { chosen ->
                        chosen.toIntOrNull()?.let { onUpdate(rule.copy(csvOldCol = it)) }
                    }
                }
                if (summary.columnCount > 1 || rule.csvMatchBy != "order") {
                    RuleDivider()
                    InlineOptionPickerRow("目标新名列", rule.csvNewCol.toString(), colOptions, !busy) { chosen ->
                        chosen.toIntOrNull()?.let { onUpdate(rule.copy(csvNewCol = it)) }
                    }
                }
            }
        }

        RenameRuleType.STRIP_AFFIX -> {
            RuleDivider()
            SwitchPreference(title = "去除公共前缀", checked = rule.stripPrefix, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(stripPrefix = it)) })
            RuleDivider()
            SwitchPreference(title = "去除公共后缀", checked = rule.stripSuffix, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(stripSuffix = it)) })
            RuleDivider()
            SwitchPreference(title = "同步同目录字幕/旁挂文件", checked = rule.syncCompanions, enabled = !busy, onCheckedChange = { onUpdate(rule.copy(syncCompanions = it)) })
        }

        RenameRuleType.SPACE -> {
            RuleDivider()
            InlineOptionPickerRow("整理方式", rule.spaceMode, listOf("trim" to "去首尾空格", "collapse" to "压缩连续空格", "all" to "删除全部空格"), !busy) {
                onUpdate(rule.copy(spaceMode = it))
            }
        }

        RenameRuleType.STRIP_RELEASE_GROUP -> {
            RuleDivider()
            Text(
                "自动去掉文件名末尾的 [发布组] 或 -发布组 标记。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = Space.md, vertical = Space.xs),
            )
        }
    }
}

@Composable
internal fun InlineLinkRow(
    label: String,
    value: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.sm))
        Text(
            text = value,
            fontSize = FontSize.sub,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = MiuixSymbols.chevronForward,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

@Composable
private fun InlineTextRow(
    label: String,
    placeholder: String,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.sm))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = FontSize.sub,
                    textAlign = TextAlign.End,
                ),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun InlineNumberRow(
    label: String,
    value: Int,
    suffix: String,
    min: Int,
    max: Int,
    enabled: Boolean,
    resetKey: String,
    onValueChange: (Int) -> Unit,
) {
    var text by remember(resetKey, value) { mutableStateOf(value.toString()) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .padding(horizontal = Space.md, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.sm))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            BasicTextField(
                value = text,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(5)
                    text = filtered
                    filtered.toIntOrNull()?.coerceIn(min, max)?.let(onValueChange)
                },
                enabled = enabled,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = TextStyle(
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = FontSize.sub,
                    textAlign = TextAlign.End,
                ),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (suffix.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(suffix, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun InlineOptionPickerRow(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val display = options.firstOrNull { it.first == value }?.second ?: value
    InlineLinkRow(
        label = label,
        value = display,
        enabled = enabled,
        onClick = { open = true },
    )
    if (open) {
        AppSheet(onDismiss = { open = false }) {
            Text(label, fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.xs))
            options.forEachIndexed { idx, (key, name) ->
                BasicComponent(
                    title = name,
                    endActions = {
                        if (key == value) {
                            Icon(MiuixSymbols.ok, "已选中", modifier = Modifier.size(18.dp), tint = MiuixTheme.colorScheme.primary)
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(key)
                    },
                )
                if (idx < options.lastIndex) {
                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                }
            }
        }
    }
}

@Composable
private fun InlineMultiChipsRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: List<String>,
    enabled: Boolean,
    onChange: (List<String>) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
        Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(Space.xs))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (key, name) ->
                val active = key in selected
                TextButton(
                    text = name,
                    enabled = enabled,
                    onClick = { onChange(if (active) selected - key else selected + key) },
                    colors = ButtonDefaults.textButtonColors(
                        color = if (active) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                        textColor = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 36.dp,
                )
            }
        }
    }
}

@Composable
private fun InlineMetaRuleFields(
    rule: RenameRule,
    replaceLabel: String,
    chipsTitle: String,
    options: List<Pair<String, String>>,
    appendFirst: Boolean,
    busy: Boolean,
    onUpdate: (RenameRule) -> Unit,
) {
    val modeOptions = if (appendFirst) {
        listOf("append" to "拼接到文件名", "replace" to replaceLabel)
    } else {
        listOf("replace" to replaceLabel, "append" to "拼接到文件名")
    }
    RuleDivider()
    InlineOptionPickerRow(
        label = "应用方式",
        value = rule.metaMode,
        options = modeOptions,
        enabled = !busy,
    ) { onUpdate(rule.copy(metaMode = it)) }
    if (rule.metaMode == "append") {
        RuleDivider()
        InlineOptionPickerRow("添加位置", rule.position, listOf("suffix" to "名称之后", "prefix" to "名称之前"), !busy) {
            onUpdate(rule.copy(position = it))
        }
    }
    RuleDivider()
    InlineOptionPickerRow("分隔符", rule.separator, RENAME_SEPARATORS, !busy) { onUpdate(rule.copy(separator = it)) }
    RuleDivider()
    InlineMultiChipsRow(chipsTitle, options, rule.metaParts, !busy) {
        onUpdate(rule.copy(metaParts = it.toMutableList()))
    }
}

internal fun ruleSummary(rule: RenameRule): String = when (rule.type) {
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
    RenameRuleType.IMAGE_META -> "图像参数 ${rule.metaParts.size} 项（${if (rule.metaMode == "replace") "仅按参数" else "拼接"}）"
    RenameRuleType.AUDIO_META -> "音频参数 ${rule.metaParts.size} 项（${if (rule.metaMode == "replace") "仅按标签" else "拼接"}）"
    RenameRuleType.MEDIA_META -> "媒体信息 ${rule.metaParts.size} 项（${if (rule.metaMode == "replace") "仅按参数" else "拼接"}）"
    RenameRuleType.WIDTH -> when (rule.widthMode) {
        "full2halfEn" -> "全角转半角（英文）"; "full2halfZh" -> "全角转半角（中文）"
        "half2fullEn" -> "半角转全角（英文）"; else -> "半角转全角（中文）"
    }
    RenameRuleType.DATETIME -> "按" + when (rule.dateSource) {
        "now" -> "当前时间"; "modified" -> "修改时间"; else -> "创建时间"
    } + "拼接 " + rule.dateParts.size + " 段"
    RenameRuleType.CSV -> if (rule.csvLabel.isBlank()) "未导入 CSV" else "CSV「${rule.csvLabel}」"
    RenameRuleType.STRIP_AFFIX -> listOfNotNull(if (rule.stripPrefix) "前缀" else null, if (rule.stripSuffix) "后缀" else null).joinToString("、") + "去除"
    RenameRuleType.SPACE -> when (rule.spaceMode) {
        "all" -> "删除全部空格"; "collapse" -> "压缩空格"; else -> "去首尾空格"
    }
    RenameRuleType.STRIP_RELEASE_GROUP -> "去掉末尾发布组标记"
}
