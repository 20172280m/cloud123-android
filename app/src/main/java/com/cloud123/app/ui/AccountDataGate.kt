package com.cloud123.app.ui

import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.AccountVerificationCache
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.auth.AuthState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.ui.components.TopBarProviderSwitcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 首次/换号必须在线核验；同一有效会话可恢复已核验分区，再后台校验身份。 */
@Composable
internal fun AccountDataGate(
    provider: com.cloud123.app.core.CloudProvider,
    token: String,
    content: @Composable () -> Unit,
) {
    val session = (AppGraph.auth.state.value as? AuthState.LoggedIn)?.session
    key(provider, token, session) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var ready by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var uid by remember { mutableStateOf<String?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(true) }
        var verifiedUid by remember { mutableStateOf<String?>(null) }
        var showConfirmation by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.CLOUD123, AppGraph.cloud123Auth.state)
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.GUANGYA, AppGraph.guangyaAuth.state)
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.PAN115, AppGraph.pan115Auth.state)
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.BAIDU, AppGraph.baiduAuth.state)
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.PIKPAK, AppGraph.pikpakAuth.state)
            AccountVerificationCache.observe(context, com.cloud123.app.core.CloudProvider.QUARK, AppGraph.quarkAuth.state)
        }
        LaunchedEffect(busy, ready) {
            showConfirmation = false
            if (busy && !ready) {
                delay(250)
                showConfirmation = true
            }
        }

        fun checkSession() {
            if (AppGraph.provider.current != provider) throw CancellationException("当前网盘已切换")
            AppGraph.auth.ensureCurrent(token)
            if (session == null || session.token != token ||
                (AppGraph.auth.state.value as? AuthState.LoggedIn)?.session != session
            ) throw CancellationException("账号会话已变化")
            if (!session.isValid()) throw AuthExpiredException()
        }

        suspend fun rememberVerification(id: String) {
            checkSession()
            withContext(Dispatchers.IO) {
                try {
                    if (session != null) AccountStorage.rememberVerifiedSession(context, provider, session, id, ::checkSession)
                } catch (cancel: CancellationException) { throw cancel }
                catch (expired: AuthExpiredException) { throw expired }
                catch (_: Exception) { /* Cache failures never block an online-verified account. */ }
            }
            checkSession()
        }

        suspend fun expireVerification() {
            ready = false
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                try { if (session != null) AccountStorage.invalidateVerifiedSession(context, provider, session) }
                catch (_: Exception) { /* The cache cannot match a future session regardless. */ }
                AppGraph.auth.invalidate(token)
            }
        }

        suspend fun activate(id: String, importLegacy: Boolean) {
            busy = true; error = ""
            try {
                checkSession()
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                    AccountStorage.activate(context, provider, id, importLegacy, ::checkSession)
                }
                checkSession()
                LocalLibraryStore.init(context)
                rememberVerification(id)
                verifiedUid = id
                uid = null; ready = true
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: AuthExpiredException) { expireVerification() }
            catch (failure: Exception) { error = failure.message ?: "本地库初始化失败" }
            finally { busy = false }
        }
        LaunchedEffect(attempt) {
            if (!ready) busy = true
            error = ""
            try {
                checkSession()
                if (!ready && session != null) {
                    try {
                        val cachedUid = withContext(Dispatchers.IO) { AccountStorage.cachedVerifiedUid(context, provider, session) }
                        if (cachedUid != null) {
                            val activated = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                                AccountStorage.activateCached(context, provider, session, cachedUid, ::checkSession)
                            }
                            checkSession()
                            if (activated) {
                                LocalLibraryStore.init(context)
                                checkSession()
                                verifiedUid = cachedUid
                                uid = null
                                ready = true
                                busy = false
                            }
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (expired: AuthExpiredException) { throw expired }
                    catch (_: Exception) {
                        // Missing/corrupt/unreadable caches simply use online verification.
                    }
                }

                checkSession()
                val profile = AppGraph.users.profile()
                checkSession()
                val stableUid = profile.stableUid
                require(stableUid.isNotBlank() && (provider != com.cloud123.app.core.CloudProvider.CLOUD123 || profile.uid > 0)) {
                    "服务端未返回有效UID，未打开本地库"
                }

                if (ready && verifiedUid == stableUid) {
                    // Same account: keep the already-rendered UI and refresh the verification.
                    rememberVerification(stableUid)
                    return@LaunchedEffect
                }

                // Never switch live repositories from one account to another on a surprising
                // UID mismatch. Hide the cached UI, revoke the session, then let AppRoot stop work.
                if (ready) {
                    expireVerification()
                    return@LaunchedEffect
                }
                val needsDecision = withContext(Dispatchers.IO) { AccountStorage.needsLegacyDecision(context, provider, stableUid) }
                if (needsDecision) { uid = stableUid; busy = false }
                else activate(stableUid, false)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: AuthExpiredException) { expireVerification() }
            catch (failure: Exception) {
                // A transient profile/network failure must not block a previously verified
                // same-session local library. Auth expiry changes AuthState and removes this gate.
                if (!ready) error = failure.message ?: "账号身份读取失败"
                busy = false
            }
            finally { busy = false }
        }
        // 账号确认/加载画面吞返回（旧数据归属弹窗自带处理，优先级更高）；
        // 失败时页面上有重试/退出登录按钮可用。
        androidx.activity.compose.BackHandler(enabled = !ready) { }
        Crossfade(
            targetState = ready,
            animationSpec = tween(220),
            label = "accountGateReady",
        ) { isReady ->
            if (isReady) {
                val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
                DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    Box(Modifier.fillMaxSize()) {
                        content()
                        val libraryError = LocalLibraryStore.storageError
                        AnimatedVisibility(
                            visible = libraryError.isNotBlank(),
                            enter = fadeIn(tween(180)) + expandVertically(),
                            exit = fadeOut(tween(150)) + shrinkVertically(),
                            modifier = Modifier.align(Alignment.TopCenter),
                        ) {
                            Surface(Modifier.statusBarsPadding().fillMaxWidth(), color = MiuixTheme.colorScheme.error.copy(alpha = 0.12f)) {
                                Text(libraryError, Modifier.padding(12.dp), color = MiuixTheme.colorScheme.error)
                            }
                        }
                    }
                }
            } else Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 20.dp, top = 12.dp)) {
                    TopBarProviderSwitcher()
                }
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (busy) {
                        CircularProgressIndicator()
                        AnimatedVisibility(
                            visible = showConfirmation,
                            enter = fadeIn(tween(180)) + expandVertically(),
                            exit = fadeOut(tween(140)) + shrinkVertically(),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.height(16.dp))
                                Text("正在确认账号与本地库…")
                            }
                        }
                    }
                    if (error.isNotBlank()) {
                        Text(error)
                        TextButton(
                            text = "重试",
                            onClick = { attempt++ },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    if (!busy) TextButton(
                        text = "退出登录",
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    val failures = AppGraph.logout(accountVerified = false)
                                    if (failures.isNotEmpty()) android.widget.Toast.makeText(context, failures.joinToString("；"), android.widget.Toast.LENGTH_LONG).show()
                                }
                                catch (cancel: CancellationException) { throw cancel }
                                catch (failure: Exception) { error = failure.message ?: "退出失败" }
                                finally { busy = false }
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }
        val legacyUid = uid
        val showLegacyDialog = legacyUid != null && !ready
        var cachedLegacyUid by remember { mutableStateOf("") }
        if (legacyUid != null) cachedLegacyUid = legacyUid
        OverlayDialog(show = showLegacyDialog, title = "确认旧本机数据归属", onDismissRequest = {}) {
            val displayUid = legacyUid ?: cachedLegacyUid
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("发现尚未标明账号的旧收藏、备注、媒体库和整理记录。当前账号 UID：$displayUid。只有确认这些数据属于此账号时才关联；也可使用空库。两种选择都保留旧文件，可关联旧系统下载记录，但不迁移上传会话或临时下载链接。旧库跨存储复制不是断电级原子操作。${if (error.isBlank()) "" else "\n$error"}")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(),
                            text = "使用独立空库",
                            enabled = !busy,
                            onClick = { if (legacyUid != null) scope.launch { activate(legacyUid, false) } },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(),
                            text = "确认属于此账号",
                            enabled = !busy,
                            onClick = { if (legacyUid != null) scope.launch { activate(legacyUid, true) } },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
}
