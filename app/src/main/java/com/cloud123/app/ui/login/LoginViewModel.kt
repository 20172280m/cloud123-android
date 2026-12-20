package com.cloud123.app.ui.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.auth.GuangyaAuthRepository
import com.cloud123.app.auth.GuangyaQrInit
import com.cloud123.app.auth.GuangyaQrPollOutcome
import com.cloud123.app.auth.GuangyaSmsSendOutcome
import com.cloud123.app.auth.LoginOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class GuangyaLoginMode(val label: String) {
    QR("扫码登录"),
    SMS("短信验证码"),
}

class LoginViewModel(
    private val auth123: AuthRepository,
    private val authGuangya: GuangyaAuthRepository = AppGraph.guangyaAuth,
) : ViewModel() {
    // --- 123 云盘密码登录态 ---
    var busy by mutableStateOf(false)
        private set
    var errorText by mutableStateOf("")
        private set
    var verifyPassport by mutableStateOf<String?>(null)
        private set

    // --- 光鸭云盘扫码/短信登录态 ---
    var guangyaMode by mutableStateOf(GuangyaLoginMode.QR)
        private set
    var qrLoading by mutableStateOf(false)
        private set
    var qrSession by mutableStateOf<GuangyaQrInit?>(null)
        private set
    var qrStatusText by mutableStateOf("正在准备登录二维码…")
        private set
    var qrExpired by mutableStateOf(false)
        private set
    var qrError by mutableStateOf("")
        private set

    var smsPhone by mutableStateOf("")
    var smsCode by mutableStateOf("")
    var smsCaptchaToken by mutableStateOf("")
        private set
    var smsVerificationId by mutableStateOf("")
        private set
    var smsIsUser by mutableStateOf(true)
        private set
    var smsCountdownSec by mutableIntStateOf(0)
        private set
    var smsSending by mutableStateOf(false)
        private set
    var smsSigningIn by mutableStateOf(false)
        private set
    var smsError by mutableStateOf("")
        private set
    var smsCaptchaVerifyUrl by mutableStateOf<String?>(null)
        private set

    private var qrPollJob: Job? = null
    private var countdownJob: Job? = null

    fun clearError() {
        errorText = ""
    }

    fun dismissVerify() {
        verifyPassport = null
    }

    fun dismissCaptchaDialog() {
        smsCaptchaVerifyUrl = null
    }

    fun selectGuangyaMode(mode: GuangyaLoginMode) {
        if (guangyaMode == mode) return
        guangyaMode = mode
        smsError = ""
        qrError = ""
        if (mode == GuangyaLoginMode.QR && (qrSession == null || qrExpired)) {
            startGuangyaQr()
        } else if (mode != GuangyaLoginMode.QR) {
            stopGuangyaQr()
        }
    }

    fun startGuangyaQr() {
        qrPollJob?.cancel()
        qrLoading = true
        qrError = ""
        qrExpired = false
        qrStatusText = "正在生成二维码…"
        qrPollJob = viewModelScope.launch {
            try {
                val init = authGuangya.startQrLogin()
                qrSession = init
                qrLoading = false
                qrStatusText = "请使用光鸭云盘 App 扫码确认登录"
                var intervalMs = init.intervalSec * 1000L
                val deadline = System.currentTimeMillis() + init.expiresInSec * 1000L
                while (isActive && System.currentTimeMillis() < deadline) {
                    delay(intervalMs)
                    when (val outcome = authGuangya.pollQrLogin(init.deviceCode)) {
                        GuangyaQrPollOutcome.Pending -> {
                            qrStatusText = "等待手机端扫码确认…"
                        }
                        GuangyaQrPollOutcome.SlowDown -> {
                            intervalMs = (intervalMs + 2000L).coerceAtMost(12_000L)
                        }
                        is GuangyaQrPollOutcome.LoggedIn -> {
                            qrStatusText = "登录成功，正在进入网盘…"
                            return@launch
                        }
                        is GuangyaQrPollOutcome.Expired -> {
                            qrExpired = true
                            qrStatusText = outcome.message
                            return@launch
                        }
                        is GuangyaQrPollOutcome.Failure -> {
                            qrError = outcome.message
                            qrStatusText = "扫码状态异常"
                            return@launch
                        }
                    }
                }
                qrExpired = true
                qrStatusText = "二维码已过期，请点击刷新"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                qrLoading = false
                qrError = error.message?.takeIf { it.isNotBlank() } ?: "获取二维码失败，请重试"
                qrStatusText = "二维码加载失败"
            }
        }
    }

    fun stopGuangyaQr() {
        qrPollJob?.cancel()
        qrPollJob = null
    }

    fun sendGuangyaSms() {
        if (smsSending || smsCountdownSec > 0) return
        val phone = smsPhone.trim()
        if (phone.isEmpty()) {
            smsError = "请输入手机号"
            return
        }
        smsSending = true
        smsError = ""
        viewModelScope.launch {
            when (val res = authGuangya.sendSmsCode(phone)) {
                is GuangyaSmsSendOutcome.Sent -> {
                    smsVerificationId = res.verificationId
                    smsCaptchaToken = res.captchaToken
                    smsIsUser = res.isUser
                    smsError = ""
                    startSmsCooldown()
                }
                is GuangyaSmsSendOutcome.NeedCaptcha -> {
                    smsCaptchaVerifyUrl = res.verifyUrl
                    smsError = "请完成安全滑块验证后再次点击发送"
                }
                is GuangyaSmsSendOutcome.Failure -> {
                    smsError = res.message
                }
            }
            smsSending = false
        }
    }

    private fun startSmsCooldown() {
        countdownJob?.cancel()
        smsCountdownSec = 60
        countdownJob = viewModelScope.launch {
            while (smsCountdownSec > 0 && isActive) {
                delay(1_000L)
                smsCountdownSec--
            }
        }
    }

    fun submitGuangyaSms() {
        if (smsSigningIn) return
        if (smsVerificationId.isBlank()) {
            smsError = "请先获取短信验证码"
            return
        }
        if (smsCode.trim().isEmpty()) {
            smsError = "请输入短信验证码"
            return
        }
        smsSigningIn = true
        smsError = ""
        viewModelScope.launch {
            when (val outcome = authGuangya.signInWithSms(smsPhone, smsVerificationId, smsCode, smsCaptchaToken, smsIsUser)) {
                is LoginOutcome.Ok -> Unit
                is LoginOutcome.Failure -> smsError = outcome.message
                is LoginOutcome.NeedVerify -> {
                    if (outcome.passport.startsWith("http://") || outcome.passport.startsWith("https://")) {
                        smsCaptchaVerifyUrl = outcome.passport
                        smsError = "请完成安全滑块验证后再次点击登录"
                    } else {
                        smsError = "请完成安全验证后重试"
                    }
                }
            }
            smsSigningIn = false
        }
    }

    /** 安全验证弹层确认：校验短信后走 type=3 验证码登录。 */
    suspend fun confirmVerify(vCode: String): String {
        val account = verifyPassport ?: return "登录账号已失效，请重新登录"
        return when (val outcome = auth123.loginWithVCode(account, vCode)) {
            is LoginOutcome.Ok -> {
                verifyPassport = null
                ""
            }
            is LoginOutcome.NeedVerify -> "安全验证未通过，请重新获取验证码"
            is LoginOutcome.Failure -> outcome.message
        }
    }

    fun submit(passport: String, password: String) {
        if (busy) return
        busy = true
        errorText = ""
        viewModelScope.launch {
            when (val outcome = auth123.login(passport, password)) {
                is LoginOutcome.Ok -> Unit
                is LoginOutcome.NeedVerify -> {
                    if (outcome.passport.contains('@')) {
                        errorText = "邮箱账号暂不支持短信安全验证，请使用官方 App 完成验证后重试"
                    } else {
                        verifyPassport = outcome.passport
                        errorText = ""
                    }
                }
                is LoginOutcome.Failure -> errorText = outcome.message
            }
            busy = false
        }
    }

    override fun onCleared() {
        stopGuangyaQr()
        countdownJob?.cancel()
        super.onCleared()
    }
}
