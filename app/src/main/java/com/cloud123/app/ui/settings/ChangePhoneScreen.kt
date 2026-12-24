package com.cloud123.app.ui.settings

import com.cloud123.app.ui.theme.MiuixSymbols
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.cloud123.app.AppGraph
import com.cloud123.app.ui.mine.MineViewModel
import com.cloud123.app.ui.mine.idCardError
import com.cloud123.app.ui.mine.maskIdCard
import com.cloud123.app.ui.mine.maskRealName
import com.cloud123.app.ui.mine.mobilePhoneError
import com.cloud123.app.ui.mine.realNameError
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

private val Warning: Color @Composable get() = MiuixTheme.colorScheme.error

/**
 * 换绑手机号整页：对应鸿蒙 ChangePhonePage。
 * 进入先查 whether/modify_passport，再拉实名信息；已实名时姓名/身份证只读脱敏，未实名补填。
 */
@Composable
fun ChangePhoneScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: MineViewModel = viewModel(
        factory = viewModelFactory { initializer { MineViewModel(AppGraph.users) } },
    )
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf("") }
    var identified by remember { mutableStateOf(false) }
    var certName by remember { mutableStateOf("") }
    var certNo by remember { mutableStateOf("") }
    var passport by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    // 提交中始终拦截但无动作（吞返回），不穿透到 AppRoot 绕过「提交中不许走」。
    BackHandler { if (!submitting) onClose() }

    suspend fun load() {
        loading = true
        loadError = ""
        runCatching {
            val profile = vm.ensureProfile()
            val current = profile.passport.trim()
            if (current.isEmpty() || current.contains('@')) {
                Toast.makeText(context, "当前账号缺少绑定手机号", Toast.LENGTH_SHORT).show()
                onClose()
                return@runCatching
            }
            passport = current
            val gate = vm.modifyPassportGate()
            if (!gate.allowed) {
                Toast.makeText(
                    context,
                    gate.reason.ifEmpty { "当前账号暂不支持换绑手机号" },
                    Toast.LENGTH_SHORT,
                ).show()
                onClose()
                return@runCatching
            }
            val info = vm.identifyProfile()
            identified = info.identified
            certName = info.certName
            certNo = info.certNo
        }.onFailure {
            loadError = it.userMessage("暂时无法获取换绑信息，请稍后重试")
        }
        loading = false
    }

    LaunchedEffect(Unit) { load() }

    val canSubmit = newPhone.replace(" ", "").isNotEmpty() &&
        (identified || (certName.trim().isNotEmpty() && certNo.trim().isNotEmpty())) &&
        !submitting && !vm.saving

    ChangePhoneContent(
        passport = passport,
        loading = loading,
        loadError = loadError,
        identified = identified,
        certName = certName,
        certNo = certNo,
        newPhone = newPhone,
        errorText = errorText,
        submitting = submitting,
        canSubmit = canSubmit,
        onClose = onClose,
        onReload = { scope.launch { load() } },
        onCertName = { certName = it; errorText = "" },
        onCertNo = { certNo = it.take(18); errorText = "" },
        onPhone = {
            newPhone = it.replace(" ", "").take(11)
            errorText = ""
        },
        onSubmit = submit@{
            if (!identified) {
                val nameError = realNameError(certName)
                if (nameError.isNotEmpty()) {
                    errorText = nameError
                    return@submit
                }
                val idError = idCardError(certNo)
                if (idError.isNotEmpty()) {
                    errorText = idError
                    return@submit
                }
            }
            val phone = newPhone.replace(" ", "")
            val phoneError = mobilePhoneError(phone)
            if (phoneError.isNotEmpty()) {
                errorText = phoneError
                return@submit
            }
            submitting = true
            errorText = ""
            scope.launch {
                runCatching {
                    vm.changePhone(
                        phone,
                        if (identified) "" else certName.trim(),
                        if (identified) "" else certNo.trim(),
                    )
                }
                    .onSuccess {
                        Toast.makeText(context, "换绑成功", Toast.LENGTH_SHORT).show()
                        submitting = false
                        onClose()
                    }
                    .onFailure {
                        errorText = it.userMessage("换绑失败")
                        submitting = false
                    }
            }
        },
        onHelp = {
            Toast.makeText(context, "请通过 123 云盘官方渠道联系客服", Toast.LENGTH_SHORT).show()
        },
    )
}

@Composable
private fun ReadonlyField(value: String) {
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
            value.ifEmpty { "—" },
            fontSize = FontSize.body,
            color = if (value.isEmpty()) MiuixTheme.colorScheme.onSurfaceVariantActions else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun ChangePhoneContent(
    passport: String,
    loading: Boolean,
    loadError: String,
    identified: Boolean,
    certName: String,
    certNo: String,
    newPhone: String,
    errorText: String,
    submitting: Boolean,
    canSubmit: Boolean,
    onClose: () -> Unit,
    onReload: () -> Unit,
    onCertName: (String) -> Unit,
    onCertNo: (String) -> Unit,
    onPhone: (String) -> Unit,
    onSubmit: () -> Unit,
    onHelp: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "换绑手机号",
            onBack = { if (!submitting) onClose() },
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().imePadding(),
        ) {

            when {
                loading -> Box(
                    Modifier.fillMaxWidth().height(260.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Control.iconLg),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(
                            foregroundColor = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        ),
                        size = Control.iconLg,
                    )
                }

                loadError.isNotEmpty() -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.xxl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        loadError,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = FontSize.callout,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(Space.md))
                    TextButton(
                        text = "重试",
                        onClick = onReload,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = Space.xl, vertical = Space.sm),
                        minWidth = 0.dp,
                    )
                }

                else -> Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.md),
                    verticalArrangement = Arrangement.spacedBy(Space.lg),
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.md))
                            .background(MiuixTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            MiuixSymbols.info,
                            contentDescription = null,
                            modifier = Modifier.size(Control.iconMd),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text(
                            "根据法律法规要求，换绑手机号需为同一实名用户",
                            fontSize = FontSize.sub,
                            lineHeight = 20.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        ReadonlyField(passport)

                        if (identified) {
                            ReadonlyField(maskRealName(certName))
                            ReadonlyField(maskIdCard(certNo))
                        } else {
                            TextField(
                                value = certName,
                                onValueChange = onCertName,
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !submitting,
                                label = "请输入当前手机号对应的实名姓名",
                                useLabelAsPlaceholder = true,
                            )
                            TextField(
                                value = certNo,
                                onValueChange = onCertNo,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !submitting,
                                label = "请输入当前手机号对应的身份证号",
                                useLabelAsPlaceholder = true,
                            )
                        }

                        TextField(
                            value = newPhone,
                            onValueChange = onPhone,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !submitting,
                            label = "请输入与实名信息相符的手机号",
                            useLabelAsPlaceholder = true,
                        )
                    }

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
                                if (submitting) "提交中…" else "换绑",
                                fontSize = FontSize.body,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onPrimary,
                            )
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text("换绑失败，", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurface)
                        TextButton(
                            text = "联系客服",
                            onClick = onHelp,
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

                    Spacer(Modifier.height(Space.xl))
                }
            }
        }
    }
}
