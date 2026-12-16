package com.cloud123.app.ui.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.auth.AuthRepository
import com.cloud123.app.auth.LoginOutcome
import kotlinx.coroutines.launch

class LoginViewModel(private val auth: AuthRepository) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var errorText by mutableStateOf("")
        private set
    var verifyPassport by mutableStateOf<String?>(null)
        private set

    fun clearError() {
        errorText = ""
    }

    fun dismissVerify() {
        verifyPassport = null
    }

    /** 安全验证弹层确认：校验短信后走 type=3 验证码登录。 */
    suspend fun confirmVerify(vCode: String): String {
        val account = verifyPassport ?: return "登录账号已失效，请重新登录"
        return when (val outcome = auth.loginWithVCode(account, vCode)) {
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
            when (val outcome = auth.login(passport, password)) {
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
}
