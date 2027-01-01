package com.cloud123.app.ui.mine

import com.cloud123.app.ui.userMessage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.launch

data class MineUiState(
    val profile: UserProfile? = null,
    val loading: Boolean = false,
    val error: String = "",
    val avatarRevision: Long = 0L,
    val avatar: ImageBitmap? = null,
) {
    val accountLabel: String
        get() = profile?.vipLabel ?: if (loading) "正在获取账号信息…" else "账号信息暂不可用"
}

class MineViewModel(private val users: CloudUserBackend) : ViewModel() {
    private val owner = AccountStorage.namespace
    private val revisions = AppGraph.appContext.getSharedPreferences("avatar_revisions", android.content.Context.MODE_PRIVATE)
    var state by mutableStateOf(MineUiState(avatarRevision = revisions.getLong(owner, 0L)))
        private set

    /** 昵称/邮箱/手机号等资料写操作进行中，页面据此禁用交互。 */
    var saving by mutableStateOf(false)
        private set

    private val avatar = AccountAvatar<ImageBitmap>(viewModelScope, owner, { url, key ->
        loadAvatar(AppGraph.appContext, url, key)
    }) { image -> state = state.copy(avatar = image) }

    init {
        reload()
    }

    fun reload() {
        if (state.loading || saving) return
        state = state.copy(loading = true, error = "")
        viewModelScope.launch {
            runCatching { users.profile() }
                .onSuccess(::showProfile)
                .onFailure {
                    state = state.copy(
                        loading = false,
                        error = it.userMessage("暂时无法刷新账号信息，请稍后重试"),
                    )
                }
        }
    }

    private fun showProfile(profile: UserProfile) {
        avatar.update(profile, state.avatarRevision)
        state = state.copy(profile = profile, loading = false, error = "")
    }

    /** 写操作后重拉资料；调用方已捕获异常时仍会刷新，保证页面展示最新状态。 */
    private suspend fun refreshProfile() {
        showProfile(users.profile())
    }

    /** 子页面直接进入时兜底拉一次资料；已有资料不重复请求。 */
    suspend fun ensureProfile(): UserProfile {
        state.profile?.let { return it }
        return users.profile().also(::showProfile)
    }

    suspend fun updateNickname(nickname: String) {
        saving = true
        try {
            users.modifyNickname(nickname.trim())
            refreshProfile()
        } finally {
            saving = false
        }
    }

    suspend fun updateAvatar(data: ByteArray, fileName: String, contentType: String) {
        saving = true
        try {
            users.uploadAvatar(data, fileName, contentType)
            // 部分网盘更新头像后仍返回同一地址。
            val revision = maxOf(System.currentTimeMillis(), state.avatarRevision + 1)
            revisions.edit().putLong(owner, revision).apply()
            state = state.copy(avatarRevision = revision)
            refreshProfile()
        } finally {
            saving = false
        }
    }

    suspend fun sendMailCode(mail: String, type: Int) {
        users.sendMailCode(mail, type)
    }

    suspend fun updateEmail(mail: String, code: String, type: Int) {
        saving = true
        try {
            users.updateEmail(mail, code, type)
            refreshProfile()
        } finally {
            saving = false
        }
    }

    fun passport(): String = state.profile?.passport?.trim().orEmpty()

    suspend fun sendPasswordCode(validate: String = "") {
        val passport = passport()
        if (passport.isEmpty()) throw ApiException("当前账号缺少绑定手机号，无法修改密码")
        users.sendPasswordCode(passport, validate)
    }

    suspend fun resetPassword(password: String, code: String) {
        val passport = passport()
        if (passport.isEmpty()) throw ApiException("当前账号缺少绑定手机号，无法修改密码")
        users.resetPassword(passport, password, code)
    }

    suspend fun modifyPassportGate(): ModifyPassportGate = users.modifyPassportGate()

    suspend fun identifyProfile(): IdentifyProfile = users.identifyProfile()

    suspend fun changePhone(newPhone: String, certName: String, certNo: String) {
        val passport = passport()
        if (passport.isEmpty()) throw ApiException("当前账号缺少绑定手机号")
        saving = true
        try {
            users.changePassport(passport, newPhone, certName, certNo)
            refreshProfile()
        } finally {
            saving = false
        }
    }
}
