package com.cloud123.app.ui.resource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.EmbyLookupResult
import com.cloud123.app.data.EmbyMatchedItem
import com.cloud123.app.data.EmbyMediaVersion
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 海报墙左下角「在库」轻角标：仅在命中本机 Emby 片库索引时展示，与评分/转存角标错位不遮挡。 */
@Composable
internal fun EmbyInLibraryBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(5.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF059669).copy(alpha = 0.88f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = MiuixSymbols.ok,
            contentDescription = null,
            modifier = Modifier.size(9.5.dp),
            tint = Color.White,
        )
        Text(
            text = "在库",
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
        )
    }
}

/**
 * 详情页 Emby 片库查重状态条：
 * - 未配置 Emby 时完全隐藏，保持界面零干扰；
 * - 未收录时仅呈现极轻单行提示；
 * - 已收录时清晰列出库内已有版本规格（分辨率/片源、杜比视界/HDR、编码、音轨、体积、制作组，剧集含季/集统计），
 *   方便在点击转存前一眼判断是否已有或需要洗版。
 */
@Composable
internal fun EmbyLibraryStatusSection(
    result: EmbyLookupResult,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result is EmbyLookupResult.NotConfigured) return

    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

    when (result) {
        EmbyLookupResult.NotConfigured -> Unit
        EmbyLookupResult.Loading -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                CircularProgressIndicator(
                    size = 12.dp,
                    strokeWidth = 1.6.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = mutedColor),
                )
                Text(
                    text = "正在查询 Emby 片库…",
                    fontSize = FontSize.caption,
                    color = mutedColor,
                )
            }
        }
        EmbyLookupResult.NotInLibrary -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = MiuixSymbols.tv,
                    contentDescription = null,
                    modifier = Modifier.size(13.5.dp),
                    tint = mutedColor,
                )
                Text(
                    text = "Emby 未收录",
                    fontSize = FontSize.caption,
                    color = mutedColor,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = MiuixSymbols.refresh,
                    contentDescription = "重新查询",
                    modifier = Modifier
                        .size(15.dp)
                        .clickable(onClick = onRefresh),
                    tint = mutedColor,
                )
            }
        }
        is EmbyLookupResult.Error -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = MiuixSymbols.info,
                    contentDescription = null,
                    modifier = Modifier.size(13.5.dp),
                    tint = mutedColor,
                )
                Text(
                    text = "Emby 查询失败：${result.message}",
                    fontSize = FontSize.caption,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "重试",
                    fontSize = FontSize.caption,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onRefresh),
                )
            }
        }
        is EmbyLookupResult.InLibrary -> {
            EmbyInLibraryDetailCard(
                items = result.items,
                isDark = isDark,
                onRefresh = onRefresh,
                modifier = modifier,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmbyInLibraryDetailCard(
    items: List<EmbyMatchedItem>,
    isDark: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val emeraldFg = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
    val emeraldBg = if (isDark) Color(0xFF10B981).copy(alpha = 0.13f) else Color(0xFF10B981).copy(alpha = 0.08f)
    val emeraldBorder = if (isDark) Color(0xFF34D399).copy(alpha = 0.28f) else Color(0xFF059669).copy(alpha = 0.22f)
    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

    val allVersions = items.flatMap { it.versions }
    val primarySeries = items.firstOrNull { it.isSeries }
    val headerSummary = when {
        primarySeries != null -> buildList {
            if (primarySeries.seasonCount > 0) add("共 ${primarySeries.seasonCount} 季")
            if (primarySeries.episodeCount > 0) add("${primarySeries.episodeCount} 集")
            if (primarySeries.seasonSummary.isNotBlank()) add(primarySeries.seasonSummary)
        }.joinToString(" · ")
        allVersions.size > 1 -> "${allVersions.size} 个版本"
        allVersions.size == 1 -> "已有 1 个版本"
        else -> "已在片库中"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(emeraldBg)
            .border(0.6.dp, emeraldBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = MiuixSymbols.ok,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = emeraldFg,
            )
            Text(
                text = "Emby 已收录",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = emeraldFg,
            )
            if (headerSummary.isNotBlank()) {
                Text(
                    text = headerSummary,
                    fontSize = 11.5.sp,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Box(Modifier.weight(1f))
            }
            Icon(
                imageVector = MiuixSymbols.refresh,
                contentDescription = "刷新片库状态",
                modifier = Modifier
                    .size(14.5.dp)
                    .clickable(onClick = onRefresh),
                tint = emeraldFg.copy(alpha = 0.8f),
            )
        }

        val versionsToShow = allVersions.take(3)
        versionsToShow.forEach { version ->
            EmbyVersionSpecRow(
                version = version,
                isSeriesSample = primarySeries != null,
                isDark = isDark,
            )
        }
        if (allVersions.size > 3) {
            Text(
                text = "另有 ${allVersions.size - 3} 个版本未展开",
                fontSize = 10.5.sp,
                color = mutedColor,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmbyVersionSpecRow(
    version: EmbyMediaVersion,
    isSeriesSample: Boolean,
    isDark: Boolean,
) {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val mutedColor = MiuixTheme.colorScheme.onSurfaceVariantSummary

    val qualBg = if (isDark) Color(0xFF34D399).copy(alpha = 0.16f) else Color(0xFF059669).copy(alpha = 0.12f)
    val qualFg = if (isDark) Color(0xFF6EE7B7) else Color(0xFF047857)
    val dvBg = if (isDark) Color(0xFFA78BFA).copy(alpha = 0.16f) else Color(0xFF6366F1).copy(alpha = 0.10f)
    val dvFg = if (isDark) Color(0xFFC4B5FD) else Color(0xFF4F46E5)
    val hdrBg = if (isDark) Color(0xFFFFD166).copy(alpha = 0.15f) else Color(0xFFF59E0B).copy(alpha = 0.12f)
    val hdrFg = if (isDark) Color(0xFFFFD166) else Color(0xFFB45309)
    val audioBg = if (isDark) Color(0xFF2DD4BF).copy(alpha = 0.15f) else Color(0xFF0D9488).copy(alpha = 0.10f)
    val audioFg = if (isDark) Color(0xFF5EEAD4) else Color(0xFF0F766E)
    val neutralBg = onSurface.copy(alpha = if (isDark) 0.10f else 0.06f)

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val headline = version.qualityHeadline.ifBlank { version.label.take(18) }
            if (headline.isNotBlank()) {
                EmbyMicroTag(
                    text = headline,
                    icon = MiuixSymbols.movie,
                    bg = qualBg,
                    fg = qualFg,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            version.hdrTags.forEach { tag ->
                val isDv = tag == "杜比视界"
                EmbyMicroTag(
                    text = tag,
                    icon = if (isDv) MiuixSymbols.visionSpark else MiuixSymbols.displayBrightness,
                    bg = if (isDv) dvBg else hdrBg,
                    fg = if (isDv) dvFg else hdrFg,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (version.videoCodec.isNotBlank()) {
                EmbyMicroTag(
                    text = version.videoCodec,
                    icon = null,
                    bg = neutralBg,
                    fg = onSurface,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (version.audioSummary.isNotBlank()) {
                EmbyMicroTag(
                    text = version.audioSummary,
                    icon = MiuixSymbols.volumeUp,
                    bg = audioBg,
                    fg = audioFg,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (version.releaseGroup.isNotBlank()) {
                EmbyMicroTag(
                    text = version.releaseGroup,
                    icon = MiuixSymbols.tags,
                    bg = neutralBg,
                    fg = onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val tailParts = buildList {
            if (version.sizeLabel.isNotBlank()) {
                add(if (isSeriesSample) "单集约 ${version.sizeLabel}" else version.sizeLabel)
            }
            if (version.bitrateLabel.isNotBlank()) add(version.bitrateLabel)
            if (version.fileName.isNotBlank()) add(version.fileName)
        }
        if (tailParts.isNotEmpty()) {
            Text(
                text = tailParts.joinToString(" · "),
                fontSize = 11.sp,
                color = mutedColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmbyMicroTag(
    text: String,
    icon: ImageVector?,
    bg: Color,
    fg: Color,
    fontWeight: FontWeight = FontWeight.Medium,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(10.dp),
                tint = fg,
            )
        }
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = fontWeight,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
