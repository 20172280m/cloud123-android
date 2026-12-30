package com.cloud123.app.ui.resource

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.cloud123.app.core.*
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.SharedPlaybackPlaylist
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.theme.MiuixSymbols as S
import kotlinx.coroutines.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.BufferedInputStream
import java.util.zip.ZipInputStream

private val primary @Composable get() = MiuixTheme.colorScheme.primary
private val ink @Composable get() = MiuixTheme.colorScheme.onSurface
private val muted @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val panel @Composable get() = MiuixTheme.colorScheme.background
private val registry = ResourcePluginStore

private fun importResource(ctx: Context, uri: Uri, accept: (String) -> Unit) {
    BufferedInputStream(requireNotNull(ctx.contentResolver.openInputStream(uri)) { "无法打开文件" }).use { stream ->
        stream.mark(8)
        val zip = stream.read() == 80 && stream.read() == 75
        stream.reset()
        if (!zip) {
            accept(registry.install(ctx, readPackageBytes(stream)).name)
            return
        }
        ZipInputStream(stream).use { archive ->
            var count = 0
            var seen = 0
            var size = 0L
            while (true) {
                val entry = archive.nextEntry ?: break
                require(++seen <= 40) { "合集中条目过多" }
                if (entry.isDirectory) continue
                require(entry.name.endsWith(".yhp", true)) { "请选择仅含 .yhp 文件的插件合集" }
                val bytes = readPackageBytes(archive)
                size += bytes.size
                require(++count <= 20 && size <= 64 * 1024 * 1024) { "插件合集过大" }
                accept(registry.install(ctx, bytes).name)
            }
            require(count > 0) { "压缩包里没有插件" }
        }
    }
}

@Composable
private fun PluginIcon(info: ResourcePackage) {
    val (icon, tint) = when(info.id) {
        "mikan" -> S.tv to Color(0xffef9145)
        "hgeme" -> S.movie to Color(0xff5089f5)
        "lumen" -> S.visionSpark to Color(0xff9869ed)
        "magnet" -> S.search to Color(0xff11a98e)
        "catalog" -> S.gridView to Color(0xffd9618d)
        else -> S.appData to primary
    }
    Box(Modifier.size(46.dp).background(tint.copy(alpha = .13f), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(25.dp), tint = tint)
    }
}

@Composable
private fun SmallAction(symbol: ImageVector, label: String, click: () -> Unit) {
    Box(Modifier.size(43.dp).clip(CircleShape).clickable(onClick = click), contentAlignment = Alignment.Center) {
        Icon(symbol, label, Modifier.size(21.dp), tint = ink)
    }
}

@Composable
internal fun PluginLibrary(
    bottom: Dp,
    transfer: (CloudProvider) -> Unit,
    play: (ResourceSearchItem, () -> Unit) -> Unit,
    open: Boolean,
    show: (Boolean) -> Unit,
    playShared: (SharedPlaybackPlaylist) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var change by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf(emptyList<ResourcePackage>()) }
    var managing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(if (open) ResourceLibrarySessionState.selectedId else "") }
    var configuring by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<ResourcePackage?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf<ResourceSearchItem?>(null) }
    var message by remember { mutableStateOf("") }
    val enabled = remember(installed, change) { installed.filter { registry.enabled(app,it.id) } }
    fun notice(text: String) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    fun enter(id: String) {
        selected = id
        ResourceLibrarySessionState.selectedId = id
        ResourceLibrarySessionState.pluginOpen = id.isNotEmpty()
        show(id.isNotEmpty())
    }
    fun close() { configuring = false; search = ""; enter("") }
    LaunchedEffect(change) {
        val packages = withContext(Dispatchers.IO) { registry.list(app) }
        installed = packages
        ready = true
        if (selected.isNotEmpty() && packages.none { it.id == selected && registry.enabled(app, it.id) }) close()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty() || busy) return@rememberLauncherForActivityResult
        busy = true
        message = "正在验证插件签名…"
        scope.launch {
            try {
                val imported = mutableListOf<String>()
                val errors = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    for (uri in uris.distinct().take(20)) {
                        try { importResource(app, uri) { imported.add(it) } }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { errors.add(e.message ?: "无法导入此文件") }
                        catch (_: LinkageError) { errors.add("插件与此版本不兼容") }
                    }
                }
                change++
                message = listOfNotNull(if (imported.isNotEmpty()) "已导入 ${imported.size} 个插件" else null, errors.firstOrNull()).joinToString("，")
                notice(message)
            } finally { busy = false }
        }
    }
    fun choose() { if (!busy) picker.launch(arrayOf("*/*")) }
    val active = installed.find { it.id == selected }
    var runtime by remember(active) { mutableStateOf<ResourcePlugin?>(null) }
    LaunchedEffect(active) {
        if (active != null) {
            try {
                runtime = withContext(Dispatchers.IO) { registry.load(app, active) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice("插件无法加载，请重新导入"); close() }
            catch (_: LinkageError) { notice("插件与当前云合不兼容"); close() }
        }
    }
    BackHandler(enabled = (managing || open) && menu == null && saving == null) {
        if (configuring) configuring = false else if (open) close() else managing = false
    }
    if (active != null && open) {
        val module = runtime
        val host = ResourcePluginHost(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 10.dp,
            ::close, ::notice, transfer, play,
            pick = { item -> if (ResourceSourcePrefs.loadMagnetPlan()?.mode == MagnetMode.MANUAL) saving = item
                else play(item) { saving = item } },
            save = { saving = it },
            search = { query ->
                if (enabled.any { it.id == "magnet" }) { search = query; enter("magnet") }
                else notice("请先导入并启用磁力搜索插件")
            }, searchQuery = search, consumeQuery = { search = "" }, playShared = playShared)
        key(active.id, active.code) {
            if (module == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else if (configuring) module.Settings { configuring = false }
            else if (active.id == "catalog") module.Content(host)
            else Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallAction(S.chevronBackward, "返回资源库", ::close)
                    Text(active.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink, modifier = Modifier.weight(1f))
                    SmallAction(S.settings, "插件设置") { configuring = true }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { module.Content(host) }
            }
        }
        saving?.let { item -> SaveMagnetSheet(item = item, onDismiss = { saving = null }, onSaved = { p, msg ->
            saving = null; notice(msg); transfer(p)
        }) }
        return
    }
    val items = if (managing) installed else enabled
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
            if (managing) SmallAction(S.chevronBackward, "返回资源库") { managing = false }
            Text(if (managing) "插件管理" else "资源库", color = ink, fontSize = if (managing) 21.sp else 26.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 4.dp))
            SmallAction(S.add, "导入插件", ::choose)
            if (!managing) SmallAction(S.tune, "插件管理") { managing = true }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
            if (!ready || busy) Box(Modifier.fillMaxWidth().height(86.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            if (ready && items.isEmpty()) {
                val none = installed.isEmpty()
                Column(Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(S.appData, null, Modifier.size(88.dp).background(primary.copy(alpha = .1f), RoundedCornerShape(28.dp)).padding(22.dp), tint = primary)
                    Text(if (none) "添加你的第一个插件" else "插件已全部停用", fontSize = 21.sp, color = ink, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 24.dp))
                    Text(if (none) "选择云合 .yhp 插件或 ZIP 合集，导入后即可使用" else "在插件管理中启用需要的插件", color = muted, fontSize = 14.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                    Text(if (none) "导入插件" else "插件管理", color = Color.White, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 12.dp).background(primary, CircleShape).clip(CircleShape)
                            .clickable { if (none) choose() else managing = true }.padding(horizontal = 32.dp, vertical = 13.dp))
                }
            } else if (ready) {
                Text(if (managing) "已安装 ${installed.size} 个 · 已启用 ${enabled.size} 个" else "我的插件", color = muted, fontSize = 14.sp,
                    modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 11.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(panel)) {
                    items.forEachIndexed { index, pkg ->
                        val on = pkg in enabled
                        Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                            if (managing) menu = pkg else enter(pkg.id)
                        }.padding(start = 16.dp, end = 10.dp, top = 15.dp, bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                            PluginIcon(pkg)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(pkg.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = ink)
                                Spacer(Modifier.height(4.dp))
                                Text(if (managing) "v${pkg.version} · ${if (on) "已启用" else "已停用"}" else pkg.description, fontSize = 12.sp, color = muted)
                            }
                            if (managing) Switch(checked = on, onCheckedChange = { registry.toggle(app, pkg.id, it); change++ })
                            else Icon(S.chevronForward, null, Modifier.padding(end = 5.dp).size(15.dp), tint = muted)
                        }
                        if (index < items.lastIndex) HorizontalDivider(Modifier.padding(start = 76.dp), color = MiuixTheme.colorScheme.dividerLine, thickness = .5.dp)
                    }
                }
                if (managing) Text("点插件可调整顺序或卸载。导入新版文件即可更新。", color = muted, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
            if (message.isNotBlank() && !busy) Text(message, color = muted, modifier = Modifier.padding(12.dp), fontSize = 13.sp)
        }
    }
    menu?.let { pkg ->
        fun dismiss() { menu = null; confirm = false }
        val position = installed.indexOf(pkg)
        fun move(delta: Int) {
            if (position + delta !in installed.indices) return
            val ordered = installed.toMutableList()
            ordered.add(position + delta, ordered.removeAt(position))
            registry.order(app, ordered.map { it.id }); installed = ordered; dismiss()
        }
        AppSheet(onDismiss = ::dismiss) {
            Text(pkg.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.padding(12.dp))
            @Composable fun action(title: String, destructive: Boolean = false, click: () -> Unit) {
                Text(title, color = if (destructive) MiuixTheme.colorScheme.error else ink, fontSize = 16.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = click).padding(14.dp))
            }
            if (confirm) {
                Text("只移除插件包，保留账号、站源和收藏。重新导入即可继续使用。", color = muted, modifier = Modifier.padding(12.dp))
                action("确认卸载", true) {
                    runCatching { registry.remove(app, pkg.id) }.onSuccess { change++ }.onFailure { notice("卸载失败") }
                    dismiss()
                }
                action("取消", click = ::dismiss)
            } else {
                if (pkg in enabled) action("插件设置") { dismiss(); configuring = true; enter(pkg.id) }
                action("导入更新") { dismiss(); choose() }
                if (position > 0) action("上移") { move(-1) }
                if (position < installed.lastIndex) action("下移") { move(1) }
                action("卸载插件", true) { confirm = true }
            }
        }
    }
}
