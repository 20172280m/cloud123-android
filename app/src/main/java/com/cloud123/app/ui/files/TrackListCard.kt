package com.cloud123.app.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaTrack
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.Radius
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TrackListCard(meta: MediaMeta) {
    val colors = MiuixTheme.colorScheme
    val (subtitles, audio) = remember(meta) { meta.tracks.partition { it.subtitle } }
    var selected by remember(meta) { mutableStateOf("全部") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(Radius.lg))
            .background(colors.surface)
            .border(Control.hairline, colors.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (meta.kind == MediaMeta.Kind.VIDEO) {
                "内封音轨（${audio.size}）与字幕（${subtitles.size}）"
            } else {
                "内封音轨（${audio.size}）"
            },
            fontSize = 14.5.sp,
            color = colors.onSurface,
            fontWeight = FontWeight.Bold,
        )

        if (audio.isEmpty()) {
            Text("未读取到内封音轨", fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        } else {
            audio.forEachIndexed { i, track ->
                TrackLine("音轨 ${i + 1}", track)
            }
        }

        if (meta.kind == MediaMeta.Kind.VIDEO) {
            HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
            if (subtitles.isEmpty()) {
                Text("未读取到内封字幕", fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
            } else {
                val langs = remember(subtitles) { subtitles.map { it.language }.distinct() }
                if (langs.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf("全部") + langs).forEach { lang ->
                            val active = selected == lang
                            Button(
                                onClick = { selected = lang },
                                colors = if (active) {
                                    ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer)
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                                insideMargin = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                                minWidth = 0.dp,
                                minHeight = 28.dp,
                            ) {
                                Text(
                                    lang,
                                    fontSize = 12.sp,
                                    color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
                subtitles.forEachIndexed { i, track ->
                    if (selected == "全部" || selected == track.language) {
                        TrackLine("字幕 ${i + 1}", track)
                    }
                }
            }
            Text(
                "仅按需解析当前文件内封轨道，外挂字幕请在播放页选择。",
                color = colors.onSurfaceVariantActions,
                fontSize = 11.5.sp,
            )
        }
    }
}

@Composable
private fun TrackLine(label: String, track: MediaTrack) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = listOf(label, track.language, track.title).filter { it.isNotEmpty() }.joinToString(" · "),
            fontSize = 13.5.sp,
            color = MiuixTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (track.description.isNotBlank()) {
            Text(
                text = track.description,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
