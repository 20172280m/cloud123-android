package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.data.guangya.GuangyaMultiTransferJob
import com.cloud123.app.data.guangya.GuangyaMultiTransferState
import com.cloud123.app.data.guangya.GuangyaTransferTarget
import com.cloud123.app.data.guangya.GuangyaUploadTokenBackend
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 光鸭云盘「多号秒传」配置与任务记录页：
 * - 自动拉取当前 VIP 账号开发者凭证（也支持手动输入），双通道验证所有权防止串号；
 * - 管理接收小号写入授权 TOKEN（添加、编辑、删除）；
 * - 折叠式高级选项：按需开启「预审期间临时改名并自动恢复」（默认关闭）；
 * - 实时查看直传、20 项分批预审及文件名恢复任务记录。
 */
@Composable
fun GuangyaMultiTransferScreen(
    onClose: () -> Unit,
    initialTab: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val authState by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val loggedIn = authState is AuthState.LoggedIn
    val store = AppGraph.guangyaMultiTransferStore
    val transferState by store.state.collectAsStateWithLifecycle()

    var currentAccountId by remember { mutableStateOf("") }
    var currentAccountName by remember { mutableStateOf("") }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var clientIdInput by remember(transferState.clientId) { mutableStateOf(transferState.clientId) }
    var clientSecretInput by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(transferState.obfuscatePreAuditNames || transferState.pendingRestoreCount > 0) }

    var fetchingCreds by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var restoringNames by remember { mutableStateOf(false) }
    var retryingJobId by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf("") }

    var editingTarget by remember { mutableStateOf<GuangyaTransferTarget?>(null) }
    var targetSheetOpen by remember { mutableStateOf(false) }
    var targetNameInput by remember { mutableStateOf("") }
    var targetTokenInput by remember { mutableStateOf("") }
    var targetFormError by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<GuangyaTransferTarget?>(null) }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2200)
            toast = ""
        }
    }

    LaunchedEffect(loggedIn) {
        if (!loggedIn) {
            currentAccountId = ""
            currentAccountName = ""
            return@LaunchedEffect
        }
        runCatching { AppGraph.guangyaUsers.profile() }
            .onSuccess { profile ->
                currentAccountId = profile.rawUid.ifBlank { profile.stableUid }
                currentAccountName = profile.nickname
            }
        AppGraph.guangyaMultiTransfer.resumePendingJobs()
    }

    BackHandler(enabled = !targetSheetOpen && deleteTarget == null) { onClose() }

    fun saveCredsLocal(): Boolean {
        return runCatching {
            store.saveCredentials(clientIdInput, clientSecretInput.takeIf { it.isNotBlank() })
        }.onSuccess { saved ->
            clientIdInput = saved.clientId
            clientSecretInput = ""
        }.onFailure { err ->
            toast = err.userMessage("保存凭证失败")
        }.isSuccess
    }

    GuangyaMultiTransferContent(
        state = transferState,
        loggedIn = loggedIn,
        currentAccountId = currentAccountId,
        currentAccountName = currentAccountName,
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        clientIdInput = clientIdInput,
        onClientIdChange = { clientIdInput = it },
        clientSecretInput = clientSecretInput,
        onClientSecretChange = { clientSecretInput = it },
        showSecret = showSecret,
        onToggleShowSecret = { showSecret = !showSecret },
        advancedExpanded = advancedExpanded,
        onToggleAdvanced = { advancedExpanded = !advancedExpanded },
        fetchingCreds = fetchingCreds,
        verifying = verifying,
        restoringNames = restoringNames,
        retryingJobId = retryingJobId,
        toast = toast,
        onBack = onClose,
        onToggleEnabled = { enabled ->
            runCatching { store.setEnabled(enabled, currentAccountId) }
                .onSuccess { toast = if (enabled) "已开启多号秒传" else "已关闭多号秒传" }
                .onFailure { err -> toast = err.userMessage("切换失败") }
        },
        onAutoFillCreds = {
            if (fetchingCreds || !loggedIn) {
                if (!loggedIn) toast = "请先登录光鸭云盘"
                return@GuangyaMultiTransferContent
            }
            fetchingCreds = true
            scope.launch {
                runCatching { AppGraph.guangyaMultiTransfer.autoFillDeveloperCreds() }
                    .onSuccess { creds ->
                        clientIdInput = creds.clientId
                        clientSecretInput = ""
                        toast = "已拉取当前 VIP 开发者凭证，请点击「验证当前账号」"
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        toast = err.userMessage("获取开发者凭证失败")
                    }
                fetchingCreds = false
            }
        },
        onSaveCreds = {
            if (saveCredsLocal()) {
                toast = "开发者凭证已保存，请验证当前账号"
            }
        },
        onVerifyAccount = {
            if (verifying || !loggedIn) {
                if (!loggedIn) toast = "请先登录光鸭云盘"
                return@GuangyaMultiTransferContent
            }
            val dirty = clientIdInput.trim() != transferState.clientId || clientSecretInput.isNotBlank()
            if (dirty && !saveCredsLocal()) return@GuangyaMultiTransferContent
            verifying = true
            scope.launch {
                runCatching { AppGraph.guangyaMultiTransfer.verifyCurrentAccount() }
                    .onSuccess { uid ->
                        currentAccountId = uid
                        toast = "当前账号验证通过，已开启多号秒传"
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        toast = err.userMessage("验证当前账号失败")
                    }
                verifying = false
            }
        },
        onOpenAddTarget = {
            editingTarget = null
            targetNameInput = ""
            targetTokenInput = ""
            targetFormError = ""
            targetSheetOpen = true
        },
        onOpenEditTarget = { target ->
            editingTarget = target
            targetNameInput = target.name
            targetTokenInput = ""
            targetFormError = ""
            targetSheetOpen = true
        },
        onRequestDeleteTarget = { deleteTarget = it },
        onToggleObfuscate = { enabled ->
            store.setObfuscatePreAuditNames(enabled)
            toast = if (enabled) "已开启预审临时改名并自动恢复" else "已关闭预审临时改名"
        },
        onRestorePendingNames = {
            if (restoringNames) return@GuangyaMultiTransferContent
            restoringNames = true
            scope.launch {
                runCatching { AppGraph.guangyaMultiTransfer.restoreAllPendingNamesNow() }
                    .onSuccess { (restored, failed) ->
                        toast = when {
                            failed > 0 -> "已恢复 $restored 个，仍有 $failed 个恢复失败"
                            restored > 0 -> "已恢复全部 $restored 个源文件名"
                            else -> "没有需要恢复的源文件名"
                        }
                    }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        toast = err.userMessage("恢复源文件名失败")
                    }
                restoringNames = false
            }
        },
        onRetryJob = { job ->
            if (retryingJobId.isNotEmpty()) return@GuangyaMultiTransferContent
            retryingJobId = job.id
            scope.launch {
                runCatching { AppGraph.guangyaMultiTransfer.retryJob(job.id) }
                    .onSuccess { toast = "已重新提交秒传任务" }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        toast = err.userMessage("重试失败")
                    }
                retryingJobId = ""
            }
        },
        onDeleteJob = { job ->
            store.deleteJob(job.id)
            toast = "已删除任务记录"
        },
        onClearFinishedJobs = {
            store.clearFinishedJobs()
            toast = "已清理已结束记录"
        },
    )

    if (targetSheetOpen) {
        val isEditing = editingTarget != null
        AppSheet(onDismiss = { targetSheetOpen = false }) {
            Text(
                text = if (isEditing) "编辑接收小号" else "添加接收小号",
                fontSize = FontSize.title,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "请先在小号的「光鸭云盘设置 → TOKEN管理」新建写入授权 TOKEN，再粘贴到这里。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(Space.md))
            TextField(
                value = targetNameInput,
                onValueChange = { targetNameInput = it; targetFormError = "" },
                label = "小号名称，例如 备用号 1",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.sm))
            TextField(
                value = targetTokenInput,
                onValueChange = { targetTokenInput = it; targetFormError = "" },
                label = if (isEditing) "接收 TOKEN（留空表示不修改）" else "粘贴小号接收 TOKEN",
                useLabelAsPlaceholder = true,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (targetFormError.isNotEmpty()) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    text = targetFormError,
                    fontSize = FontSize.caption,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(Space.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = { targetSheetOpen = false },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        runCatching {
                            store.upsertTarget(
                                existingId = editingTarget?.id,
                                name = targetNameInput,
                                tokenId = targetTokenInput.takeIf { it.isNotBlank() },
                            )
                        }.onSuccess {
                            targetSheetOpen = false
                            toast = if (isEditing) "已更新小号配置" else "已添加接收小号"
                        }.onFailure { err ->
                            targetFormError = err.userMessage("保存失败")
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("保存", color = MiuixTheme.colorScheme.onPrimary)
                }
            }
        }
    }

    deleteTarget?.let { target ->
        OverlayDialog(
            show = true,
            title = "删除接收小号",
            summary = "确定删除「${target.name}」（${target.maskedToken}）吗？不影响小号端已生成的 TOKEN。",
            onDismissRequest = { deleteTarget = null },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = { deleteTarget = null },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        store.deleteTarget(target.id)
                        deleteTarget = null
                        toast = "已删除接收小号"
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.errorContainer),
                ) {
                    Text("确认删除", color = MiuixTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
internal fun GuangyaMultiTransferContent(
    state: GuangyaMultiTransferState,
    loggedIn: Boolean,
    currentAccountId: String,
    currentAccountName: String,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    clientIdInput: String,
    onClientIdChange: (String) -> Unit,
    clientSecretInput: String,
    onClientSecretChange: (String) -> Unit,
    showSecret: Boolean,
    onToggleShowSecret: () -> Unit,
    advancedExpanded: Boolean,
    onToggleAdvanced: () -> Unit,
    fetchingCreds: Boolean,
    verifying: Boolean,
    restoringNames: Boolean,
    retryingJobId: String,
    toast: String,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onAutoFillCreds: () -> Unit,
    onSaveCreds: () -> Unit,
    onVerifyAccount: () -> Unit,
    onOpenAddTarget: () -> Unit,
    onOpenEditTarget: (GuangyaTransferTarget) -> Unit,
    onRequestDeleteTarget: (GuangyaTransferTarget) -> Unit,
    onToggleObfuscate: (Boolean) -> Unit,
    onRestorePendingNames: () -> Unit,
    onRetryJob: (GuangyaMultiTransferJob) -> Unit,
    onDeleteJob: (GuangyaMultiTransferJob) -> Unit,
    onClearFinishedJobs: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val verified = state.isVerifiedFor(currentAccountId)
    val enabled = state.isEnabledFor(currentAccountId)
    val switchColors = SwitchDefaults.switchColors(
        checkedThumbColor = colors.onPrimary,
        checkedTrackColor = colors.primary,
        uncheckedThumbColor = colors.surface,
        uncheckedTrackColor = colors.secondaryContainer,
    )

    Box(Modifier.fillMaxSize().background(colors.background)) {
        PageScaffold(
            title = "多号秒传",
            onBack = onBack,
            actions = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    modifier = Modifier.padding(end = Space.xs),
                ) {
                    if (verified) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(colors.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "已验证",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.primary,
                            )
                        }
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = onToggleEnabled,
                        enabled = loggedIn && verified,
                        colors = switchColors,
                    )
                }
            },
        ) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(Space.xs))
                TabRowWithContour(
                    tabs = listOf("配置 (${state.targets.size})", "任务记录 (${state.jobs.size})"),
                    selectedTabIndex = selectedTab,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = Space.md),
                    maxWidth = 300.dp,
                    onTabSelected = onSelectTab,
                )
                Spacer(Modifier.height(Space.sm))

                if (selectedTab == 0) {
                    ConfigTabList(
                        state = state,
                        loggedIn = loggedIn,
                        verified = verified,
                        currentAccountId = currentAccountId,
                        currentAccountName = currentAccountName,
                        isDark = isDark,
                        clientIdInput = clientIdInput,
                        onClientIdChange = onClientIdChange,
                        clientSecretInput = clientSecretInput,
                        onClientSecretChange = onClientSecretChange,
                        showSecret = showSecret,
                        onToggleShowSecret = onToggleShowSecret,
                        advancedExpanded = advancedExpanded,
                        onToggleAdvanced = onToggleAdvanced,
                        fetchingCreds = fetchingCreds,
                        verifying = verifying,
                        restoringNames = restoringNames,
                        switchColors = switchColors,
                        onAutoFillCreds = onAutoFillCreds,
                        onSaveCreds = onSaveCreds,
                        onVerifyAccount = onVerifyAccount,
                        onOpenAddTarget = onOpenAddTarget,
                        onOpenEditTarget = onOpenEditTarget,
                        onRequestDeleteTarget = onRequestDeleteTarget,
                        onToggleObfuscate = onToggleObfuscate,
                        onRestorePendingNames = onRestorePendingNames,
                    )
                } else {
                    JobsTabList(
                        jobs = state.jobs,
                        retryingJobId = retryingJobId,
                        onRetryJob = onRetryJob,
                        onDeleteJob = onDeleteJob,
                        onClearFinishedJobs = onClearFinishedJobs,
                    )
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(
                toast,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp),
            )
        }
    }
}

@Composable
private fun ConfigTabList(
    state: GuangyaMultiTransferState,
    loggedIn: Boolean,
    verified: Boolean,
    currentAccountId: String,
    currentAccountName: String,
    isDark: Boolean,
    clientIdInput: String,
    onClientIdChange: (String) -> Unit,
    clientSecretInput: String,
    onClientSecretChange: (String) -> Unit,
    showSecret: Boolean,
    onToggleShowSecret: () -> Unit,
    advancedExpanded: Boolean,
    onToggleAdvanced: () -> Unit,
    fetchingCreds: Boolean,
    verifying: Boolean,
    restoringNames: Boolean,
    switchColors: top.yukonga.miuix.kmp.basic.SwitchColors,
    onAutoFillCreds: () -> Unit,
    onSaveCreds: () -> Unit,
    onVerifyAccount: () -> Unit,
    onOpenAddTarget: () -> Unit,
    onOpenEditTarget: (GuangyaTransferTarget) -> Unit,
    onRequestDeleteTarget: (GuangyaTransferTarget) -> Unit,
    onToggleObfuscate: (Boolean) -> Unit,
    onRestorePendingNames: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val bannerBg = when {
        verified -> colors.primary.copy(alpha = if (isDark) 0.16f else 0.10f)
        isDark -> Color(0xFF1F2B3D)
        else -> Color(0xFFEEF5FF)
    }
    val bannerAccent = if (verified) colors.primary else if (isDark) Color(0xFF7CB4FF) else Color(0xFF2162C6)

    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = Space.md,
            end = Space.md,
            top = Space.xxs,
            bottom = 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        // 状态与防串号提示条
        item(key = "_status") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(bannerBg)
                    .padding(horizontal = Space.md, vertical = Space.sm + 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (verified) MiuixSymbols.ok else MiuixSymbols.info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = bannerAccent,
                    )
                    Text(
                        text = if (verified) "当前账号已验证" else "client_id 须属于当前登录账号",
                        fontSize = FontSize.sub,
                        fontWeight = FontWeight.SemiBold,
                        color = bannerAccent,
                    )
                }
                Text(
                    text = if (verified) {
                        val acct = currentAccountName.ifBlank { currentAccountId }
                        val time = GuangyaUploadTokenBackend.formatCreatedAt(state.verifiedAtSec)
                        "已绑定账号 $acct · 验证于 $time。切换账号后需重新验证。"
                    } else if (!loggedIn) {
                        "请先登录光鸭云盘大号（VIP），再配置开发者凭证并验证所有权。"
                    } else {
                        "验证时将用当前登录态与开发者签名分别读取同一文件，确认归属后方可在文件页秒传到小号。"
                    },
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                    lineHeight = 18.sp,
                )
            }
        }

        // 仅在存在待恢复文件名时显示提醒条
        if (state.pendingRestoreCount > 0) {
            item(key = "_restore_alert") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(colors.errorContainer.copy(alpha = 0.7f))
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "有 ${state.pendingRestoreCount} 个预审临时改名文件待恢复",
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.error,
                        )
                        Text(
                            text = "原文件名已保存在本机，可立即重试还原。",
                            fontSize = FontSize.caption,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    TextButton(
                        text = if (restoringNames) "恢复中…" else "立即恢复",
                        onClick = onRestorePendingNames,
                        enabled = !restoringNames,
                        colors = ButtonDefaults.textButtonColors(
                            color = colors.error,
                            textColor = colors.onError,
                        ),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        minWidth = 0.dp,
                    )
                }
            }
        }

        // 开发者凭证区
        item(key = "_creds") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallTitle(
                        text = "开发者凭证",
                        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(colors.primary.copy(alpha = 0.12f))
                            .clickable(enabled = loggedIn && !fetchingCreds && !verifying, onClick = onAutoFillCreds)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (fetchingCreds) {
                            CircularProgressIndicator(
                                size = 12.dp,
                                strokeWidth = 1.6.dp,
                                colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            )
                        }
                        Text(
                            text = if (fetchingCreds) "获取中…" else "一键获取 VIP 凭证",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    cornerRadius = Radius.md,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(Space.md),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        TextField(
                            value = clientIdInput,
                            onValueChange = onClientIdChange,
                            label = "开发者 client_id",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = clientSecretInput,
                            onValueChange = onClientSecretChange,
                            label = if (state.clientSecret.isNotBlank()) {
                                "client_secret（已保存，留空不变）"
                            } else {
                                "开发者 client_secret"
                            },
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Box(
                                    modifier = Modifier
                                        .clickable(onClick = onToggleShowSecret)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (showSecret) MiuixSymbols.hide else MiuixSymbols.show,
                                        contentDescription = if (showSecret) "隐藏" else "显示",
                                        modifier = Modifier.size(18.dp),
                                        tint = colors.onSurfaceVariantSummary,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            TextButton(
                                text = "保存凭证",
                                onClick = onSaveCreds,
                                enabled = !verifying && !fetchingCreds,
                                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                                colors = ButtonDefaults.textButtonColors(
                                    color = colors.secondaryContainer,
                                    textColor = colors.onSurface,
                                ),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                minWidth = 0.dp,
                            )
                            Button(
                                onClick = onVerifyAccount,
                                enabled = loggedIn && !verifying && !fetchingCreds &&
                                    (clientIdInput.isNotBlank() || state.configured),
                                modifier = Modifier.weight(1.3f).height(Control.buttonHeight),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (verifying) "验证中…" else "验证当前账号",
                                    fontSize = FontSize.body,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 接收小号 TOKEN 列表
        item(key = "_targets") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallTitle(
                        text = "接收小号 TOKEN",
                        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .background(colors.primary.copy(alpha = 0.12f))
                            .clickable(onClick = onOpenAddTarget)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.add,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = colors.primary,
                        )
                        Text(
                            text = "添加小号",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    cornerRadius = Radius.md,
                ) {
                    if (state.targets.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "暂未添加接收小号",
                                fontSize = FontSize.sub,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "在小号的「光鸭云盘设置 → TOKEN管理」新建写入授权 TOKEN 后添加",
                                fontSize = FontSize.caption,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            state.targets.forEachIndexed { index, target ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = Space.md),
                                        thickness = Control.hairline,
                                        color = colors.dividerLine,
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Space.md, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = target.name,
                                            fontSize = FontSize.body,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${target.maskedToken} · 更新于 ${GuangyaUploadTokenBackend.formatCreatedAt(target.updatedAtSec)}",
                                            fontSize = FontSize.caption,
                                            fontFamily = FontFamily.Monospace,
                                            color = colors.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onOpenEditTarget(target) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = MiuixSymbols.edit,
                                            contentDescription = "编辑小号",
                                            modifier = Modifier.size(17.dp),
                                            tint = colors.onSurfaceVariantSummary,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onRequestDeleteTarget(target) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = MiuixSymbols.delete,
                                            contentDescription = "删除小号",
                                            modifier = Modifier.size(17.dp),
                                            tint = colors.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 高级选项（默认折叠，减少首屏干扰）
        item(key = "_advanced") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                cornerRadius = Radius.md,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleAdvanced)
                            .padding(horizontal = Space.md, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "高级选项",
                                fontSize = FontSize.body,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                            )
                            Text(
                                text = if (state.obfuscatePreAuditNames) "预审临时改名：已开启" else "预审临时改名：已关闭（默认）",
                                fontSize = FontSize.caption,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                        Icon(
                            imageVector = MiuixSymbols.chevronDown,
                            contentDescription = if (advancedExpanded) "收起" else "展开",
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (advancedExpanded) 180f else 0f),
                            tint = colors.onSurfaceVariantSummary,
                        )
                    }
                    AnimatedVisibility(visible = advancedExpanded) {
                        Column(Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = Space.md),
                                thickness = Control.hairline,
                                color = colors.dividerLine,
                            )
                            SwitchPreference(
                                title = "预审期间临时改名并自动恢复",
                                summary = "仅在触发预审时将源文件名临时改为无特征名，任务结束、失败或重开应用后自动恢复原名",
                                checked = state.obfuscatePreAuditNames,
                                onCheckedChange = onToggleObfuscate,
                                titleColor = BasicComponentDefaults.titleColor(colors.onSurface),
                                switchColors = switchColors,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JobsTabList(
    jobs: List<GuangyaMultiTransferJob>,
    retryingJobId: String,
    onRetryJob: (GuangyaMultiTransferJob) -> Unit,
    onDeleteJob: (GuangyaMultiTransferJob) -> Unit,
    onClearFinishedJobs: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    if (jobs.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = Space.lg, vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(
                text = "暂无秒传记录",
                fontSize = FontSize.headline,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Text(
                text = "在光鸭文件页点击文件菜单或批量更多中的「秒传到小号」即可发起",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
            )
        }
        return
    }

    val hasFinished = jobs.any { !it.isActive }
    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = Space.md,
            end = Space.md,
            top = Space.xxs,
            bottom = 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        if (hasFinished) {
            item(key = "_clear_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Text(
                        text = "清空已结束记录",
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.sm))
                            .clickable(onClick = onClearFinishedJobs)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        items(jobs, key = { it.id }) { job ->
            MultiTransferJobCard(
                job = job,
                retrying = retryingJobId == job.id,
                onRetry = { onRetryJob(job) },
                onDelete = { onDeleteJob(job) },
            )
        }
    }
}

@Composable
private fun MultiTransferJobCard(
    job: GuangyaMultiTransferJob,
    retrying: Boolean,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val (badgeBg, badgeFg) = when {
        job.isActive -> colors.primary.copy(alpha = 0.14f) to colors.primary
        job.status == GuangyaMultiTransferJob.STATUS_SUCCESS -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.error.copy(alpha = 0.14f) to colors.error
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        cornerRadius = Radius.md,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Text(
                    text = job.title,
                    fontSize = FontSize.body,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.xs))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = job.stageLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = badgeFg,
                    )
                }
            }

            Text(
                text = "发往 ${job.targetName} · ${GuangyaUploadTokenBackend.formatCreatedAt(job.createdAtSec)}",
                fontSize = FontSize.caption,
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (job.isActive) {
                LinearProgressIndicator(
                    progress = { (job.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                )
                if (job.currentPath.isNotBlank()) {
                    Text(
                        text = job.currentPath,
                        fontSize = 11.5.sp,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val stats = buildList {
                if (job.totalCount > 0) add("共 ${job.totalCount} 项")
                if (job.passedCount > 0) add("预审通过 ${job.passedCount}")
                if (job.rejectedCount > 0) add("未通过 ${job.rejectedCount}")
                if (job.successCount > 0) add("成功 ${job.successCount}")
                if (job.skippedCount > 0) add("跳过 ${job.skippedCount}")
            }.joinToString(" · ")
            if (stats.isNotEmpty()) {
                Text(
                    text = stats,
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                )
            }

            if (job.message.isNotBlank()) {
                Text(
                    text = job.message,
                    fontSize = FontSize.caption,
                    color = if (job.status == GuangyaMultiTransferJob.STATUS_FAILED) colors.error else colors.onSurface,
                    lineHeight = 18.sp,
                )
            }

            if (!job.isActive) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (job.status == GuangyaMultiTransferJob.STATUS_FAILED) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(colors.primary.copy(alpha = 0.12f))
                                .clickable(enabled = !retrying, onClick = onRetry)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = if (retrying) "重试中…" else "重试",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.primary,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.pill))
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "删除",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
    }
}
