package com.cloud123.app.ui.components

import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.foundation.shape.CircleShape
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.R
import com.cloud123.app.core.fileVisualOf
import com.cloud123.app.model.PanFile

/** 只要文件名、不持有完整 PanFile 的场景（传输列表等）。 */
@Composable
fun FileTypeIcon(
    fileName: String,
    size: Dp = 44.dp,
    inCover: Boolean = false,
    badgeBorderColor: Color = MiuixTheme.colorScheme.surface,
) {
    FileTypeIconContent(fileName = fileName, size = size, badgeBorderColor = badgeBorderColor)
}

@Composable
fun FileTypeIcon(
    file: PanFile,
    size: Dp = 44.dp,
    inCover: Boolean = false,
    badgeBorderColor: Color = MiuixTheme.colorScheme.surface,
) {
    if (file.isFolder) {
        FolderIcon(width = if (inCover) size * 0.8f else size)
        return
    }
    FileTypeIconContent(fileName = file.name, size = size, badgeBorderColor = badgeBorderColor)
}

@Composable
private fun FileTypeIconContent(
    fileName: String,
    size: Dp,
    badgeBorderColor: Color,
) {
    val visual = remember(fileName) { fileVisualOf(fileName) }
    Box(modifier = Modifier.size(size)) {
        Image(
            painter = painterResource(visual.icon),
            contentDescription = null,
            modifier = Modifier.size(size),
            contentScale = ContentScale.Fit,
        )
        if (visual.badge.isNotEmpty()) {
            Badge(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .widthIn(max = size)
                    .border(1.dp, badgeBorderColor, CircleShape),
                containerColor = MiuixTheme.colorScheme.primary,
                contentColor = MiuixTheme.colorScheme.onPrimary,
            ) {
                Text(
                    text = visual.badge,
                    fontSize = (size.value * 0.21f).coerceIn(8f, 11f).sp,
                    color = MiuixTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun FolderIcon(width: Dp) {
    Icon(
        imageVector = MiuixSymbols.folderFill,
        contentDescription = null,
        modifier = Modifier.size(width),
        tint = MiuixTheme.colorScheme.primary,
    )
}

@Composable
fun FileMetaText(text: String) {
    Text(text, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

/** 系统文件等行内标记。 */
@Composable
fun BadgeChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MiuixTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = MiuixTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
