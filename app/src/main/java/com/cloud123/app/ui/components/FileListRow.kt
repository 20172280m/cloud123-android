package com.cloud123.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.core.formatSize
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.files.FileMetadata
import com.cloud123.app.ui.files.Pan115PinnedCorner
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val FileRowMargin = PaddingValues(start = Space.md, end = Space.xs, top = Space.xs, bottom = Space.xs)

/**
 * 文件列表行：文件页 / 搜索页 / 回收站共用。
 * 44 图标 + 两行文本 + 右侧三点；selected 非空时右侧换成多选圆圈（回收站与文件页共用）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileListRow(
    file: PanFile,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    selected: Boolean? = null,
    metaText: String? = null,
    showCheckbox: Boolean = selected != null,
    endAction: (@Composable () -> Unit)? = null,
) {
    val secondary = remember(metaText, file.modifiedAt, file.isFolder, file.size, file.folderSize) {
        metaText ?: buildString {
            append(formatShortDateTime(file.modifiedAt))
            append("  ·  ")
            append(when {
                !file.isFolder -> formatSize(file.size)
                file.folderSize != null -> formatSize(file.folderSize)
                else -> "—"
            })
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
        cornerRadius = 0.dp,
        showIndication = true,
        onClick = onClick,
        onLongPress = onLongClick,
    ) {
        Box {
            BasicComponent(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = FileRowMargin,
                startAction = {
                    FileRowThumb(file, Control.listFileIcon)
                    Spacer(Modifier.width(Space.sm))
                },
                endActions = {
                    if (endAction != null) {
                        endAction()
                    } else {
                        if (file.isSystem) BadgeChip("系统")
                        if (showCheckbox && selected != null) {
                            SelectionCheck(selected, onClick = onClick)
                        } else if (onMore != null) {
                            // A long press on the overflow control also enters selection mode.
                            Card(
                                modifier = Modifier.size(Control.touch),
                                colors = CardDefaults.defaultColors(color = Color.Transparent),
                                cornerRadius = 40.dp,
                                showIndication = true,
                                onClick = onMore,
                                onLongPress = onLongClick,
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(MiuixSymbols.more, "更多操作", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                }
                            }
                        }
                    }
                },
            ) {
                Text(
                    file.name, fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onBackground,
                )
                FileMetadata(file.cloudStarred) {
                    Text(
                        secondary, fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (file.cloudPinned) Pan115PinnedCorner(Modifier.align(Alignment.TopStart))
        }
    }
}

/** 圆形多选框：选中主色实心 + 对勾，未选中描边空心。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelectionCheck(
    selected: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(modifier.size(Control.touch), contentAlignment = Alignment.Center) {
        Checkbox(state = ToggleableState(selected), onClick = onClick, enabled = enabled)
    }
}
