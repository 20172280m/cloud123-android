package com.cloud123.app.ui.player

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.OnlineSubtitleConfig
import com.cloud123.app.core.OnlineSubtitlePrefs
import com.cloud123.app.data.OnlineSubtitleService
import com.cloud123.app.data.SubhdNetworkReport
import com.cloud123.app.data.SubhdNetworkSummaryKind
import com.cloud123.app.data.SubhdProbeStatus
import com.cloud123.app.data.SubhdSubtitleService
import com.cloud123.app.ui.components.FullScreenLayer
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 在线字幕搜索设置页（基于 91270/MeiamSubtitles）：
 * - 迅雷（免 Token，60KB Range CID 精确匹配）
 * - 伪射手 Assrt.net（自填 API Token，独立存储不进常规备份）
 */
@Composable
fun OnlineSubtitleSettingsScreen(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val initial = remember { OnlineSubtitlePrefs.load() }
    var thunderEnabled by remember { mutableStateOf(initial.thunderEnabled) }
    var assrtEnabled by remember { mutableStateOf(initial.assrtEnabled) }
    var assrtToken by remember { mutableStateOf(initial.assrtApiToken) }
    var subhdEnabled by remember { mutableStateOf(initial.subhdEnabled) }
    var subhdDomain by remember { mutableStateOf(initial.subhdDomain) }
    var subhdCookie by remember { mutableStateOf(initial.subhdCookie) }
    var showSubhdVerify by remember { mutableStateOf(false) }
    var subhdProbing by remember { mutableStateOf(false) }
    var subhdReport by remember { mutableStateOf<SubhdNetworkReport?>(null) }
    var showToken by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf("") }
    var testError by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }

    BackHandler {
        if (showSubhdVerify) showSubhdVerify = false else onClose()
    }

    fun saveConfig(): OnlineSubtitleConfig {
        val next = OnlineSubtitleConfig(
            thunderEnabled = thunderEnabled,
            assrtEnabled = assrtEnabled,
            assrtApiToken = assrtToken.trim(),
            subhdEnabled = subhdEnabled,
            subhdDomain = subhdDomain,
            subhdCookie = subhdCookie.trim(),
        )
        OnlineSubtitlePrefs.save(next)
        return next
    }

    OnlineSubtitleSettingsContent(
        onClose = onClose,
        thunderEnabled = thunderEnabled,
        onThunderEnabledChange = {
            thunderEnabled = it
            saveConfig()
        },
        subhdEnabled = subhdEnabled,
        onSubhdEnabledChange = {
            subhdEnabled = it
            saveConfig()
        },
        subhdDomain = subhdDomain,
        onSubhdDomainChange = { domain ->
            subhdDomain = domain
            OnlineSubtitlePrefs.updateSubhdDomain(domain)
            toast = "已切换 SubHD 域名为 $domain"
        },
        subhdVerified = subhdCookie.isNotBlank(),
        subhdProbing = subhdProbing,
        subhdReport = subhdReport,
        onProbeSubhd = {
            if (subhdProbing) return@OnlineSubtitleSettingsContent
            subhdProbing = true
            subhdReport = null
            scope.launch {
                try {
                    subhdReport = SubhdSubtitleService.probeDomains(
                        currentDomain = subhdDomain,
                        savedCookie = subhdCookie,
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    toast = err.message ?: "检测 SubHD 网络失败"
                } finally {
                    subhdProbing = false
                }
            }
        },
        onOpenSubhdVerify = { showSubhdVerify = true },
        onClearSubhdCookie = {
            subhdCookie = ""
            OnlineSubtitlePrefs.clearSubhdCookie()
            toast = "已清除 SubHD 验证会话"
        },
        assrtEnabled = assrtEnabled,
        onAssrtEnabledChange = {
            assrtEnabled = it
            saveConfig()
        },
        assrtToken = assrtToken,
        onAssrtTokenChange = { assrtToken = it },
        showToken = showToken,
        onToggleShowToken = { showToken = !showToken },
        testing = testing,
        testMessage = testMessage,
        testError = testError,
        toast = toast,
        onSave = {
            saveConfig()
            toast = "已保存在线字幕源配置"
        },
        onTest = {
            if (testing) return@OnlineSubtitleSettingsContent
            val saved = saveConfig()
            testing = true
            testError = false
            testMessage = "正在校验伪射手（Assrt）API Token…"
            scope.launch {
                try {
                    val result = OnlineSubtitleService.testAssrtToken(saved.assrtApiToken)
                    testError = false
                    testMessage = result
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (err: Exception) {
                    testError = true
                    testMessage = err.message ?: "连接失败"
                } finally {
                    testing = false
                }
            }
        },
    )

    if (showSubhdVerify) {
        FullScreenLayer(onClose = { showSubhdVerify = false }) {
            SubhdWebViewOverlay(
                domain = subhdDomain,
                onDismiss = {
                    subhdCookie = OnlineSubtitlePrefs.load().subhdCookie
                    showSubhdVerify = false
                },
                onVerified = { saved ->
                    subhdCookie = OnlineSubtitlePrefs.load().subhdCookie
                    toast = if (saved) "已自动保存 $subhdDomain 验证会话" else "暂未检测到有效会话，请重试验证"
                },
            )
        }
    }
}

@Composable
internal fun OnlineSubtitleSettingsContent(
    onClose: () -> Unit,
    thunderEnabled: Boolean,
    onThunderEnabledChange: (Boolean) -> Unit,
    subhdEnabled: Boolean,
    onSubhdEnabledChange: (Boolean) -> Unit,
    subhdDomain: String,
    onSubhdDomainChange: (String) -> Unit,
    subhdVerified: Boolean,
    subhdProbing: Boolean,
    subhdReport: SubhdNetworkReport?,
    onProbeSubhd: () -> Unit,
    onOpenSubhdVerify: () -> Unit,
    onClearSubhdCookie: () -> Unit,
    assrtEnabled: Boolean,
    onAssrtEnabledChange: (Boolean) -> Unit,
    assrtToken: String,
    onAssrtTokenChange: (String) -> Unit,
    showToken: Boolean,
    onToggleShowToken: () -> Unit,
    testing: Boolean,
    testMessage: String,
    testError: Boolean,
    toast: String,
    onSave: () -> Unit,
    onTest: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "在线字幕搜索",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            if (toast.isNotBlank()) {
                PageMessage(message = toast, modifier = Modifier.padding(horizontal = Space.md))
            }

            PreferenceGroup("字幕源") {
                SwitchPreference(
                    title = "迅雷字幕（免 Token）",
                    summary = "开箱即用；自动按 60KB Range 计算视频 CID 做精确哈希匹配",
                    checked = thunderEnabled,
                    onCheckedChange = onThunderEnabledChange,
                )
                SwitchPreference(
                    title = "SubHD（日韩欧美双语特效多）",
                    summary = "免配置可搜索；下载时在内置页面点击下载并按需完成验证，验证后自动保存会话",
                    checked = subhdEnabled,
                    onCheckedChange = onSubhdEnabledChange,
                )
                SwitchPreference(
                    title = "伪射手（Assrt.net）",
                    summary = "需在下方填写自备 API Token；支持直链与 ZIP / RAR / 7Z 压缩包本地解压",
                    checked = assrtEnabled,
                    onCheckedChange = onAssrtEnabledChange,
                )
            }

            PreferenceGroup("SubHD 域名与网络") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        OnlineSubtitleConfig.SUBHD_DOMAINS.forEach { domain ->
                            val selected = domain == subhdDomain
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(Radius.sm))
                                    .background(
                                        if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else MiuixTheme.colorScheme.secondaryContainer,
                                    )
                                    .clickable { onSubhdDomainChange(domain) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = domain,
                                    fontSize = 11.5.sp,
                                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        TextButton(
                            text = if (subhdProbing) "检测中…" else "测试 SubHD 网络",
                            enabled = !subhdProbing,
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = Space.sm, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onProbeSubhd,
                        )
                        TextButton(
                            text = "验证并保存",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = Space.sm, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onOpenSubhdVerify,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (subhdVerified) "已自动保存验证会话（仅本机存储，不进备份）" else "当前未保存验证会话；搜索免验证，下载按需完成",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (subhdVerified) {
                            Text(
                                text = "清除",
                                color = MiuixTheme.colorScheme.error,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clickable(onClick = onClearSubhdCookie)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (subhdProbing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                            Text("正在并发测试 3 个域名连通性与限流状态…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                        }
                    } else if (subhdReport != null) {
                        val bannerBg = when (subhdReport.summaryKind) {
                            SubhdNetworkSummaryKind.ALL_OK -> MiuixTheme.colorScheme.primary.copy(alpha = 0.10f)
                            SubhdNetworkSummaryKind.PARTIAL_OK -> androidx.compose.ui.graphics.Color(0x1AF59E0B)
                            SubhdNetworkSummaryKind.ALL_FAILED -> MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                        }
                        val headlineColor = when (subhdReport.summaryKind) {
                            SubhdNetworkSummaryKind.ALL_OK -> MiuixTheme.colorScheme.primary
                            SubhdNetworkSummaryKind.PARTIAL_OK -> androidx.compose.ui.graphics.Color(0xFFB45309)
                            SubhdNetworkSummaryKind.ALL_FAILED -> MiuixTheme.colorScheme.error
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(bannerBg)
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(subhdReport.headline, color = headlineColor, fontSize = 12.5.sp)
                            subhdReport.results.forEach { probe ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = probe.domain,
                                        color = MiuixTheme.colorScheme.onSurface,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(Space.xs))
                                    val statusColor = when (probe.status) {
                                        SubhdProbeStatus.OK -> androidx.compose.ui.graphics.Color(0xFF15803D)
                                        SubhdProbeStatus.RATE_LIMITED, SubhdProbeStatus.CHALLENGE_OR_BLOCKED -> androidx.compose.ui.graphics.Color(0xFFB45309)
                                        SubhdProbeStatus.TIMEOUT, SubhdProbeStatus.NETWORK_ERROR -> MiuixTheme.colorScheme.error
                                    }
                                    Text(
                                        text = "${probe.status.label} · ${probe.message}",
                                        color = statusColor,
                                        fontSize = 11.5.sp,
                                    )
                                }
                            }
                            Text(
                                text = subhdReport.advice,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                            val recommended = subhdReport.recommendedDomain
                            if (recommended != null && !recommended.equals(subhdDomain, ignoreCase = true)) {
                                Text(
                                    text = "切换至 $recommended",
                                    color = MiuixTheme.colorScheme.primary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .clickable { onSubhdDomainChange(recommended) }
                                        .padding(top = 2.dp, bottom = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            PreferenceGroup("Assrt API 配置") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Assrt API Token",
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (showToken) "隐藏 Token" else "显示 Token",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clickable(onClick = onToggleShowToken)
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        TextField(
                            value = assrtToken,
                            onValueChange = onAssrtTokenChange,
                            label = "从 assrt.net 获取的 API Token",
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        TextButton(
                            text = "保存配置",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onSave,
                        )
                        TextButton(
                            text = if (testing) "校验中…" else "测试 Token",
                            enabled = !testing,
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = onTest,
                        )
                    }

                    if (testing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                            Text(testMessage, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                        }
                    } else if (testMessage.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.md))
                                .background(
                                    if (testError) MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                                    else MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                                )
                                .padding(horizontal = Space.sm, vertical = Space.xs),
                        ) {
                            Text(
                                text = testMessage,
                                color = if (testError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }

                    Text(
                        text = "说明：老射手（Shooter）上游已因接口彻底失效而移除，不再接入。在线字幕下载现已支持 ZIP / RAR / 7Z 压缩包本地解压（加密压缩包暂不支持）。Assrt Token 与 SubHD 验证会话仅保存在本机独立存储中，不随常规备份导出。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}
