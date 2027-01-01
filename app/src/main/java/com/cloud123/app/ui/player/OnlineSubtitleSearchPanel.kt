package com.cloud123.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.ExtractedSubtitleEntry
import com.cloud123.app.data.OnlineSubtitleCandidate
import com.cloud123.app.data.OnlineSubtitleSource
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 播放器内「在线搜索字幕」浮窗状态快照。 */
data class OnlineSubtitlePanelState(
    val query: String = "",
    val searching: Boolean = false,
    val searchedOnce: Boolean = false,
    val computedCid: String = "",
    val items: List<OnlineSubtitleCandidate> = emptyList(),
    val warnings: List<String> = emptyList(),
    val error: String = "",
    val downloadingId: String = "",
    val archiveName: String = "",
    val archiveSourceLabel: String = "",
    val archiveLanguage: String = "",
    val archiveEntries: List<ExtractedSubtitleEntry> = emptyList(),
    val thunderEnabled: Boolean = true,
    val subhdEnabled: Boolean = true,
    val assrtEnabled: Boolean = true,
    val assrtConfigured: Boolean = false,
    val pikpakAvailable: Boolean = false,
)

private val OnlineCardSurface = Color(0xFFF7F8FA)
private val OnlineCardBorder = Color(0x18000000)
private val OnlineCardDivider = Color(0x12000000)
private val OnlineTextPrimary = Color(0xFF15171C)
private val OnlineTextSecondary = Color(0xFF6B7280)
private val OnlineMatchGreen = Color(0xFF15803D)
private val OnlineMatchGreenBg = Color(0x1A16A34A)
private val OnlineTagBg = Color(0x0E000000)

@Composable
internal fun OnlineSubtitleSearchOverlay(
    state: OnlineSubtitlePanelState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onDownload: (OnlineSubtitleCandidate) -> Unit,
    onPickArchiveEntry: (ExtractedSubtitleEntry) -> Unit,
    onDismissArchive: () -> Unit,
    portraitControlsHeight: Dp? = null,
    modifier: Modifier = Modifier,
) {
    var sourceFilter by remember { mutableStateOf<OnlineSubtitleSource?>(null) }
    val filteredItems = remember(state.items, sourceFilter) {
        if (sourceFilter == null) state.items else state.items.filter { it.source == sourceFilter }
    }
    val inArchiveMode = state.archiveEntries.isNotEmpty()

    BoxWithConstraints(
        modifier = modifier
            .abovePortraitControls(portraitControlsHeight)
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
    ) {
        val landscape = portraitControlsHeight == null && maxWidth > maxHeight
        val cardWidth = if (landscape) (maxWidth * 0.42f).coerceIn(320.dp, 410.dp) else (maxWidth * 0.88f).coerceIn(300.dp, 400.dp)
        val cardMaxHeight = if (landscape) (maxHeight - 76.dp).coerceIn(250.dp, 360.dp) else (maxHeight * 0.64f).coerceIn(340.dp, 540.dp)
        val cardBottomPadding = when {
            portraitControlsHeight != null -> 0.dp
            landscape -> 12.dp
            else -> 96.dp
        }
        val cardInteraction = remember { MutableInteractionSource() }

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .imePadding()
                .padding(
                    top = if (landscape) 64.dp else 0.dp,
                    end = Space.md,
                    bottom = cardBottomPadding,
                )
                .width(cardWidth)
                .wrapContentHeight()
                .heightIn(max = cardMaxHeight)
                .clip(RoundedCornerShape(22.dp))
                .background(OnlineCardSurface)
                .border(0.8.dp, OnlineCardBorder, RoundedCornerShape(22.dp))
                .clickable(interactionSource = cardInteraction, indication = null, onClick = {}),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 标题栏（紧凑留白，将更多高度留给字幕结果列表）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = { if (inArchiveMode) onDismissArchive() else onBack() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.back, "返回", tint = OnlineTextPrimary, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (inArchiveMode) "选择压缩包内字幕" else "在线搜索字幕",
                            color = OnlineTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (inArchiveMode && state.archiveName.isNotBlank()) {
                            Text(
                                text = state.archiveName,
                                color = OnlineTextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MiuixSymbols.close1, "关闭", tint = OnlineTextSecondary, modifier = Modifier.size(17.dp))
                    }
                }

                Box(Modifier.fillMaxWidth().height(0.6.dp).background(OnlineCardDivider))

                if (inArchiveMode) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(state.archiveEntries, key = { it.entryName + ":" + it.format }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = state.downloadingId.isEmpty()) { onPickArchiveEntry(entry) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = entry.entryName,
                                        color = OnlineTextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${entry.format.uppercase()} · 来自压缩包，点击挂载播放",
                                        color = OnlineTextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                FormatPill(entry.format.uppercase())
                            }
                            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(OnlineCardDivider))
                        }
                    }
                } else {
                    // 搜索栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(Color(0x10000000))
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = state.query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = TextStyle(color = OnlineTextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(PopoverAccent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                                modifier = Modifier.fillMaxWidth().padding(end = if (state.query.isNotEmpty()) 20.dp else 0.dp),
                                decorationBox = { inner ->
                                    if (state.query.isEmpty()) {
                                        Text("输入片名或文件名搜索", color = OnlineTextSecondary, fontSize = 12.5.sp)
                                    }
                                    inner()
                                },
                            )
                            if (state.query.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .clickable { onQueryChange("") },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(MiuixSymbols.close1, "清空", tint = OnlineTextSecondary, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(if (state.searching) PopoverAccent.copy(alpha = 0.55f) else PopoverAccent)
                                .clickable(enabled = !state.searching) { onSearch(state.query) }
                                .padding(horizontal = 13.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (state.searching) "搜索中" else "搜索",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    // 字幕源筛选 + CID 匹配状态
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val chips: List<Pair<OnlineSubtitleSource?, String>> = buildList {
                            add(null to "全部")
                            if (state.pikpakAvailable) add(OnlineSubtitleSource.PIKPAK to "PikPak")
                            add(OnlineSubtitleSource.THUNDER to "迅雷")
                            if (state.subhdEnabled) add(OnlineSubtitleSource.SUBHD to "SubHD")
                            add(OnlineSubtitleSource.ASSRT to "伪射手")
                        }
                        chips.forEach { (source, label) ->
                            val selected = sourceFilter == source
                            Text(
                                text = label,
                                color = if (selected) PopoverAccent else OnlineTextPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(if (selected) PopoverAccent.copy(alpha = 0.14f) else OnlineTagBg)
                                    .clickable { sourceFilter = source }
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (state.computedCid.isNotBlank()) {
                            Text(
                                text = "CID 已就绪",
                                color = OnlineMatchGreen,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(OnlineMatchGreenBg)
                                    .padding(horizontal = 7.dp, vertical = 2.5.dp),
                            )
                        }
                    }

                    if (state.error.isNotBlank()) {
                        Text(
                            text = state.error,
                            color = Color(0xFFDC2626),
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                        )
                    }
                    if (state.warnings.isNotEmpty() && filteredItems.isNotEmpty()) {
                        Text(
                            text = state.warnings.joinToString(" · "),
                            color = Color(0xFFB45309),
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                        )
                    }

                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(OnlineCardDivider))

                    // 结果区
                    when {
                        state.searching -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("正在检索在线字幕…", color = OnlineTextSecondary, fontSize = 13.sp)
                            }
                        }
                        filteredItems.isEmpty() -> {
                            val hint = when {
                                sourceFilter == OnlineSubtitleSource.PIKPAK && state.searchedOnce ->
                                    "PikPak 官方云端暂未收录该视频的字幕，可切换至「迅雷」或「全部」继续搜索。"
                                sourceFilter == OnlineSubtitleSource.ASSRT && !state.assrtConfigured ->
                                    "伪射手未配置 API Token，可在「播放设置 → 在线字幕搜索」填写。"
                                !state.searchedOnce -> {
                                    buildList {
                                        if (state.pikpakAvailable) add("PikPak 官方云端字幕已就绪")
                                        if (state.thunderEnabled) add("迅雷免配置开箱即用")
                                        if (state.subhdEnabled) add("SubHD 双语特效多")
                                        if (state.assrtEnabled && state.assrtConfigured) add("伪射手已就绪")
                                    }.joinToString(" · ").ifBlank { "请在播放设置中启用字幕源" }
                                }
                                state.warnings.any { it.contains("失败") } ->
                                    state.warnings.first { it.contains("失败") }
                                else -> "未找到匹配字幕，可精简关键词重试（例如只保留片名或集数）。"
                            }
                            Text(
                                text = hint,
                                color = OnlineTextSecondary,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp),
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                                contentPadding = PaddingValues(vertical = 2.dp),
                            ) {
                                items(filteredItems, key = { it.id }) { item ->
                                    val downloadingThis = state.downloadingId == item.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = state.downloadingId.isEmpty()) { onDownload(item) }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = item.title,
                                                color = OnlineTextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                lineHeight = 17.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                SourcePill(item.source)
                                                FormatPill(item.format.uppercase())
                                                if (item.isHashMatch) {
                                                    Text(
                                                        text = "精确匹配",
                                                        color = OnlineMatchGreen,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(OnlineMatchGreenBg)
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                                Text(
                                                    text = item.language,
                                                    color = OnlineTextSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (item.detailText.isNotBlank()) {
                                                Text(
                                                    text = item.detailText,
                                                    color = OnlineTextSecondary,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (downloadingThis) {
                                            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(PopoverAccent.copy(alpha = 0.12f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(MiuixSymbols.download, "下载挂载", tint = PopoverAccent, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(0.6.dp).background(OnlineCardDivider))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourcePill(source: OnlineSubtitleSource) {
    val (bg, fg) = when (source) {
        OnlineSubtitleSource.PIKPAK -> Color(0x140D9488) to Color(0xFF0F766E)
        OnlineSubtitleSource.THUNDER -> PopoverAccent.copy(alpha = 0.12f) to PopoverAccent
        OnlineSubtitleSource.SUBHD -> Color(0x14DC2626) to Color(0xFFB91C1C)
        OnlineSubtitleSource.ASSRT -> Color(0x168B5CF6) to Color(0xFF6D28D9)
    }
    Text(
        text = source.label,
        color = fg,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

@Composable
private fun FormatPill(text: String) {
    Text(
        text = text,
        color = OnlineTextSecondary,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(OnlineTagBg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}
