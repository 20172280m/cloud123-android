package com.cloud123.app.ui.pan115

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.pan115.default115Faces
import com.cloud123.app.data.pan115.displaySmileys
import com.cloud123.app.data.pan115.smileyToken
import com.cloud123.app.ui.theme.FontSize
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ChatFace(url: String, label: String, size: Dp) {
    val context = LocalContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context).data(url).apply {
            if (url.startsWith("https://yun.115.com/0/face/")) addHeader("Referer", Pan115Config.CHAT_REFERER)
            if (Build.VERSION.SDK_INT >= 28) decoderFactory(ImageDecoderDecoder.Factory())
            else decoderFactory(GifDecoder.Factory())
        }.build()
    }
    var failed by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (failed || url.isBlank()) Text(label, fontSize = if (size >= 60.dp && label.length <= 4) 30.sp else 12.sp)
        else AsyncImage(request, label, modifier = Modifier.size(size), onError = { failed = true })
    }
}

@Composable
internal fun ChatInlineFaces(raw: String) {
    val (annotated, faces) = remember(raw) {
        val placeholders = mutableMapOf<String, InlineTextContent>()
        val text = buildAnnotatedString {
            var cursor = 0
            smileyToken.findAll(raw).forEach { match ->
                append(raw.substring(cursor, match.range.first))
                val name = match.groupValues[2]
                val url = default115Faces[name]
                if (url == null) append(displaySmileys(match.value)) else {
                    placeholders[name] = InlineTextContent(Placeholder(26.sp, 26.sp, PlaceholderVerticalAlign.TextCenter)) {
                        ChatFace(url, name, 26.dp)
                    }
                    appendInlineContent(name, "[$name]")
                }
                cursor = match.range.last + 1
            }
            append(raw.substring(cursor))
        }
        text to placeholders
    }
    BasicText(annotated, inlineContent = faces, style = TextStyle(fontSize = FontSize.body, lineHeight = 24.sp,
        color = MiuixTheme.colorScheme.onSurface))
}
