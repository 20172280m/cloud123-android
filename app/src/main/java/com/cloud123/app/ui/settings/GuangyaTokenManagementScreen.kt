package com.cloud123.app.ui.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.data.guangya.GuangyaDeveloperCreds
import com.cloud123.app.data.guangya.GuangyaUploadToken
import com.cloud123.app.data.guangya.GuangyaUploadTokenBackend
import com.cloud123.app.ui.components.PageIconButton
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
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 光鸭云盘「TOKEN管理」页（对齐官网开发者写入授权 TOKEN 功能）：
 * - 查看账号下全部写入授权 TOKEN（含授权目录与创建时间）、一键复制；
 * - 新建 TOKEN（含官方安全提醒确认）；
 * - 右上角切换管理模式删除 TOKEN；
 * - 提示卡片提供「成为开发者」入口查询或生成 OpenAPI 凭证（VIP）。
 */
@Composable
fun GuangyaTokenManagementScreen(
    onClose: () -> Unit,
    onOpenMultiTransfer: (() -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val authState by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val loggedIn = authState is AuthState.LoggedIn

    var tokens by remember { mutableStateOf<List<GuangyaUploadToken>>(emptyList()) }
    var loading by remember { mutableStateOf(loggedIn) }
    var error by remember { mutableStateOf("") }
    var reloadSeq by remember { mutableIntStateOf(0) }
    var managing by remember { mutableStateOf(false) }
    var createSheetOpen by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<GuangyaUploadToken?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var credsLoading by remember { mutableStateOf(false) }
    var credsSheet by remember { mutableStateOf<GuangyaDeveloperCreds?>(null) }
    var toast by remember { mutableStateOf("") }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2000)
            toast = ""
        }
    }

    LaunchedEffect(loggedIn, reloadSeq) {
        if (!loggedIn) {
            tokens = emptyList()
            loading = false
            error = ""
            return@LaunchedEffect
        }
        loading = true
        error = ""
        runCatching { AppGraph.guangyaUploadTokens.listTokens() }
            .onSuccess { list ->
                tokens = list
                loading = false
            }
            .onFailure { err ->
                if (err is CancellationException) throw err
                error = err.userMessage("TOKEN 加载失败，请稍后重试")
                loading = false
            }
    }

    BackHandler(enabled = !createSheetOpen && deleteTarget == null && credsSheet == null) {
        if (managing) managing = false else onClose()
    }

    fun copyValue(text: String, msg: String) {
        if (text.isBlank()) return
        clipboard.setText(AnnotatedString(text))
        toast = msg
    }

    fun openDeveloperCreds() {
        if (!loggedIn || credsLoading) {
            if (!loggedIn) toast = "请先登录光鸭云盘"
            return
        }
        credsLoading = true
        scope.launch {
            runCatching {
                val profile = AppGraph.guangyaUsers.profile()
                if (!profile.isVip) {
                    error("VIP_REQUIRED")
                }
                val uid = profile.rawUid.ifBlank { profile.stableUid }
                AppGraph.guangyaUploadTokens.getOrCreateDeveloperCreds(uid)
            }.onSuccess { creds ->
                credsSheet = creds
            }.onFailure { err ->
                if (err is CancellationException) throw err
                toast = if (err.message == "VIP_REQUIRED") {
                    "云盘开放能力为会员功能，请开通云盘会员"
                } else {
                    err.userMessage("获取开发者凭证失败")
                }
            }
            credsLoading = false
        }
    }

    GuangyaTokenManagementContent(
        tokens = tokens,
        loggedIn = loggedIn,
        loading = loading,
        error = error,
        managing = managing,
        credsLoading = credsLoading,
        toast = toast,
        onBack = { if (managing) managing = false else onClose() },
        onToggleManage = { managing = !managing },
        onRetry = { reloadSeq += 1 },
        onCopyToken = { copyValue(it, "TOKEN 已复制到剪贴板") },
        onRequestDelete = { deleteTarget = it },
        onOpenCreate = {
            if (!loggedIn) toast = "请先登录光鸭云盘" else createSheetOpen = true
        },
        onOpenDeveloperCreds = ::openDeveloperCreds,
        onOpenMultiTransfer = onOpenMultiTransfer,
    )

    if (createSheetOpen) {
        AppSheet(onDismiss = { if (!creating) createSheetOpen = false }) {
            Text(
                text = "新建TOKEN",
                fontSize = FontSize.title,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.sm))
            Text(
                text = "安全提醒：",
                fontSize = FontSize.sub,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "1. TOKEN 相当于你账号的「文件写入钥匙」。将 TOKEN 提供给他人或第三方应用后，对方即可向你的云盘指定目录写入数据。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "2. TOKEN 一旦泄露，他人可能往你的云盘写入未知文件。请妥善保存，仅可用于个人多账号数据管理或可信任的对象。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(Space.lg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = { createSheetOpen = false },
                    enabled = !creating,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (creating) return@Button
                        creating = true
                        scope.launch {
                            runCatching { AppGraph.guangyaUploadTokens.createToken() }
                                .onSuccess {
                                    createSheetOpen = false
                                    toast = "TOKEN 创建成功"
                                    reloadSeq += 1
                                }
                                .onFailure { err ->
                                    if (err is CancellationException) throw err
                                    toast = err.userMessage("创建失败，请稍后重试")
                                }
                            creating = false
                        }
                    },
                    enabled = !creating,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        if (creating) "创建中…" else "立即创建",
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        OverlayDialog(
            show = true,
            title = "删除TOKEN",
            summary = "确定删除「${target.tokenId}」吗？删除 TOKEN 后，将无法使用此 TOKEN 写入文件至你的云盘。",
            onDismissRequest = { if (!deleting) deleteTarget = null },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                TextButton(
                    text = "取消",
                    onClick = { deleteTarget = null },
                    enabled = !deleting,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (deleting) return@Button
                        deleting = true
                        scope.launch {
                            runCatching { AppGraph.guangyaUploadTokens.deleteToken(target.tokenId) }
                                .onSuccess {
                                    deleteTarget = null
                                    toast = "删除成功"
                                    reloadSeq += 1
                                }
                                .onFailure { err ->
                                    if (err is CancellationException) throw err
                                    toast = err.userMessage("删除失败，请稍后重试")
                                }
                            deleting = false
                        }
                    },
                    enabled = !deleting,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.errorContainer),
                ) {
                    Text(
                        if (deleting) "删除中…" else "确认删除",
                        color = MiuixTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    credsSheet?.let { creds ->
        AppSheet(onDismiss = { credsSheet = null }) {
            Text(
                text = "开发者 API 凭证",
                fontSize = FontSize.title,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "请妥善保管以下凭证信息，避免泄露。",
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(Space.md))
            DeveloperCredRow(
                label = "client_id",
                value = creds.clientId,
                onCopy = { copyValue(creds.clientId, "已复制 client_id") },
            )
            Spacer(Modifier.height(Space.sm))
            DeveloperCredRow(
                label = "client_secret",
                value = creds.clientSecret,
                onCopy = { copyValue(creds.clientSecret, "已复制 client_secret") },
            )
            Spacer(Modifier.height(Space.lg))
            Button(
                onClick = { credsSheet = null },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text("关闭", color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
internal fun GuangyaTokenManagementContent(
    tokens: List<GuangyaUploadToken>,
    loggedIn: Boolean,
    loading: Boolean,
    error: String,
    managing: Boolean,
    credsLoading: Boolean,
    toast: String,
    onBack: () -> Unit,
    onToggleManage: () -> Unit,
    onRetry: () -> Unit,
    onCopyToken: (String) -> Unit,
    onRequestDelete: (GuangyaUploadToken) -> Unit,
    onOpenCreate: () -> Unit,
    onOpenDeveloperCreds: () -> Unit,
    onOpenMultiTransfer: (() -> Unit)? = null,
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val noticeBg = if (isDark) Color(0xFF332618) else Color(0xFFFFF4E8)
    val noticeText = if (isDark) Color(0xFFE6C9A8) else Color(0xFF6B533B)
    val accentLink = if (isDark) Color(0xFFFFA959) else Color(0xFFD96B0C)

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "TOKEN管理",
            onBack = onBack,
            actions = {
                if (loggedIn && tokens.isNotEmpty()) {
                    if (managing) {
                        TextButton(
                            text = "完成",
                            onClick = onToggleManage,
                            colors = ButtonDefaults.textButtonColors(
                                color = Color.Transparent,
                                textColor = MiuixTheme.colorScheme.primary,
                            ),
                            insideMargin = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            minWidth = 0.dp,
                        )
                    } else {
                        PageIconButton(onClick = onToggleManage) {
                            Icon(
                                imageVector = MiuixSymbols.edit,
                                contentDescription = "管理TOKEN",
                                modifier = Modifier.size(20.dp),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
        ) {
            Column(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = Space.md,
                        end = Space.md,
                        top = Space.sm,
                        bottom = Space.lg,
                    ),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    item(key = "_notice") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(noticeBg)
                                .padding(horizontal = Space.md, vertical = Space.sm),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "• TOKEN用于开发者批量管理账号或多账号数据同步",
                                fontSize = 13.sp,
                                color = noticeText,
                                lineHeight = 19.sp,
                            )
                            Text(
                                text = "• 每个TOKEN仅可绑定一个开发者账号，如需对接多个数据源，请分别生成多个TOKEN",
                                fontSize = 13.sp,
                                color = noticeText,
                                lineHeight = 19.sp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(Space.md, Alignment.End),
                            ) {
                                if (onOpenMultiTransfer != null) {
                                    Text(
                                        text = "多号秒传 >",
                                        fontSize = FontSize.caption,
                                        fontWeight = FontWeight.Medium,
                                        color = accentLink,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(Radius.sm))
                                            .clickable(onClick = onOpenMultiTransfer)
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = if (credsLoading) "读取凭证中…" else "成为开发者 >",
                                    fontSize = FontSize.caption,
                                    fontWeight = FontWeight.Medium,
                                    color = accentLink,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.sm))
                                        .clickable(enabled = loggedIn && !credsLoading, onClick = onOpenDeveloperCreds)
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    when {
                        !loggedIn -> item(key = "_unauth") {
                            EmptyStateBlock(
                                title = "尚未登录光鸭云盘",
                                subtitle = "请先登录后管理你的写入授权 TOKEN",
                            )
                        }
                        loading -> item(key = "_loading") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(size = 26.dp)
                            }
                        }
                        error.isNotEmpty() -> item(key = "_error") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                Text(
                                    text = error,
                                    fontSize = FontSize.sub,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Button(
                                    onClick = onRetry,
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text("重新加载", color = MiuixTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                        tokens.isEmpty() -> item(key = "_empty") {
                            EmptyStateBlock(
                                title = "暂无TOKEN",
                                subtitle = "点击下方「新建TOKEN」生成写入授权钥匙",
                            )
                        }
                        else -> items(tokens, key = { it.tokenId }) { item ->
                            GuangyaTokenCard(
                                item = item,
                                managing = managing,
                                onCopy = { onCopyToken(item.tokenId) },
                                onDelete = { onRequestDelete(item) },
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MiuixTheme.colorScheme.background)
                        .navigationBarsPadding()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                ) {
                    Button(
                        onClick = onOpenCreate,
                        enabled = loggedIn && !loading,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = "新建TOKEN",
                            fontSize = FontSize.headline,
                            fontWeight = FontWeight.Medium,
                            color = if (loggedIn && !loading) {
                                MiuixTheme.colorScheme.onPrimary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                        )
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(
                toast,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp),
            )
        }
    }
}

@Composable
private fun GuangyaTokenCard(
    item: GuangyaUploadToken,
    managing: Boolean,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        cornerRadius = Radius.md,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm + 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.tokenId,
                        fontSize = FontSize.headline,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(onClick = onCopy),
                    )
                    IconButton(
                        onClick = onCopy,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.copy,
                            contentDescription = "复制TOKEN",
                            modifier = Modifier.size(16.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                if (managing) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = MiuixSymbols.delete,
                            contentDescription = "删除TOKEN",
                            modifier = Modifier.size(18.dp),
                            tint = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
            Text(
                text = "授权目录：${item.uploadDirNamePath.ifBlank { "—" }}",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "授权时间：${GuangyaUploadTokenBackend.formatCreatedAt(item.createdAtSec)}",
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DeveloperCredRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.sm))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onCopy)
                .padding(horizontal = Space.sm, vertical = Space.xs + 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                fontSize = FontSize.sub,
                fontFamily = FontFamily.Monospace,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = MiuixSymbols.copy,
                contentDescription = "复制$label",
                modifier = Modifier.size(16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun EmptyStateBlock(title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = Space.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        Text(
            text = title,
            fontSize = FontSize.headline,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = subtitle,
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
