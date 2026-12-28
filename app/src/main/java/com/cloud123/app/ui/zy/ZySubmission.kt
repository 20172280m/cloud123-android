package com.cloud123.app.ui.zy

import com.cloud123.app.ui.userMessage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.TextField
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.parseSharedLink
import com.cloud123.app.data.zy.ZyDraft
import com.cloud123.app.data.zy.ZyPreferences
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.FontSize
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun canSubmit(file: PanFile) = file.isFolder && !file.trashed && file.trashedAt == 0L && !file.isSystem &&
    !com.cloud123.app.model.isSystemFolder(file.name) && ZyDraft.tmdb(file.name).isNotEmpty()

@Composable
internal fun SubmitEntry(fileId: String, link: String, file: PanFile? = null) {
    var show by remember(fileId, link) { mutableStateOf(false) }
    TextButton(
        text = "投稿到臻影",
        onClick = { show = true },
        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        minWidth = 0.dp,
    )
    if (show) ZySubmission(fileId, file, link) { show = false }
}

private fun Set<String>.toggle(value: String) = if (value in this) this - value else this + value

@Composable
internal fun ZySubmission(fileId: String, original: PanFile?, initialLink: String, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { ZyPreferences(context) }
    val member = remember { ZyMember() }
    val scope = rememberCoroutineScope()
    val colors = MiuixTheme.colorScheme
    var file by remember { mutableStateOf(original) }
    var link by remember { mutableStateOf(initialLink) }
    var draft by remember { mutableStateOf<ZyDraft?>(null) }
    var candidates by remember { mutableStateOf(listOf<JSONObject>()) }
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var found by remember { mutableStateOf<JSONObject?>(null) }
    var message by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    val busy = member.busy || progress.isNotEmpty()
    val id = ZyDraft.tmdb(file?.name.orEmpty())
    val ref = remember(link) { parseSharedLink(link) }
    val plain = ref?.let { ShareApi.shareUrl(it.shareKey, "") }.orEmpty()
    val editId = found?.optLong("post_id")?.takeIf { it > 0 }
    val operation = if (editId != null) "更新投稿 #$editId" else "提交新投稿"

    LaunchedEffect(retry) {
        message = ""
        progress = "正在核对文件夹和媒体信息…"
        try {
            val folder = original ?: AppGraph.files.filesByIds(listOf(fileId)).singleOrNull { it.id == fileId }
                ?: error("分享的文件夹已失效或无法访问")
            require(canSubmit(folder)) { "仅支持名称含 TMDB 编号的普通文件夹" }
            file = folder
            draft = ZyDraft.prepare(folder, prefs)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { message = e.userMessage("读取失败，请重试") } finally { progress = "" }
    }

    fun runStep(title: String, call: suspend () -> Unit) {
        if (busy || completed) return
        progress = title
        message = ""
        scope.launch {
            try { call() } catch (e: CancellationException) { throw e } catch (e: Exception) { message = e.userMessage("请求失败，请检查网络和登录状态") } finally { progress = "" }
        }
    }

    // 只在本次打开的页面和当前登录状态下使用站点返回的投稿编号。
    LaunchedEffect(member.ready, plain) {
        found = null
        candidates = emptyList()
        selected = null
    }
    ZyWindow("投稿到臻影", { if (!member.busy) close() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(file?.name ?: "核对分享文件夹", fontWeight = FontWeight.Bold, color = colors.onSurface)
            if (completed) {
                Text(message, color = colors.primary)
                Button(
                    onClick = close,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) { Text("完成", color = MiuixTheme.colorScheme.onPrimary) }
                return@Column
            }
            if (draft == null) {
                Text(progress.ifBlank { message }, color = colors.onSurfaceVariantSummary)
                if (!busy) TextButton(
                    text = "重试",
                    onClick = { retry++ },
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
                return@Column
            }
            MemberPane(member)
            val current = draft ?: return@Column
            if (current.warning.isNotBlank()) Text(current.warning, color = colors.onSurfaceVariantSummary, fontSize = FontSize.footnote)
            if (plain.isBlank()) {
                Text("仅复用当前文件夹的单项分享。若没有可用的分享，将为它创建带提取码的永久链接。", fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
                Button(
                    onClick = { runStep("正在准备分享…") {
                    val folder = requireNotNull(file)
                    link = AppGraph.shares.createSharesForFiles(listOf(folder)).single().url
                } },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) { Text("复用或创建分享") }
            } else {
                Text(plain, color = colors.onSurfaceVariantSummary, fontSize = FontSize.sub)
                Text("TMDB · $id    ${if (ref?.sharePwd.isNullOrBlank()) "无提取码" else "已包含提取码"}", color = colors.primary)
                Text("匹配时向臻影发送编号与分享网址，请核对你在官网登录的账号。", color = colors.onSurfaceVariantSummary, fontSize = FontSize.footnote)
                Button(
                    onClick = { runStep("正在查重并匹配影片…") {
                    found = null; candidates = emptyList(); selected = null
                    val probe = member.request("member_submit_probe", listOf("url" to plain))
                    check(!probe.optBoolean("blocked")) { "站点已限制该分享的投稿" }
                    check(!probe.optBoolean("found") || probe.optLong("post_id") > 0) { "站点已有该分享，请在官网确认可编辑的投稿" }
                    val items = member.request("film_search", listOf("q" to "tmdbid=$id")).optJSONArray("items")
                    val list = (0 until (items?.length() ?: 0)).mapNotNull { items?.optJSONObject(it) }
                        .filter { it.optString("title").isNotBlank() && it.optString("tmdb_id").let { n -> n.isBlank() || n == id } }
                    check(list.isNotEmpty()) { "未匹配到影片，请核对文件夹的 TMDB 编号和站点收录情况" }
                    candidates = list
                    found = probe
                    if (!prefs.semiAuto) selected = list.singleOrNull() ?: list.singleOrNull { current.kind.isNotEmpty() && it.optString("kind") == current.kind }
                } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = member.ready && !busy,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) { Text("匹配影片并检查已有投稿") }
            }
            if (found != null) Text(if (editId != null) "找到已有投稿 #$editId，将在确认后更新" else "未发现相同链接的旧投稿", color = colors.primary)
            candidates.forEach { film ->
                val tv = film.optString("kind") in listOf("tv", "zy_tv", "电视剧", "剧集")
                Button(
                    onClick = { selected = film },
                    enabled = !busy,
                    colors = if (selected === film) ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer) else ButtonDefaults.buttonColors(),
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("${film.optString("title")} · ${film.optString("year")} · ${if (tv) "剧集" else "电影"}", color = if (selected === film) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
                }
            }
            HorizontalDivider()
            TextField(
                value = current.size,
                onValueChange = { draft = current.copy(size = it.take(24)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = "资源大小，如 12.4G",
                useLabelAsPlaceholder = false,
            )
            Points(current.points) { draft = current.copy(points = it) }
            ZyChoice("更新状态", ZyDraft.statuses, listOf(current.status)) { draft = current.copy(status = it) }
            ZyChoice("分辨率", ZyDraft.resolutionOptions, current.resolutions) { draft = current.copy(resolutions = current.resolutions.toggle(it)) }
            ZyChoice("资源渠道", ZyDraft.channelOptions, current.channels) { draft = current.copy(channels = current.channels.toggle(it)) }
            ZyChoice("字幕语言", ZyDraft.languageOptions, current.languages) { draft = current.copy(languages = if (it == "生肉") {
                if (it in current.languages) emptySet() else setOf(it)
            } else (current.languages - "生肉").toggle(it)) }
            if ("生肉" !in current.languages) ZyChoice("字幕类型", ZyDraft.typeOptions, current.types) { draft = current.copy(types = current.types.toggle(it)) }
            TextField(
                value = current.note,
                onValueChange = { draft = current.copy(note = it.take(2000)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                label = "备注",
                useLabelAsPlaceholder = false,
            )
            val missing = when {
                !member.ready -> "请在上方登录臻影"
                found == null || selected == null -> "请在上方匹配并选中影片"
                current.size.isBlank() || current.points.toIntOrNull() == null -> "请填写资源体积和积分"
                current.resolutions.isEmpty() || current.channels.isEmpty() -> "请选择分辨率和资源渠道"
                current.languages.isEmpty() || ("生肉" !in current.languages && current.types.isEmpty()) -> "请补全字幕信息"
                else -> ""
            }
            val hint = progress.ifBlank { message.ifBlank { missing } }
            if (hint.isNotBlank()) Text(hint, color = colors.onSurfaceVariantSummary, fontSize = FontSize.sub)
            Button(
                onClick = { confirm = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = missing.isEmpty() && !busy,
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { Text(operation, color = MiuixTheme.colorScheme.onPrimary) }
            Spacer(Modifier.height(16.dp))
            val film = selected
            val probe = found
            if (confirm && film != null && probe != null) OverlayDialog(
                show = true,
                title = operation,
                onDismissRequest = { confirm = false },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        Text("${film.optString("title")} · ${current.size} · ${current.points} 积分\n$plain\n确认将分享链接、提取码、所选标签及备注发送至臻影？")
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            TextButton(modifier = Modifier.fillMaxWidth(), 
                                text = "取消",
                                onClick = { confirm = false },
                                colors = ButtonDefaults.textButtonColors(),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        }
                        Box(Modifier.weight(1f)) {
                            TextButton(modifier = Modifier.fillMaxWidth(), 
                                text = "确认提交",
                                onClick = {
                                confirm = false
                                runStep("正在提交…") {
                                    val response = member.request("member_submit", current.fields(link, ref?.sharePwd.orEmpty(), film, probe, id))
                                    message = response.optString("message").ifBlank { "投稿成功" }
                                    completed = true
                                }
                            },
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
}
