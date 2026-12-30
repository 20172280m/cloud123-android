package com.cloud123.app.ui.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.auth.BaiduAuthRepository
import com.cloud123.app.auth.BaiduQrInit
import com.cloud123.app.auth.BaiduQrPollOutcome
import com.cloud123.app.auth.GuangyaAuthRepository
import com.cloud123.app.auth.GuangyaQrInit
import com.cloud123.app.auth.GuangyaQrPollOutcome
import com.cloud123.app.auth.GuangyaSmsSendOutcome
import com.cloud123.app.auth.LoginOutcome
import com.cloud123.app.auth.Pan115AuthRepository
import com.cloud123.app.auth.Pan115QrInit
import com.cloud123.app.auth.Pan115QrPollOutcome
import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.auth.PikPakDevicePollOutcome
import com.cloud123.app.auth.QuarkAuthRepository
import com.cloud123.app.auth.QuarkQrInit
import com.cloud123.app.auth.QuarkQrPollOutcome
import com.cloud123.app.core.Pan115QrApp
import io.github.nihildigit.pikpak.DeviceAuthorization
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class GuangyaLoginMode(val label: String) {
    QR("扫码登录"),
    SMS("短信验证码"),
}

enum class Pan115LoginMode(val label: String) {
    QR("扫码登录"),
    COOKIE("Cookie 导入"),
}

enum class BaiduLoginMode(val label: String) {
    QR("扫码登录"),
    COOKIE("Cookie 导入"),
}

enum class QuarkLoginMode(val label: String) {
    QR("扫码登录"),
    WEB("网页登录"),
    COOKIE("Cookie 导入"),
}

enum class PikPakLoginMode(val label: String) {
    PASSWORD("账号密码"),
    DEVICE("浏览器 / 扫码授权"),
}

class LoginViewModel(
    private val auth123: AuthRepository,
    private val authGuangya: GuangyaAuthRepository = AppGraph.guangyaAuth,
    private val authPan115: Pan115AuthRepository = AppGraph.pan115Auth,
    private val authBaidu: BaiduAuthRepository = AppGraph.baiduAuth,
    private val authPikPak: PikPakAuthRepository = AppGraph.pikpakAuth,
    private val authQuark: QuarkAuthRepository = AppGraph.quarkAuth,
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

    // --- 115 网盘扫码 / Cookie 登录态 ---
    var pan115Mode by mutableStateOf(Pan115LoginMode.QR)
        private set
    var pan115QrApp by mutableStateOf(Pan115QrApp.WEB)
        private set
    var pan115QrLoading by mutableStateOf(false)
        private set
    var pan115QrSession by mutableStateOf<Pan115QrInit?>(null)
        private set
    var pan115QrStatusText by mutableStateOf("正在准备 115 二维码…")
        private set
    var pan115QrExpired by mutableStateOf(false)
        private set
    var pan115QrError by mutableStateOf("")
        private set
    var pan115CookieText by mutableStateOf("")
    var pan115CookieBusy by mutableStateOf(false)
        private set
    var pan115CookieError by mutableStateOf("")
        private set

    fun updatePan115CookieText(value: String) {
        pan115CookieText = value
        pan115CookieError = ""
    }
    private var pan115QrPollJob: Job? = null

    fun selectPan115Mode(mode: Pan115LoginMode) {
        if (pan115Mode == mode) return
        pan115Mode = mode
        pan115QrError = ""
        pan115CookieError = ""
        if (mode == Pan115LoginMode.QR && (pan115QrSession == null || pan115QrExpired)) {
            startPan115Qr()
        } else if (mode != Pan115LoginMode.QR) {
            stopPan115Qr()
        }
    }

    fun selectPan115QrApp(app: Pan115QrApp) {
        if (pan115QrApp == app && pan115QrSession != null && !pan115QrExpired) return
        pan115QrApp = app
        if (pan115Mode == Pan115LoginMode.QR) {
            startPan115Qr(app)
        }
    }

    fun startPan115Qr(app: Pan115QrApp = pan115QrApp) {
        pan115QrPollJob?.cancel()
        pan115QrSession = null
        pan115QrLoading = true
        pan115QrError = ""
        pan115QrExpired = false
        pan115QrStatusText = "正在生成二维码…"
        pan115QrPollJob = viewModelScope.launch {
            val initResult = authPan115.startQrLogin(app)
            val init = initResult.getOrElse { err ->
                pan115QrLoading = false
                pan115QrError = err.message?.takeIf { it.isNotBlank() } ?: "获取 115 二维码失败"
                pan115QrStatusText = "二维码加载失败"
                return@launch
            }
            pan115QrSession = init
            pan115QrLoading = false
            pan115QrStatusText = "请使用 115 App 扫码确认登录（${app.label}）"
            val deadline = System.currentTimeMillis() + 5L * 60_000L
            var consecutiveFailures = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                when (val outcome = authPan115.pollQrLogin(init)) {
                    Pan115QrPollOutcome.Waiting -> {
                        consecutiveFailures = 0
                        pan115QrStatusText = "请使用 115 App 扫码确认登录（${app.label}）"
                    }
                    Pan115QrPollOutcome.Scanned -> {
                        consecutiveFailures = 0
                        pan115QrStatusText = "已扫码，请在手机上点击确认登录"
                    }
                    is Pan115QrPollOutcome.LoggedIn -> {
                        pan115QrStatusText = "登录成功，正在进入 115 网盘…"
                        return@launch
                    }
                    is Pan115QrPollOutcome.Expired -> {
                        pan115QrExpired = true
                        pan115QrStatusText = outcome.message
                        return@launch
                    }
                    is Pan115QrPollOutcome.Canceled -> {
                        pan115QrExpired = true
                        pan115QrStatusText = outcome.message
                        return@launch
                    }
                    is Pan115QrPollOutcome.Failure -> {
                        consecutiveFailures += 1
                        if (consecutiveFailures >= 3) {
                            pan115QrSession = null
                        pan115QrError = outcome.message
                            pan115QrStatusText = "扫码状态异常，点击刷新重试"
                            return@launch
                        }
                        delay(1_500L)
                        continue
                    }
                }
                delay(500L)
            }
            pan115QrExpired = true
            pan115QrStatusText = "二维码已过期，请点击刷新"
        }
    }

    fun stopPan115Qr() {
        pan115QrPollJob?.cancel()
        pan115QrPollJob = null
        pan115QrSession = null
        pan115QrLoading = false
    }

    fun submitPan115Cookie() {
        if (pan115CookieBusy) return
        val raw = pan115CookieText.trim()
        if (raw.isEmpty()) {
            pan115CookieError = "请粘贴包含 UID、CID、SEID 的 115 Cookie"
            return
        }
        pan115CookieBusy = true
        pan115CookieError = ""
        viewModelScope.launch {
            when (val outcome = authPan115.loginWithCookie(raw)) {
                is LoginOutcome.Ok -> Unit
                is LoginOutcome.Failure -> pan115CookieError = outcome.message
                is LoginOutcome.NeedVerify -> pan115CookieError = "需要安全验证，请改用扫码登录"
            }
            pan115CookieBusy = false
        }
    }

    // --- 百度网盘扫码 / Cookie 登录态 ---
    var baiduMode by mutableStateOf(BaiduLoginMode.QR)
        private set
    var baiduQrLoading by mutableStateOf(false)
        private set
    var baiduQrSession by mutableStateOf<BaiduQrInit?>(null)
        private set
    var baiduQrStatusText by mutableStateOf("正在准备百度网盘二维码…")
        private set
    var baiduQrExpired by mutableStateOf(false)
        private set
    var baiduQrError by mutableStateOf("")
        private set
    var baiduCookieText by mutableStateOf("")
    var baiduCookieBusy by mutableStateOf(false)
        private set
    var baiduCookieError by mutableStateOf("")
        private set
    private var baiduQrPollJob: Job? = null

    fun updateBaiduCookieText(value: String) {
        baiduCookieText = value
        baiduCookieError = ""
    }

    fun selectBaiduMode(mode: BaiduLoginMode) {
        if (baiduMode == mode) return
        baiduMode = mode
        baiduQrError = ""
        baiduCookieError = ""
        if (mode == BaiduLoginMode.QR && (baiduQrSession == null || baiduQrExpired)) {
            startBaiduQr()
        } else if (mode != BaiduLoginMode.QR) {
            stopBaiduQr()
        }
    }

    fun startBaiduQr() {
        baiduQrPollJob?.cancel()
        baiduQrLoading = true
        baiduQrError = ""
        baiduQrExpired = false
        baiduQrStatusText = "正在生成二维码…"
        baiduQrPollJob = viewModelScope.launch {
            val initResult = authBaidu.startQrLogin()
            val init = initResult.getOrElse { err ->
                baiduQrLoading = false
                baiduQrError = err.message?.takeIf { it.isNotBlank() } ?: "获取百度网盘二维码失败"
                baiduQrStatusText = "二维码加载失败"
                return@launch
            }
            baiduQrSession = init
            baiduQrLoading = false
            baiduQrStatusText = "请使用百度网盘 App 或百度 App 扫码登录"
            val deadline = System.currentTimeMillis() + 5L * 60_000L
            var consecutiveFailures = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                when (val outcome = authBaidu.pollQrLogin(init)) {
                    BaiduQrPollOutcome.Waiting -> {
                        consecutiveFailures = 0
                        baiduQrStatusText = "请使用百度网盘 App 或百度 App 扫码登录"
                    }
                    BaiduQrPollOutcome.Scanned -> {
                        consecutiveFailures = 0
                        baiduQrStatusText = "已扫码，请在手机上点击确认登录"
                    }
                    is BaiduQrPollOutcome.LoggedIn -> {
                        baiduQrStatusText = "登录成功，正在进入百度网盘…"
                        return@launch
                    }
                    is BaiduQrPollOutcome.Expired -> {
                        baiduQrExpired = true
                        baiduQrStatusText = outcome.message
                        return@launch
                    }
                    is BaiduQrPollOutcome.Canceled -> {
                        baiduQrExpired = true
                        baiduQrStatusText = outcome.message
                        return@launch
                    }
                    is BaiduQrPollOutcome.Failure -> {
                        consecutiveFailures += 1
                        if (consecutiveFailures >= 3) {
                            baiduQrError = outcome.message
                            baiduQrStatusText = "扫码状态异常，点击刷新重试"
                            return@launch
                        }
                        delay(1_500L)
                        continue
                    }
                }
                delay(500L)
            }
            baiduQrExpired = true
            baiduQrStatusText = "二维码已过期，请点击刷新"
        }
    }

    fun stopBaiduQr() {
        baiduQrPollJob?.cancel()
        baiduQrPollJob = null
    }

    fun submitBaiduCookie() {
        if (baiduCookieBusy) return
        val raw = baiduCookieText.trim()
        if (raw.isEmpty()) {
            baiduCookieError = "请粘贴包含 BDUSS（推荐含 STOKEN）的百度网盘 Cookie"
            return
        }
        baiduCookieBusy = true
        baiduCookieError = ""
        viewModelScope.launch {
            when (val outcome = authBaidu.loginWithCookie(raw)) {
                is LoginOutcome.Ok -> Unit
                is LoginOutcome.Failure -> baiduCookieError = outcome.message
                is LoginOutcome.NeedVerify -> baiduCookieError = "需要安全验证，请改用扫码登录"
            }
            baiduCookieBusy = false
        }
    }

    // --- 夸克网盘扫码 / 内置网页 / Cookie 登录态 ---
    var quarkMode by mutableStateOf(QuarkLoginMode.QR)
        private set
    var quarkQrLoading by mutableStateOf(false)
        private set
    var quarkQrSession by mutableStateOf<QuarkQrInit?>(null)
        private set
    var quarkQrStatusText by mutableStateOf("正在准备夸克二维码…")
        private set
    var quarkQrExpired by mutableStateOf(false)
        private set
    var quarkQrError by mutableStateOf("")
        private set
    var quarkCookieText by mutableStateOf("")
    var quarkCookieBusy by mutableStateOf(false)
        private set
    var quarkCookieError by mutableStateOf("")
        private set
    var quarkWebDialogOpen by mutableStateOf(false)
        private set
    private var quarkQrPollJob: Job? = null

    fun updateQuarkCookieText(value: String) {
        quarkCookieText = value
        quarkCookieError = ""
    }

    fun openQuarkWebLogin() {
        quarkCookieError = ""
        quarkWebDialogOpen = true
    }

    fun closeQuarkWebLogin() {
        quarkWebDialogOpen = false
    }

    fun selectQuarkMode(mode: QuarkLoginMode) {
        if (quarkMode == mode) return
        quarkMode = mode
        quarkQrError = ""
        quarkCookieError = ""
        if (mode == QuarkLoginMode.QR && (quarkQrSession == null || quarkQrExpired)) {
            startQuarkQr()
        } else if (mode != QuarkLoginMode.QR) {
            stopQuarkQr()
        }
    }

    fun startQuarkQr() {
        quarkQrPollJob?.cancel()
        quarkQrLoading = true
        quarkQrError = ""
        quarkQrExpired = false
        quarkQrStatusText = "正在生成二维码…"
        quarkQrPollJob = viewModelScope.launch {
            val init = try {
                authQuark.startQrLogin()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                quarkQrLoading = false
                quarkQrError = err.message?.takeIf { it.isNotBlank() } ?: "获取夸克二维码失败"
                quarkQrStatusText = "二维码加载失败"
                return@launch
            }
            quarkQrSession = init
            quarkQrLoading = false
            quarkQrStatusText = "请使用夸克 App 扫码确认登录"
            val deadline = System.currentTimeMillis() + 5L * 60_000L
            var consecutiveFailures = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                when (val outcome = authQuark.pollQrLogin(init)) {
                    QuarkQrPollOutcome.Waiting -> {
                        consecutiveFailures = 0
                        quarkQrStatusText = "请使用夸克 App 扫码确认登录"
                    }
                    QuarkQrPollOutcome.Scanned -> {
                        consecutiveFailures = 0
                        quarkQrStatusText = "已扫码，请在手机上点击确认登录"
                    }
                    is QuarkQrPollOutcome.LoggedIn -> {
                        quarkQrStatusText = "登录成功，正在进入夸克网盘…"
                        return@launch
                    }
                    is QuarkQrPollOutcome.Expired -> {
                        quarkQrExpired = true
                        quarkQrStatusText = outcome.message
                        return@launch
                    }
                    is QuarkQrPollOutcome.Failure -> {
                        consecutiveFailures += 1
                        if (consecutiveFailures >= 3) {
                            quarkQrError = outcome.message
                            quarkQrStatusText = "扫码状态异常，点击刷新重试"
                            return@launch
                        }
                        delay(1_500L)
                        continue
                    }
                }
                delay(1_200L)
            }
            quarkQrExpired = true
            quarkQrStatusText = "二维码已过期，请点击刷新"
        }
    }

    fun stopQuarkQr() {
        quarkQrPollJob?.cancel()
        quarkQrPollJob = null
    }

    fun submitQuarkCookie(rawOverride: String? = null) {
        if (quarkCookieBusy) return
        val raw = (rawOverride ?: quarkCookieText).trim()
        if (raw.isEmpty()) {
            quarkCookieError = "请粘贴包含 __pus 或 __puus 的夸克网盘 Cookie"
            return
        }
        quarkCookieBusy = true
        quarkCookieError = ""
        viewModelScope.launch {
            try {
                authQuark.loginWithCookie(raw)
                quarkWebDialogOpen = false
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                quarkCookieError = err.message?.takeIf { it.isNotBlank() } ?: "夸克 Cookie 校验失败"
            } finally {
                quarkCookieBusy = false
            }
        }
    }

    // --- PikPak 账号密码 / RFC 8628 设备授权登录态 ---
    var pikpakMode by mutableStateOf(PikPakLoginMode.PASSWORD)
        private set
    var pikpakAccount by mutableStateOf("")
    var pikpakPassword by mutableStateOf("")
    var pikpakBusy by mutableStateOf(false)
        private set
    var pikpakError by mutableStateOf("")
        private set
    var pikpakDeviceLoading by mutableStateOf(false)
        private set
    var pikpakDeviceAuth by mutableStateOf<DeviceAuthorization?>(null)
        private set
    var pikpakDeviceStatusText by mutableStateOf("正在准备授权链接…")
        private set
    var pikpakDeviceExpired by mutableStateOf(false)
        private set
    var pikpakDeviceError by mutableStateOf("")
        private set
    private var pikpakDevicePollJob: Job? = null

    fun clearPikPakError() {
        pikpakError = ""
    }

    fun selectPikPakMode(mode: PikPakLoginMode) {
        if (pikpakMode == mode) return
        pikpakMode = mode
        pikpakError = ""
        pikpakDeviceError = ""
        if (mode == PikPakLoginMode.DEVICE && (pikpakDeviceAuth == null || pikpakDeviceExpired)) {
            startPikPakDeviceAuth()
        } else if (mode != PikPakLoginMode.DEVICE) {
            stopPikPakDeviceAuth()
        }
    }

    fun submitPikPakPassword() {
        if (pikpakBusy) return
        pikpakBusy = true
        pikpakError = ""
        viewModelScope.launch {
            when (val outcome = authPikPak.loginWithPassword(pikpakAccount, pikpakPassword)) {
                is LoginOutcome.Ok -> pikpakPassword = ""
                is LoginOutcome.Failure -> pikpakError = outcome.message
                is LoginOutcome.NeedVerify -> pikpakError = "需要安全验证，请切换浏览器授权登录"
            }
            pikpakBusy = false
        }
    }

    fun startPikPakDeviceAuth() {
        pikpakDevicePollJob?.cancel()
        pikpakDeviceLoading = true
        pikpakDeviceError = ""
        pikpakDeviceExpired = false
        pikpakDeviceStatusText = "正在向 PikPak 申请设备授权…"
        pikpakDevicePollJob = viewModelScope.launch {
            val initResult = authPikPak.startDeviceAuthorization()
            val auth = initResult.getOrElse { err ->
                pikpakDeviceLoading = false
                pikpakDeviceError = err.message?.takeIf { it.isNotBlank() } ?: "获取 PikPak 授权链接失败"
                pikpakDeviceStatusText = "授权链接加载失败"
                return@launch
            }
            pikpakDeviceAuth = auth
            pikpakDeviceLoading = false
            pikpakDeviceStatusText = "点击下方按钮在浏览器确认，或使用手机扫码完成登录"
            var intervalSec = auth.intervalSeconds.coerceAtLeast(3L)
            val deadline = System.currentTimeMillis() + auth.expiresInSeconds.coerceAtLeast(60L) * 1000L
            var consecutiveFailures = 0
            while (isActive && System.currentTimeMillis() < deadline) {
                delay(intervalSec * 1000L)
                when (val outcome = authPikPak.pollDeviceAuthorization(auth)) {
                    PikPakDevicePollOutcome.Waiting -> {
                        consecutiveFailures = 0
                        pikpakDeviceStatusText = "等待在浏览器中确认授权…"
                    }
                    is PikPakDevicePollOutcome.SlowDown -> {
                        consecutiveFailures = 0
                        intervalSec = outcome.nextIntervalSeconds.coerceAtLeast(5L)
                    }
                    is PikPakDevicePollOutcome.LoggedIn -> {
                        pikpakDeviceStatusText = "授权成功，正在进入 PikPak…"
                        return@launch
                    }
                    is PikPakDevicePollOutcome.Expired -> {
                        pikpakDeviceExpired = true
                        pikpakDeviceStatusText = outcome.message
                        return@launch
                    }
                    is PikPakDevicePollOutcome.Failure -> {
                        consecutiveFailures += 1
                        if (consecutiveFailures >= 3) {
                            pikpakDeviceError = outcome.message
                            pikpakDeviceStatusText = "授权状态异常，点击刷新重试"
                            return@launch
                        }
                    }
                }
            }
            pikpakDeviceExpired = true
            pikpakDeviceStatusText = "授权码已过期，请点击刷新"
        }
    }

    fun stopPikPakDeviceAuth() {
        pikpakDevicePollJob?.cancel()
        pikpakDevicePollJob = null
    }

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
        stopPan115Qr()
        stopBaiduQr()
        stopQuarkQr()
        stopPikPakDeviceAuth()
        countdownJob?.cancel()
        super.onCleared()
    }
}
