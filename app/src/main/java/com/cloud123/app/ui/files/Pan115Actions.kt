package com.cloud123.app.ui.files

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.pan115.Pan115Mark
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon

class Pan115Actions internal constructor(val pin: () -> Unit, val star: () -> Unit)

@Composable
internal fun pan115ActionsFor(
    provider: CloudProvider,
    dismiss: () -> Unit,
    reload: () -> Unit,
): (PanFile) -> Pan115Actions? {
    val owner = AccountStorage.namespace
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(owner) { mutableStateOf(false) }
    return { file ->
        fun change(mark: Pan115Mark, enabled: Boolean) {
            if (!busy && AppGraph.provider.current == CloudProvider.PAN115 && AccountStorage.namespace == owner) {
                busy = true
                dismiss()
                scope.launch {
                    try {
                        AppGraph.pan115Files.setMark(listOf(file.id), mark, enabled)
                        FolderListingStore.cache.invalidateAccount(owner)
                        if (AccountStorage.namespace == owner && AppGraph.provider.current == CloudProvider.PAN115) {
                            reload()
                            val result = when (mark) {
                                Pan115Mark.PIN -> if (enabled) "已置顶" else "已取消置顶"
                                Pan115Mark.STAR -> if (enabled) "已加星标" else "已取消星标"
                            }
                            Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        Toast.makeText(context, error.userMessage("115 操作失败，请刷新核对"), Toast.LENGTH_LONG).show()
                    } finally { busy = false }
                }
            }
        }
        if (provider == CloudProvider.PAN115 && file.id != "0" && !file.trashed) Pan115Actions(
            pin = { change(Pan115Mark.PIN, !file.cloudPinned) },
            star = { change(Pan115Mark.STAR, !file.cloudStarred) },
        ) else null
    }
}

@Composable
internal fun Pan115PinnedCorner(modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Spacer(
        modifier.size(26.dp)
            .semantics { contentDescription = "已置顶" }
            .drawWithCache {
                val triangle = Path().apply {
                    lineTo(size.width, 0f)
                    lineTo(0f, size.height)
                    close()
                }
                // 角标按固定比例绘制，系统大字体下也不会把文字挤出斜边。
                val label = measurer.measure("置顶", TextStyle(color = Color.White, fontSize = 8.dp.toSp()))
                val center = Offset(size.width / 3f, size.height / 3f)
                val origin = center - Offset(label.size.width / 2f, label.size.height / 2f)
                onDrawBehind {
                    drawPath(triangle, Color(0xFFFF933A))
                    rotate(-45f, center) { drawText(label, topLeft = origin) }
                }
            },
    )
}

@Composable
internal fun FileMetadata(starred: Boolean, content: @Composable () -> Unit) {
    if (!starred) return content()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(MiuixSymbols.starFill, "115 已星标", Modifier.size(13.dp), tint = Color(0xFFFFC43D))
        Spacer(Modifier.width(4.dp))
        content()
    }
}
