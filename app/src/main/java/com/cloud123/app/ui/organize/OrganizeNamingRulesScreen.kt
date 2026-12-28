package com.cloud123.app.ui.organize

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextField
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space

private data class NamingKind(val key: String, val label: String)

private val NAMING_KINDS = listOf(
    NamingKind("movie", "电影文件名"),
    NamingKind("tv", "剧集文件名"),
    NamingKind("folder", "媒体文件夹"),
    NamingKind("season", "季文件夹"),
)

private val FIELD_LABELS = linkedMapOf(
    "title" to "标题",
    "enTitle" to "英文标题",
    "year" to "年份",
    "seasonEpisode" to "季集",
    "episodeTitle" to "集标题",
    "videoFormat" to "分辨率",
    "webSource" to "流媒体平台",
    "resourceType" to "资源类型",
    "effect" to "特效",
    "fps" to "帧率",
    "videoBit" to "位深",
    "videoCodec" to "视频编码",
    "audioCodec" to "音频编码",
    "releaseGroup" to "发布组",
    "customization" to "自定义",
    "tmdbId" to "TMDB ID",
    "season" to "季号",
)

private fun fieldsFor(kind: String): List<String> = com.cloud123.app.core.OrganizeNaming.fields(kind)

/** 命名规则：四个场景各维护一份字段顺序。对齐鸿蒙 `OrganizeNamingRulesPage`。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrganizeNamingRulesScreen(
    entries: List<String>,
    customizationText: String,
    onBack: () -> Unit,
    onSave: (List<String>, String) -> Unit,
) = OrganizeSettingsTheme {
    val rules = remember(entries) {
        NAMING_KINDS.associate { kind -> kind.key to mutableStateListOf<String>().apply {
            addAll(com.cloud123.app.core.OrganizeNaming.keys(kind.key, entries))
        } }
    }
    var custom by remember(customizationText) { mutableStateOf(customizationText) }
    var error by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("movie") }
    val fields = remember(kind, rules) { rules[kind] ?: mutableStateListOf() }
    BackHandler { onBack() }

    fun move(index: Int, delta: Int) {
        val target = index + delta
        if (target !in fields.indices) return
        val value = fields.removeAt(index)
        fields.add(target, value)
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "命名规则",
            onBack = onBack,
        ) {

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = Space.md, end = Space.md, bottom = 110.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
                            .background(MiuixTheme.colorScheme.tertiaryContainer).padding(Space.md),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(MiuixSymbols.info, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Space.xs))
                        Column {
                            Text("名字由这些字段按顺序拼出来", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "先选规则卡；点 ≡ 上移，点 × 移出。没识别到的字段整段跳过。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    Spacer(Modifier.height(Space.sm))
                }

                item {
                    TabRowWithContour(
                        tabs = NAMING_KINDS.map { it.label },
                        selectedTabIndex = NAMING_KINDS.indexOfFirst { it.key == kind }.coerceAtLeast(0),
                        maxWidth = 160.dp,
                        onTabSelected = { kind = NAMING_KINDS[it].key },
                    )
                    SmallTitle("已启用 ${rules[kind]?.size ?: 0} 个字段")
                    Spacer(Modifier.height(Space.md))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("会写进名字的字段", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.weight(1f))
                        Text("从上到下", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                    }
                    Spacer(Modifier.height(Space.xs))
                }

                item {
                    TextField(
                        value = custom,
                        onValueChange = { custom = it; error = "" },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = "自定义文本（四类命名共用）",
                        useLabelAsPlaceholder = false,
                    )
                    Text("启用“自定义”字段后参与命名；最多255字符，非法路径符号转为全角。")
                    if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error, fontSize = FontSize.caption)
                    Spacer(Modifier.height(Space.sm))
                }

                items(fields.size, key = { index -> "$kind-${fields[index]}" }) { index ->
                    val field = fields[index]
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = Space.sm)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(MiuixTheme.colorScheme.surface)
                            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.md))
                            .padding(horizontal = Space.sm, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { move(index, -1) }, modifier = Modifier.size(Control.touch)) {
                            Icon(
                                MiuixSymbols.menu,
                                "上移",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(Space.sm))
                        Text(
                            FIELD_LABELS[field] ?: field,
                            fontSize = FontSize.body,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { fields.removeAt(index) }, modifier = Modifier.size(Control.touch)) {
                            Icon(
                                MiuixSymbols.close1,
                                "移除",
                                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }

                item {
                    val available = fieldsFor(kind).filter { it !in fields }
                    if (available.isNotEmpty()) {
                        Spacer(Modifier.height(Space.sm))
                        Text("可添加的字段", fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                        Spacer(Modifier.height(Space.xs))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                            verticalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            available.forEach { field ->
                                Button(
                                    onClick = { fields.add(field) },
                                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.surface),
                                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 7.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                ) {
                                    Text("+", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
                                    Spacer(Modifier.width(3.dp))
                                    Text(FIELD_LABELS[field] ?: field, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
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
            ) {
                TextButton(
                    text = "保存",
                    onClick = {
                        val next = NAMING_KINDS.map { k ->
                            (listOf(k.key) + (rules[k.key] ?: emptyList())).joinToString("\u001F")
                        }
                        runCatching { com.cloud123.app.core.OrganizeNaming.validate(next, custom) }
                            .onSuccess { onSave(next, custom) }
                            .onFailure { error = it.message ?: "命名规则无效" }
                    },
                    modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}
