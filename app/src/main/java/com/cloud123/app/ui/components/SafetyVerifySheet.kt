package com.cloud123.app.ui.components

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 安全验证宿主注入：短信发送、短信校验、带 vCode 重试原操作。 */
data class SafetyVerifyConfig(
    val passport: String,
    val sendSms: suspend (captcha: String) -> Unit,
    val checkSms: suspend (vCode: String) -> Unit,
    /** 返回空串表示重试成功，否则返回展示给用户的错误。 */
    val onConfirm: suspend (vCode: String) -> String,
    val onSuccess: () -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * 安全验证弹层：对应鸿蒙 SafetyVerifySheet。
 * 阿里云验证码（aliyunCaptcha）→ get_vCodeV2 发短信 → v_code/check 校验 → 带 vCode 重试。
 */
@Composable
fun SafetyVerifySheet(config: SafetyVerifyConfig) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var confirming by remember { mutableStateOf(false) }
    var captchaOpen by remember { mutableStateOf(false) }
    var resolve by remember { mutableStateOf<CaptchaResolve?>(null) }
    var lastCaptchaKey by remember { mutableStateOf("") }
    var smsJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    fun requestCode() {
        if (sending || countdown > 0 || confirming) return
        message = ""
        sending = true
        resolve = null
        lastCaptchaKey = ""
        captchaOpen = true
    }

    AppSheet(onDismiss = { if (!confirming) config.onDismiss() }, allowDismiss = !confirming) {
        SafetyVerifyContent(
            passport = config.passport,
            code = code,
            message = message,
            countdown = countdown,
            sending = sending,
            confirming = confirming,
            onCode = { code = it.take(6); message = "" },
            onRequest = ::requestCode,
            onDismiss = config.onDismiss,
            onConfirm = confirm@{
                if (code.isBlank()) {
                    message = "请输入短信验证码"
                    return@confirm
                }
                confirming = true
                message = ""
                scope.launch {
                    val result = try {
                        runCatching { config.checkSms(code.trim()) }.onFailure {
                            message = it.userMessage("验证码校验失败")
                            return@launch
                        }
                        runCatching { config.onConfirm(code.trim()) }
                            .getOrElse { it.userMessage("操作失败，请重试") }
                    } finally {
                        confirming = false
                    }
                    if (result.isEmpty()) {
                        config.onSuccess()
                        config.onDismiss()
                    } else {
                        message = result
                    }
                }
            },
        )
    }

    if (captchaOpen) {
        AliyunCaptchaDialog(
            resolve = resolve,
            onCaptcha = { param, key ->
                if (!sending || key == lastCaptchaKey) return@AliyunCaptchaDialog
                lastCaptchaKey = key
                smsJob = scope.launch {
                    runCatching { config.sendSms(param) }
                        .onSuccess {
                            resolve = CaptchaResolve(key, true)
                            sending = false
                            captchaOpen = false
                            countdown = 60
                            message = ""
                        }
                        .onFailure { error ->
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            val codeValue = (error as? com.cloud123.app.core.ApiException)?.code ?: 0
                            if (codeValue == 11003) {
                                resolve = CaptchaResolve(key, false)
                                message = "请完成滑块验证"
                            } else {
                                resolve = CaptchaResolve(key, true)
                                sending = false
                                captchaOpen = false
                                message = error.userMessage("发送验证码失败，请重试")
                            }
                        }
                }
            },
            onError = {
                smsJob?.cancel()
                sending = false
                captchaOpen = false
                message = it
            },
            onDismiss = {
                smsJob?.cancel()
                sending = false
                captchaOpen = false
                message = "已取消安全验证"
            },
        )
    }
}

private fun maskedPassport(value: String): String {
    if (value.contains('@')) {
        val at = value.indexOf('@')
        if (at <= 1) return value
        return value.substring(0, 1) + "***" + value.substring(at)
    }
    return if (value.length >= 8) {
        value.substring(0, 3) + "****" + value.substring(value.length - 4)
    } else value
}

@Composable
private fun AliyunCaptchaDialog(
    resolve: CaptchaResolve?,
    onCaptcha: (param: String, key: String) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenLayer(onClose = onDismiss) {
        CaptchaFrame(onDismiss) {
            CaptchaContent(
                provider = CaptchaProvider.ALIYUN,
                resolve = resolve,
                onError = onError,
                onResult = onCaptcha,
            )
        }
    }
}

@Composable
internal fun SafetyVerifyContent(
    passport: String,
    code: String,
    message: String,
    countdown: Int,
    sending: Boolean,
    confirming: Boolean,
    onCode: (String) -> Unit,
    onRequest: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("安全验证", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(48.dp),
            enabled = !confirming,
            backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
        ) {
            Icon(MiuixSymbols.close1, "关闭", Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
    Spacer(Modifier.height(Space.xs))
    Text(
        "为了保障您的账号安全，请进行身份验证",
        fontSize = FontSize.sub,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    Spacer(Modifier.height(Space.md))

    Box(
        Modifier.fillMaxWidth().height(Control.loginControlHeight)
            .clip(RoundedCornerShape(Radius.xs))
            .background(MiuixTheme.colorScheme.secondaryContainer)
            .padding(horizontal = Space.md),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            maskedPassport(passport),
            fontSize = FontSize.body,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
    Spacer(Modifier.height(Space.sm))

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = code,
            onValueChange = onCode,
            singleLine = true,
            enabled = !confirming,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            label = "请输入短信验证码",
            useLabelAsPlaceholder = true,
        )
        Spacer(Modifier.width(Space.sm))
        TextButton(
            text = when {
                sending -> "发送中…"
                countdown > 0 -> "${countdown}s后获取"
                else -> "获取验证码"
            },
            onClick = onRequest,
            enabled = !sending && countdown == 0 && !confirming,
            colors = ButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
                disabledColor = Color.Transparent,
            ),
            insideMargin = PaddingValues(horizontal = Space.xs, vertical = Space.xs),
            minWidth = 0.dp,
            minHeight = 34.dp,
        )
    }

    if (message.isNotEmpty()) {
        Spacer(Modifier.height(Space.xs))
        Text(message, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
    }

    Spacer(Modifier.height(Space.md))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        TextButton(
            text = "取消",
            onClick = onDismiss,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            enabled = !confirming,
            insideMargin = PaddingValues(horizontal = 8.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        )
        Button(
            onClick = onConfirm,
            modifier = Modifier.weight(1f).height(Control.buttonHeight),
            enabled = !confirming,
            colors = ButtonDefaults.buttonColorsPrimary(),
            insideMargin = PaddingValues(0.dp),
            minWidth = 0.dp,
            minHeight = 32.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (confirming) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Control.iconSm),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.onPrimary,
                        ),
                        size = Control.iconSm,
                    )
                    Spacer(Modifier.width(Space.xs))
                }
                Text("确定", fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
    Spacer(Modifier.height(Space.xs))
}

@Composable
internal fun CaptchaFrame(
    onDismiss: () -> Unit,
    challenge: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.windowDimming), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth(0.92f).heightIn(max = 680.dp)
                .clip(RoundedCornerShape(Radius.lg))
                .background(MiuixTheme.colorScheme.surface)
                .padding(Space.lg),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("安全验证", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(MiuixSymbols.close1, "关闭验证码", Modifier.size(18.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(Space.xs))
            Text(
                "请拖动滑块完成验证，通过后将自动发送短信验证码",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            Box(Modifier.fillMaxWidth().height(430.dp)) {
                challenge()
            }
        }
    }
}
