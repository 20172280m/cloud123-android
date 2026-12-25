package com.cloud123.app.ui.resource

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.data.EmbyLibraryManager
import com.cloud123.app.data.HgemeItem
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val HGEME_IMAGE_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

internal fun hgemeDirToEmbyMediaType(dir: String): String = when (dir.trim().lowercase()) {
    "mv" -> "movie"
    "tv", "ac" -> "tv"
    else -> ""
}

@Composable
internal fun HgemePosterCard(
    item: HgemeItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val embyIndexVersion = EmbyLibraryManager.indexVersion
    val inEmby = remember(item.id, item.title, item.year, item.dir, embyIndexVersion) {
        EmbyLibraryManager.findInIndex(
            title = item.title,
            year = item.year.trim().toIntOrNull() ?: 0,
            mediaType = hgemeDirToEmbyMediaType(item.dir),
        ) != null
    }
    Column(
        modifier = modifier.clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(Radius.md))
                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        ) {
            if (item.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = remember(item.coverUrl) {
                        ImageRequest.Builder(context)
                            .data(item.coverUrl)
                            .setHeader("User-Agent", HGEME_IMAGE_UA)
                            .setHeader("Referer", "https://img.1234cdn.com/")
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    MiuixSymbols.movie,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.4f),
                    modifier = Modifier.size(26.dp).align(Alignment.Center),
                )
            }
            if (item.statusText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = item.statusText,
                        color = Color.White,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val firstTag = item.qualityTags.firstOrNull()
            if (!firstTag.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = firstTag,
                        color = MiuixTheme.colorScheme.onPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            if (item.scoreText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "★ ${item.scoreText}",
                        color = Color(0xFFFFD54A),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            if (inEmby) {
                EmbyInLibraryBadge(modifier = Modifier.align(Alignment.BottomStart))
            }
        }
        Text(
            text = item.title,
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.year.isNotBlank()) {
            Text(
                text = item.year,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 10.5.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun HgemeMetaPill(
    text: String,
    color: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    background: Color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
) {
    if (text.isBlank()) return
    Text(
        text = text,
        color = color,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
internal fun HgemeFilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
internal fun HgemeSectionCaption(text: String) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = Space.md, vertical = 4.dp),
    )
}

@Composable
internal fun HgemeLoadingCard(text: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
            Spacer(Modifier.width(Space.xs))
            Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = FontSize.body)
        }
    }
}

@Composable
internal fun HgemeEmptyCard(title: String, hint: String = "") {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Icon(
                MiuixSymbols.movie,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f),
                modifier = Modifier.size(36.dp),
            )
            Text(title, color = MiuixTheme.colorScheme.onSurface, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            if (hint.isNotBlank()) {
                Text(hint, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun HgemeErrorCard(
    error: String,
    onRetry: () -> Unit,
    onOpenBrowser: () -> Unit,
    retryLabel: String = "重试",
) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(error, color = MiuixTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(retryLabel, onClick = onRetry, colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary())
                TextButton("浏览器打开", onClick = onOpenBrowser, colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColors())
            }
        }
    }
}

/** 横向滚动的单行标签容器（筛选、分类、线路切换共用）。 */
@Composable
internal fun HgemeChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Space.md, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = { content() },
    )
}
