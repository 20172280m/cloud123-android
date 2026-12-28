package com.cloud123.app.auth

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProviderStore
import com.cloud123.app.core.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** 统一认证门面，供 UI 门禁、数据仓库及会话看门狗无感消费当前激活网盘的认证态。 */
interface AuthGateway {
    val state: StateFlow<AuthState>
    fun takeStorageWarning(): String?
    suspend fun restore()
    fun currentTokenOrNull(): String?
    fun requireToken(): String
    fun loginUuid(): String
    fun ensureCurrent(expectedToken: String)
    suspend fun invalidate(expectedToken: String)
    suspend fun watchExpiry(expected: Session)
    suspend fun logout()
}

/** 根据 CloudProviderStore 动态代理到 123云盘 / 光鸭云盘 / 115网盘 / 百度网盘 / PikPak / 夸克网盘 认证仓库。 */
class MultiProviderAuthGateway(
    private val providerStore: CloudProviderStore,
    private val cloud123: AuthRepository,
    private val guangya: GuangyaAuthRepository,
    private val pan115: Pan115AuthRepository,
    private val baidu: BaiduAuthRepository,
    private val pikpak: PikPakAuthRepository,
    private val quark: QuarkAuthRepository,
) : AuthGateway {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val state: StateFlow<AuthState> = combine(
        providerStore.state,
        combine(
            combine(cloud123.state, guangya.state, pan115.state, baidu.state, pikpak.state) { s123, sGuangya, s115, sBaidu, sPikPak ->
                arrayOf(s123, sGuangya, s115, sBaidu, sPikPak)
            },
            quark.state,
        ) { firstFive, sQuark ->
            firstFive + sQuark
        },
    ) { provider, states ->
        states[provider.ordinal]
    }.stateIn(scope, SharingStarted.Eagerly, AuthState.Loading)

    private fun active(): AuthGateway = when (providerStore.current) {
        CloudProvider.CLOUD123 -> cloud123
        CloudProvider.GUANGYA -> guangya
        CloudProvider.PAN115 -> pan115
        CloudProvider.BAIDU -> baidu
        CloudProvider.PIKPAK -> pikpak
        CloudProvider.QUARK -> quark
    }

    override fun takeStorageWarning(): String? = active().takeStorageWarning()

    override suspend fun restore() {
        cloud123.restore()
        guangya.restore()
        pan115.restore()
        baidu.restore()
        pikpak.restore()
        quark.restore()
    }

    override fun currentTokenOrNull(): String? = active().currentTokenOrNull()

    override fun requireToken(): String = active().requireToken()

    override fun loginUuid(): String = active().loginUuid()

    override fun ensureCurrent(expectedToken: String) = active().ensureCurrent(expectedToken)

    override suspend fun invalidate(expectedToken: String) = active().invalidate(expectedToken)

    override suspend fun watchExpiry(expected: Session) = active().watchExpiry(expected)

    override suspend fun logout() = active().logout()
}
