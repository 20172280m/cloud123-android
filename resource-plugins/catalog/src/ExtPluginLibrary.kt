package com.cloud123.app.ui.resource

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.*
import com.cloud123.app.ui.theme.MiuixSymbols
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val shelfNames = listOf("看过", "想看", "影片", "演员", "系列", "片商", "导演", "番号", "清单")
internal fun mergeFilms(a: List<ExtCatalogItem>, b: List<ExtCatalogItem>) = (a + b).distinctBy { it.storageKey }

/** 与网页账号分开的本机片单。备份仅含用户选择的内容，不包含插件配置或网页会话。 */
internal object PluginLibrary {
    private val prefs get() = AppGraph.appContext.getSharedPreferences("plugin_shelves", 0)
    private val key get() = ExtSourcePluginEngine.activeOrNull()?.id.orEmpty()
    var revision by mutableIntStateOf(0)
        private set
    private fun all() = JSONObject(prefs.getString(key, "{}") ?: "{}")
    private fun store(root: JSONObject) {
        prefs.edit().putString(key, root.toString()).apply()
        revision++
    }
    fun names() = all().keys().asSequence().filter { it != "看过" && it != "想看" }.sorted().toList()
    fun list(name: String) = ExtCatalogItemCodec.decodeList(all().optJSONArray(name)?.toString() ?: "[]")
    fun remove(name: String) { store(all().apply { remove(name) }) }
    fun rename(from: String, to: String) {
        require(to.isNotBlank() && to != "看过" && to != "想看" && to !in names())
        val root = all()
        root.put(to, root.getJSONArray(from))
        root.remove(from)
        store(root)
    }
    fun toggle(name: String, item: ExtCatalogItem) {
        val old = list(name)
        val without = old.filterNot { it.storageKey == item.storageKey }
        val next = if (old.size == without.size) listOf(item) + old else without
        val root = all().put(name, JSONArray(ExtCatalogItemCodec.encodeList(next)))
        if (next.size > without.size && name in listOf("看过", "想看")) {
            val other = if (name == "看过") "想看" else "看过"
            root.put(other, JSONArray(ExtCatalogItemCodec.encodeList(list(other).filterNot { it.storageKey == item.storageKey })))
        }
        store(root)
    }
    fun exportJson(): String = JSONObject().put("format", "yunhe-library-1").put("plugin", key)
        .put("actors", JSONArray(ResourceSourcePrefs.loadExtCatalogFollowedActorsJson().ifBlank { "[]" }))
        .put("collections", JSONArray(ResourceSourcePrefs.loadExtCatalogFollowedCollectionsJson().ifBlank { "[]" }))
        .put("shelves", all()).put("favorites", JSONArray(ExtCatalogItemCodec.encodeList(ExtCatalogStore.loadFavorites())))
        .put("history", JSONArray(ExtCatalogItemCodec.encodeList(ExtCatalogStore.loadHistory())))
        .put("queries", JSONArray(ExtCatalogStore.loadSearchHistory())).toString()

    fun importJson(text: String) {
        val raw = JSONObject(text)
        require(raw.getString("format") == "yunhe-library-1" && key.isNotEmpty() && raw.getString("plugin") == key)
        val plugin = requireNotNull(ExtSourcePluginEngine.activeOrNull())
        val origins = (plugin.allBaseUrls + plugin.webBaseUrl).map(::pluginOrigin).filter(String::isNotBlank)
        fun read(array: JSONArray): List<ExtCatalogItem> = ExtCatalogItemCodec.decodeList(array.toString()).also { rows ->
            require(rows.size == array.length() && rows.all { it.detailUrl.isBlank() || pluginOrigin(it.detailUrl) in origins })
        }
        fun followed(field: String, old: String, urlKey: String): String {
            val next = JSONArray(old.ifBlank { "[]" })
            val rows = raw.optJSONArray(field) ?: return next.toString()
            fun identity(obj: JSONObject) = obj.optString(urlKey).ifBlank { obj.getString("name") }
            val ids = (0 until next.length()).map { identity(next.getJSONObject(it)) }.toMutableSet()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val url = row.optString(urlKey)
                require(row.getString("name").isNotBlank() && (url.isBlank() || pluginOrigin(url) in origins))
                if (ids.add(identity(row)) && next.length() < 200) next.put(row)
            }
            return next.toString()
        }
        val actors = followed("actors", ResourceSourcePrefs.loadExtCatalogFollowedActorsJson(), "profileUrl")
        val collections = followed("collections", ResourceSourcePrefs.loadExtCatalogFollowedCollectionsJson(), "url")
        val favorites = mergeFilms(ExtCatalogStore.loadFavorites(), read(raw.getJSONArray("favorites")))
        val history = mergeFilms(ExtCatalogStore.loadHistory(), read(raw.getJSONArray("history")))
        val queries = raw.getJSONArray("queries")
        val words = (ExtCatalogStore.loadSearchHistory() + List(queries.length()) { queries.getString(it) }).distinct().take(30)
        val root = all()
        val imported = raw.getJSONObject("shelves")
        for (name in imported.keys()) {
            require(name.isNotBlank() && name.length <= 60)
            root.put(name, JSONArray(ExtCatalogItemCodec.encodeList(mergeFilms(list(name), read(imported.getJSONArray(name))))))
        }
        ResourceSourcePrefs.saveExtCatalogFollowedActorsJson(actors)
        ResourceSourcePrefs.saveExtCatalogFollowedCollectionsJson(collections)
        ResourceSourcePrefs.saveExtCatalogFavoritesJson(ExtCatalogItemCodec.encodeList(favorites.take(120)))
        ResourceSourcePrefs.saveExtCatalogHistoryJson(ExtCatalogItemCodec.encodeList(history.take(80)))
        ResourceSourcePrefs.saveExtSearchHistoryJson(JSONArray(words).toString())
        store(root)
    }
}

@Composable
internal fun PluginSaveSheet(item: ExtCatalogItem, close: () -> Unit) {
    val c = MiuixTheme.colorScheme
    var name by remember { mutableStateOf("") }
    val groups = remember(PluginLibrary.revision) { listOf("看过", "想看") + PluginLibrary.names() }
    OverlayDialog(show = true, title = "存入清单", onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            groups.forEach { group ->
                val selected = remember(group, PluginLibrary.revision) { PluginLibrary.list(group).any { it.storageKey == item.storageKey } }
                Row(Modifier.fillMaxWidth().clickable { PluginLibrary.toggle(group, item) }.padding(vertical = 10.dp)) {
                    Text(group, modifier = Modifier.weight(1f))
                    Text(if (selected) "已添加 ✓" else "添加", color = if (selected) c.primary else c.onSurfaceVariantSummary)
                }
            }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.onSurface.copy(alpha = 0.06f)).padding(12.dp)) {
                if (name.isEmpty()) Text("新建清单名称", color = c.onSurfaceVariantSummary, fontSize = 15.sp)
                BasicTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(color = c.onSurface, fontSize = 15.sp))
            }
            val clean = name.trim()
            val exists = clean in groups
            TextButton(text = when { clean.isEmpty() -> "完成"; exists -> "清单已存在"; else -> "新建并添加" },
                modifier = Modifier.fillMaxWidth(), enabled = !exists, onClick = {
                    if (clean.isNotEmpty()) PluginLibrary.toggle(clean, item)
                    close()
                }, colors = ButtonDefaults.textButtonColorsPrimary())
        }
    }
}

@Composable
internal fun PluginFavorites(bottom: Dp, onDetail: (ExtCatalogItem) -> Unit, onActor: (ExtCatalogActor, String) -> Unit,
    onCollection: (ExtCatalogCollection) -> Unit, onSearch: (String) -> Unit, toast: (String) -> Unit) {
    val c = MiuixTheme.colorScheme
    val accent = rememberExtAccentPalette()
    var tab by remember { mutableStateOf("影片") }
    var custom by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf("") }
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    BackHandler(enabled = custom.isNotBlank() && remove.isBlank() && !editing) { custom = "" }
    var section by remember { mutableStateOf("全部") }
    val rev = ResourceSourcePrefs.revision
    val local = PluginLibrary.revision
    val favorites = remember(rev) { ExtCatalogStore.loadFavorites() }
    val actors = remember(rev) { ExtCatalogStore.loadFollowedActors() }
    val collections = remember(rev) { ExtCatalogStore.loadFollowedCollections() }
    val groups = remember(local) { PluginLibrary.names() }
    val films = remember(tab, custom, local, rev, section) {
        when (tab) {
            "看过", "想看" -> PluginLibrary.list(tab)
            "清单" -> PluginLibrary.list(custom)
            else -> favorites
        }.filter { section == "全部" || matchesCatalogSection(it, section) }
    }
    PluginTabs(shelfNames, tab) { tab = it; custom = ""; section = "全部" }
    if (tab == "看过" || tab == "想看") Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { listOf("全部", "有码", "无码", "欧美", "FC2", "动漫").forEach { title ->
        ExtFilterPill(title, title == section, accent, onClick = { section = title })
    } }
    if (custom.isNotBlank()) Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹  $custom", modifier = Modifier.weight(1f).clickable { custom = "" }, color = accent.pink)
        Text("改名", modifier = Modifier.clickable { editName = custom; editing = true }.padding(8.dp), color = accent.pink, fontSize = 13.sp)
        Text("分享", modifier = Modifier.clickable {
            val body = (listOf(custom) + films.map { it.code.ifBlank { it.title } }).joinToString("\n")
            val intent = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, body) }
            runCatching { context.startActivity(Intent.createChooser(intent, "分享片单")) }.onFailure { toast("没有可用的分享应用") }
        }.padding(8.dp), color = accent.pink, fontSize = 13.sp)
        Text("删除", modifier = Modifier.clickable { remove = custom }.padding(8.dp), color = c.error, fontSize = 13.sp)
    }
    if (editing) OverlayDialog(show = true, title = "修改清单名称", onDismissRequest = { editing = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicTextField(value = editName, onValueChange = { editName = it.take(60) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().background(accent.surfaceSoft, RoundedCornerShape(12.dp)).padding(12.dp),
                textStyle = TextStyle(color = c.onSurface, fontSize = 16.sp))
            val target = editName.trim()
            TextButton(text = "保存", enabled = target.isNotBlank() && target !in groups && target !in listOf("看过", "想看"),
                modifier = Modifier.fillMaxWidth(), onClick = {
                    PluginLibrary.rename(custom, target); custom = target; editing = false
                })
        }
    }
    if (remove.isNotEmpty()) OverlayDialog(show = true, title = "删除本机清单「$remove」？", onDismissRequest = { remove = "" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { remove = "" })
            TextButton(text = "删除", modifier = Modifier.weight(1f), onClick = { PluginLibrary.remove(remove); custom = ""; remove = "" })
        }
    }
    key(tab, custom, section) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottom + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                tab == "演员" -> items(actors) { actor -> ShelfRow(actor.name) { onActor(actor, actor.profileUrl) } }
                tab == "清单" && custom.isEmpty() -> items(groups) { name -> ShelfRow(name) { custom = name } }
                tab in listOf("系列", "片商", "导演", "番号") -> {
                    val matching = collections.filter { if (tab == "片商") it.kindLabel in listOf("片商", "制作商", "发行商", "厂商", "制作") else it.kindLabel.contains(tab) }
                    items(matching) { collection -> ShelfRow(collection.name) { onCollection(collection) } }
                    if (tab == "番号") items(favorites.map { it.code }.filter { it.isNotBlank() }.distinct()) { code -> ShelfRow(code) { onSearch(code) } }
                }
                else -> items(films, key = { it.storageKey }) { item ->
                    ExtDualPreviewCard(item = item, isFavorite = favorites.any { it.storageKey == item.storageKey }, accent = accent,
                        rankNumber = null, onClick = { onDetail(item) }, onToggleFavorite = {
                            toast(if (ExtCatalogStore.toggleFavorite(item)) "已收藏" else "已取消收藏")
                        })
                }
            }
            item {
                Text(if (tab == "清单" && custom.isBlank()) "在影片详情页点清单图标，可新建片单。" else "本机收藏 · $tab",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize = 13.sp, color = c.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
internal fun ShelfRow(name: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = MiuixTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
        Icon(MiuixSymbols.chevronForward, null, modifier = Modifier.size(17.dp))
    }
}
