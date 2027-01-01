package com.cloud123.app.ui.resource

import android.webkit.CookieManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.data.*
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.*
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URI

internal fun pluginOrigin(url: String): String = runCatching {
    val uri = URI(url)
    require(uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null)
    val port = uri.port.takeUnless { it == -1 || it == (if (uri.scheme == "https") 443 else 80) }
    uri.scheme + "://" + uri.host.lowercase() + (port?.let { ":$it" } ?: "")
}.getOrDefault("")

internal fun pluginAccountUrl(base: String, requested: String, fallback: String): String {
    val origin = pluginOrigin(base)
    if (origin.isEmpty()) return ""
    val resolved = runCatching { URI("$origin/").resolve(requested).toString() }.getOrNull()
    return resolved?.takeIf { requested.isNotBlank() && pluginOrigin(it) == origin } ?: "$origin/$fallback"
}

// 只记录网页明确确认过的登录时间，访客偏好、网络验证都不当作账号。
internal object PluginAccountStatus {
    private val prefs get() = AppGraph.appContext.getSharedPreferences("ext_account_status", 0)
    fun confirmed(base: String) = prefs.getLong(pluginOrigin(base), 0L) > 0 && ResourceSourcePrefs.hasSiteVerification(base)
    fun confirm(base: String) = prefs.edit().putLong(pluginOrigin(base), System.currentTimeMillis()).apply()
    fun forget(base: String) = prefs.edit().remove(pluginOrigin(base)).apply()
    fun clear(base: String) {
        forget(base)
        ResourceSourcePrefs.clearSiteVerification(base)
        ExtSessionCookieStore.clear(base)
        val browser = CookieManager.getInstance()
        browser.getCookie(base).orEmpty().split(';').map { it.substringBefore('=').trim() }
            .filter { it.isNotBlank() }.forEach { browser.setCookie(base, "$it=; Max-Age=0; Path=/") }
        browser.flush()
    }
}

@Composable
internal fun PluginBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val colors = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ExtHeaderIconBtn(MiuixSymbols.chevronBackward, "返回", colors.onSurface, onClick = onBack, boxSize = 48.dp, iconSize = 23.dp)
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface,
            modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1)
        actions()
    }
}

@Composable
private fun PluginRow(title: String, help: String = "", onClick: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = c.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (help.isNotBlank()) Text(help, fontSize = 13.sp, color = c.onSurfaceVariantSummary)
        }
        Icon(MiuixSymbols.chevronForward, null, tint = c.onSurfaceVariantSummary, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun PluginSettings(plugin: ExtSourcePlugin?, back: () -> Unit, account: () -> Unit,
    data: () -> Unit, cloud: () -> Unit, onImport: () -> Unit, refresh: () -> Unit, onShowToast: (String) -> Unit) {
    val base = plugin?.let { it.webBaseUrl.ifBlank { it.baseUrl } }.orEmpty()
    val rev = ResourceSourcePrefs.revision
    val translate = remember(rev) { ResourceSourcePrefs.isExtTitleAutoTranslate() }
    val decode = remember(rev) { ResourceSourcePrefs.isExtImageXorDecodeEnabled() }
    val available = plugin != null
    val state = when {
        available -> "已导入"
        ResourceSourcePrefs.loadExtPluginJson().isNotBlank() -> "未启用"
        else -> "去导入"
    }
    PluginPreferences(back) {
        PluginGroup("站源与账号") {
            PluginLine(MiuixSymbols.gridView, "数据源插件", state, hint = plugin?.summaryText.orEmpty(), hit = onImport)
            PluginDivider()
            PluginLine(MiuixSymbols.profileOutline, "账号管理", when {
                !available -> "请先启用站源"
                PluginAccountStatus.confirmed(base) -> "已登录"
                else -> "未登录"
            }, enabled = available, hit = account)
        }
        PluginGroup("浏览") {
            PluginLine(MiuixSymbols.editSubtitle, "自动翻译外文标题", checked = translate) { ResourceSourcePrefs.saveExtTitleAutoTranslate(!translate) }
            PluginDivider()
            PluginLine(MiuixSymbols.photos, "自动解码非标准图片", checked = decode) { ResourceSourcePrefs.saveExtImageXorDecodeEnabled(!decode) }
            PluginDivider()
            PluginLine(MiuixSymbols.refresh, "刷新片库", enabled = available) { refresh(); onShowToast("片库缓存已刷新") }
        }
        PluginGroup("片库数据") {
            PluginLine(MiuixSymbols.backupData, "导入与导出", hint = "收藏、关注、足迹、片单和搜索历史", enabled = available, hit = data)
            PluginDivider()
            PluginLine(MiuixSymbols.cloudFill, "云备份", "WebDAV", enabled = available, hit = cloud)
        }
    }
}

@Composable
internal fun PluginAccountPage(plugin: ExtSourcePlugin, requested: String, revision: Int, back: () -> Unit,
    open: (String, PluginLoginTarget?) -> Unit, onClear: () -> Unit, onMessage: (String) -> Unit) {
    val c = MiuixTheme.colorScheme
    val accent = rememberExtAccentPalette()
    val base = plugin.webBaseUrl.ifBlank { plugin.baseUrl }
    val paths = remember(plugin.rawJson) { runCatching { JSONObject(plugin.rawJson).optJSONObject("account") }.getOrNull() }
    val target = remember(plugin.rawJson) { PluginLoginTarget.forPlugin(plugin) }
    val login = pluginAccountUrl(base, requested.ifBlank { paths?.optString("loginPath").orEmpty() }, "login")
    val register = pluginAccountUrl(base, paths?.optString("registerPath").orEmpty(), "register")
    val status = remember(revision, base, ResourceSourcePrefs.revision) {
        when {
            requested.isNotBlank() -> "此内容需要登录"
            PluginAccountStatus.confirmed(base) -> "上次网页已确认登录"
            ResourceSourcePrefs.hasSiteVerification(base) -> "已保存网页验证，账号状态待确认"
            else -> "尚未登录"
        }
    }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        PluginBar("账号管理", back)
        Text(plugin.name, color = accent.pink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        Box(Modifier.padding(start = 16.dp).width(40.dp).height(4.dp).background(accent.pink, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(accent.surfaceSoft).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(status, color = c.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(pluginOrigin(base), color = c.onSurfaceVariantSummary, fontSize = 13.sp)
                Text("登录由站点处理。完成后自动返回原分区重试。", color = c.onSurfaceVariantSummary, fontSize = 13.sp)
            }
            LocalLoginRow(target, onMessage)
            if (ResourceSourcePrefs.hasSiteVerification(base)) PluginRow("退出本机登录", "仅清除此站点在云合中的登录状态") { confirm = true }
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = "注册", onClick = { open(register, null) }, modifier = Modifier.weight(1f))
            TextButton(text = if (PluginAccountStatus.confirmed(base)) "重新登录" else "登录", onClick = { open(login, target?.takeIf { it.matches(login) }) },
                modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
        }
    }
    if (confirm) OverlayDialog(show = true, title = "退出当前站点？", onDismissRequest = { confirm = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("只退出此站点，保留本机保存的账号密码、收藏和网盘登录。")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "取消", onClick = { confirm = false }, modifier = Modifier.weight(1f))
                TextButton(text = "退出", onClick = { confirm = false; PluginAccountStatus.clear(base); onClear() }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun PluginDataPage(back: () -> Unit, notify: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val data = PluginLibrary.exportJson()
                withContext(Dispatchers.IO) { requireNotNull(ctx.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(data) } }
                notify("已导出片库数据")
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notify("无法写入所选文件") } finally { busy = false }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                val raw = withContext(Dispatchers.IO) {
                    requireNotNull(ctx.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                        val buf = CharArray(8192)
                        buildString {
                            while (true) {
                                val count = reader.read(buf)
                                if (count < 0) break
                                require(length + count <= 4_194_304)
                                append(buf, 0, count)
                            }
                        }
                    }
                }
                PluginLibrary.importJson(raw)
                notify("已合并本机片库数据")
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { notify("文件不完整、过大或不属于此插件") } finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        PluginBar("导入或导出数据", back)
        if (busy) CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally)) else {
            PluginRow("导出文件", "包含收藏、足迹、片单和搜索历史，不包含密码与登录状态。") { export.launch("云合片库.json") }
            PluginRow("从文件导入", "与本机记录合并，保留已有内容。") { importer.launch(arrayOf("application/json", "text/plain")) }
        }
    }
}
