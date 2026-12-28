package com.cloud123.app.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.MAX_REASONABLE_TOKEN_EXPIRY_MILLIS
import com.cloud123.app.auth.ProviderTokenSnapshot
import com.cloud123.app.auth.TokenProfile
import com.cloud123.app.auth.buildTokenExportJson
import com.cloud123.app.auth.maskToken
import com.cloud123.app.auth.parseTokenImportPayload
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.ui.components.BadgeChip
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.CompactProviderTabBar
import com.cloud123.app.ui.components.ProviderBrandIcon
import com.cloud123.app.ui.components.TopBarProviderSwitcher
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TOKEN_DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)

internal fun formatTokenExpirySummary(
    expiresAtMillis: Long,
    now: Long = System.currentTimeMillis(),
    provider: CloudProvider = CloudProvider.CLOUD123,
): String {
    if (provider == CloudProvider.PAN115 || provider == CloudProvider.BAIDU || provider == CloudProvider.QUARK) {
        return "以服务端会话为准（无固定过期时间）"
    }
    if (expiresAtMillis <= 0L || expiresAtMillis >= MAX_REASONABLE_TOKEN_EXPIRY_MILLIS) {
        return "未知（未携带 exp）"
    }
    val diff = expiresAtMillis - now
    val absTime = TOKEN_DATE_FORMAT.format(Date(expiresAtMillis))
    if (diff <= 0L) return "已过期（$absTime）"
    val totalMin = diff / 60_000L
    val days = totalMin / (60L * 24L)
    val hours = (totalMin % (60L * 24L)) / 60L
    val mins = totalMin % 60L
    val remain = when {
        days > 0 -> "约剩 ${days} 天 ${hours} 小时"
        hours > 0 -> "约剩 ${hours} 小时 ${mins} 分钟"
        else -> "约剩 ${mins.coerceAtLeast(1)} 分钟"
    }
    return "$remain · $absTime"
}

/**
 * 多网盘登录凭证管理页：
 * 支持查看/复制/导出 123、光鸭与 115 登录凭证（Access/Refresh Token 与 115 Cookie）、
 * 联网验证有效性、光鸭手动续期、粘贴或文件导入凭证，以及多账号存档与一键切换。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenManagementScreen(
    initialProvider: CloudProvider? = null,
    onBeforeProviderSwitch: (target: CloudProvider, inspecting: CloudProvider) -> Unit = { _, _ -> },
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val auth123 by AppGraph.cloud123Auth.state.collectAsStateWithLifecycle()
    val authGuangya by AppGraph.guangyaAuth.state.collectAsStateWithLifecycle()
    val guangyaCreds by AppGraph.guangyaAuth.credentialsState.collectAsStateWithLifecycle()
    val authPan115 by AppGraph.pan115Auth.state.collectAsStateWithLifecycle()
    val authBaidu by AppGraph.baiduAuth.state.collectAsStateWithLifecycle()
    val authPikPak by AppGraph.pikpakAuth.state.collectAsStateWithLifecycle()
    val authQuark by AppGraph.quarkAuth.state.collectAsStateWithLifecycle()
    val allProfiles by AppGraph.tokenProfiles.profiles.collectAsStateWithLifecycle()

    var selectedProvider by remember(initialProvider) {
        mutableStateOf(initialProvider ?: activeProvider)
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    val snap = remember(selectedProvider, activeProvider, auth123, authGuangya, guangyaCreds, authPan115, authBaidu, authPikPak, authQuark, refreshTick) {
        AppGraph.tokenManager.snapshot(selectedProvider)
    }
    val providerProfiles = remember(allProfiles, selectedProvider) {
        allProfiles.filter { it.provider == selectedProvider }
    }

    var revealTokens by remember { mutableStateOf(false) }
    var busyAction by remember { mutableStateOf("") }
    var verifyBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var toast by remember { mutableStateOf("") }
    var importSheetOpen by remember { mutableStateOf(false) }
    var saveAliasOpen by remember { mutableStateOf(false) }
    var saveAliasInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<TokenProfile?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<TokenProfile?>(null) }
    var exportTextToSave by remember { mutableStateOf("") }

    val exportFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val payload = exportTextToSave
        exportTextToSave = ""
        if (uri == null || payload.isBlank()) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                toast = "已导出凭证 JSON 文件"
            }.onFailure {
                toast = it.message ?: "导出失败"
            }
        }
    }

    LaunchedEffect(selectedProvider) {
        verifyBanner = null
    }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(2000)
            toast = ""
        }
    }

    BackHandler(enabled = !importSheetOpen && !saveAliasOpen && renameTarget == null && deleteTarget == null) {
        onClose()
    }

    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "登录凭证管理",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
            actions = { TopBarProviderSwitcher(onBeforeSwitch = { target -> onBeforeProviderSwitch(target, selectedProvider) }) },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.xs)) {
                CompactProviderTabBar(
                    selectedProvider = selectedProvider,
                    onSelectProvider = { next -> selectedProvider = next },
                )
            }

            SmallTitle(text = "当前凭证状态", modifier = Modifier.padding(top = Space.xs))
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                Column(Modifier.fillMaxWidth().padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                            ProviderBrandIcon(
                                provider = selectedProvider,
                                size = 20.dp,
                                cornerRadius = 5.dp,
                            )
                            Text(
                                "${selectedProvider.displayName} 凭证",
                                fontSize = FontSize.sub,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        val statusText = when {
                            snap.isActiveProvider && snap.loggedIn -> "当前生效"
                            snap.loggedIn -> "已登录（后台隔离）"
                            else -> "未登录"
                        }
                        BadgeChip(statusText)
                    }

                    val isCookieProvider = selectedProvider == CloudProvider.PAN115 || selectedProvider == CloudProvider.BAIDU || selectedProvider == CloudProvider.QUARK
                    val primaryCredLabel = if (isCookieProvider) "Cookie 凭证" else "Access Token"
                    val shortCredWord = if (isCookieProvider) "Cookie" else "Token"

                    TokenValueRow(
                        label = primaryCredLabel,
                        value = snap.accessToken,
                        revealed = revealTokens,
                        onCopy = {
                            if (snap.accessToken.isNotBlank()) {
                                clipboard.setText(AnnotatedString(snap.accessToken))
                                toast = "已复制 $primaryCredLabel"
                            }
                        },
                        trailingAction = {
                            IconButton(
                                onClick = { revealTokens = !revealTokens },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (revealTokens) MiuixSymbols.hide else MiuixSymbols.show,
                                    contentDescription = if (revealTokens) "隐藏" else "显示",
                                    modifier = Modifier.size(18.dp),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            }
                        },
                    )

                    HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)

                    when (selectedProvider) {
                        CloudProvider.GUANGYA, CloudProvider.PIKPAK -> {
                            TokenValueRow(
                                label = "Refresh Token",
                                value = snap.refreshToken,
                                revealed = revealTokens,
                                onCopy = {
                                    if (snap.refreshToken.isNotBlank()) {
                                        clipboard.setText(AnnotatedString(snap.refreshToken))
                                        toast = "已复制 Refresh Token"
                                    }
                                },
                            )
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                        CloudProvider.CLOUD123 -> {
                            Text(
                                "123 云盘采用长效 Bearer Token，不包含独立 Refresh Token。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        CloudProvider.PAN115 -> {
                            Text(
                                "115 网盘采用 Cookie 会话凭证（UID / CID / SEID / KID），不含独立 Refresh Token。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        CloudProvider.BAIDU -> {
                            Text(
                                "百度网盘采用 Cookie 会话凭证（BDUSS / STOKEN），不含独立 Refresh Token。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        CloudProvider.QUARK -> {
                            Text(
                                "夸克网盘采用 Cookie 会话凭证（__pus / __puus），不含独立 Refresh Token。",
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }

                    MetadataLine(
                        "有效期",
                        if (snap.loggedIn) formatTokenExpirySummary(snap.expiresAtMillis, provider = selectedProvider) else "—",
                    )
                    if (snap.deviceId.isNotBlank()) MetadataLine("设备 ID", snap.deviceId)
                    if (snap.phone.isNotBlank() || snap.userId.isNotBlank()) {
                        val idLabel = listOfNotNull(
                            snap.phone.takeIf { it.isNotBlank() },
                            snap.userId.takeIf { it.isNotBlank() }?.let { "UID $it" },
                        ).joinToString(" · ")
                        MetadataLine("账号标识", idLabel)
                    }

                    verifyBanner?.let { (ok, msg) ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.sm))
                                .background(
                                    if (ok) MiuixTheme.colorScheme.secondaryContainer
                                    else MiuixTheme.colorScheme.errorContainer,
                                )
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(
                                text = msg,
                                fontSize = FontSize.caption,
                                color = if (ok) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.error,
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Button(
                            onClick = {
                                if (busyAction.isNotEmpty()) return@Button
                                busyAction = "verify"
                                verifyBanner = null
                                scope.launch {
                                    val result = AppGraph.tokenManager.verifyActiveToken(selectedProvider)
                                    result.onSuccess { profile ->
                                        val who = profile.nickname.ifBlank { profile.passport.ifBlank { profile.stableUid } }
                                        verifyBanner = true to "校验有效：账号 ${who.ifBlank { "正常" }}"
                                        refreshTick++
                                    }.onFailure { err ->
                                        if (err is CancellationException) throw err
                                        verifyBanner = false to "校验失败：${err.message ?: "请重新导入或登录"}"
                                    }
                                    busyAction = ""
                                }
                            },
                            enabled = snap.loggedIn && busyAction.isEmpty(),
                            modifier = Modifier.weight(1f).height(Control.buttonHeight),
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            if (busyAction == "verify") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                        foregroundColor = MiuixTheme.colorScheme.primary,
                                    ),
                                )
                            } else {
                                Text("校验有效性", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                            }
                        }

                        if (selectedProvider == CloudProvider.GUANGYA || selectedProvider == CloudProvider.PIKPAK) {
                            Button(
                                onClick = {
                                    if (busyAction.isNotEmpty()) return@Button
                                    busyAction = "refresh"
                                    scope.launch {
                                        if (selectedProvider == CloudProvider.GUANGYA) {
                                            val res = AppGraph.tokenManager.refreshGuangyaToken()
                                            res.onSuccess { updated ->
                                                verifyBanner = true to "续期成功：新有效期 ${formatTokenExpirySummary(updated.accessExpiresAt)}"
                                                toast = "光鸭 Token 已续期"
                                                refreshTick++
                                            }.onFailure { err ->
                                                if (err is CancellationException) throw err
                                                verifyBanner = false to "续期失败：${err.message ?: "Refresh Token 可能已失效"}"
                                            }
                                        } else {
                                            val res = AppGraph.tokenManager.refreshPikPakToken()
                                            res.onSuccess { updated ->
                                                val expMs = if (updated.expiresAt > 9_999_999_999L) updated.expiresAt else updated.expiresAt * 1000L
                                                verifyBanner = true to "续期成功：新有效期 ${formatTokenExpirySummary(expMs, provider = CloudProvider.PIKPAK)}"
                                                toast = "PikPak Token 已续期"
                                                refreshTick++
                                            }.onFailure { err ->
                                                if (err is CancellationException) throw err
                                                verifyBanner = false to "续期失败：${err.message ?: "Refresh Token 可能已失效"}"
                                            }
                                        }
                                        busyAction = ""
                                    }
                                },
                                enabled = snap.refreshToken.isNotBlank() && busyAction.isEmpty(),
                                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    if (busyAction == "refresh") "续期中…" else "刷新续期",
                                    fontSize = FontSize.caption,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Button(
                            onClick = { importSheetOpen = true },
                            enabled = busyAction.isEmpty(),
                            modifier = Modifier.weight(1f).height(Control.buttonHeight),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text("导入 / 更新 $shortCredWord", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onPrimary)
                        }

                        Button(
                            onClick = {
                                val exported = buildTokenExportJson(
                                    provider = selectedProvider,
                                    accessToken = snap.accessToken,
                                    refreshToken = snap.refreshToken,
                                    expiresAtMillis = snap.expiresAtMillis,
                                    deviceId = snap.deviceId,
                                    userId = snap.userId,
                                    phone = snap.phone,
                                )
                                clipboard.setText(AnnotatedString(exported))
                                exportTextToSave = exported
                                toast = "已复制标准化 $shortCredWord JSON"
                            },
                            enabled = snap.loggedIn,
                            modifier = Modifier.weight(1f).height(Control.buttonHeight),
                            colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text("复制 JSON", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }

                    if (snap.loggedIn) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                text = "导出为 .json 文件",
                                onClick = {
                                    exportTextToSave = buildTokenExportJson(
                                        provider = selectedProvider,
                                        accessToken = snap.accessToken,
                                        refreshToken = snap.refreshToken,
                                        expiresAtMillis = snap.expiresAtMillis,
                                        deviceId = snap.deviceId,
                                        userId = snap.userId,
                                        phone = snap.phone,
                                    )
                                    val suffix = if (isCookieProvider) "cookie" else "token"
                                    exportFileLauncher.launch("${selectedProvider.id}-$suffix.json")
                                },
                                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                minWidth = 0.dp,
                                minHeight = 32.dp,
                            )
                            if (!snap.isActiveProvider) {
                                TextButton(
                                    text = "切换使用此网盘",
                                    onClick = {
                                        onBeforeProviderSwitch(selectedProvider, selectedProvider)
                                        scope.launch {
                                            AppGraph.switchProvider(selectedProvider)
                                            toast = "已切换到${selectedProvider.displayName}"
                                        }
                                    },
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                )
                            }
                        }
                    }
                }
            }

            // 多账号凭证存档与快速切换
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md, top = Space.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${selectedProvider.shortLabel} 已存凭证（${providerProfiles.size}）",
                    fontSize = FontSize.sub,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                TextButton(
                    text = "+ 保存当前凭证",
                    onClick = {
                        val credWord = if (selectedProvider == CloudProvider.PAN115 || selectedProvider == CloudProvider.BAIDU || selectedProvider == CloudProvider.QUARK) "Cookie" else "Token"
                        if (!snap.loggedIn) {
                            toast = "${selectedProvider.displayName}当前未登录，请先登录或导入 $credWord"
                        } else {
                            saveAliasInput = snap.phone.ifBlank { snap.userId.ifBlank { "${selectedProvider.shortLabel} 账号" } }
                            saveAliasOpen = true
                        }
                    },
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                )
            }

            Spacer(Modifier.height(Space.xs))
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                if (providerProfiles.isEmpty()) {
                    Text(
                        text = when (selectedProvider) {
                            CloudProvider.PAN115 -> "暂无保存的 115 凭证档案。需要多账号切换或备用登录时，可先保存当前 Cookie 或直接导入备份 JSON 一键切换。"
                            CloudProvider.BAIDU -> "暂无保存的百度网盘凭证档案。需要多账号切换或备用登录时，可先保存当前 Cookie 或直接导入备份 JSON 一键切换。"
                            CloudProvider.QUARK -> "暂无保存的夸克网盘凭证档案。需要多账号切换或备用登录时，可先保存当前 Cookie 或直接导入备份 JSON 一键切换。"
                            else -> "暂无保存的凭证档案。遇到短信验证码风控或需要多账号切换时，可先保存当前 Token 或直接导入备份 JSON 一键切换。"
                        },
                        modifier = Modifier.padding(Space.md),
                        fontSize = FontSize.caption,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    providerProfiles.forEachIndexed { idx, profile ->
                        val isCurrentToken = snap.loggedIn && profile.accessToken.isNotBlank() && profile.accessToken == snap.accessToken
                        Column(Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    profile.label,
                                    fontSize = FontSize.body,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCurrentToken) {
                                    BadgeChip("当前")
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                buildString {
                                    append(maskToken(profile.accessToken.ifBlank { profile.refreshToken }))
                                    if (profile.refreshToken.isNotBlank()) append(" · 含 RefreshToken")
                                    if (profile.provider != CloudProvider.PAN115 &&
                                        profile.provider != CloudProvider.BAIDU &&
                                        profile.provider != CloudProvider.QUARK &&
                                        profile.expiresAtMillis > 0L &&
                                        profile.expiresAtMillis < MAX_REASONABLE_TOKEN_EXPIRY_MILLIS
                                    ) {
                                        append(" · ${formatTokenExpirySummary(profile.expiresAtMillis, provider = profile.provider)}")
                                    }
                                },
                                fontSize = FontSize.caption,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(Space.xs))
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                                verticalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                if (!isCurrentToken) {
                                    TextButton(
                                        text = "切换启用",
                                        onClick = {
                                            if (busyAction.isNotEmpty()) return@TextButton
                                            busyAction = "activate_${profile.id}"
                                            scope.launch {
                                                AppGraph.tokenManager.activateProfile(profile)
                                                    .onSuccess {
                                                        refreshTick++
                                                        toast = "已切换为「${profile.label}」"
                                                    }
                                                    .onFailure { err ->
                                                        if (err is CancellationException) throw err
                                                        toast = "切换失败：${err.message ?: "凭证已失效"}"
                                                    }
                                                busyAction = ""
                                            }
                                        },
                                        enabled = busyAction.isEmpty(),
                                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        minWidth = 0.dp,
                                        minHeight = 32.dp,
                                    )
                                }
                                TextButton(
                                    text = "复制 JSON",
                                    onClick = {
                                        val payload = buildTokenExportJson(
                                            provider = profile.provider,
                                            accessToken = profile.accessToken,
                                            refreshToken = profile.refreshToken,
                                            expiresAtMillis = profile.expiresAtMillis,
                                            deviceId = profile.deviceId,
                                            userId = profile.userId,
                                            phone = profile.phone,
                                            label = profile.label,
                                        )
                                        clipboard.setText(AnnotatedString(payload))
                                        toast = "已复制「${profile.label}」凭证 JSON"
                                    },
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                )
                                TextButton(
                                    text = "改名",
                                    onClick = {
                                        renameTarget = profile
                                        renameInput = profile.label
                                    },
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                )
                                TextButton(
                                    text = "删除",
                                    onClick = { deleteTarget = profile },
                                    colors = ButtonDefaults.textButtonColors(
                                        color = MiuixTheme.colorScheme.errorContainer,
                                        textColor = MiuixTheme.colorScheme.error,
                                    ),
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                )
                            }
                        }
                        if (idx < providerProfiles.lastIndex) {
                            HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 32.dp))
        }
    }

    if (importSheetOpen) {
        TokenImportSheet(
            defaultProvider = selectedProvider,
            allowProviderSwitch = false,
            onDismiss = { importSheetOpen = false },
            onImported = { snapshot ->
                importSheetOpen = false
                refreshTick++
                val credWord = if (snapshot.provider == CloudProvider.PAN115 || snapshot.provider == CloudProvider.BAIDU || snapshot.provider == CloudProvider.QUARK) "Cookie" else "Token"
                verifyBanner = true to "已导入并应用 ${snapshot.provider.displayName} $credWord"
                toast = "已更新 ${snapshot.provider.displayName} $credWord"
            },
        )
    }

    if (saveAliasOpen) {
        OverlayDialog(
            show = true,
            title = "保存当前${selectedProvider.shortLabel}凭证",
            onDismissRequest = { saveAliasOpen = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                TextField(
                    value = saveAliasInput,
                    onValueChange = { saveAliasInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "备注名称（例如：主力账号 / 小号）",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    insideMargin = DpSize(12.dp, 10.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        modifier = Modifier.weight(1f),
                        onClick = { saveAliasOpen = false },
                        colors = ButtonDefaults.textButtonColors(),
                    )
                    TextButton(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            AppGraph.tokenManager.saveCurrentAsProfile(selectedProvider, saveAliasInput)
                                .onSuccess {
                                    saveAliasOpen = false
                                    toast = "已保存为「${it.label}」"
                                }
                                .onFailure { toast = it.message ?: "保存失败" }
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        OverlayDialog(
            show = true,
            title = "重命名凭证备注",
            onDismissRequest = { renameTarget = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                TextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "备注名称",
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    insideMargin = DpSize(12.dp, 10.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        modifier = Modifier.weight(1f),
                        onClick = { renameTarget = null },
                        colors = ButtonDefaults.textButtonColors(),
                    )
                    TextButton(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            runCatching { AppGraph.tokenProfiles.rename(target.id, renameInput) }
                                .onSuccess {
                                    renameTarget = null
                                    toast = "已更新备注"
                                }
                                .onFailure { toast = it.message ?: "重命名失败" }
                        },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        OverlayDialog(
            show = true,
            title = "删除凭证存档？",
            onDismissRequest = { deleteTarget = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("将从本地凭证列表移除「${target.label}」（若该凭证当前正在使用，不会退出当前登录）。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Row(Modifier.fillMaxWidth().padding(top = Space.md), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    TextButton(
                        text = "取消",
                        modifier = Modifier.weight(1f),
                        onClick = { deleteTarget = null },
                        colors = ButtonDefaults.textButtonColors(),
                    )
                    TextButton(
                        text = "删除",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            AppGraph.tokenProfiles.delete(target.id)
                            deleteTarget = null
                            toast = "已删除存档"
                        },
                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenValueRow(
    label: String,
    value: String,
    revealed: Boolean,
    onCopy: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Spacer(Modifier.height(2.dp))
            Text(
                text = when {
                    value.isBlank() -> "未设置"
                    revealed -> value
                    else -> maskToken(value)
                },
                fontSize = FontSize.caption,
                fontFamily = FontFamily.Monospace,
                color = if (value.isBlank()) MiuixTheme.colorScheme.onSurfaceVariantSummary else MiuixTheme.colorScheme.onSurface,
                maxLines = if (revealed) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (trailingAction != null) trailingAction()
            if (value.isNotBlank()) {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = MiuixSymbols.copy,
                        contentDescription = "复制 $label",
                        modifier = Modifier.size(17.dp),
                        tint = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.width(Space.sm))
        Text(
            value,
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 可复用 Token 导入 / 快速登录弹层：
 * 同时供「Token 管理」页更新凭证及「登录」页免短信/扫码快速登录使用。
 */
@Composable
internal fun TokenImportSheet(
    defaultProvider: CloudProvider,
    allowProviderSwitch: Boolean = true,
    showSavedQuickLogin: Boolean = false,
    onDismiss: () -> Unit,
    onImported: (ProviderTokenSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val allProfiles by AppGraph.tokenProfiles.profiles.collectAsStateWithLifecycle()

    var provider by remember(defaultProvider) { mutableStateOf(defaultProvider) }
    var rawJsonInput by remember { mutableStateOf("") }
    var accessTokenInput by remember { mutableStateOf("") }
    var refreshTokenInput by remember { mutableStateOf("") }
    var deviceIdInput by remember { mutableStateOf("") }
    var expiresAtOverride by remember { mutableStateOf<Long?>(null) }
    var saveProfile by remember { mutableStateOf(true) }
    var labelInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }

    val matchingProfiles = remember(allProfiles, provider) {
        allProfiles.filter { it.provider == provider }
    }

    fun applyParsedText(text: String) {
        rawJsonInput = text
        errorMsg = ""
        runCatching { parseTokenImportPayload(text) }.onSuccess { parsed ->
            if (allowProviderSwitch && parsed.providerHint != null) {
                provider = parsed.providerHint
            }
            if (parsed.accessToken.isNotBlank()) accessTokenInput = parsed.accessToken
            if (parsed.refreshToken.isNotBlank()) refreshTokenInput = parsed.refreshToken
            if (parsed.deviceId.isNotBlank()) deviceIdInput = parsed.deviceId
            expiresAtOverride = parsed.expiresAtMillis
            if (parsed.label.isNotBlank() && labelInput.isBlank()) labelInput = parsed.label
        }
    }

    val openTokenJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法读取所选文件")
                }
            }.onSuccess { content ->
                applyParsedText(content)
            }.onFailure {
                errorMsg = it.message ?: "读取文件失败"
            }
        }
    }

    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy, scrollable = true) {
        val isCookieProvider = provider == CloudProvider.PAN115 || provider == CloudProvider.BAIDU || provider == CloudProvider.QUARK
        Text(
            "${provider.displayName} · ${if (isCookieProvider) "Cookie" else "Token"} 导入登录",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            when (provider) {
                CloudProvider.GUANGYA -> "支持粘贴 token.json、含 access_token / refresh_token 的 JSON，或仅粘贴 refresh_token 自动换取登录态。"
                CloudProvider.PIKPAK -> "支持粘贴含 access_token / refresh_token 的 PikPak JSON，或仅粘贴 refresh_token 自动换取登录态。"
                CloudProvider.CLOUD123 -> "支持粘贴 123 Bearer Token 或本机导出的 Token JSON。"
                CloudProvider.PAN115 -> "支持粘贴 115 Cookie（含 UID / CID / SEID）或本机导出的凭证 JSON。"
                CloudProvider.BAIDU -> "支持粘贴百度网盘 Cookie（含 BDUSS，推荐同时包含 STOKEN）或本机导出的凭证 JSON。"
                CloudProvider.QUARK -> "支持粘贴夸克网盘 Cookie（含 __pus 或 __puus）或本机导出的凭证 JSON。"
            },
            fontSize = FontSize.caption,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )

        if (allowProviderSwitch) {
            Spacer(Modifier.height(Space.sm))
            CompactProviderTabBar(
                selectedProvider = provider,
                onSelectProvider = { next ->
                    provider = next
                    errorMsg = ""
                },
            )
        }

        if (showSavedQuickLogin && matchingProfiles.isNotEmpty()) {
            Spacer(Modifier.height(Space.sm))
            Text("已保存凭证（点击快速登录）", fontSize = FontSize.caption, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.height(Space.xxs))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.secondaryContainer),
                cornerRadius = Radius.sm,
            ) {
                matchingProfiles.take(5).forEachIndexed { idx, prof ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) {
                                busy = true
                                errorMsg = ""
                                scope.launch {
                                    AppGraph.tokenManager.activateProfile(prof)
                                        .onSuccess { snap -> onImported(snap) }
                                        .onFailure { err ->
                                            if (err is CancellationException) throw err
                                            errorMsg = err.message ?: "凭证登录失败"
                                        }
                                    busy = false
                                }
                            }
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(prof.label, fontSize = FontSize.sub, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                            Text(maskToken(prof.accessToken.ifBlank { prof.refreshToken }), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        Text("登录", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
                    }
                    if (idx < minOf(matchingProfiles.size, 5) - 1) {
                        HorizontalDivider(thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.sm))
        TextField(
            value = rawJsonInput,
            onValueChange = { applyParsedText(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 78.dp, max = 140.dp),
            label = when (provider) {
                CloudProvider.PAN115 -> "粘贴 115 Cookie 或凭证 JSON 自动识别"
                CloudProvider.BAIDU -> "粘贴百度 Cookie 或凭证 JSON 自动识别"
                CloudProvider.QUARK -> "粘贴夸克 Cookie 或凭证 JSON 自动识别"
                else -> "粘贴 JSON（如 token.json）自动识别字段"
            },
            useLabelAsPlaceholder = true,
            singleLine = false,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
        )
        Spacer(Modifier.height(Space.xxs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            TextButton(
                text = "粘贴剪贴板",
                onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isNotBlank()) applyParsedText(clip)
                },
                enabled = !busy,
                minWidth = 0.dp,
            )
            TextButton(
                text = if (isCookieProvider) "读取凭证 JSON 文件" else "读取 token.json 文件",
                onClick = { openTokenJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !busy,
                minWidth = 0.dp,
            )
        }

        Spacer(Modifier.height(Space.xs))
        TextField(
            value = accessTokenInput,
            onValueChange = { accessTokenInput = it; errorMsg = "" },
            modifier = Modifier.fillMaxWidth(),
            label = when (provider) {
                CloudProvider.GUANGYA, CloudProvider.PIKPAK -> "Access Token（可留空仅填 Refresh Token）"
                CloudProvider.CLOUD123 -> "Access Token（必填）"
                CloudProvider.PAN115 -> "115 Cookie（含 UID / CID / SEID，必填）"
                CloudProvider.BAIDU -> "百度 Cookie（含 BDUSS，推荐含 STOKEN，必填）"
                CloudProvider.QUARK -> "夸克 Cookie（含 __pus 或 __puus，必填）"
            },
            useLabelAsPlaceholder = true,
            singleLine = true,
            insideMargin = DpSize(12.dp, 10.dp),
            textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
        )

        if (provider == CloudProvider.GUANGYA || provider == CloudProvider.PIKPAK) {
            Spacer(Modifier.height(Space.xs))
            TextField(
                value = refreshTokenInput,
                onValueChange = { refreshTokenInput = it; errorMsg = "" },
                modifier = Modifier.fillMaxWidth(),
                label = "Refresh Token（用于自动/手动续期）",
                useLabelAsPlaceholder = true,
                singleLine = true,
                insideMargin = DpSize(12.dp, 10.dp),
                textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
            )
        }

        Spacer(Modifier.height(Space.xs))
        SwitchPreference(
            title = "同时保存到已存凭证列表",
            checked = saveProfile,
            onCheckedChange = { saveProfile = it },
        )
        if (saveProfile) {
            Spacer(Modifier.height(Space.xs))
            TextField(
                value = labelInput,
                onValueChange = { labelInput = it },
                modifier = Modifier.fillMaxWidth(),
                label = "凭证备注名称（选填）",
                useLabelAsPlaceholder = true,
                singleLine = true,
                insideMargin = DpSize(12.dp, 10.dp),
                textStyle = TextStyle(fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurface),
            )
        }

        if (errorMsg.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(errorMsg, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
        }

        Spacer(Modifier.height(Space.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Button(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.secondaryContainer),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("取消", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
            }
            Button(
                onClick = {
                    if (busy) return@Button
                    busy = true
                    errorMsg = ""
                    scope.launch {
                        val result = AppGraph.tokenManager.importParsedToken(
                            provider = provider,
                            accessToken = accessTokenInput,
                            refreshToken = refreshTokenInput,
                            expiresAtMillis = expiresAtOverride,
                            deviceId = deviceIdInput,
                            saveAsProfile = saveProfile,
                            profileLabel = labelInput,
                        )
                        result.onSuccess { snap ->
                            onImported(snap)
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            errorMsg = err.message ?: "导入 Token 失败"
                        }
                        busy = false
                    }
                },
                enabled = !busy && (accessTokenInput.isNotBlank() || refreshTokenInput.isNotBlank()),
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(if (busy) "应用并登录中…" else "应用并保存", fontSize = FontSize.body, color = MiuixTheme.colorScheme.onPrimary)
            }
        }
    }
}
