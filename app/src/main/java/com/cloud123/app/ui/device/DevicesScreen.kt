package com.cloud123.app.ui.device

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.cloud123.app.ui.components.PageScaffold
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.DeviceItem
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.components.SafetyVerifyConfig
import com.cloud123.app.ui.components.SafetyVerifySheet
import com.cloud123.app.data.VerifyApi
import kotlinx.coroutines.launch

@Composable
fun DevicesScreen(onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf<List<DeviceItem>>(emptyList()) }
    var directKick by remember { mutableStateOf(true) }
    var kicking by remember { mutableStateOf<DeviceItem?>(null) }
    var pendingVerify by remember { mutableStateOf<DeviceItem?>(null) }
    var passport by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun requestVerify(device: DeviceItem) {
        if (passport.isNotBlank()) {
            pendingVerify = device
            return
        }
        scope.launch {
            runCatching { AppGraph.users.profile().passport.trim() }
                .onSuccess { value ->
                    if (value.isBlank()) toast = "账号未绑定手机号，暂时无法完成安全验证"
                    else {
                        passport = value
                        pendingVerify = device
                    }
                }
                .onFailure { toast = "获取账号信息失败：${it.userMessage("请稍后重试")}" }
        }
    }

    fun reload() {
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.devices.list() }
                .onSuccess { devices = it.devices; directKick = it.canKick; loading = false }
                .onFailure { error = it.userMessage("设备列表加载失败"); loading = false }
        }
    }

    fun kickDirectly(device: DeviceItem) {
        scope.launch {
            runCatching { AppGraph.devices.kick(device.key) }
                .onSuccess { toast = "已退出该设备"; reload() }
                .onFailure { error ->
                    if (VerifyApi.needsVerify(error)) requestVerify(device)
                    else toast = error.userMessage("退出失败")
                }
        }
    }

    LaunchedEffect(Unit) { reload() }
    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            kotlinx.coroutines.delay(2200)
            toast = ""
        }
    }

    DevicesContent(
        loading = loading,
        error = error,
        devices = devices,
        toast = toast,
        onClose = onClose,
        reload = ::reload,
        onKick = { device -> if (directKick) kicking = device else requestVerify(device) },
    )

    kicking?.let { device ->
        OverlayDialog(show = true, title = "退出设备", onDismissRequest = { kicking = null }) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("确定让「${device.name}」退出登录吗？")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { kicking = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "退出登录",
                            onClick = {
                            val target = device
                            kicking = null
                            kickDirectly(target)
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    pendingVerify?.let { device ->
        SafetyVerifySheet(
            SafetyVerifyConfig(
                passport = passport,
                sendSms = { captcha ->
                    AppGraph.verify.sendSmsCode(passport, captcha, VerifyApi.OPERATION_DEVICE_KICK)
                },
                checkSms = { code ->
                    AppGraph.verify.checkSmsCode(passport, code, VerifyApi.OPERATION_DEVICE_KICK)
                },
                onConfirm = { code ->
                    runCatching { AppGraph.devices.kick(device.key, code, passport) }
                        .fold(onSuccess = { "" }, onFailure = { it.userMessage("退出失败") })
                },
                onSuccess = {
                    toast = "该设备已退出登录"
                    pendingVerify = null
                    reload()
                },
                onDismiss = { pendingVerify = null },
            ),
        )
    }
}

@Composable
private fun DeviceCard(device: DeviceItem, onKick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            DeviceThumb(device)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    device.name,
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Space.xs))
                Text(
                    device.deviceType.ifBlank { "Android端" },
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(MiuixTheme.colorScheme.background)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.width(Space.xs))
            if (device.isCurrent) {
                Text(
                    "当前设备",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.pill))
                        .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.pill))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            } else {
                TextButton(
                    text = "退出登录",
                    onClick = onKick,
                    colors = ButtonDefaults.textButtonColors(
                        color = MiuixTheme.colorScheme.error.copy(alpha = 0.1f),
                        textColor = MiuixTheme.colorScheme.error,
                    ),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    minWidth = 0.dp,
                    minHeight = 34.dp,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
        Spacer(Modifier.height(12.dp))
        DeviceInfoRow("最后登录时间", device.lastLoginTime)
        DeviceInfoRow("登录IP", device.ip)
        DeviceInfoRow("登录地址", device.address)
    }
}

@Composable
private fun DeviceThumb(device: DeviceItem) {
    val harmony = device.deviceType.contains("鸿蒙") || device.deviceType.contains("Harmony")
    val startColor = if (harmony) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.primary
    val endColor = if (harmony) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.primary.copy(alpha = 0.42f)
    Box(
        modifier = Modifier
            .size(width = 76.dp, height = 108.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(startColor, endColor))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 58.dp, height = 92.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.windowDimming.copy(alpha = 1f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixSymbols.phone, null, modifier = Modifier.size(30.dp), tint = MiuixTheme.colorScheme.onPrimary)
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
                    .size(width = 16.dp, height = 3.dp)
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MiuixTheme.colorScheme.onSurfaceVariantActions),
            )
        }
    }
}

@Composable
private fun DeviceInfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.width(118.dp))
        Text(value, fontSize = FontSize.sub, lineHeight = 21.sp, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun DevicesContent(
    loading: Boolean,
    error: String,
    devices: List<DeviceItem>,
    toast: String,
    onClose: () -> Unit,
    reload: () -> Unit,
    onKick: (DeviceItem) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "设备管理",
            onBack = onClose,
        ) {

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                        size = 26.dp,
                    )
                }
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        TextButton(
                            text = "重试",
                            onClick = { reload() },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(start = Space.md, end = Space.md, top = Space.xs, bottom = Space.xxl),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    item {
                        Text(
                            "尊敬的会员，目前您的会员权益支持您可以同时在线10台登录设备",
                            fontSize = FontSize.sub,
                            lineHeight = 22.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = Space.xs, vertical = Space.xs),
                        )
                    }
                    itemsIndexed(
                        devices,
                        key = { index, device -> device.key.takeIf { it.isNotBlank() } ?: "${device.name}#$index" },
                        contentType = { _, _ -> "device" },
                    ) { _, device ->
                        DeviceCard(device = device, onKick = { onKick(device) })
                    }
                }
            }
        }
        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}
