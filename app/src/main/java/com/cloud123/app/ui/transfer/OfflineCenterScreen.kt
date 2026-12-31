package com.cloud123.app.ui.transfer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.supportsCloudOffline
import com.cloud123.app.data.OfflineOverview
import com.cloud123.app.data.OfflineQuota
import com.cloud123.app.data.OfflineTaskActions
import com.cloud123.app.data.clearOfflineRecords
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PagePullToRefresh
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.userMessage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun OfflineMoreButton(onClick: () -> Unit) {
    val tint = MiuixTheme.colorScheme.onSurface
    PageIconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = "离线任务菜单" }) {
        Canvas(Modifier.size(24.dp)) {
            for (i in -1..1) drawCircle(tint, 1.65.dp.toPx(), Offset(center.x, center.y + i * 6.dp.toPx()))
        }
    }
}

@Composable
internal fun OfflineCenterScreen(onClose: () -> Unit) {
    val provider by AppGraph.provider.state.collectAsStateWithLifecycle()
    if (!provider.supportsCloudOffline) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    var menu by remember(provider) { mutableStateOf(false) }
    var add by remember(provider) { mutableStateOf(false) }
    PageScaffold(title = "云下载", showTitle = false, modifier = Modifier.navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PageIconButton(onClick = onClose) { Icon(MiuixSymbols.chevronBackward, "返回") }
            Text("云下载", modifier = Modifier.weight(1f).padding(start = 18.dp), fontSize = 21.sp, fontWeight = FontWeight.Medium)
            OfflineMoreButton { menu = true }
        }
        OfflineCenterPanel(provider, 0.dp, true, menu, { menu = false }, add, { add = it })
    }
}

@Composable
internal fun OfflineCenterPanel(
    provider: CloudProvider, bottomClearance: Dp, standalone: Boolean,
    showMenu: Boolean, dismissMenu: () -> Unit, showAdd: Boolean, changeAdd: (Boolean) -> Unit,
) = key(provider, AccountStorage.namespace) {
    val owner = remember { AccountStorage.namespace }
    val backend = remember { AppGraph.offlineFor(provider) }
    val files = remember { AppGraph.filesFor(provider) }
    val scope = rememberCoroutineScope()
    var overview by remember { mutableStateOf<OfflineOverview?>(null) }
    var quota by remember { mutableStateOf<OfflineQuota?>(null) }
    var loadError by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    fun checkAccount() {
        check(AppGraph.provider.current == provider && AccountStorage.namespace == owner) { "网盘账号已切换，请重新打开云下载" }
    }
    fun reload() {
        if (!busy && !refreshing) {
            refreshing = true
            refresh++
        }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(refresh, busy, visible) {
        if (busy || !visible) return@LaunchedEffect
        while (isActive) {
            try {
                checkAccount()
                val rows = backend.listAll()
                currentCoroutineContext().ensureActive()
                checkAccount()
                overview = OfflineOverview(rows)
                loadError = ""
            } catch (e: Exception) {
                loadError = e.userMessage("离线任务加载失败，请稍后重试")
                return@LaunchedEffect
            } finally { refreshing = false }
            // Avoid repeatedly walking hundreds of completed records on idle accounts.
            val tasks = overview?.tasks.orEmpty()
            if (tasks.none { it.active }) return@LaunchedEffect
            delay(if (tasks.size > 100) 30_000L else 10_000L)
        }
    }
    LaunchedEffect(refresh, visible) {
        if (visible && provider == CloudProvider.PAN115) {
            try {
                checkAccount()
                val latest = AppGraph.pan115Offline.quota()
                currentCoroutineContext().ensureActive()
                checkAccount()
                quota = latest
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive() // Quota is optional and never hides the list.
                quota = null
            }
        }
    }
    fun perform(message: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        notice = message
        scope.launch {
            try {
                checkAccount()
                notice = block()
            } catch (e: Exception) {
                notice = e.userMessage("操作失败，请稍后重试")
            } finally {
                busy = false
                refresh++
            }
        }
    }
    if (showAdd) OfflineAddSheet(onDismiss = { changeAdd(false) }, onFinished = { changeAdd(false); refresh++ })
    PagePullToRefresh(refreshing, loadError.isNotBlank(), ::reload) {
        OfflineList(
            bottomClearance = bottomClearance, overview = overview, quota = quota, standalone = standalone,
            showMenu = showMenu, dismissMenu = dismissMenu, error = loadError, onRefresh = ::reload,
            statusMessage = notice, busy = busy, onDismissStatusMessage = { notice = "" },
            providerOverride = provider, onAdd = { changeAdd(true) },
            onRetry = { task -> perform("正在重试…") { backend.retry(listOf(task.id)); "已提交重试" } },
            onDeleteTasks = { targets, deleteFiles -> perform("正在删除…") {
                OfflineTaskActions.deleteTasks(targets, deleteFiles, backend, files).summary()
            } },
            onMoveTasks = { targets, target, label -> perform("正在搬运至「$label」…") {
                OfflineTaskActions.moveTaskFiles(targets, target, label, files).summary()
            } },
            onClear = { confirmed, filter -> perform("正在清理任务记录…") {
                val latest = backend.listAll()
                val count = clearOfflineRecords(confirmed, filter, latest) { ids ->
                    checkAccount()
                    backend.remove(ids)
                }
                when {
                    count == 0 -> "任务状态已变化，没有可清理的记录"
                    count < confirmed.size -> "已清理 $count 条，跳过 ${confirmed.size - count} 条已变化的记录，云盘文件已保留"
                    else -> "已清理 $count 条任务记录，云盘文件已保留"
                }
            } },
        )
    }
}
