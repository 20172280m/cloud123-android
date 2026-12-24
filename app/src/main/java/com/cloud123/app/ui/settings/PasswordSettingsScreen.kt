package com.cloud123.app.ui.settings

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
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.userMessage
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.ui.mine.MineViewModel
import com.cloud123.app.ui.mine.newPasswordError
import com.cloud123.app.ui.mine.smsCodeError
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 设置密码整页：对应鸿蒙 PasswordSettingsPage。
 * 手机号只读 + 短信验证码 + 新密码 / 确认密码；发码沿用官方 get_vcode（易盾滑块令牌未在 Android 端接入时由服务端提示）。
 */
@Composable
fun PasswordSettingsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: MineViewModel = viewModel(
        factory = viewModelFactory { initializer { MineViewModel(AppGraph.users) } },
    )
    val profile = vm.state.profile
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var errorText by remember { mutableStateOf("") }
    var captchaOpen by remember { mutableStateOf(false) }

    // 提交中始终拦截但无动作（吞返回），不穿透到 AppRoot 绕过「提交中不许走」。
    BackHandler { if (!submitting) onClose() }

    LaunchedEffect(Unit) {
        if (vm.state.profile == null && !vm.state.loading) vm.reload()
    }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    val passport = profile?.passport.orEmpty().trim()
    val canRequestCode = !sending && countdown == 0 && !submitting && passport.isNotEmpty()
    val canSubmit = password.isNotEmpty() && confirm.isNotEmpty() && code.isNotEmpty() && !submitting && !sending

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PasswordSettingsContent(
            passport = passport,
            code = code,
            password = password,
            confirm = confirm,
            sending = sending,
            submitting = submitting,
            countdown = countdown,
            errorText = errorText,
            canRequestCode = canRequestCode,
            canSubmit = canSubmit,
            onClose = onClose,
            onCode = {
                code = it.take(6)
                errorText = ""
            },
            onCaptcha = {
                errorText = ""
                captchaOpen = true
            },
            onPassword = {
                password = it.take(16)
                errorText = ""
            },
            onConfirm = {
                confirm = it.take(16)
                errorText = ""
            },
            onSubmit = submit@{
                val validation = newPasswordError(password)
                if (validation.isNotEmpty()) {
                    errorText = validation
                    return@submit
                }
                if (password != confirm) {
                    errorText = "两次输入的密码不一致"
                    return@submit
                }
                val codeValidation = smsCodeError(code)
                if (codeValidation.isNotEmpty()) {
                    errorText = codeValidation
                    return@submit
                }
                submitting = true
                errorText = ""
                scope.launch {
                    runCatching { vm.resetPassword(password, code) }
                        .onSuccess {
                            Toast.makeText(context, "设置成功", Toast.LENGTH_SHORT).show()
                            submitting = false
                            onClose()
                        }
                        .onFailure {
                            errorText = it.userMessage("设置失败")
                            submitting = false
                        }
                }
            },
        )

        if (captchaOpen) {
            CaptchaDialog(
                onValidate = { validate ->
                    captchaOpen = false
                    sending = true
                    scope.launch {
                        runCatching { vm.sendPasswordCode(validate) }
                            .onSuccess {
                                countdown = 60
                                Toast.makeText(context, "发送成功", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { errorText = it.userMessage("验证码发送失败") }
                        sending = false
                    }
                },
                onError = {
                    captchaOpen = false
                    errorText = it
                },
                onDismiss = { captchaOpen = false },
            )
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    placeholder: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }, modifier = Modifier.size(Control.touch)) {
                Icon(
                    if (visible) MiuixSymbols.hide else MiuixSymbols.show,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                    modifier = Modifier.size(20.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
        label = placeholder,
        useLabelAsPlaceholder = true,
    )
}

@Composable
internal fun PasswordSettingsContent(
    passport: String,
    code: String,
    password: String,
    confirm: String,
    sending: Boolean,
    submitting: Boolean,
    countdown: Int,
    errorText: String,
    canRequestCode: Boolean,
    canSubmit: Boolean,
    onClose: () -> Unit,
    onCode: (String) -> Unit,
    onCaptcha: () -> Unit,
    onPassword: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    PageScaffold(
        title = "设置密码",
        onBack = { if (!submitting) onClose() },
        scrollState = rememberScrollState(),
        modifier = Modifier.navigationBarsPadding().imePadding(),
    ) {

        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(Control.inputHeight)
                    .clip(RoundedCornerShape(Radius.button))
                    .background(MiuixTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = Space.md),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    passport.ifEmpty { "—" },
                    fontSize = FontSize.body,
                    color = if (passport.isEmpty()) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.onSurface,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = code,
                    onValueChange = onCode,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    enabled = !submitting,
                    label = "请输入验证码",
                    useLabelAsPlaceholder = true,
                )
                Spacer(Modifier.width(Space.sm))
                TextButton(
                    text = when {
                        sending -> "发送中…"
                        countdown > 0 -> "${countdown}s后获取"
                        else -> "获取验证码"
                    },
                    onClick = onCaptcha,
                    enabled = canRequestCode,
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledColor = Color.Transparent,
                    ),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = Control.touch,
                )
            }

            PasswordField(
                value = password,
                placeholder = "设置新密码",
                enabled = !submitting,
                onValueChange = onPassword,
            )
            PasswordField(
                value = confirm,
                placeholder = "请再次输入密码",
                enabled = !submitting,
                onValueChange = onConfirm,
            )

            if (errorText.isNotEmpty()) {
                Text(errorText, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
            }

            Button(
                onClick = onSubmit,
                modifier = Modifier.fillMaxWidth().height(Control.buttonHeight),
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(0.dp),
                minWidth = 0.dp,
                minHeight = Control.touch,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (submitting) {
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
                    Text(
                        if (submitting) "设置中…" else "设置",
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }

            Spacer(Modifier.height(Space.xl))
        }
    }
}
