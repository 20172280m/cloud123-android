package com.cloud123.app.ui.resource

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.MagnetMode
import com.cloud123.app.core.MagnetPlan
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.CloudMagnetDrive
import com.cloud123.app.data.MagnetPlayback
import com.cloud123.app.data.MagnetVideo
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceLinkTools
import com.cloud123.app.data.magnetAccount
import com.cloud123.app.data.music.MusicDeck
import com.cloud123.app.ui.player.PlayerScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class MagnetRequest(val item: ResourceSearchItem, val onManual: () -> Unit)

/** Mounted above the home navigation so closing the player preserves the resource detail and scroll. */
@Composable
internal fun MagnetPlaybackOverlay(request: MagnetRequest, onClose: () -> Unit) {
    var plan by remember { mutableStateOf(ResourceSourcePrefs.loadMagnetPlan()) }
    var video by remember { mutableStateOf<MagnetVideo?>(null) }
    var startup by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var seconds by remember { mutableLongStateOf(0L) }
    var failure by remember { mutableStateOf("") }
    val states = remember { mutableStateMapOf<CloudProvider, String>() }
    val context = LocalContext.current
    val currentPlan = plan
    val fullScreen = Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
    fun saveManually() {
        onClose()
        request.onManual()
    }
    if (currentPlan == null) {
        Box(fullScreen.background(MiuixTheme.colorScheme.background)) {
            MagnetSettingsScreen(forPlayback = true, onClose = onClose) { newPlan ->
                if (newPlan.mode == MagnetMode.MANUAL) saveManually() else plan = newPlan
            }
        }
        return
    }
    LaunchedEffect(currentPlan, video, failure) {
        if (video != null || failure.isNotEmpty()) return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - start) / 1000
            kotlinx.coroutines.delay(1000)
        }
    }
    LaunchedEffect(currentPlan) {
        failure = ""
        states.clear()
        try {
            val start = SystemClock.elapsedRealtime()
            val link = ResourceLinkTools.resolveMagnetIfNeeded(request.item).trim()
            val success = MagnetPlayback(::CloudMagnetDrive).run(currentPlan, link, report = { provider, msg ->
                states[provider] = msg
            }) { candidate ->
                if (magnetAccount(candidate.provider) != candidate.namespace) return@run false
                val ready = CompletableDeferred<Boolean>()
                startup = ready
                MusicDeck.pause()
                video = candidate
                // Let the player exhaust its own URL candidates first. Never auto-switch mid-movie.
                val started = withTimeoutOrNull(25_000) { ready.await() } == true
                if (started) {
                    val elapsed = SystemClock.elapsedRealtime() - start
                    Toast.makeText(context, "${candidate.provider.displayName} · ${elapsed / 1000}.${elapsed / 100 % 10} 秒起播", Toast.LENGTH_SHORT).show()
                } else video = null
                started
            }
            if (!success) failure = "本次没有可播放的结果"
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            failure = e.message?.take(100) ?: "磁力解析失败"
        }
    }
    val active = video
    AnimatedVisibility(
        visible = active != null,
        enter = fadeIn(animationSpec = tween(220)) +
            scaleIn(initialScale = 0.96f, animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(160)),
    ) {
        if (active != null) {
            val signal = startup
            key(active.provider, active.namespace, active.file.id) {
                Box(fullScreen.background(Color.Black)) {
                    PlayerScreen(
                        initial = active.file,
                        parentId = active.file.parentId,
                        provider = active.provider,
                        account = active.namespace,
                        prepared = active.source,
                        onStartup = { signal?.complete(it) },
                        onClose = onClose,
                    )
                }
            }
        }
    }
    BackHandler(enabled = active == null, onBack = onClose)
    OverlayDialog(show = active == null, title = failure.ifBlank { "正在准备播放" }, onDismissRequest = onClose) {
        val colors = MiuixTheme.colorScheme
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(request.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            if (failure.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Text(if (states.isEmpty()) "提取磁力链接…" else "${currentPlan.mode.label} · 已等待 $seconds 秒", fontSize = 13.sp, color = colors.primary)
            }
            currentPlan.providers.filter { failure.isEmpty() || it in states }.forEach { provider ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(provider.shortLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(64.dp))
                    Text(states[provider] ?: "等待中", fontSize = 13.sp, color = colors.onSurfaceVariantSummary, modifier = Modifier.weight(1f))
                }
            }
            Text("停止等待不会删除已提交的离线任务。", fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(text = if (failure.isEmpty()) "停止等待" else "关闭", onClick = onClose, modifier = Modifier.weight(1f))
                TextButton(text = "手动转存", onClick = ::saveManually, modifier = Modifier.weight(1f))
            }
            if (failure.isNotBlank()) TextButton(
                text = "调整播放设置", modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(), onClick = { plan = null },
            )
        }
    }
}
