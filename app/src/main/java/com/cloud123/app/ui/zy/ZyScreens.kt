package com.cloud123.app.ui.zy

import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import androidx.compose.ui.text.style.TextOverflow
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.CloudSearch
import com.cloud123.app.ui.components.SelectionCheck
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cloud123.app.AppGraph
import com.cloud123.app.data.SaveResultPending
import com.cloud123.app.data.SharedLinkRef
import com.cloud123.app.data.zy.*
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.files.CloudFolderPickerSheet
import kotlinx.coroutines.*

private const val UNKNOWN_SAVE_TASK = "未知"

@Composable
internal fun ZyWindow(
    title: String,
    close: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    useFullScreenLayer: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val page: @Composable () -> Unit = {
        ZyPageContent(
            title = title,
            close = close,
            actions = actions,
            content = content,
        )
    }
    if (!useFullScreenLayer) {
        BackHandler { close() }
    }
    if (useFullScreenLayer) {
        FullScreenLayer(onClose = close) { page() }
    } else {
        page()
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
internal fun ZyScreen(
    onClose: () -> Unit,
    initialQuery: String = "",
    useFullScreenLayer: Boolean = true,
) {
    var showSettings by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf(initialQuery.trim()) }
    if (showSettings) {
        ZySettingsPage(onClose = { showSettings = false })
    } else {
        ZySearch(
            keyword = keyword,
            onKeyword = { keyword = it },
            onClose = onClose,
            onOpenSettings = { showSettings = true },
            useFullScreenLayer = useFullScreenLayer,
        )
    }
}

@Composable
private fun ZySettingsPage(onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { ZyPreferences(context) }
    var name by remember { mutableStateOf(prefs.name) }
    var picking by remember { mutableStateOf(false) }
    var points by remember { mutableStateOf(prefs.points.toString()) }
    var status by remember { mutableStateOf(prefs.status) }
    var note by remember { mutableStateOf(prefs.note) }
    var semi by remember { mutableStateOf(prefs.semiAuto) }
    val member = remember { ZyMember() }
    BackHandler { if (picking) picking = false else onClose() }
    if (picking) {
        OrganizeFolderPicker("选择转存目录", { picking = false }) { id, title ->
            prefs.setFolder(id, title); name = title; picking = false
        }
        return
    }
    FullScreenLayer(onClose = onClose) {
        ZySettingsContent(
            name = name,
            points = points,
            status = status,
            note = note,
            semi = semi,
            onClose = onClose,
            onPick = { picking = true },
            onSemi = { semi = it },
            onPoints = { points = it },
            onStatus = { status = it },
            onNote = { note = it.take(500) },
            onSave = { prefs.save(points.toInt(), status, semi, note); onClose() },
            memberPane = { MemberPane(member) },
        )
    }
}

@Composable
internal fun ZySearch(
    keyword: String,
    onKeyword: (String) -> Unit,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    useFullScreenLayer: Boolean = true,
) {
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
    ZyWindow(
        title = "臻影搜索",
        close = onClose,
        useFullScreenLayer = useFullScreenLayer,
        actions = {
            PageIconButton(onClick = onOpenSettings) {
                Icon(MiuixSymbols.settings, "臻影设置", Modifier.size(23.dp))
            }
        },
    ) {
        ZySearchContent(
            keyword = keyword,
            loading = loading,
            message = message,
            results = results,
            onKeyword = { onKeyword(it.take(120)) },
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
    val member = remember { ZyMember() }
    val scope = rememberCoroutineScope()
    var resources by remember { mutableStateOf<List<PanResource>>(emptyList()) }
    var message by remember { mutableStateOf("正在读取分享…") }
    var attempt by remember { mutableIntStateOf(0) }
    var pick by remember { mutableStateOf<PanResource?>(null) }
    var saving by remember { mutableStateOf<Pair<Long, String>?>(null) }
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

    fun transfer(row: PanResource, destinationId: String, destinationName: String) {
        if (saving != null) return
        val key = row.id to destinationId
        if (saved[key] == true) {
            message = "已转存到「$destinationName」"
            return
        }
        val taskId = pending[key]
        if (taskId == UNKNOWN_SAVE_TASK) {
            message = "该目录上次转存结果不明，请检查目标目录后再决定是否重试"
            return
        }
        saving = key
        scope.launch {
            try {
                if (taskId != null) {
                    message = "正在查询转存进度…"
                    AppGraph.sharedLinks.awaitSave(taskId)
                    unlocked[row.id]?.let { clearConfirmedPending(key, it) }
                    message = "已转存到「$destinationName」"
                } else {
                    message = "正在解锁分享…"
                    val ref = unlocked[row.id] ?: ZySite.ref(
                        member.request("pan_unlock", listOf("post_id" to row.id.toString())),
                    ).also { unlocked[row.id] = it }
                    message = "正在转存到「$destinationName」…"
                    val count = ZySite.save(ref, destinationId)
                    clearConfirmedPending(key, ref)
                    message = "已转存 $count 项到「$destinationName」"
                }
                pending.remove(key)
                saved[key] = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SaveResultPending) {
                pending[key] = e.taskId
                message = "转存已受理，结果尚未确认。请检查「$destinationName」后再决定是否重试。"
            } catch (e: Exception) {
                if (pending[key] == null && row.id in unlocked) {
                    pending[key] = UNKNOWN_SAVE_TASK
                }
                message = if (row.id in unlocked) {
                    "已解锁，转存结果未确认，请先检查「$destinationName」后再决定是否重试"
                } else {
                    e.message?.take(120) ?: "解锁失败"
                }
            } finally {
                saving = null
            }
        }
    }

    fun selectDestination(row: PanResource, destinationId: String, destinationName: String) {
        pick = null
        transfer(row, destinationId, destinationName)
    }

    MemberPane(member, showActions = false)

    LaunchedEffect(attempt) {
        try {
            resources = ZySite.resources(film)
            message = if (resources.isEmpty()) "该影片暂无 123 云盘分享" else "${resources.size} 条分享"
        } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "读取分享失败，请重试" }
    }
    ZyWindow(
        title = "臻影详情",
        close = { if (saving == null && pick == null) close() },
        actions = {
            PageIconButton(onClick = { attempt++ }, enabled = saving == null) {
                Icon(MiuixSymbols.refresh, "刷新分享", Modifier.size(23.dp))
            }
        },
    ) {
        Text(
            text = film.title,
            modifier = Modifier.fillMaxWidth().padding(top = Space.sm),
            fontSize = FontSize.title,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (resources.isNotEmpty()) {
            Text(
                "${resources.size} 条分享",
                modifier = Modifier.padding(top = Space.md, bottom = Space.xxs),
                fontSize = FontSize.sub,
                color = colors.onSurfaceVariantSummary,
            )
            if (message != "${resources.size} 条分享") {
                Text(message, fontSize = FontSize.footnote, color = colors.onSurfaceVariantSummary)
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = Space.xs, bottom = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(resources, key = { it.id }) { row ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(Space.md),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            Text(
                                row.title.ifBlank { film.title },
                                color = colors.onSurface,
                                fontSize = FontSize.headline,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (row.detail.isNotBlank()) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .background(colors.tertiaryContainer)
                                        .padding(horizontal = Space.sm, vertical = Space.xxs),
                                ) {
                                    Text(
                                        row.detail,
                                        color = colors.primary,
                                        fontSize = FontSize.caption,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (row.note.isNotBlank()) {
                                Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
                                    Text("备注", fontSize = FontSize.caption, color = colors.onSurfaceVariantSummary)
                                    Text(row.note, color = colors.onSurface, fontSize = FontSize.sub)
                                }
                            }
                            // 站点 date 自带「发布于 …」、points 自带「N 积分」，这里直接拼接，避免「日期 发布于」「积分 3 积分」重复。
                            val metadata = listOf(
                                row.author.takeIf { it.isNotBlank() }?.let { "发布者 $it" },
                                row.date.takeIf { it.isNotBlank() },
                                row.points.takeIf { it.isNotBlank() },
                            ).filterNotNull().joinToString(" · ")
                            if (metadata.isNotBlank()) {
                                Text(
                                    metadata,
                                    color = colors.onSurfaceVariantSummary,
                                    fontSize = FontSize.footnote,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val hasSaved = saved.entries.any { it.key.first == row.id && it.value }
                            val hasUnknown = pending.entries.any { it.key.first == row.id && it.value == UNKNOWN_SAVE_TASK }
                            val hasPending = pending.entries.any { it.key.first == row.id && it.value != UNKNOWN_SAVE_TASK }
                            Button(
                                onClick = {
                                    if (member.ready || row.id in unlocked) pick = row else member.visible = true
                                },
                                enabled = saving == null,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                            ) {
                                Text(
                                    when {
                                        saving?.first == row.id -> if (hasPending) "查询中…" else "转存中…"
                                        hasUnknown -> "结果不明（可重选目录）"
                                        hasPending -> "查询或转存到其他目录"
                                        hasSaved -> "已转存（可另存他处）"
                                        row.id in unlocked -> "选择目录并转存"
                                        else -> "解锁并转存"
                                    },
                                    color = colors.onPrimary,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = Space.xl),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    Icon(
                        MiuixSymbols.cloudFill,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = colors.onSurfaceVariantSummary,
                    )
                    Text(
                        message,
                        color = colors.onSurface,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    if (message == "该影片暂无 123 云盘分享") {
                        Text(
                            "暂无可转存的资源",
                            color = colors.onSurfaceVariantSummary,
                            fontSize = FontSize.footnote,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    pick?.let { row ->
        CloudFolderPickerSheet(
            title = "选择转存目录",
            confirmText = "转存到这里",
            onDismiss = { if (saving == null) pick = null },
            busy = saving != null,
            header = {
                Text(
                    "${row.title} · ${row.points.ifBlank { "站点未标明积分" }}",
                    fontSize = FontSize.caption,
                    color = colors.onSurfaceVariantSummary,
                )
            },
            onPick = { destinationId, destinationName ->
                selectDestination(row, destinationId, destinationName)
            },
        )
    }
}

@Composable
internal fun ZyPageContent(
    title: String,
    close: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    PageScaffold(
        title = title,
        onBack = close,
        modifier = Modifier.navigationBarsPadding().imePadding(),
        actions = actions,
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
    CloudSearch(
        query = keyword,
        onQueryChange = onKeyword,
        label = "搜索臻影站点的影片",
        onSearch = { search() },
        onSearchAction = search,
        horizontalInset = 0.dp,
    )
    Spacer(Modifier.height(14.dp))
    if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Text(message, color = colors.onSurfaceVariantSummary)
    if (results.isNotEmpty()) Text("站内结果 · ${results.size} 部", fontSize = FontSize.sub, color = colors.onSurfaceVariantSummary)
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
        title = "臻影设置",
        onBack = onClose,
        modifier = Modifier.navigationBarsPadding().imePadding(),
    ) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(
                "臻影账号",
                Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                fontSize = FontSize.headline,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs)) {
                    memberPane()
                    Text(
                        "123 云盘与臻影分别登录。切换云盘账号时请核对网页登录的臻影账号。",
                        Modifier.padding(vertical = Space.xs),
                        fontSize = FontSize.footnote,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }

            Text(
                "转存",
                Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                fontSize = FontSize.headline,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                ArrowPreference(
                    title = "默认转存目录",
                    summary = name,
                    startAction = {
                        Icon(
                            MiuixSymbols.folder,
                            contentDescription = null,
                            modifier = Modifier.padding(end = Space.sm).size(22.dp),
                            tint = colors.primary,
                        )
                    },
                    onClick = onPick,
                )
            }

            Text(
                "投稿默认值",
                Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                fontSize = FontSize.headline,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Card(Modifier.fillMaxWidth().padding(horizontal = Space.md)) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onSemi(!semi) }
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionCheck(selected = semi, onClick = { onSemi(!semi) })
                        Column(Modifier.weight(1f).padding(start = Space.xs)) {
                            Text("半自动投稿", color = colors.onSurface)
                            Text(
                                if (semi) "选择影片，核对资源标签后投稿。" else "匹配到唯一影片时自动填写，提交前可修改。",
                                color = colors.onSurfaceVariantSummary,
                                fontSize = FontSize.caption,
                            )
                        }
                    }
                    HorizontalDivider(
                        Modifier.padding(horizontal = Space.sm),
                        thickness = Control.hairline,
                        color = colors.dividerLine,
                    )
                    Column(Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm)) {
                        Points(points, onPoints)
                        Text(
                            "更新状态",
                            Modifier.padding(top = Space.sm, bottom = Space.xxs),
                            fontSize = FontSize.sub,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        ZyDraft.statuses.forEachIndexed { index, option ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onStatus(option) }
                                    .padding(vertical = Space.xxs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SelectionCheck(selected = status == option, onClick = { onStatus(option) })
                                Text(option, Modifier.padding(start = Space.xs), color = colors.onSurface)
                            }
                            if (index < ZyDraft.statuses.lastIndex) {
                                HorizontalDivider(thickness = Control.hairline, color = colors.dividerLine)
                            }
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth().padding(horizontal = Space.md).padding(top = Space.xs)) {
                TextField(
                    value = note,
                    onValueChange = onNote,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
                    minLines = 2,
                    label = "附加备注",
                    useLabelAsPlaceholder = false,
                )
            }
            Button(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                enabled = points.toIntOrNull() != null,
                colors = ButtonDefaults.buttonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = Space.md, vertical = Space.xs),
            ) { Text("保存默认值", color = colors.onPrimary) }
            Spacer(Modifier.height(Space.xxl))
        }
    }
}
