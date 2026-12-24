package com.cloud123.app.ui.zy

import com.cloud123.app.ui.theme.MiuixSymbols
import androidx.compose.ui.text.style.TextOverflow
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.components.FullScreenLayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.data.SaveResultPending
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.zy.*
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import kotlinx.coroutines.*

private const val UNKNOWN_SAVE_TASK = "未知"

@Composable
internal fun ZyWindow(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    FullScreenLayer(onClose = close) {
        ZyPageContent(
            title = title,
            close = close,
            content = content,
        )
    }
}

@Composable
internal fun ZyChoice(title: String, values: List<String>, selected: Collection<String>, onClick: (String) -> Unit) {
    Text(title, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { option -> Button(
            onClick = { onClick(option) },
            colors = if (option in selected) ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer) else ButtonDefaults.buttonColors(),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) { Text(option, color = if (option in selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface) } }
    }
}

@Composable
internal fun Points(value: String, update: (String) -> Unit) {
    TextField(
        value = value,
        onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) update(it) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = "解锁积分",
        useLabelAsPlaceholder = false,
    )
}

@Composable
internal fun ZySettings(onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { ZyPreferences(context) }
    var name by remember { mutableStateOf(prefs.name) }
    var picking by remember { mutableStateOf(false) }
    var points by remember { mutableStateOf(prefs.points.toString()) }
    var status by remember { mutableStateOf(prefs.status) }
    var note by remember { mutableStateOf(prefs.note) }
    var semi by remember { mutableStateOf(prefs.semiAuto) }
    val member = remember { ZyMember() }
    var search by remember { mutableStateOf(false) }
    BackHandler { if (picking) picking = false else onClose() }
    if (picking) {
        OrganizeFolderPicker("选择转存目录", { picking = false }) { id, title ->
            prefs.setFolder(id, title); name = title; picking = false
        }
        return
    }
    ZySettingsContent(
        name = name,
        points = points,
        status = status,
        note = note,
        semi = semi,
        onClose = onClose,
        onSearch = { search = true },
        onPick = { picking = true },
        onSemi = { semi = it },
        onPoints = { points = it },
        onStatus = { status = it },
        onNote = { note = it.take(500) },
        onSave = { prefs.save(points.toInt(), status, semi, note); onClose() },
        memberPane = { MemberPane(member) },
    )
    if (search) ZySearch("") { search = false }
}

@Composable
internal fun ZySearch(initial: String, onClose: () -> Unit) {
    var keyword by remember { mutableStateOf(initial.trim()) }
    var query by remember { mutableStateOf(keyword) }
    var attempt by remember { mutableIntStateOf(0) }
    var film by remember { mutableStateOf<Film?>(null) }
    var results by remember { mutableStateOf<List<Film>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(query, attempt) {
        if (query.isBlank()) return@LaunchedEffect
        results = emptyList(); loading = true; message = ""
        try {
            results = ZySite.search(query)
            if (results.isEmpty()) message = "没有找到相关影片"
        } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "臻影搜索失败，请检查网络后重试" } finally { loading = false }
    }
    ZyWindow("臻影搜索", onClose) {
        ZySearchContent(
            keyword = keyword,
            loading = loading,
            message = message,
            results = results,
            onKeyword = { keyword = it.take(120) },
            onSearch = { query = keyword.trim(); attempt++ },
            onFilm = { film = it },
            itemFor = { result ->
                var item by remember(result) { mutableStateOf(result) }
                LaunchedEffect(result) {
                    try { item = ZySite.enrich(result) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* 仍可点进影片 */ }
                }
                item
            },
        )
    }
    film?.let { FilmShares(it) { film = null } }
}

@Composable
private fun FilmShares(film: Film, close: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current
    val prefs = remember { ZyPreferences(context) }
    val member = remember { ZyMember() }
    val scope = rememberCoroutineScope()
    var resources by remember { mutableStateOf<List<PanResource>>(emptyList()) }
    var message by remember { mutableStateOf("正在读取分享…") }
    var attempt by remember { mutableIntStateOf(0) }
    var pick by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(prefs.folder) }
    var name by remember { mutableStateOf(prefs.name) }
    var confirm by remember { mutableStateOf<PanResource?>(null) }
    var saving by remember { mutableStateOf<Long?>(null) }
    val unlocked = remember { mutableStateMapOf<Long, SharedLinkRef>() }
    val pending = remember { mutableStateMapOf<Pair<Long, String>, String>() }
    val saved = remember { mutableStateMapOf<Pair<Long, String>, Boolean>() }

    fun clearConfirmedPending(key: Pair<Long, String>, ref: SharedLinkRef) {
        try {
            AppGraph.sharedLinks.clearSavePending(ref.shareKey)
        } catch (failure: Exception) {
            pending[key] = UNKNOWN_SAVE_TASK
            throw failure
        }
    }

    fun transfer(row: PanResource) {
        if (saving != null) return
        val id = row.id to target
        if (saved[id] == true) return
        val taskId = pending[id]
        if (taskId == UNKNOWN_SAVE_TASK) {
            message = "该目录上次转存结果不明，请检查目标目录后再决定是否重试"
            return
        }
        val folderName = name
        saving = row.id
        scope.launch {
            try {
                if (taskId != null) {
                    message = "正在查询转存进度…"
                    AppGraph.sharedLinks.awaitSave(taskId)
                    unlocked[row.id]?.let { clearConfirmedPending(id, it) }
                    message = "已转存到「$folderName」"
                } else {
                    message = "正在读取分享…"
                    val ref = unlocked[row.id] ?: ZySite.ref(member.request("pan_unlock", listOf("post_id" to row.id.toString())))
                        .also { unlocked[row.id] = it }
                    message = "正在转存到「$folderName」…"
                    val count = ZySite.save(ref, id.second)
                    clearConfirmedPending(id, ref)
                    message = "已转存 $count 项到「$folderName」"
                }
                pending.remove(id)
                saved[id] = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SaveResultPending) {
                pending[id] = e.taskId
                message = "转存已受理，结果尚未确认。可查询进度或查看「$folderName」。"
            } catch (e: Exception) {
                if (pending[id] == null && row.id in unlocked) {
                    pending[id] = UNKNOWN_SAVE_TASK
                }
                message = if (row.id in unlocked) "已解锁，转存结果未确认，请先检查「$folderName」后再决定是否重试" else e.message?.take(120) ?: "解锁失败"
            } finally { saving = null }
        }
    }

    LaunchedEffect(attempt) {
        try {
            resources = ZySite.resources(film)
            message = if (resources.isEmpty()) "该影片暂无 123 云盘分享" else "${resources.size} 条分享"
        } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "读取分享失败，请重试" }
    }
    ZyWindow(film.title, { if (saving == null) close() }) {
        MemberPane(member)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                text = "转存至「$name」",
                onClick = { pick = true },
                enabled = saving == null,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                text = "刷新",
                onClick = { attempt++ },
                enabled = saving == null,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        Text(message, color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(resources, key = { it.id }) { row ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surface).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.title.ifBlank { film.title }, color = colors.onSurface, fontWeight = FontWeight.Bold)
                    if (row.detail.isNotEmpty()) Text(row.detail, color = colors.primary)
                    if (row.note.isNotEmpty()) Text(row.note, color = colors.onSurface, fontSize = 14.sp)
                    Text(listOf(row.author, row.date, row.points).filter { it.isNotBlank() }.joinToString(" · "), color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
                    val id = row.id to target
                    Button(
                        onClick = { if (id in pending) transfer(row) else confirm = row },
                        enabled = saving == null && saved[id] != true && (id in pending || member.ready || row.id in unlocked),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(when {
                            saving == row.id -> if (id in pending) "查询中…" else "转存中…"
                            saved[id] == true -> "已转存"
                            pending[id] == UNKNOWN_SAVE_TASK -> "结果不明"
                            id in pending -> "查询转存进度"
                            row.id in unlocked -> "转存"
                            else -> "解锁并转存"
                        }, color = MiuixTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
    if (pick) FullScreenLayer(onClose = { pick = false }) {
        OrganizeFolderPicker("选择转存目录", { pick = false }) { id, title -> target = id; name = title; prefs.setFolder(id, title); pick = false }
    }
    confirm?.let { row ->
        val known = row.id in unlocked
        val cost = row.points.ifBlank { "站点没有标明积分，请先在官网确认" }
        OverlayDialog(
            show = true,
            title = if (known) "确认转存" else "确认解锁并转存",
            onDismissRequest = { confirm = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("${row.title}\n${if (known) "已解锁" else "站点积分 · $cost"}\n将分享内的全部文件转存到「$name」。")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { confirm = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = if (known) "转存" else "解锁并转存",
                            onClick = {
                            confirm = null
                            transfer(row)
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

@Composable
internal fun ZyPageContent(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PageScaffold(
        title = title,
        onBack = close,
        modifier = Modifier.navigationBarsPadding().imePadding(),
    ) {

        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), content = content)
    }
}

@Composable
internal fun ColumnScope.ZySearchContent(
    keyword: String,
    loading: Boolean,
    message: String,
    results: List<Film>,
    onKeyword: (String) -> Unit,
    onSearch: () -> Unit,
    onFilm: (Film) -> Unit,
    itemFor: @Composable (Film) -> Film,
) {
    val colors = MiuixTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val search: () -> Unit = { if (keyword.isNotBlank()) { onSearch(); keyboard?.hide() } }
    TextField(
        value = keyword,
        onValueChange = onKeyword,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        trailingIcon = { IconButton(search) { Icon(MiuixSymbols.search, "搜索") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        label = "搜索臻影站点的影片",
        useLabelAsPlaceholder = false,
    )
    Spacer(Modifier.height(14.dp))
    if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Text(message, color = colors.onSurfaceVariantSummary)
    if (results.isNotEmpty()) Text("站内结果 · ${results.size} 部", fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(results, key = { it.id }) { result ->
            val item = itemFor(result)
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = item.title,
                    summary = listOf(item.label, item.year).filter { it.isNotBlank() }.joinToString(" · "),
                    startAction = {
                        AsyncImage(
                            item.poster, null, Modifier.padding(end = 14.dp).size(60.dp, 84.dp).squircleClip(9.dp),
                            contentScale = ContentScale.Crop,
                        )
                    },
                    endActions = { Text("查看分享", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { onFilm(item) },
                )
            }
        }
    }
}

@Composable
internal fun ZySettingsContent(
    name: String,
    points: String,
    status: String,
    note: String,
    semi: Boolean,
    onClose: () -> Unit,
    onSearch: () -> Unit,
    onPick: () -> Unit,
    onSemi: (Boolean) -> Unit,
    onPoints: (String) -> Unit,
    onStatus: (String) -> Unit,
    onNote: (String) -> Unit,
    onSave: () -> Unit,
    memberPane: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    PageScaffold(
        title = "臻影站点",
        onBack = onClose,
        modifier = Modifier.navigationBarsPadding().imePadding().padding(horizontal = 16.dp),
        actions = {
            TextButton(
                text = "搜影片",
                onClick = onSearch,
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        },
    ) {

        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            memberPane()
            Text("123 云盘与臻影分别登录。切换云盘账号时请核对网页登录的臻影账号。", fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
            HorizontalDivider()
            Text("转存", color = colors.onSurface, fontWeight = FontWeight.Bold)
            Button(
                onClick = onPick,
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { Text("转存文件夹 · $name") }
            Text("投稿默认值", color = colors.onSurface, fontWeight = FontWeight.Bold)
            ZyChoice("投稿方式", listOf("自动", "半自动"), listOf(if (semi) "半自动" else "自动")) { onSemi(it == "半自动") }
            Text(if (semi) "选择影片，核对资源标签后投稿。" else "匹配到唯一影片时自动填写，提交前可修改。",
                color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
            Points(points, onPoints)
            ZyChoice("更新状态", ZyDraft.statuses, listOf(status)) { onStatus(it) }
            TextField(
                value = note,
                onValueChange = onNote,
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                label = "附加备注",
                useLabelAsPlaceholder = false,
            )
            Button(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
                enabled = points.toIntOrNull() != null,
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) { Text("保存默认值", color = MiuixTheme.colorScheme.onPrimary) }
            Spacer(Modifier.height(18.dp))
        }
    }
}
