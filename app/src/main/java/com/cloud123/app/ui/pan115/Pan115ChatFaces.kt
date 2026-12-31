package com.cloud123.app.ui.pan115

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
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
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.data.pan115.ChatFaceCache
import com.cloud123.app.data.pan115.default115Faces
import com.cloud123.app.data.pan115.displaySmileys
import com.cloud123.app.data.pan115.smileyToken
import com.cloud123.app.ui.theme.FontSize
import kotlinx.coroutines.ensureActive
import okhttp3.Request
import java.io.File
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private class Face(val preview: ImageBitmap, val animation: ByteArray?)

private object OfficialFaces {
    @Volatile private var instance: ChatFaceCache<Face>? = null

    fun cache(context: Context) = instance ?: synchronized(this) {
        instance ?: ChatFaceCache(File(context.cacheDir, "115-faces"), ::download, ::decode).also { instance = it }
    }

    private suspend fun download(url: String): ByteArray {
        val request = Request.Builder().url(url).header("Referer", Pan115Config.CHAT_REFERER).build()
        return CancellableHttp.use(Http.client.newCall(request)) { response, job ->
            check(response.isSuccessful)
            BoundedInput.read(requireNotNull(response.body).byteStream(), ChatFaceCache.MAX_BYTES) { job.ensureActive() }
        }
    }

    private fun decode(bytes: ByteArray): Face? {
        // 115 serves animated GIFs with .png paths and sometimes JPEG response headers.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..256 || bounds.outHeight !in 1..256) return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return Face(bitmap.asImageBitmap(), bytes.takeIf { bounds.outMimeType == "image/gif" })
    }
}

@Composable
internal fun ChatFace(url: String, label: String, size: Dp) = key(url) {
    val context = LocalContext.current
    val cache = remember { OfficialFaces.cache(context.applicationContext).takeIf { url in default115Faces.values } }
    val face by produceState(cache?.peek(url)) { if (cache != null && value == null) value = cache.load(url) }
    val preview = remember(face) { face?.let { BitmapPainter(it.preview) } }
    val source: Any? = if (cache == null) url.takeIf { it.isNotBlank() } else face?.animation
    val request = remember(context, source) {
        if (source == null) return@remember null
        ImageRequest.Builder(context).data(source).apply {
            if (url.startsWith("https://yun.115.com/0/face/")) addHeader("Referer", Pan115Config.CHAT_REFERER)
            if (Build.VERSION.SDK_INT >= 28) decoderFactory(ImageDecoderDecoder.Factory())
            else decoderFactory(GifDecoder.Factory())
        }.build()
    }
    var failed by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            request != null && !failed -> AsyncImage(request, label, modifier = Modifier.size(size),
                placeholder = preview, error = preview, onError = { failed = true })
            preview != null -> Image(preview, label, Modifier.size(size))
            else -> Text(label, fontSize = if (size >= 60.dp && label.length <= 4) 30.sp else 12.sp)
        }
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
