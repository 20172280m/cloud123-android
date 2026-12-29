package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.MagnetFolder
import com.cloud123.app.core.MagnetMode
import com.cloud123.app.core.MagnetPlan
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.magnetAccount
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MagnetSettingsEntry(open: () -> Unit) {
    val plan = ResourceSourcePrefs.loadMagnetPlan()
    val colors = MiuixTheme.colorScheme
    PreferenceGroup("磁力链接") {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = open).padding(Space.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(MiuixSymbols.play, null, tint = colors.primary, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("磁力播放与离线目录", fontWeight = FontWeight.Medium, fontSize = 15.sp)
                val summary = when (plan?.mode) {
                    null -> "设置默认操作、网盘优先级和保存位置"
                    MagnetMode.MANUAL -> "点击磁力时选择转存位置"
                    else -> plan.mode.label + " · " + plan.providers.joinToString(if (plan.mode == MagnetMode.PARALLEL) " / " else " → ") { it.shortLabel }
                }
                Text(summary, fontSize = 12.sp, color = colors.onSurfaceVariantSummary)
            }
            Icon(MiuixSymbols.chevronForward, null, tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun MagnetSettingsScreen(
    forPlayback: Boolean,
    onClose: () -> Unit,
    onSaved: (MagnetPlan) -> Unit,
) {
    val saved = remember { ResourceSourcePrefs.loadMagnetPlan() }
    val accounts = MagnetPlan.supported.associateWith { provider ->
        val state by AppGraph.authFor(provider).state.collectAsStateWithLifecycle()
        remember(state) { magnetAccount(provider) }
    }
    var mode by remember { mutableStateOf(saved?.mode ?: MagnetMode.SEQUENTIAL) }
    var selected by remember(accounts) {
        mutableStateOf(saved?.providers ?: MagnetPlan.supported.filter { accounts[it] != null })
    }
    var seconds by remember { mutableIntStateOf(saved?.waitSeconds ?: 15) }
    var folders by remember(accounts) {
        mutableStateOf(accounts.mapNotNull { (p, account) ->
            account?.let { p to ResourceSourcePrefs.magnetFolder(p, it) }
        }.toMap())
    }
    var picker by remember(accounts) { mutableStateOf<CloudProvider?>(null) }
    val colors = MiuixTheme.colorScheme
    val manual = mode == MagnetMode.MANUAL
    val ready = selected.any { accounts[it] != null }
    BackHandler { if (picker == null) onClose() else picker = null }
    val picking = picker
    if (picking != null) {
        val folder = folders.getValue(picking)
        OrganizeFolderPicker(
            title = "${picking.shortLabel}离线目录",
            selectedId = folder.id,
            provider = picking,
            onClose = { picker = null },
            onPick = { id, name ->
                val dir = id.ifBlank { "0" }
                folders = folders + (picking to MagnetFolder(folder.namespace, dir, if (dir == "0") "根目录" else name.ifBlank { dir }))
                picker = null
            },
        )
        return
    }
    PageScaffold(
        title = "磁力播放与离线目录", onBack = onClose, compact = true,
        scrollState = rememberScrollState(), modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xl),
    ) {
        PreferenceGroup("点击磁力时") {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ChoiceRow(MagnetMode.entries, mode, { it.label }) { mode = it }
                val hint = when (mode) {
                    MagnetMode.SEQUENTIAL -> "按顺序离线并播放。失败或超时自动尝试下一家，已提交的任务会保留。"
                    MagnetMode.PARALLEL -> "同时提交到选中的网盘，哪家先能播就用哪家。每家都会消耗离线配额并保留文件。"
                    MagnetMode.MANUAL -> "每次打开转存面板，手动选择网盘和目录，不自动播放。"
                }
                Text(hint, fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
            }
        }
        if (!manual) {
            PreferenceGroup(if (mode == MagnetMode.SEQUENTIAL) "播放顺序与离线目录" else "同时离线的网盘与目录") {
                val order = selected + (MagnetPlan.supported - selected.toSet())
                order.forEachIndexed { index, provider -> key(provider) {
                    val folder = folders[provider]
                    val enabled = provider in selected
                    val toggle = { selected = if (enabled) selected - provider else selected + provider }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionCheck(selected = enabled, enabled = folder != null || enabled, onClick = toggle)
                        Column(
                            Modifier.weight(1f).clickable(enabled = folder != null) { picker = provider }.padding(vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val prefix = if (enabled && mode == MagnetMode.SEQUENTIAL) "${index + 1}. " else ""
                            Text(prefix + provider.displayName, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    folder?.let { "离线到 · ${it.name}" } ?: "未登录或未验证，将跳过",
                                    fontSize = 12.sp, color = if (folder == null) colors.onSurfaceVariantSummary else colors.primary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                                )
                                if (folder != null) Icon(MiuixSymbols.chevronForward, null, tint = colors.primary, modifier = Modifier.size(12.dp))
                            }
                        }
                        if (enabled && index > 0 && mode == MagnetMode.SEQUENTIAL) {
                            Text("上移", fontSize = 13.sp, color = colors.primary, modifier = Modifier.clickable {
                                selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }.padding(12.dp))
                        }
                    }
                } }
            }
            PreferenceGroup("每个网盘最多等待") {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ChoiceRow(MagnetPlan.timeouts, seconds, { "$it 秒" }) { seconds = it }
                    Text("自动播放资源中最大的视频。点击网盘名称可更改该账号的离线目录。", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                }
            }
        }
        if (!manual && !ready) Text(
            "请勾选至少一个已登录的网盘，或选择仅转存。", color = colors.error,
            modifier = Modifier.padding(horizontal = Space.md, vertical = 8.dp), fontSize = 13.sp,
        )
        TextButton(
            modifier = Modifier.fillMaxWidth().padding(Space.md),
            text = when {
                !forPlayback -> "保存设置"
                manual -> "保存并选择转存位置"
                else -> "保存并播放"
            },
            enabled = manual || ready,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = {
                val plan = MagnetPlan(mode, selected, seconds)
                ResourceSourcePrefs.saveMagnetPlan(plan, folders)
                onSaved(plan)
            },
        )
    }
}

@Composable
private fun <T> ChoiceRow(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { value ->
            val active = value == selected
            Box(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (active) colors.primary else colors.onSurface.copy(alpha = 0.06f))
                    .clickable { onSelect(value) }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(value), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (active) colors.onPrimary else colors.onSurface)
            }
        }
    }
}
