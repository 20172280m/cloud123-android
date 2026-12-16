package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.TextField
import androidx.compose.ui.unit.DpSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.HorizontalDivider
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private data class Condition(val field: String, val value: String)

private data class CategoryRule(
    val media: String,
    val name: String,
    val conditions: MutableList<Condition>,
) {
    fun summary(): String {
        if (conditions.isEmpty()) return "默认归类：前面的都没中，就归到这里"
        return "满足全部：" + conditions.joinToString(" 且 ") { "${CATEGORY_FIELD_LABELS[it.field] ?: it.field}：${displayValue(it.field, it.value)}" }
    }

    fun serialize(): String = listOf(
        media,
        name,
        conditions.joinToString(";") { "${it.field}=${it.value}" },
    ).joinToString("\u001F")
}

private data class FieldMeta(val key: String, val label: String, val hint: String, val options: List<Pair<String, String>>)

private val GENRES = listOf(
    "音乐 / 演唱会" to "10402", "动画 / 动漫" to "16", "纪录片" to "99", "儿童节目" to "10762",
    "真人秀 / 综艺" to "10764,10767", "脱口秀" to "10767", "剧情片" to "18", "喜剧片" to "35",
    "动作片" to "28", "科幻片" to "878", "恐怖片" to "27", "爱情片" to "10749",
    "家庭片" to "10751", "犯罪片" to "80", "战争片" to "10752", "历史片" to "36", "新闻节目" to "10763",
)
private val LANGUAGES = listOf(
    "中文（普通话）" to "zh", "英语" to "en", "日语" to "ja", "韩语" to "ko", "法语" to "fr",
    "德语" to "de", "西班牙语" to "es", "意大利语" to "it", "俄语" to "ru", "泰语" to "th",
)
private val COUNTRIES = listOf(
    "中国大陆" to "CN", "中国香港" to "HK", "中国澳门" to "MO", "中国台湾" to "TW", "美国" to "US",
    "日本" to "JP", "韩国" to "KR", "英国" to "GB", "法国" to "FR", "德国" to "DE",
    "印度" to "IN", "泰国" to "TH", "新加坡" to "SG", "加拿大" to "CA", "澳大利亚" to "AU",
)
private val CATEGORY_FIELDS = listOf(
    FieldMeta("genre_ids", "影片类型", "按 TMDB 给这部片打的类型标签判断，可多选。", GENRES),
    FieldMeta("release_year", "上映年份", "填2020、2020-2024、!2023，可用中英文逗号分隔；排除项优先。", emptyList()),
    FieldMeta("original_language", "对白语言", "按原声语言判断，可多选。", LANGUAGES),
    FieldMeta("production_countries", "制片国家 / 地区", "按参与制作的国家或地区判断。", COUNTRIES),
    FieldMeta("origin_country", "首播国家 / 地区", "按剧集最初播出的国家或地区判断。", COUNTRIES),
    FieldMeta("filename", "文件名包含", "匹配原文件名中的词；逗号分隔任一命中，!前缀表示排除。", emptyList()),
)
private val CATEGORY_FIELD_LABELS = CATEGORY_FIELDS.associate { it.key to it.label }

private fun displayValue(field: String, value: String): String {
    val options = CATEGORY_FIELDS.firstOrNull { it.key == field }?.options.orEmpty()
    val whole = options.firstOrNull { it.second == value }
    if (whole != null) return whole.first
    return value.split(',').map { token -> options.firstOrNull { it.second == token.trim() }?.first ?: token.trim() }.joinToString("、")
}

/** 二级分类：决定整理后放进哪个子文件夹。对齐鸿蒙 `OrganizeCategoryRulesPage`。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrganizeCategoryRulesScreen(
    entries: List<String>,
    onBack: () -> Unit,
    onSave: (List<String>) -> Unit,
) = OrganizeSettingsTheme {
    val allRules = remember {
        mutableStateListOf<CategoryRule>().apply {
            entries.forEach { line ->
                val parts = line.split('\u001F')
                if (parts.size >= 2) {
                    val conditions = parts.getOrNull(2).orEmpty().split(';').mapNotNull { token ->
                        if (!token.contains('=')) null else Condition(token.substringBefore('='), token.substringAfter('='))
                    }
                    add(CategoryRule(parts[0], parts[1], conditions.toMutableList()))
                }
            }
        }
    }
    var media by remember { mutableStateOf("movie") }
    var guideOpen by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(-1) }
    var editing by remember { mutableStateOf(-1) }
    var editName by remember { mutableStateOf("") }
    val editConditions = remember { mutableStateListOf<Condition>() }
    var error by remember { mutableStateOf("") }
    BackHandler { onBack() }

    val rules = allRules.filter { it.media == media }
    fun globalIndex(rule: CategoryRule): Int = allRules.indexOf(rule)

    fun startEdit(rule: CategoryRule, index: Int) {
        editing = index
        expanded = -1
        editName = rule.name
        editConditions.clear()
        editConditions.addAll(rule.conditions)
        error = ""
    }

    fun commit(): Boolean {
        if (editing < 0) return true
        val name = editName.trim()
        if (name.isEmpty()) { error = "分类名不能为空（它就是整理后的子文件夹名）"; return false }
        if (editConditions.isEmpty()) { error = "至少留一个条件；不设条件请删掉这条"; return false }
        editConditions.forEach { condition ->
            if (condition.value.isBlank()) {
                error = "「${CATEGORY_FIELD_LABELS[condition.field]}」还没填值"
                return false
            }
        }
        val original = allRules[editing]
        allRules[editing] = original.copy(name = name, conditions = editConditions.toMutableList())
        editing = -1
        error = ""
        return true
    }

    fun save() {
        if (!commit()) return
        val lines = allRules.map { it.serialize() }
        try { com.cloud123.app.core.OrganizeCategories.validate(lines) }
        catch (failure: IllegalArgumentException) { error = failure.message.orEmpty(); return }
        onSave(lines)
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "二级分类",
            onBack = onBack,
        ) {

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.tertiaryContainer).padding(Space.md),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(MiuixSymbols.info, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(Space.xs))
                            Column {
                                Text("整理后的文件放进哪里", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "从上往下逐条判断，命中即停；最后一条「默认归类」接住没命中的片子，不能删也不能改。",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                        Spacer(Modifier.height(Space.xs))
                        Button(
                            onClick = { guideOpen = !guideOpen },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
                            insideMargin = PaddingValues(0.dp),
                            minWidth = 0.dp,
                            minHeight = 32.dp,
                        ) {
                            Text("6 种判断维度各看什么", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            Text(if (guideOpen) "收起" else "展开", fontSize = FontSize.sub, color = MiuixTheme.colorScheme.primary)
                            Icon(
                                if (guideOpen) MiuixSymbols.expandLess else MiuixSymbols.expandMore1,
                                null,
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (guideOpen) {
                            CATEGORY_FIELDS.forEach { field ->
                                Spacer(Modifier.height(Space.xs))
                                Text(field.label, fontSize = FontSize.caption, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                                Text(field.hint, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                    if (error.isNotEmpty() && editing < 0) Text(error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
                    Spacer(Modifier.height(Space.xs))
                }

                item {
                    TabRowWithContour(
                        tabs = listOf("电影", "剧集"),
                        selectedTabIndex = if (media == "tv") 1 else 0,
                        maxWidth = 280.dp,
                        onTabSelected = { index ->
                            if (editing >= 0) return@TabRowWithContour
                            media = if (index == 0) "movie" else "tv"
                            expanded = -1
                        },
                    )
                    Spacer(Modifier.height(Space.xs))
                }

                itemsIndexed(rules) { index, rule ->
                    val global = globalIndex(rule)
                    if (editing == global) {
                        CategoryEditor(
                            name = editName,
                            conditions = editConditions,
                            error = error,
                            onName = { editName = it; error = "" },
                            onConditions = { list -> editConditions.clear(); editConditions.addAll(list); error = "" },
                            onDelete = {
                                allRules.removeAt(global)
                                editing = -1
                                error = ""
                            },
                            onDone = { commit() },
                        )
                    } else {
                        val fallback = rule.conditions.isEmpty()
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surface),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 12.dp),
                            onClick = if (editing < 0) ({ expanded = if (expanded == global) -1 else global }) else null,
                            showIndication = editing < 0,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(22.dp).clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${index + 1}", fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                Spacer(Modifier.width(Space.sm))
                                Column(Modifier.weight(1f)) {
                                    Text(rule.name, fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                                    Spacer(Modifier.height(2.dp))
                                    Text(rule.summary(), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                                Icon(
                                    if (expanded == global) MiuixSymbols.expandLess else MiuixSymbols.expandMore1,
                                    null,
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (expanded == global) {
                                Spacer(Modifier.height(Space.xs))
                                HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine, thickness = Control.hairline)
                                Spacer(Modifier.height(Space.xs))
                                if (fallback) {
                                    Text(
                                        "这条是默认归类，不能改，它保证每部片都有去处",
                                        fontSize = FontSize.caption,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                } else {
                                    rule.conditions.forEach { condition ->
                                        Text(
                                            CATEGORY_FIELD_LABELS[condition.field] ?: condition.field,
                                            fontSize = FontSize.caption,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        )
                                        Text(displayValue(condition.field, condition.value), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            text = "删除",
                                            onClick = {
                                                allRules.removeAt(global)
                                                expanded = -1
                                            },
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
                                            text = "修改",
                                            onClick = { startEdit(rule, global) },
                                            modifier = Modifier.height(36.dp),
                                            colors = ButtonDefaults.textButtonColorsPrimary(),
                                            insideMargin = PaddingValues(horizontal = Space.md),
                                            minWidth = 0.dp,
                                        )
                                    }
                                }
                            }
                        }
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    text = "加一条分类",
                    onClick = {
                        val sameMedia = allRules.filter { it.media == media }
                        val fallback = sameMedia.lastOrNull()?.takeIf { it.conditions.isEmpty() }
                        val insertAt = if (fallback == null) allRules.size else allRules.indexOf(fallback)
                        allRules.add(
                            insertAt,
                            CategoryRule(media, "", mutableListOf(Condition("genre_ids", ""))),
                        )
                        startEdit(allRules[insertAt], insertAt)
                    },
                    modifier = Modifier.height(Control.buttonHeight),
                    enabled = editing < 0,
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                )
                TextButton(
                    text = "保存",
                    onClick = { save() },
                    modifier = Modifier.weight(1f).height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryEditor(
    name: String,
    conditions: List<Condition>,
    error: String,
    onName: (String) -> Unit,
    onConditions: (List<Condition>) -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    var conditionList by remember { mutableStateOf(conditions) }
    fun update(index: Int, field: String, value: String) {
        val next = conditionList.toMutableList()
        next[index] = Condition(field, value)
        conditionList = next
        onConditions(next)
    }

    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        TextField(
            value = name,
            onValueChange = onName,
            modifier = Modifier.fillMaxWidth(),
            label = "分类名，就是整理后的子文件夹名",
            useLabelAsPlaceholder = true,
            singleLine = true,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )

        conditionList.forEachIndexed { index, condition ->
            val meta = CATEGORY_FIELDS.firstOrNull { it.key == condition.field } ?: CATEGORY_FIELDS[0]
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm))
                    .background(MiuixTheme.colorScheme.surface).padding(Space.sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OverlayDropdownPreference(
                        title = "判断维度",
                        items = CATEGORY_FIELDS.map { it.label },
                        selectedIndex = CATEGORY_FIELDS.indexOfFirst { it.key == condition.field }.coerceAtLeast(0),
                        modifier = Modifier.weight(1f),
                        insideMargin = PaddingValues(horizontal = Space.xs),
                        onSelectedIndexChange = { next ->
                            val key = CATEGORY_FIELDS[next].key
                            if (condition.field != key) update(index, key, "")
                        },
                    )

                    if (conditionList.size > 1) {
                        IconButton(
                            onClick = {
                                val next = conditionList.toMutableList().also { it.removeAt(index) }
                                conditionList = next
                                onConditions(next)
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                MiuixSymbols.close1,
                                "删除条件",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                if (meta.options.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        meta.options.forEach { (label, value) ->
                            val optionTokens = value.split(',').map { it.trim() }
                            val selected = condition.value.split(',', '，').map { it.trim() }.containsAll(optionTokens)
                            Button(
                                onClick = {
                                    val parts = condition.value.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                                    if (selected) parts.removeAll { it in optionTokens } else optionTokens.filterNot { it in parts }.forEach { parts.add(it) }
                                    update(index, condition.field, parts.joinToString(","))
                                },
                                colors = ButtonDefaults.buttonColors(color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.secondaryContainer),
                                insideMargin = PaddingValues(horizontal = 9.dp, vertical = 5.dp),
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                            ) {
                                Text(label, fontSize = 11.sp, color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                run {
                    Spacer(Modifier.height(6.dp))
                    TextField(
                        value = condition.value,
                        onValueChange = { update(index, condition.field, it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = meta.hint,
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        insideMargin = DpSize(12.dp, 10.dp),
                        textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                }
            }
        }

        TextButton(
            text = "加一个条件",
            onClick = {
                val next = conditionList + Condition("genre_ids", "")
                conditionList = next
                onConditions(next)
            },
            modifier = Modifier.fillMaxWidth().height(34.dp),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        )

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
