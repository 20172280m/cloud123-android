package com.cloud123.app.ui.login

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.R
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.Pan115QrApp
import com.cloud123.app.core.Pan115QrGroup
import com.cloud123.app.core.QrCodeEncoder
import com.cloud123.app.ui.components.CompactProviderTabBar
import com.cloud123.app.ui.components.ProviderBrandIcon
import com.cloud123.app.ui.components.PublicDisclosureDialog
import com.cloud123.app.ui.components.PublicDisclosureDocument
import com.cloud123.app.ui.components.SafetyVerifyConfig
import com.cloud123.app.ui.components.SafetyVerifySheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 登录页：支持切换「123云盘 / 光鸭云盘」，分别提供密码登录或扫码/验证码登录。 */
@Composable
fun LoginScreen() {
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val vm: LoginViewModel = viewModel(
        factory = viewModelFactory {
            initializer { LoginViewModel(AppGraph.cloud123Auth, AppGraph.guangyaAuth, AppGraph.pan115Auth, AppGraph.baiduAuth, AppGraph.pikpakAuth) }
        },
    )
    var passport by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPrivacy by remember { mutableStateOf(false) }
    var showTokenSheet by remember { mutableStateOf(false) }
    val allTokenProfiles by AppGraph.tokenProfiles.profiles.collectAsStateWithLifecycle()
    val providerSavedTokenCount = remember(allTokenProfiles, activeProvider) {
        allTokenProfiles.count { it.provider == activeProvider }
    }
    val passwordFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val enabled123 = passport.isNotBlank() && password.isNotEmpty() && !vm.busy
    val submit123: () -> Unit = {
        if (passport.isNotBlank() && password.isNotEmpty() && !vm.busy) {
            keyboard?.hide()
            vm.submit(passport, password)
        }
    }

    LaunchedEffect(activeProvider, vm.guangyaMode, vm.pan115Mode, vm.baiduMode, vm.quarkMode, vm.pikpakMode) {
        if (activeProvider == CloudProvider.GUANGYA && vm.guangyaMode == GuangyaLoginMode.QR) {
            if (vm.qrSession == null || vm.qrExpired) {
                vm.startGuangyaQr()
            }
        } else {
            vm.stopGuangyaQr()
        }
        if (activeProvider == CloudProvider.PAN115 && vm.pan115Mode == Pan115LoginMode.QR) {
            if (vm.pan115QrSession == null || vm.pan115QrExpired) {
                vm.startPan115Qr()
            }
        } else {
            vm.stopPan115Qr()
        }
        if (activeProvider == CloudProvider.BAIDU && vm.baiduMode == BaiduLoginMode.QR) {
            if (vm.baiduQrSession == null || vm.baiduQrExpired) {
                vm.startBaiduQr()
            }
        } else {
            vm.stopBaiduQr()
        }
        if (activeProvider == CloudProvider.QUARK && vm.quarkMode == QuarkLoginMode.QR) {
            if (vm.quarkQrSession == null || vm.quarkQrExpired) {
                vm.startQuarkQr()
            }
        } else {
            vm.stopQuarkQr()
        }
        if (activeProvider == CloudProvider.PIKPAK && vm.pikpakMode == PikPakLoginMode.DEVICE) {
            if (vm.pikpakDeviceAuth == null || vm.pikpakDeviceExpired) {
                vm.startPikPakDeviceAuth()
            }
        } else {
            vm.stopPikPakDeviceAuth()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.stopGuangyaQr()
            vm.stopPan115Qr()
            vm.stopBaiduQr()
            vm.stopQuarkQr()
            vm.stopPikPakDeviceAuth()
        }
    }

    LoginContent(
        provider = activeProvider,
        onSelectProvider = { target ->
            AppGraph.provider.set(target)
        },
        passport = passport,
        password = password,
        enabled123 = enabled123,
        busy123 = vm.busy,
        errorText123 = vm.errorText,
        passwordFocus = passwordFocus,
        onPassportChange = { passport = it; vm.clearError() },
        onPasswordChange = { password = it; vm.clearError() },
        submit123 = submit123,
        guangyaVm = vm,
        savedTokenCount = providerSavedTokenCount,
        onOpenTokenLogin = { showTokenSheet = true },
        onOpenPrivacy = { showPrivacy = true },
    )

    if (showTokenSheet) {
        com.cloud123.app.ui.settings.TokenImportSheet(
            defaultProvider = activeProvider,
            allowProviderSwitch = true,
            showSavedQuickLogin = true,
            onDismiss = { showTokenSheet = false },
            onImported = { snap ->
                showTokenSheet = false
                if (snap.provider != activeProvider) {
                    AppGraph.provider.set(snap.provider)
                }
            },
        )
    }

    if (showPrivacy) {
        PublicDisclosureDialog(PublicDisclosureDocument.PRIVACY) { showPrivacy = false }
    }

    vm.verifyPassport?.let { verifyPassport ->
        SafetyVerifySheet(
            SafetyVerifyConfig(
                passport = verifyPassport,
                sendSms = { captcha -> AppGraph.cloud123Auth.sendLoginSmsCode(verifyPassport, captcha) },
                checkSms = { code -> AppGraph.cloud123Auth.checkLoginSmsCode(verifyPassport, code) },
                onConfirm = { code -> vm.confirmVerify(code) },
                onSuccess = {},
                onDismiss = { vm.dismissVerify() },
            ),
        )
    }

    vm.smsCaptchaVerifyUrl?.let { url ->
        val context = LocalContext.current
        OverlayDialog(
            show = true,
            title = "安全滑块验证",
            onDismissRequest = { vm.dismissCaptchaDialog() },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "光鸭云盘要求完成一次人机安全验证。请点击打开验证页面完成验证，完成后返回再次点击按钮重试。",
                    fontSize = FontSize.sub,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Space.md),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    TextButton(
                        text = "取消",
                        modifier = Modifier.weight(1f),
                        onClick = { vm.dismissCaptchaDialog() },
                        colors = ButtonDefaults.textButtonColors(),
                    )
                    TextButton(
                        text = "去完成验证",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                            vm.dismissCaptchaDialog()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.primary,
                            textColor = MiuixTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }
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
    keyboardType: KeyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Email,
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
            keyboardType = keyboardType,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onNext = { onImeAction() }, onDone = { onImeAction() }),
    )
}

@Composable
internal fun LoginContent(
    provider: CloudProvider = CloudProvider.CLOUD123,
    onSelectProvider: (CloudProvider) -> Unit = {},
    passport: String,
    password: String,
    enabled123: Boolean,
    busy123: Boolean,
    errorText123: String,
    passwordFocus: FocusRequester = remember { FocusRequester() },
    onPassportChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    submit123: () -> Unit,
    guangyaVm: LoginViewModel? = null,
    savedTokenCount: Int = 0,
    onOpenTokenLogin: () -> Unit = {},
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
            val brandSize = if (compact) 56.dp else Control.avatarSize
            Crossfade(targetState = provider, label = "login_provider_brand") { current ->
                ProviderBrandIcon(
                    provider = current,
                    size = brandSize,
                    cornerRadius = Radius.lg,
                )
            }
            Spacer(Modifier.height(if (compact) Space.xs else Space.md))
            Text(
                text = provider.displayName,
                fontSize = FontSize.display,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                text = "多网盘独立会话 · 点击下方切换数据源",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            CompactProviderTabBar(
                selectedProvider = provider,
                onSelectProvider = onSelectProvider,
                modifier = Modifier.widthIn(max = 392.dp),
            )
            Spacer(Modifier.height(if (compact) Space.md else Space.xl))

            when (provider) {
                CloudProvider.CLOUD123 -> {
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
                                onImeAction = submit123,
                            )

                            if (errorText123.isNotEmpty()) {
                                ErrorBanner(errorText123)
                            }

                            TextButton(
                                text = if (busy123) "登录中…" else "登录",
                                modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                                onClick = submit123,
                                enabled = enabled123,
                                colors = ButtonDefaults.textButtonColors(
                                    color = colors.primary,
                                    textColor = colors.onPrimary,
                                    disabledColor = lerp(colors.background, colors.primary, 0.14f),
                                    disabledTextColor = colors.onSurfaceVariantSummary,
                                ),
                            )
                        }
                    }
                }

                CloudProvider.GUANGYA -> {
                    GuangyaLoginCard(vm = guangyaVm, compact = compact)
                }

                CloudProvider.PAN115 -> {
                    Pan115LoginCard(vm = guangyaVm, compact = compact)
                }

                CloudProvider.BAIDU -> {
                    BaiduLoginCard(vm = guangyaVm, compact = compact)
                }

                CloudProvider.PIKPAK -> {
                    PikPakLoginCard(vm = guangyaVm, compact = compact)
                }

                CloudProvider.QUARK -> {
                    QuarkLoginCard(vm = guangyaVm, compact = compact)
                }
            }

            if (provider != CloudProvider.PAN115 && provider != CloudProvider.BAIDU && provider != CloudProvider.QUARK) {
                Spacer(Modifier.height(Space.sm))
                TextButton(
                    text = if (savedTokenCount > 0) {
                        "通过 Token 登录 / 已存凭证（$savedTokenCount）"
                    } else {
                        "通过 Token / token.json 快速登录"
                    },
                    onClick = onOpenTokenLogin,
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.secondaryContainer,
                        textColor = colors.primary,
                    ),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                )
            }

            Spacer(Modifier.height(Space.md))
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
                    text = "各网盘登录凭证均保存在本机私有存储，互相隔离，切换时不会退出已登录账号。",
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

@Composable
private fun GuangyaLoginCard(vm: LoginViewModel?, compact: Boolean) {
    if (vm == null) return
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            TabRowWithContour(
                tabs = GuangyaLoginMode.entries.map { it.label },
                selectedTabIndex = vm.guangyaMode.ordinal,
                onTabSelected = { idx -> vm.selectGuangyaMode(GuangyaLoginMode.entries[idx]) },
            )
            when (vm.guangyaMode) {
                GuangyaLoginMode.QR -> {
                    val qr = vm.qrSession
                    val matrix = remember(qr?.qrPayload) {
                        qr?.qrPayload?.let { payload ->
                            runCatching { QrCodeEncoder.encode(payload) }.getOrNull()
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(if (compact) 180.dp else 212.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(Color.White)
                            .clickable(enabled = vm.qrExpired || vm.qrError.isNotEmpty()) { vm.startGuangyaQr() }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            vm.qrLoading -> CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                            matrix != null -> {
                                QrMatrixCanvas(matrix = matrix, modifier = Modifier.fillMaxSize())
                            }
                            else -> Text(
                                text = "点击重试加载",
                                fontSize = FontSize.caption,
                                color = Color.DarkGray,
                            )
                        }
                    }
                    Text(
                        text = vm.qrStatusText,
                        fontSize = FontSize.sub,
                        color = if (vm.qrExpired) colors.error else colors.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (vm.qrError.isNotEmpty()) {
                        ErrorBanner(vm.qrError)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            text = "刷新二维码",
                            onClick = { vm.startGuangyaQr() },
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = colors.primary,
                            ),
                            insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xxs),
                            minWidth = 0.dp,
                        )
                        if (qr != null && !vm.qrExpired) {
                            Spacer(Modifier.width(Space.sm))
                            TextButton(
                                text = "在浏览器打开",
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(qr.qrPayload)))
                                    }
                                },
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    textColor = colors.primary,
                                ),
                                insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xxs),
                                minWidth = 0.dp,
                            )
                        }
                    }
                }

                GuangyaLoginMode.SMS -> {
                    LoginField(
                        icon = MiuixSymbols.profile,
                        value = vm.smsPhone,
                        placeholder = "手机号",
                        imeAction = ImeAction.Next,
                        keyboardType = KeyboardType.Phone,
                        onValueChange = { vm.smsPhone = it },
                        onImeAction = { vm.sendGuangyaSms() },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            LoginField(
                                icon = MiuixSymbols.lock,
                                value = vm.smsCode,
                                placeholder = "短信验证码",
                                imeAction = ImeAction.Done,
                                keyboardType = KeyboardType.Number,
                                onValueChange = { vm.smsCode = it },
                                onImeAction = {
                                    keyboard?.hide()
                                    vm.submitGuangyaSms()
                                },
                            )
                        }
                        TextButton(
                            text = when {
                                vm.smsSending -> "发送中…"
                                vm.smsCountdownSec > 0 -> "${vm.smsCountdownSec}s"
                                else -> "发送验证码"
                            },
                            enabled = !vm.smsSending && vm.smsCountdownSec == 0 && vm.smsPhone.isNotBlank(),
                            onClick = { vm.sendGuangyaSms() },
                            colors = ButtonDefaults.textButtonColors(
                                color = colors.secondaryContainer,
                                textColor = colors.primary,
                            ),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            minWidth = 0.dp,
                        )
                    }
                    if (vm.smsError.isNotEmpty()) {
                        ErrorBanner(vm.smsError)
                    }
                    TextButton(
                        text = if (vm.smsSigningIn) "登录中…" else "验证码登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = {
                            keyboard?.hide()
                            vm.submitGuangyaSms()
                        },
                        enabled = !vm.smsSigningIn && vm.smsVerificationId.isNotBlank() && vm.smsCode.isNotBlank(),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun QrMatrixCanvas(matrix: Array<BooleanArray>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val count = matrix.size
        if (count == 0) return@Canvas
        // 严格预留 ISO/IEC 18004 要求的 4 模块白色静区，确保任意版本与深色模式下均可快速识别。
        val quietModules = 4
        val total = count + quietModules * 2
        val cell = minOf(size.width, size.height) / total.toFloat()
        val ox = (size.width - cell * total) / 2f + quietModules * cell
        val oy = (size.height - cell * total) / 2f + quietModules * cell
        drawRect(Color.White, Offset.Zero, size)
        for (r in 0 until count) {
            val y0 = kotlin.math.round(oy + r * cell)
            val y1 = kotlin.math.round(oy + (r + 1) * cell)
            for (c in 0 until count) {
                if (matrix[r][c]) {
                    val x0 = kotlin.math.round(ox + c * cell)
                    val x1 = kotlin.math.round(ox + (c + 1) * cell)
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(x0, y0),
                        size = Size(x1 - x0, y1 - y0),
                    )
                }
            }
        }
    }
}

@Composable
private fun Pan115LoginCard(vm: LoginViewModel?, compact: Boolean) {
    if (vm == null) return
    val colors = MiuixTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            TabRowWithContour(
                tabs = Pan115LoginMode.entries.map { it.label },
                selectedTabIndex = vm.pan115Mode.ordinal,
                onTabSelected = { idx -> vm.selectPan115Mode(Pan115LoginMode.entries[idx]) },
            )
            when (vm.pan115Mode) {
                Pan115LoginMode.QR -> {
                    var showAppPicker by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.sm))
                            .background(colors.secondaryContainer)
                            .clickable { showAppPicker = true }
                            .padding(horizontal = Space.sm, vertical = Space.xs + 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "当前：${vm.pan115QrApp.officialName}（${vm.pan115QrApp.key}）",
                            fontSize = FontSize.caption,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            text = "全部 ${Pan115QrApp.entries.size} 端 ›",
                            fontSize = FontSize.caption,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                    }
                    if (showAppPicker) {
                        Pan115QrAppPickerSheet(
                            selected = vm.pan115QrApp,
                            onSelect = { app ->
                                showAppPicker = false
                                vm.selectPan115QrApp(app)
                            },
                            onDismiss = { showAppPicker = false },
                        )
                    }
                    val qr = vm.pan115QrSession
                    val matrix = remember(qr?.qrPayload) {
                        qr?.qrPayload?.let { payload ->
                            runCatching { QrCodeEncoder.encode(payload) }.getOrNull()
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(if (compact) 180.dp else 212.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(Color.White)
                            .clickable(enabled = vm.pan115QrExpired || vm.pan115QrError.isNotEmpty()) { vm.startPan115Qr() }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            vm.pan115QrLoading -> CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                            matrix != null -> {
                                QrMatrixCanvas(matrix = matrix, modifier = Modifier.fillMaxSize())
                                if (vm.pan115QrExpired) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.88f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "点击刷新",
                                            fontSize = FontSize.sub,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                    }
                                }
                            }
                            else -> Text(
                                text = "点击重试",
                                fontSize = FontSize.sub,
                                color = colors.primary,
                            )
                        }
                    }
                    Text(
                        text = vm.pan115QrStatusText,
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (vm.pan115QrError.isNotEmpty()) {
                        ErrorBanner(vm.pan115QrError)
                    }
                    TextButton(
                        text = "刷新二维码",
                        onClick = { vm.startPan115Qr() },
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.secondaryContainer,
                            textColor = colors.primary,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xxs),
                        minHeight = 34.dp,
                    )
                }

                Pan115LoginMode.COOKIE -> {
                    Text(
                        text = "粘贴从浏览器获取的 115 Cookie（需含 UID、CID、SEID，KID 可选）。使用轻量校验，不会踢出其他设备。",
                        fontSize = FontSize.caption,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = vm.pan115CookieText,
                        onValueChange = { vm.updatePan115CookieText(it) },
                        label = "UID=...; CID=...; SEID=...; KID=...",
                        modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.textFieldColors(labelColor = colors.onSurfaceVariantSummary),
                        minLines = 3,
                        maxLines = 5,
                        singleLine = false,
                    )
                    if (vm.pan115CookieError.isNotEmpty()) {
                        ErrorBanner(vm.pan115CookieError)
                    }
                    TextButton(
                        text = if (vm.pan115CookieBusy) "校验并登录中…" else "验证 Cookie 并登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = {
                            keyboard?.hide()
                            vm.submitPan115Cookie()
                        },
                        enabled = !vm.pan115CookieBusy && vm.pan115CookieText.isNotBlank(),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun Pan115QrAppPickerSheet(
    selected: Pan115QrApp,
    onSelect: (Pan115QrApp) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    OverlayBottomSheet(
        show = true,
        allowDismiss = true,
        onDismissRequest = onDismiss,
        insideMargin = DpSize(16.dp, 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                text = "选择 115 扫码登录端（${Pan115QrApp.entries.size} 个）",
                fontSize = FontSize.title,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
            Text(
                text = "同一端同时登录可能互相顶号；推荐优先使用小程序、管理端或大屏端。",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
            )
            Pan115QrGroup.entries.forEach { group ->
                val items = remember(group) { Pan115QrApp.entries.filter { it.group == group } }
                Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(
                        text = group.label,
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = Space.xxs),
                    )
                    items.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            pair.forEach { app ->
                                val isCurrent = app == selected
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(Radius.sm))
                                        .background(
                                            if (isCurrent) colors.primary.copy(alpha = 0.14f) else colors.secondaryContainer,
                                        )
                                        .clickable { onSelect(app) }
                                        .padding(horizontal = Space.sm, vertical = Space.xs + 2.dp),
                                ) {
                                    Text(
                                        text = if (isCurrent) "✓ ${app.label}" else app.label,
                                        fontSize = FontSize.sub,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isCurrent) colors.primary else colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = app.key,
                                        fontSize = FontSize.caption,
                                        color = if (isCurrent) colors.primary.copy(alpha = 0.85f) else colors.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.xs))
        }
    }
}

@Composable
private fun BaiduLoginCard(
    vm: LoginViewModel?,
    compact: Boolean,
) {
    if (vm == null) return
    val colors = MiuixTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) Space.sm else Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TabRowWithContour(
                tabs = BaiduLoginMode.entries.map { it.label },
                selectedTabIndex = vm.baiduMode.ordinal,
                onTabSelected = { idx -> vm.selectBaiduMode(BaiduLoginMode.entries[idx]) },
            )

            when (vm.baiduMode) {
                BaiduLoginMode.QR -> {
                    val imgUrl = vm.baiduQrSession?.imgUrl.orEmpty()
                    Box(
                        modifier = Modifier
                            .size(if (compact) 156.dp else 184.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(Color.White)
                            .clickable(enabled = !vm.baiduQrLoading) { vm.startBaiduQr() }
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            vm.baiduQrLoading -> CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                            imgUrl.isNotBlank() -> {
                                AsyncImage(
                                    model = imgUrl,
                                    contentDescription = "百度网盘登录二维码",
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (vm.baiduQrExpired) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.88f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "点击刷新",
                                            fontSize = FontSize.sub,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                    }
                                }
                            }
                            else -> Text(
                                text = "点击重试",
                                fontSize = FontSize.sub,
                                color = colors.primary,
                            )
                        }
                    }
                    Text(
                        text = vm.baiduQrStatusText,
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (vm.baiduQrError.isNotEmpty()) {
                        ErrorBanner(vm.baiduQrError)
                    }
                    TextButton(
                        text = "刷新二维码",
                        onClick = { vm.startBaiduQr() },
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.secondaryContainer,
                            textColor = colors.primary,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xxs),
                        minHeight = 34.dp,
                    )
                }

                BaiduLoginMode.COOKIE -> {
                    Text(
                        text = "粘贴从浏览器获取的百度网盘 Cookie（需含 BDUSS，推荐同时包含 STOKEN；仅填 BDUSS 时会自动尝试补换 STOKEN）。",
                        fontSize = FontSize.caption,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = vm.baiduCookieText,
                        onValueChange = { vm.updateBaiduCookieText(it) },
                        label = "BDUSS=...; STOKEN=...",
                        modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.textFieldColors(labelColor = colors.onSurfaceVariantSummary),
                        minLines = 3,
                        maxLines = 5,
                        singleLine = false,
                    )
                    if (vm.baiduCookieError.isNotEmpty()) {
                        ErrorBanner(vm.baiduCookieError)
                    }
                    TextButton(
                        text = if (vm.baiduCookieBusy) "校验并登录中…" else "验证 Cookie 并登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = {
                            keyboard?.hide()
                            vm.submitBaiduCookie()
                        },
                        enabled = !vm.baiduCookieBusy && vm.baiduCookieText.isNotBlank(),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuarkLoginCard(
    vm: LoginViewModel?,
    compact: Boolean,
) {
    if (vm == null) return
    val colors = MiuixTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) Space.sm else Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TabRowWithContour(
                tabs = QuarkLoginMode.entries.map { it.label },
                selectedTabIndex = vm.quarkMode.ordinal,
                onTabSelected = { idx -> vm.selectQuarkMode(QuarkLoginMode.entries[idx]) },
            )

            when (vm.quarkMode) {
                QuarkLoginMode.QR -> {
                    val scanUrl = vm.quarkQrSession?.scanUrl.orEmpty()
                    val matrix = remember(scanUrl) {
                        if (scanUrl.isBlank()) null
                        else runCatching { QrCodeEncoder.encode(scanUrl) }.getOrNull()
                    }
                    Box(
                        modifier = Modifier
                            .size(if (compact) 156.dp else 184.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(Color.White)
                            .clickable(enabled = !vm.quarkQrLoading) { vm.startQuarkQr() }
                            .padding(6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            vm.quarkQrLoading -> CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                            matrix != null -> {
                                QrMatrixCanvas(
                                    matrix = matrix,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (vm.quarkQrExpired) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.88f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "点击刷新",
                                            fontSize = FontSize.sub,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                    }
                                }
                            }
                            else -> Text(
                                text = "点击重试",
                                fontSize = FontSize.sub,
                                color = colors.primary,
                            )
                        }
                    }
                    Text(
                        text = vm.quarkQrStatusText,
                        fontSize = FontSize.caption,
                        color = colors.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (vm.quarkQrError.isNotEmpty()) {
                        ErrorBanner(vm.quarkQrError)
                    }
                    TextButton(
                        text = "刷新二维码",
                        onClick = { vm.startQuarkQr() },
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.secondaryContainer,
                            textColor = colors.primary,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xxs),
                        minHeight = 34.dp,
                    )
                }

                QuarkLoginMode.WEB -> {
                    Text(
                        text = "在内置浏览器中打开夸克网盘网页版，完成登录后点击顶部「读取凭证」即可自动提取 Cookie 并登录。",
                        fontSize = FontSize.caption,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (vm.quarkCookieError.isNotEmpty()) {
                        ErrorBanner(vm.quarkCookieError)
                    }
                    TextButton(
                        text = "打开夸克网页登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = { vm.openQuarkWebLogin() },
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                        ),
                    )
                }

                QuarkLoginMode.COOKIE -> {
                    Text(
                        text = "粘贴从浏览器获取的夸克网盘 Cookie（需包含 __pus 或 __puus）。",
                        fontSize = FontSize.caption,
                        lineHeight = 17.sp,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = vm.quarkCookieText,
                        onValueChange = { vm.updateQuarkCookieText(it) },
                        label = "__pus=...; __puus=...",
                        modifier = Modifier.fillMaxWidth(),
                        colors = TextFieldDefaults.textFieldColors(labelColor = colors.onSurfaceVariantSummary),
                        minLines = 3,
                        maxLines = 5,
                        singleLine = false,
                    )
                    if (vm.quarkCookieError.isNotEmpty()) {
                        ErrorBanner(vm.quarkCookieError)
                    }
                    TextButton(
                        text = if (vm.quarkCookieBusy) "校验并登录中…" else "验证 Cookie 并登录",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = {
                            keyboard?.hide()
                            vm.submitQuarkCookie()
                        },
                        enabled = !vm.quarkCookieBusy && vm.quarkCookieText.isNotBlank(),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }
            }
        }
    }

    if (vm.quarkWebDialogOpen) {
        QuarkWebLoginDialog(
            busy = vm.quarkCookieBusy,
            errorText = vm.quarkCookieError,
            onDismiss = { vm.closeQuarkWebLogin() },
            onCapturedCookie = { cookie -> vm.submitQuarkCookie(cookie) },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun QuarkWebLoginDialog(
    busy: Boolean,
    errorText: String,
    onDismiss: () -> Unit,
    onCapturedCookie: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var hint by remember { mutableStateOf("请登录夸克网盘，完成后点「读取凭证」") }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
                .safeDrawingPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    text = "关闭",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = colors.onSurface),
                    minWidth = 0.dp,
                )
                Text(
                    text = "夸克网页登录",
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                TextButton(
                    text = if (busy) "校验中…" else "读取凭证",
                    enabled = !busy,
                    onClick = {
                        val cm = CookieManager.getInstance()
                        cm.flush()
                        val merged = listOf(
                            cm.getCookie("https://pan.quark.cn/").orEmpty(),
                            cm.getCookie("https://drive-pc.quark.cn/").orEmpty(),
                        ).filter { it.isNotBlank() }.joinToString("; ")
                        if (merged.contains("__pus=", ignoreCase = true) || merged.contains("__puus=", ignoreCase = true)) {
                            onCapturedCookie(merged)
                        } else {
                            hint = "暂未检测到 __pus 或 __puus，请先完成登录"
                        }
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    minWidth = 0.dp,
                )
            }
            Text(
                text = errorText.ifBlank { hint },
                fontSize = FontSize.caption,
                color = if (errorText.isNotBlank()) colors.error else colors.onSurfaceVariantSummary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = 4.dp),
            )
            AndroidView(
                modifier = Modifier.fillMaxSize().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.userAgentString = com.cloud123.app.core.QuarkConfig.USER_AGENT
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient = WebChromeClient()
                        webViewClient = WebViewClient()
                        loadUrl(com.cloud123.app.core.QuarkConfig.WEB_HOME)
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.destroy()
                },
            )
        }
    }
}

@Composable
private fun PikPakLoginCard(
    vm: LoginViewModel?,
    compact: Boolean,
) {
    if (vm == null) return
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val passwordFocus = remember { FocusRequester() }
    Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(Space.md)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (compact) Space.sm else Space.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TabRowWithContour(
                tabs = PikPakLoginMode.entries.map { it.label },
                selectedTabIndex = vm.pikpakMode.ordinal,
                onTabSelected = { idx -> vm.selectPikPakMode(PikPakLoginMode.entries[idx]) },
            )
            when (vm.pikpakMode) {
                PikPakLoginMode.PASSWORD -> {
                    LoginField(
                        icon = MiuixSymbols.profile,
                        value = vm.pikpakAccount,
                        placeholder = "PikPak 邮箱或手机号",
                        imeAction = ImeAction.Next,
                        onValueChange = { vm.pikpakAccount = it; vm.clearPikPakError() },
                        onImeAction = { passwordFocus.requestFocus() },
                    )
                    LoginField(
                        icon = MiuixSymbols.lock,
                        value = vm.pikpakPassword,
                        placeholder = "密码",
                        isPassword = true,
                        imeAction = ImeAction.Done,
                        focusRequester = passwordFocus,
                        onValueChange = { vm.pikpakPassword = it; vm.clearPikPakError() },
                        onImeAction = {
                            keyboard?.hide()
                            vm.submitPikPakPassword()
                        },
                    )
                    if (vm.pikpakError.isNotEmpty()) {
                        ErrorBanner(vm.pikpakError)
                    }
                    TextButton(
                        text = if (vm.pikpakBusy) "登录中…" else "登录 PikPak",
                        modifier = Modifier.fillMaxWidth().height(Control.loginControlHeight),
                        onClick = {
                            keyboard?.hide()
                            vm.submitPikPakPassword()
                        },
                        enabled = !vm.pikpakBusy && vm.pikpakAccount.isNotBlank() && vm.pikpakPassword.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.primary,
                            textColor = colors.onPrimary,
                            disabledColor = lerp(colors.background, colors.primary, 0.14f),
                            disabledTextColor = colors.onSurfaceVariantSummary,
                        ),
                    )
                }

                PikPakLoginMode.DEVICE -> {
                    val auth = vm.pikpakDeviceAuth
                    val matrix = remember(auth?.qrLoginUrl) {
                        auth?.qrLoginUrl?.let { url ->
                            runCatching { QrCodeEncoder.encode(url) }.getOrNull()
                        }
                    }
                    val isRetryPlaceholder = !vm.pikpakDeviceLoading && matrix == null
                    Box(
                        modifier = Modifier
                            .size(if (compact) 164.dp else 192.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(
                                if (isRetryPlaceholder) colors.onSurface.copy(alpha = 0.03f)
                                else Color.White,
                            )
                            .then(
                                if (isRetryPlaceholder) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = colors.dividerLine,
                                        shape = RoundedCornerShape(Radius.md),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clickable(enabled = vm.pikpakDeviceExpired || vm.pikpakDeviceError.isNotEmpty()) {
                                vm.startPikPakDeviceAuth()
                            }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            vm.pikpakDeviceLoading -> CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                            matrix != null -> {
                                QrMatrixCanvas(matrix = matrix, modifier = Modifier.fillMaxSize())
                                if (vm.pikpakDeviceExpired) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.88f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "点击刷新",
                                            fontSize = FontSize.sub,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primary,
                                        )
                                    }
                                }
                            }
                            else -> Text(
                                text = "点击重试",
                                fontSize = FontSize.sub,
                                color = colors.primary,
                            )
                        }
                    }
                    if (auth != null && auth.userCode.isNotBlank()) {
                        Text(
                            text = "授权码：${auth.userCode}",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }
                    Text(
                        text = vm.pikpakDeviceStatusText,
                        fontSize = FontSize.caption,
                        color = if (vm.pikpakDeviceExpired) colors.error else colors.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (vm.pikpakDeviceError.isNotEmpty()) {
                        ErrorBanner(vm.pikpakDeviceError)
                    }
                    if (auth != null && !vm.pikpakDeviceExpired) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            TextButton(
                                text = "浏览器授权",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(auth.qrLoginUrl)))
                                    }
                                },
                                colors = ButtonDefaults.textButtonColors(
                                    color = colors.primary,
                                    textColor = colors.onPrimary,
                                ),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                minWidth = 0.dp,
                            )
                            TextButton(
                                text = "Google 登录",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(auth.googleAuthUrl)))
                                    }
                                },
                                colors = ButtonDefaults.textButtonColors(
                                    color = colors.secondaryContainer,
                                    textColor = colors.primary,
                                ),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                minWidth = 0.dp,
                            )
                        }
                    }
                    TextButton(
                        text = "刷新授权码",
                        onClick = { vm.startPikPakDeviceAuth() },
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = colors.primary,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = Space.xxs),
                        minWidth = 0.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.error.copy(alpha = 0.12f), RoundedCornerShape(Radius.sm))
            .padding(horizontal = Space.sm, vertical = Space.xs + 2.dp),
    ) {
        Text(
            text = text,
            fontSize = FontSize.sub,
            color = MiuixTheme.colorScheme.error,
        )
    }
}
