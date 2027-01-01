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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.cloud123.app.ui.components.PreferenceGroup
import top.yukonga.miuix.kmp.basic.Switch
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
    fun save() {
        if (!manual && !ready) return
        val plan = MagnetPlan(mode, selected, seconds)
        ResourceSourcePrefs.saveMagnetPlan(plan, folders)
        onSaved(plan)
    }
    PluginSurface("磁力播放与离线目录", onClose, action = {
        if (!forPlayback) Text("保存", color = if (manual || ready) colors.primary else colors.onSurfaceVariantSummary,
            fontSize = 16.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable(enabled = manual || ready) { save() }.padding(12.dp))
    }) {
        PluginGroup("点击磁力链接时") {
            MagnetMode.entries.forEachIndexed { index, option ->
                if (index > 0) PluginDivider(16)
                val hint = when (option) {
                    MagnetMode.SEQUENTIAL -> "失败或超时后，换到下一家网盘"
                    MagnetMode.PARALLEL -> "同时提交到所选网盘，播放最先就绪的文件"
                    MagnetMode.MANUAL -> "手动选择网盘和目录，不自动播放"
                }
                PluginLine(null, option.label, hint = hint, selected = mode == option) { mode = option }
            }
        }
        if (!manual) {
            val sequential = mode == MagnetMode.SEQUENTIAL
            PluginGroup(if (sequential) "播放顺序与离线目录" else "同时离线的网盘与目录") {
                val order = selected + (MagnetPlan.supported - selected.toSet())
                order.forEachIndexed { index, provider -> key(provider) {
                    if (index != 0) PluginDivider(51)
                    val folder = folders[provider]
                    val enabled = provider in selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 70.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(23.dp).background(colors.primary.copy(.09f), CircleShape), contentAlignment = Alignment.Center) {
                            Text((index + 1).toString(), fontSize = 13.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                        Column(Modifier.weight(1f).clickable(enabled = folder != null) { picker = provider }.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(provider.displayName, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (folder != null) Icon(MiuixSymbols.chevronForward, "选择离线目录", Modifier.padding(start = 5.dp).size(13.dp), tint = colors.onSurfaceVariantSummary)
                            }
                            Text(folder?.name ?: "未登录或未验证，将跳过", fontSize = 13.sp, color = colors.onSurfaceVariantSummary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                        }
                        if (enabled && index > 0 && sequential) Text("上移", fontSize = 14.sp, color = colors.primary,
                            modifier = Modifier.clickable {
                                selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }.padding(12.dp))
                        if (folder != null || enabled) Switch(checked = enabled, onCheckedChange = {
                            selected = if (it) selected + provider else selected - provider
                        }, modifier = Modifier.semantics { contentDescription = provider.displayName })
                    }
                } }
            }
            PluginGroup("每个网盘最多等待") {
                Box(Modifier.padding(7.dp)) { ChoiceRow(MagnetPlan.timeouts, seconds, { "$it 秒" }) { seconds = it } }
            }
            PluginNote(if (sequential) "已提交的离线任务会保留。播放时自动选择最大的视频文件。" else "每家网盘都会消耗离线配额，并保留文件。")
            if (!ready) PluginNote("请选择至少一个已登录的网盘，或选择仅转存。", error = true)
        }
        if (forPlayback) TextButton(modifier = Modifier.fillMaxWidth().padding(vertical = Space.md),
            text = if (manual) "保存并选择转存位置" else "保存并播放", enabled = manual || ready,
            colors = ButtonDefaults.textButtonColorsPrimary(), onClick = ::save)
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
                    .background(if (active) colors.primary.copy(.105f) else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { onSelect(value) }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(value), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (active) colors.primary else colors.onSurface)
            }
        }
    }
}
