package com.cloud123.app.ui.transfer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.data.ServerHealth
import com.cloud123.app.data.ServerPreferences
import androidx.compose.ui.platform.LocalContext
import com.cloud123.app.data.YunheServer
import com.cloud123.app.data.serverAddress
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun TaskSourceTabs(server: Boolean, onSelect: (Boolean) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        listOf("本机任务", "服务器任务").forEachIndexed { index, label ->
            val selected = server == (index == 1)
            Box(Modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = { onSelect(index == 1) }),
                contentAlignment = Alignment.Center) {
                Text(label, fontSize = FontSize.titleCompact, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariantSummary)
                if (selected) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                    .size(20.dp, 3.dp).background(colors.primary, CircleShape))
            }
        }
    }
}

internal fun Throwable.serverMessage(): String = when (this) {
    is CancellationException -> throw this
    is JSONException -> "请检查地址是否指向云合服务器首页"
    is IOException -> "无法连接，请检查服务器地址、端口和网络"
    else -> message ?: "请求失败，请重试"
}

@Composable
internal fun ServerButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled, colors = ButtonDefaults.buttonColorsPrimary()) {
        Text(label, color = MiuixTheme.colorScheme.onPrimary)
    }
}

@Composable
internal fun ServerSettingsScreen(address: String, onSave: (String, String) -> Unit, onClose: () -> Unit, onTasks: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val focus = LocalFocusManager.current
    val browser = LocalUriHandler.current
    val context = LocalContext.current
    val prefs = remember(context) { ServerPreferences(context) }
    var code by remember { mutableStateOf("") }
    var needsPair by remember { mutableStateOf(false) }
    var input by rememberSaveable(address) { mutableStateOf(address) }
    var health by remember { mutableStateOf<ServerHealth?>(null) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(address.isNotEmpty() && input == address) }
    val changed = address != input.trim()
    LaunchedEffect(attempt) {
        if (!checking) return@LaunchedEffect
        try {
            val endpoint = serverAddress(input)
            val api = YunheServer(endpoint)
            val info = api.health()
            needsPair = info.adminRequired
            val token = when {
                !info.adminRequired -> ""
                code.isNotEmpty() -> api.pair(code)
                else -> prefs.tokenFor(endpoint).also { check(it.isNotBlank()) { "请输入控制台生成的配对码" } }
            }
            YunheServer(endpoint, token).tasks()
            if (endpoint != address || code.isNotEmpty()) onSave(endpoint, token)
            needsPair = false
            code = ""
            input = endpoint
            health = info
        } catch (e: Exception) {
            error = e.serverMessage()
        } finally { checking = false }
    }
    PageScaffold(title = "云合服务器", onBack = onClose, scrollState = rememberScrollState(),
        modifier = Modifier.padding(horizontal = Space.md)) {
        Spacer(Modifier.height(Space.sm))
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(colors.primary.copy(alpha = 0.1f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(MiuixSymbols.computer, null, Modifier.size(26.dp), tint = colors.primary)
                }
                Spacer(Modifier.width(Space.sm))
                Column(Modifier.weight(1f)) {
                    val title = when {
                        checking -> "正在连接…"
                        needsPair -> "手机配对"
                        changed -> "连接服务器"
                        address.isEmpty() -> "尚未连接"
                        health != null -> "已连接 · v" + health?.version
                        else -> "连接失败"
                    }
                    Text(title, fontSize = FontSize.titleCompact, fontWeight = FontWeight.SemiBold)
                    Text(when {
                        checking -> "正在检查服务和任务列表"
                        changed && address.isNotEmpty() -> "连接成功后将替换已保存的地址"
                        health != null -> if (health?.nasMounted == true) "NAS 目录已挂载" else "NAS 目录未挂载"
                        else -> "使用同一局域网内的云合 Docker 服务"
                    }, fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(Space.md))
            TextField(value = input, onValueChange = { input = it; error = ""; needsPair = false; code = ""; health = null }, enabled = !checking,
                label = "服务器地址，例如 192.168.1.10:8765", useLabelAsPlaceholder = true, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            if (needsPair) {
                Spacer(Modifier.height(Space.sm))
                Text("网页控制台 → 管理员设置 → 手机配对 → 生成配对码，5 分钟内有效。",
                    fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                TextField(value = code, onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(8); error = "" },
                    enabled = !checking, label = "8 位配对码", singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            }
            if (error.isNotBlank()) Text(error, color = colors.error, fontSize = FontSize.sub, modifier = Modifier.padding(top = Space.xs))
            Spacer(Modifier.height(Space.sm))
            ServerButton(if (checking) "连接中…" else if (needsPair) "配对并保存" else if (address.isNotBlank() && !changed) "重新检测" else "连接并保存",
                Modifier.fillMaxWidth(), enabled = !checking && input.isNotBlank() && (!needsPair || code.length == 8)) {
                focus.clearFocus()
                error = ""
                health = null
                checking = true
                attempt++
            }
        }
        if (address.isNotBlank()) {
            Spacer(Modifier.height(Space.md))
            Card(Modifier.fillMaxWidth()) {
                ArrowPreference(title = "服务器任务", summary = address, onClick = onTasks,
                    startAction = { Icon(MiuixSymbols.playlist, null) })
                ArrowPreference(title = "打开网页控制台", summary = "跨盘传输、定时任务与账号管理",
                    startAction = { Icon(MiuixSymbols.link, null) }, onClick = {
                        runCatching { browser.openUri("$address/") }.onFailure { error = "未找到可用浏览器" }
                    })
            }
        }
        Text("仅连接可信网络内的服务。配对凭据加密保存在本机，手机不会自动上传网盘登录信息。",
            modifier = Modifier.padding(Space.sm), fontSize = FontSize.caption, lineHeight = 18.sp, color = colors.onSurfaceVariantSummary)
        if (address.isNotBlank() && !checking) {
            TextButton(text = "断开并忘记地址", onClick = { error = ""; health = null; input = ""; needsPair = false; code = ""; onSave("", "") }, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(48.dp))
    }
}
