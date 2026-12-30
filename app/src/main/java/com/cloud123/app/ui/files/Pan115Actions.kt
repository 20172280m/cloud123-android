package com.cloud123.app.ui.files

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
internal fun Pan115Badges(file: PanFile, modifier: Modifier = Modifier) {
    if (!file.cloudStarred && !file.cloudPinned) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (file.cloudPinned) Icon(MiuixSymbols.pin, "已置顶", Modifier.size(17.dp), tint = MiuixTheme.colorScheme.primary)
        if (file.cloudStarred) Icon(MiuixSymbols.starFill, "115 已星标", Modifier.size(16.dp), tint = Color(0xfff5a623))
    }
}
