package com.cloud123.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.model.FileTypeFilter
import com.cloud123.app.model.ProviderFilterOption
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 各文件类型统一的图标映射，供存储主页、文件筛选弹窗与搜索页共用。 */
internal val FileTypeFilter.symbol: ImageVector
    get() = when (this) {
        FileTypeFilter.IMAGE -> MiuixSymbols.image
        FileTypeFilter.VIDEO -> MiuixSymbols.play
        FileTypeFilter.AUDIO -> MiuixSymbols.music1
        FileTypeFilter.DOCUMENT -> MiuixSymbols.document
        FileTypeFilter.FOLDER -> MiuixSymbols.folder
        FileTypeFilter.ARCHIVE -> MiuixSymbols.compress
        FileTypeFilter.APPLICATION -> MiuixSymbols.appData
        FileTypeFilter.DISC -> MiuixSymbols.album1
        FileTypeFilter.TORRENT -> MiuixSymbols.sort2
        FileTypeFilter.SUBTITLE -> MiuixSymbols.editSubtitle
        FileTypeFilter.GAME -> MiuixSymbols.gameConsole
        FileTypeFilter.DESIGN -> MiuixSymbols.doodlePen
        FileTypeFilter.SYSTEM -> MiuixSymbols.settings
        FileTypeFilter.CODE -> MiuixSymbols.htmlViewer
        FileTypeFilter.BOOK -> MiuixSymbols.bookmark
        FileTypeFilter.STARRED -> MiuixSymbols.starFill
        FileTypeFilter.OTHER -> MiuixSymbols.more
    }

/** 各文件类型统一的颜色圆点，与 115 空间分类卡片色盘对齐。 */
internal val FileTypeFilter.dotTint: Color
    get() = when (this) {
        FileTypeFilter.AUDIO -> Color(0xFFF0A750)
        FileTypeFilter.BOOK -> Color(0xFFEC7354)
        FileTypeFilter.DOCUMENT -> Color(0xFF438AFB)
        FileTypeFilter.IMAGE -> Color(0xFF1FB6A0)
        FileTypeFilter.VIDEO -> Color(0xFF8268F7)
        FileTypeFilter.APPLICATION -> Color(0xFF50B3EE)
        FileTypeFilter.ARCHIVE -> Color(0xFF74B756)
        FileTypeFilter.FOLDER -> Color(0xFFE9A23B)
        FileTypeFilter.TORRENT -> Color(0xFF2FA4C7)
        FileTypeFilter.SUBTITLE -> Color(0xFF5C8CE6)
        FileTypeFilter.DISC -> Color(0xFF7C8CE0)
        FileTypeFilter.GAME -> Color(0xFFE86193)
        FileTypeFilter.DESIGN -> Color(0xFFAB68F0)
        FileTypeFilter.SYSTEM -> Color(0xFF7D8FA8)
        FileTypeFilter.CODE -> Color(0xFF39A96B)
        FileTypeFilter.STARRED -> Color(0xFFFFAB21)
        FileTypeFilter.OTHER -> Color(0xFF94A0B3)
    }

@Composable
internal fun FileTypeCategoryDot(label: String, tint: Color) {
    Box(Modifier.size(8.dp).background(tint, CircleShape))
    Spacer(Modifier.width(6.dp))
    Text(label, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface.copy(alpha = .85f), maxLines = 1)
}

/**
 * 存储主页空间卡内共用的四列分类快捷区：
 * - 115 / 123 / 百度 / 光鸭共用此布局，仅按各网盘支持的类型列表渲染；
 * - 若该网盘有更多分类（如 123 共 15 类），末位自动补「更多」入口展开全量面板。
 */
@Composable
internal fun StorageCategoryGrid(
    options: List<ProviderFilterOption>,
    hasMore: Boolean,
    accent: Color,
    onSelect: (FileTypeFilter) -> Unit,
    onMore: () -> Unit = {},
) {
    if (options.isEmpty()) return
    val slots: List<ProviderFilterOption?> = if (hasMore) options + null else options
    slots.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp)) {
            row.forEach { option ->
                if (option != null) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .clickable { onSelect(option.filter) }
                            .heightIn(min = 40.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileTypeCategoryDot(option.label, option.filter.dotTint)
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .clickable(onClick = onMore)
                            .heightIn(min = 40.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("更多", fontSize = 13.sp, color = accent, maxLines = 1)
                        Icon(MiuixSymbols.chevronForward, null, Modifier.padding(start = 2.dp).size(12.dp), tint = accent)
                    }
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * 三列文件类型筛选芯片网格，供文件页筛选弹窗与存储主页「更多分类」抽屉共用。
 */
@Composable
internal fun FileTypeFilterChipGrid(
    options: List<ProviderFilterOption>,
    selected: FileTypeFilter?,
    onSelect: (FileTypeFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        val rows = options.chunked(3)
        rows.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                row.forEach { option ->
                    val isSelected = selected == option.filter
                    Button(
                        onClick = { onSelect(option.filter) },
                        modifier = Modifier.weight(1f).heightIn(min = Control.touch),
                        colors = ButtonDefaults.buttonColors(
                            color = if (isSelected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
                        ),
                        insideMargin = PaddingValues(horizontal = 6.dp),
                        minWidth = 0.dp,
                        minHeight = 32.dp,
                    ) {
                        Icon(
                            imageVector = option.filter.symbol,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = option.label,
                            fontSize = 12.sp,
                            maxLines = 2,
                            color = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (rowIndex != rows.lastIndex) {
                Spacer(Modifier.height(Space.xs))
            }
        }
    }
}
