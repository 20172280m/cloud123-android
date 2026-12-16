package com.cloud123.app.ui.files

import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaTrack

@Composable
internal fun TrackListCard(meta: MediaMeta) {
    val colors = MiuixTheme.colorScheme
    val (subtitles, audio) = remember(meta) { meta.tracks.partition { it.subtitle } }
    var selected by remember(meta) { mutableStateOf("全部") }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (meta.kind == MediaMeta.Kind.VIDEO) "音轨与字幕" else "音轨", color = colors.onSurface, fontWeight = FontWeight.Bold)
            if (audio.isEmpty()) Text("没有读到内封音轨", color = colors.onSurfaceVariantSummary)
            audio.forEachIndexed { i, track -> TrackLine("音轨 ${i + 1}", track) }
            if (meta.kind == MediaMeta.Kind.VIDEO) {
                HorizontalDivider(color = colors.dividerLine)
                if (subtitles.isEmpty()) Text("未读取到内封字幕", color = colors.onSurfaceVariantSummary)
                else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf("全部") + subtitles.map { it.language }.distinct()).forEach { lang ->
                            Button(
                                onClick = { selected = lang },
                                colors = if (selected == lang) ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer) else ButtonDefaults.buttonColors(),
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) { Text(lang, color = if (selected == lang) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface) }
                        }
                    }
                    subtitles.forEachIndexed { i, track ->
                        if (selected == "全部" || selected == track.language) TrackLine("字幕 ${i + 1}", track)
                    }
                }
                Text("仅列出系统读取到的内封轨道，外挂字幕请在播放页选择。", color = colors.onSurfaceVariantActions, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TrackLine(label: String, track: MediaTrack) {
    Column {
        Text(listOf(label, track.language, track.title).filter { it.isNotEmpty() }.joinToString(" · "), color = MiuixTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
        Text(track.description, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
