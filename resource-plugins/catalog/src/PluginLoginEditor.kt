package com.cloud123.app.ui.resource

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun LocalLoginRow(target: PluginLoginTarget?, onMessage: (String) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var saved by remember(target) { mutableStateOf(target != null && PluginLoginStore.has(context, target)) }
    var editing by remember(target) { mutableStateOf(false) }
    var forgetting by remember(target) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(enabled = target != null && !busy) { editing = true }
        .padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (saved) "本机已保存账号和密码" else "保存账号和密码", color = colors.onSurface,
                fontSize = 16.sp, fontWeight = FontWeight.Medium)
            val hint = when {
                target == null -> "仅支持同站点的 HTTPS 登录页"
                saved -> "重新登录时自动填入，仍由你确认登录"
                else -> "仅在此设备加密保存，不参与片库备份"
            }
            Text(hint, color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        if (saved) Text("修改", fontSize = 14.sp, color = rememberExtAccentPalette().pink, modifier = Modifier.padding(start = 10.dp))
        else if (target != null) Icon(MiuixSymbols.add, null, tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(20.dp))
    }
    if (target == null) return
    if (saved) Text("忘记账号和密码", color = colors.error, fontSize = 14.sp,
        modifier = Modifier.clickable(enabled = !busy) { forgetting = true }.padding(horizontal = 14.dp, vertical = 12.dp))
    if (editing) LocalLoginEditor(target, saved, close = { editing = false }, onSaved = {
        editing = false
        saved = true
        onMessage("已加密保存，登录时自动填入")
    })
    if (forgetting) OverlayDialog(show = true, title = "忘记账号和密码？", onDismissRequest = { forgetting = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("删除本机为该插件保存的账号和密码，不影响当前登录和其他站点。")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { forgetting = false })
                TextButton(text = "忘记", enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { PluginLoginStore.remove(context, target) }
                            saved = false
                            forgetting = false
                            onMessage("已删除本机保存的账号和密码")
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { onMessage("未能删除，请重试") }
                        finally { busy = false }
                    }
                })
            }
        }
    }
}

@Composable
private fun LocalLoginEditor(target: PluginLoginTarget, editing: Boolean, close: () -> Unit, onSaved: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // 密码不进入 Bundle、保存状态或导出数据。编辑时也不回显原密码。
    val password = remember(target) { TextFieldState() }
    var user by remember(target) { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        if (editing) {
            val previous = withContext(Dispatchers.IO) { runCatching { PluginLoginStore.read(context, target)?.username }.getOrNull() }
            if (user.isEmpty()) user = previous.orEmpty()
        }
    }
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxWidth().imePadding().clip(RoundedCornerShape(24.dp)).background(colors.surface)
            .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (editing) "修改本机账号" else "保存到本机", fontWeight = FontWeight.SemiBold, color = colors.onSurface, fontSize = 20.sp)
            Text("仅为 ${target.origin}${target.path} 自动填入。", fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
            val field = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.onSurface.copy(alpha = 0.06f)).padding(13.dp)
            Text("账号或邮箱", fontSize = 14.sp, color = colors.onSurface)
            BasicTextField(value = user, onValueChange = { if (it.length <= 320) user = it }, singleLine = true, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(colors.primary),
                modifier = field.semantics { contentDescription = "账号或邮箱" })
            Text(if (editing) "重新输入密码" else "密码", fontSize = 14.sp, color = colors.onSurface)
            BasicSecureTextField(state = password, enabled = !busy, textObfuscationMode = TextObfuscationMode.Hidden,
                textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp), cursorBrush = SolidColor(colors.primary),
                modifier = field.semantics { contentDescription = "密码" })
            if (error.isNotBlank()) Text(error, fontSize = 13.sp, color = colors.error)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), enabled = !busy, onClick = close)
                TextButton(text = if (busy) "保存中…" else "保存", modifier = Modifier.weight(1f),
                    enabled = !busy && user.isNotBlank() && password.text.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColorsPrimary(), onClick = {
                        val entry = PluginLogin(user.trim(), password.text.toString())
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { PluginLoginStore.save(context, target, entry) }
                                onSaved()
                            } catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { error = "本机加密保存失败，请重试" }
                            finally { busy = false }
                        }
                    })
            }
        }
    }
}
