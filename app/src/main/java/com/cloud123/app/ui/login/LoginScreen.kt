package com.cloud123.app.ui.login

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.lerp
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.R
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.components.SafetyVerifyConfig
import com.cloud123.app.ui.components.SafetyVerifySheet
import com.cloud123.app.ui.components.PublicDisclosureDialog
import com.cloud123.app.ui.components.PublicDisclosureDocument

/** 登录页：品牌区 + 填充式表单，布局与鸿蒙端 auth/LoginView 对齐。 */
@Composable
fun LoginScreen() {
    val vm: LoginViewModel = viewModel(
        factory = viewModelFactory { initializer { LoginViewModel(AppGraph.auth) } },
    )
    var passport by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPrivacy by remember { mutableStateOf(false) }
    val passwordFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val enabled = passport.isNotBlank() && password.isNotEmpty() && !vm.busy
    val submit: () -> Unit = {
        if (passport.isNotBlank() && password.isNotEmpty() && !vm.busy) {
            keyboard?.hide()
            vm.submit(passport, password)
        }
    }

    LoginContent(
        passport = passport,
        password = password,
        enabled = enabled,
        busy = vm.busy,
        errorText = vm.errorText,
        passwordFocus = passwordFocus,
        onPassportChange = { passport = it; vm.clearError() },
        onPasswordChange = { password = it; vm.clearError() },
        submit = submit,
        onOpenPrivacy = { showPrivacy = true },
    )

    if (showPrivacy) {
        PublicDisclosureDialog(PublicDisclosureDocument.PRIVACY) { showPrivacy = false }
    }

    vm.verifyPassport?.let { verifyPassport ->
        SafetyVerifySheet(
            SafetyVerifyConfig(
                passport = verifyPassport,
                sendSms = { captcha -> AppGraph.auth.sendLoginSmsCode(verifyPassport, captcha) },
                checkSms = { code -> AppGraph.auth.checkLoginSmsCode(verifyPassport, code) },
                onConfirm = { code -> vm.confirmVerify(code) },
                onSuccess = {},
                onDismiss = { vm.dismissVerify() },
            ),
        )
    }
}

@Composable
private fun LoginField(
    icon: ImageVector,
    value: String,
    placeholder: String,
    imeAction: ImeAction,
    onValueChange: (String) -> Unit,
    onImeAction: () -> Unit,
    isPassword: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = placeholder,
        modifier = Modifier.fillMaxWidth().then(
            if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
        ),
        colors = TextFieldDefaults.textFieldColors(labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
        leadingIcon = {
            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, modifier = Modifier.size(22.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        },
        trailingIcon = if (isPassword) {
            {
                IconButton(onClick = { revealed = !revealed }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = if (revealed) MiuixSymbols.hide else MiuixSymbols.show,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        contentDescription = if (revealed) "隐藏密码" else "显示密码",
                    )
                }
            }
        } else null,
        singleLine = true,
        visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Email,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onNext = { onImeAction() }, onDone = { onImeAction() }),
    )
}

@Composable
internal fun LoginContent(
    passport: String,
    password: String,
    enabled: Boolean,
    busy: Boolean,
    errorText: String,
    passwordFocus: FocusRequester = remember { FocusRequester() },
    onPassportChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    submit: () -> Unit,
    onOpenPrivacy: () -> Unit = {},
) {
    val colors = MiuixTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(lerp(colors.surface, colors.primary, 0.09f), colors.surface, colors.surface)))
            .safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxHeight < 600.dp
        Column(
            modifier = Modifier.widthIn(max = 448.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = if (maxWidth < 360.dp) Space.md else Space.xl, vertical = Space.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(if (compact) 56.dp else Control.avatarSize)) {
                Image(
                    painter = painterResource(R.drawable.ic_brand),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(Radius.lg)),
                )
                Image(
                    painter = painterResource(R.drawable.ic_launcher_third_party_badge),
                    contentDescription = "第三方应用",
                    modifier = Modifier.align(Alignment.BottomEnd).size(if (compact) 24.dp else 30.dp),
                )
            }
            Spacer(Modifier.height(if (compact) Space.xs else Space.md))
            Text(
                text = "123云盘",
                fontSize = FontSize.display,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                text = "第三方独立客户端 · 与官方无关联",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(if (compact) Space.xl else Space.xxxl))
            Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) Space.sm else Space.md)) {
                    LoginField(
                        icon = MiuixSymbols.profile,
                        value = passport,
                        placeholder = "手机号或邮箱",
                        imeAction = ImeAction.Next,
                        onValueChange = onPassportChange,
                        onImeAction = { passwordFocus.requestFocus() },
                    )
                    LoginField(
                        icon = MiuixSymbols.lock,
                        value = password,
                        placeholder = "密码",
                        isPassword = true,
                        imeAction = ImeAction.Done,
                        focusRequester = passwordFocus,
                        onValueChange = onPasswordChange,
                        onImeAction = submit,
                    )

                    if (errorText.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MiuixTheme.colorScheme.error.copy(alpha = 0.12f), RoundedCornerShape(Radius.sm))
                                .padding(horizontal = Space.sm, vertical = Space.xs + 2.dp),
                        ) {
                            Text(
                                text = errorText,
                                fontSize = FontSize.sub,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }

                    TextButton(
                        text = if (busy) "登录中…" else "登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = submit,
                        enabled = enabled,
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(Space.lg))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "隐私说明",
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                    )
                    TextButton(
                        text = "查看全文",
                        onClick = onOpenPrivacy,
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = colors.primary,
                            disabledColor = Color.Transparent,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
                        minWidth = 0.dp,
                    )
                }
                Text(
                    text = "登录密码用于向云盘服务认证，不保存到本机。登录令牌会保存在应用私有存储。",
                    fontSize = FontSize.caption,
                    lineHeight = 18.sp,
                    color = colors.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1.5f))
        }
    }
}
