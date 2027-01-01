package com.cloud123.app.ui.resource

import com.cloud123.app.ui.share.relativeShareAge
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.MiuixSymbols as S
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val colors @Composable get() = MiuixTheme.colorScheme
private val ink @Composable get() = colors.onSurface
private val muted @Composable get() = colors.onSurfaceVariantSummary
private val card @Composable get() = if (colors.surface.luminance() < .45f) lerp(colors.surface, Color.White, .075f) else Color.White

internal enum class ShelfPage(val label: String) { MAIN("资源库"), RECENT("最近浏览"), SUBSCRIPTIONS("我的订阅"), RESULTS("搜索结果") }
internal class ResourceHomeState {
    var page by mutableStateOf(ShelfPage.MAIN)
    var text by mutableStateOf("")
    var filter by mutableStateOf("")
    var query by mutableStateOf("")
    var generation by mutableIntStateOf(0)
    val found = mutableStateMapOf<String, List<ShelfItem>>()
    val errors = mutableStateMapOf<String, String>()
    val scroll = LazyListState()
    fun clear() { query = ""; found.clear(); errors.clear(); generation++ }
}

private suspend fun <T> feedCall(action: suspend () -> T): Result<T> = try {
    Result.success(withContext(Dispatchers.IO) { action() })
} catch (e: CancellationException) { throw e }
catch (e: LinkageError) { Result.failure(e) }
catch (e: Exception) { Result.failure(e) }

@Composable
internal fun ResourceHome(state: ResourceHomeState, bottom: Dp, enabled: List<ResourcePackage>, none: Boolean,
    ready: Boolean, busy: Boolean, message: String, choose: () -> Unit, manage: () -> Unit,
    openPlugin: (String) -> Unit, openItem: (ShelfItem) -> Unit) {
    val app = LocalContext.current.applicationContext
    val focus = LocalFocusManager.current
    val shelf = remember { ResourceShelf(app) }
    val names = remember(enabled) { enabled.associate { it.id to it.displayName } }
    val lumen = remember(LumenCredentialStore.revision) { LumenCredentialStore.loadBaseUrl() }
    fun visible(item: ShelfItem) = item.owner in names && (item.owner != "lumen" || item.ref == lumen)
    fun module(pkg: ResourcePackage) = ResourcePluginStore.load(app, pkg) as? ResourceFeed
    var catalog by remember(enabled) { mutableStateOf<ResourceFeed?>(null) }
    var history by remember(enabled) { mutableStateOf(emptyList<ShelfItem>()) }
    LaunchedEffect(enabled, ResourceSourcePrefs.revision) {
        val pkg = enabled.find { it.id == "catalog" } ?: return@LaunchedEffect
        catalog = feedCall { module(pkg) }.getOrNull()
        history = feedCall { catalog?.existingHistory().orEmpty() }.getOrDefault(emptyList())
    }
    val recent = remember(shelf.recent, history, names, lumen) {
        (shelf.recent.filter(::visible) + history.mapIndexed { i, item ->
            item.copy(changed = if (i == 0) shelf.catalogTime else -i.toLong())
        }).sortedByDescending { it.changed }.take(80)
    }
    val subscriptions = shelf.follows.filter(::visible)
    var refresh by remember { mutableIntStateOf(0) }
    var updating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf("") }
    LaunchedEffect(enabled, refresh) {
        updating = false
        if (subscriptions.isEmpty() || (refresh == 0 && System.currentTimeMillis() - shelf.lastChecked in 0..1_800_000L)) return@LaunchedEffect
        updating = true
        failed = ""
        val requests = subscriptions.groupBy { it.owner }.map { (owner, entries) -> async {
            val result = feedCall { requireNotNull(module(enabled.first { it.id == owner })).updates(entries) }
            result.getOrNull()?.let(shelf::refresh)
            if (result.isFailure) names[owner] else null
        } }
        failed = requests.awaitAll().filterNotNull().joinToString("、")
        shelf.lastChecked = System.currentTimeMillis()
        updating = false
    }
    var filtering by remember { mutableStateOf(false) }
    val sources = enabled.filter { state.filter.isEmpty() || it.id == state.filter }
    val page = state.page
    val main = page == ShelfPage.MAIN
    fun leave() { focus.clearFocus(); state.clear(); state.text = ""; state.page = ShelfPage.MAIN }
    fun submit() {
        val value = state.text.trim()
        if (value.isBlank()) { leave(); return }
        focus.clearFocus()
        state.clear(); state.query = value; state.page = ShelfPage.RESULTS
    }
    BackHandler(!main || state.text.isNotEmpty()) { leave() }
    LaunchedEffect(enabled, ready) {
        if (ready && state.filter !in names) state.filter = ""
        if (ready && enabled.isEmpty()) leave()
    }
    LaunchedEffect(state.generation, sources) {
        val query = state.query
        if (query.isBlank()) return@LaunchedEffect
        sources.forEach { pkg ->
            if (pkg.id !in state.found && pkg.id !in state.errors) launch {
                val result = feedCall { module(pkg)?.find(query) }
                ensureActive()
                val rows = result.getOrNull()
                if (rows != null) state.found[pkg.id] = rows
                else state.errors[pkg.id] = when {
                    result.isSuccess -> "导入新版插件后可搜索"
                    result.exceptionOrNull() is IllegalStateException -> result.exceptionOrNull()?.message?.takeIf { it.startsWith("请先") } ?: "请检查插件设置"
                    else -> "暂时无法搜索，请检查网络或插件设置"
                }
            }
        }
    }
    val searchBar = main || page == ShelfPage.RESULTS
    Column(Modifier.fillMaxSize().background(colors.surface).statusBarsPadding().padding(horizontal = 17.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!main) PluginAction(S.chevronBackward, "返回资源库", click = ::leave)
            Text(page.label, modifier = Modifier.weight(1f), fontSize = if (main) 28.sp else 22.sp, fontWeight = FontWeight.Bold, color = ink)
            if (main) {
                PluginAction(S.add, "导入插件", !busy, click = choose)
                PluginAction(S.tune, "插件管理", !busy, click = manage)
            } else if (page == ShelfPage.SUBSCRIPTIONS && subscriptions.isNotEmpty()) {
                if (updating) CircularProgressIndicator(size = 20.dp) else PluginAction(S.refresh, "刷新订阅") { refresh++ }
            }
        }
        if (ready && enabled.isNotEmpty() && searchBar) {
            ShelfSearch(state, names[state.filter], ::submit, ::leave) { filtering = true }
        }
        val listState = if (main) state.scroll else key(page, state.generation) { rememberLazyListState() }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = bottom + 20.dp)) {
            if (!ready || busy) item { Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            if (ready && enabled.isEmpty()) item { EmptyLibrary(none, if (none) choose else manage) }
            else if (ready) when (page) {
                ShelfPage.MAIN -> {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            enabled.forEach { pkg ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable(enabled = !busy) { openPlugin(pkg.id) }
                                    .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    PluginLogo(pkg.id, 52)
                                    Text(pkg.displayName, color = ink, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                }
                            }
                            repeat((5 - enabled.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    item {
                        ShelfHeading("最近浏览", "全部") { state.page = ShelfPage.RECENT }
                        if (recent.isEmpty()) ShelfHint("打开作品详情后，最近浏览会显示在这里")
                        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            recent.take(3).forEach { item ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { openItem(item) }) {
                                    ShelfCover(item, catalog, Modifier.fillMaxWidth().aspectRatio(.76f))
                                    Text(item.title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                    Text(names[item.owner].orEmpty(), color = muted, fontSize = 12.sp)
                                }
                            }
                            repeat((3 - recent.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(18.dp))
                        ShelfHeading("订阅更新", "我的订阅") { state.page = ShelfPage.SUBSCRIPTIONS }
                        if (subscriptions.isEmpty()) ShelfHint("在搜索结果或最近浏览中订阅作品，跟进更新")
                        else PluginGroup {
                            subscriptions.take(3).forEachIndexed { i, item ->
                                if (i > 0) PluginDivider(116)
                                ShelfLine(item, names[item.owner].orEmpty(), catalog, openItem, null, null)
                            }
                        }
                    }
                }
                ShelfPage.RESULTS -> {
                    for (source in sources) {
                        val rows = state.found[source.id]
                        item { ShelfHeading(source.displayName, "") {} }
                        val error = state.errors[source.id]
                        if (rows.isNullOrEmpty()) item { ShelfHint(error ?: if (rows == null) "搜索中…" else "没有找到相关内容") }
                        else items(rows) { item -> ShelfLine(item, source.displayName, catalog, openItem, subscriptions, shelf::follow) }
                    }
                }
                else -> {
                    val subscribed = page == ShelfPage.SUBSCRIPTIONS
                    val rows = if (subscribed) subscriptions else recent
                    if (subscribed && failed.isNotEmpty()) item { PluginNote(failed + " 暂时无法刷新，已保留上次结果", true) }
                    if (rows.isEmpty()) item { ShelfHint(if (subscribed) "暂无订阅，可从最近浏览或搜索结果添加" else "还没有浏览记录") }
                    items(rows, key = { it.key.toString() }) { item -> ShelfLine(item, names[item.owner].orEmpty(), catalog, openItem, subscriptions, shelf::follow) }
                }
            }
            if (message.isNotBlank() && !busy && main) item { PluginNote(message) }
        }
    }
    if (filtering) AppSheet(onDismiss = { filtering = false }) {
        Text("搜索范围", fontSize = 20.sp, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
        for ((id, label) in mapOf("" to "全部已启用插件") + names) {
            PluginLine(null, label, selected = state.filter == id) {
                filtering = false; state.filter = id
                if (state.text.isNotBlank()) submit()
            }
        }
    }
}

@Composable
private fun ShelfSearch(state: ResourceHomeState, label: String?, submit: () -> Unit, clear: () -> Unit, filter: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(card).padding(start = 7.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PluginAction(S.search, "搜索", click = submit)
        BasicTextField(value = state.text, onValueChange = { state.text = it }, singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = ink), cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.weight(1f).heightIn(min = 47.dp), decorationBox = { input ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) Text(if (label == null) "在所有插件中搜索" else "在" + label + "中搜索",
                        color = muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (state.text.isNotEmpty()) PluginAction(S.close1, "清空搜索", click = clear)
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = filter), contentAlignment = Alignment.Center) {
            Icon(S.filter, "搜索范围", Modifier.size(18.dp), tint = if (label == null) muted else colors.primary)
        }
    }
}

@Composable
private fun ShelfHeading(title: String, action: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action.isNotEmpty()) Row(Modifier.clip(CircleShape).clickable(onClick = click).padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(action, color = muted, fontSize = 13.sp)
            Icon(S.chevronForward, null, Modifier.padding(start = 6.dp).size(12.dp), tint = muted)
        }
    }
}

@Composable
private fun ShelfCover(item: ShelfItem, catalog: ResourceFeed?, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(colors.primary.copy(.075f)), contentAlignment = Alignment.Center) {
        Icon(if (item.link == null) S.movie else S.link, null, Modifier.size(24.dp), tint = colors.primary.copy(.6f))
        if (item.cover.isNotBlank()) {
            if (item.owner == "catalog") catalog?.Cover(item, Modifier.fillMaxSize())
            else AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun ShelfLine(item: ShelfItem, label: String, catalog: ResourceFeed?, open: (ShelfItem) -> Unit,
    subscriptions: List<ShelfItem>?, follow: ((ShelfItem) -> Unit)?) {
    val preview = subscriptions == null
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).clickable { open(item) }
        .padding(horizontal = if (preview) 13.dp else 3.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ShelfCover(item, catalog, Modifier.size(if (preview) 91.dp else 61.dp, if (preview) 58.dp else 72.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(label, item.status).filter(String::isNotBlank).joinToString("   "), color = muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        }
        if (preview) {
            val time = relativeShareAge(item.changed)
            Text(time, fontSize = 12.sp, color = muted, maxLines = 1, modifier = Modifier.widthIn(max = 72.dp), overflow = TextOverflow.Ellipsis)
        } else if (item.subscribable && follow != null) {
            val following = subscriptions.orEmpty().any { it.key == item.key }
            Text(if (following) "已订阅" else "订阅", color = if (following) muted else colors.primary, fontSize = 13.sp,
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = if (following) "取消订阅" else "订阅") { follow(item) }
                    .padding(vertical = 13.dp, horizontal = 10.dp))
        } else Icon(S.chevronForward, null, Modifier.size(14.dp), tint = muted)
    }
}

@Composable
private fun ShelfHint(text: String) {
    Text(text, color = muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.fillMaxWidth()
        .background(card, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 22.dp))
}

@Composable
private fun EmptyLibrary(none: Boolean, click: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(S.appData, null, Modifier.size(86.dp).background(colors.primary.copy(.1f), RoundedCornerShape(28.dp)).padding(22.dp), tint = colors.primary)
        Text(if (none) "添加你的第一个插件" else "插件已全部停用", fontSize = 21.sp, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp))
        Text(if (none) "选择云合 .yhp 插件或 ZIP 合集" else "在插件管理中启用需要的插件", color = muted, fontSize = 14.sp,
            modifier = Modifier.padding(vertical = 16.dp))
        Text(if (none) "导入插件" else "插件管理", color = colors.onPrimary, fontSize = 16.sp,
            modifier = Modifier.clip(CircleShape).background(colors.primary).clickable(onClick = click).padding(horizontal = 30.dp, vertical = 13.dp))
    }
}
