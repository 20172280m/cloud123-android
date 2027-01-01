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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cloud123.app.data.OfflineApi.Companion.OfflineListPage
import com.cloud123.app.data.OfflineFilter
import com.cloud123.app.data.OfflineTask
import com.cloud123.app.data.OfflineTaskActions
import com.cloud123.app.data.pan115.Pan115OfflineBackend
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PagePullToRefresh
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.theme.MiuixSymbols
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    val model = viewModel<OfflineCenterViewModel>(key = "offline:${provider.id}:$owner") {
        OfflineCenterViewModel(
            read = { page ->
                if (backend is Pan115OfflineBackend) backend.centerPage(page)
                else OfflineListPage(backend.listAll(), hasMore = false)
            },
            remove = backend::remove,
            readQuota = (backend as? Pan115OfflineBackend)?.let { it::quota },
            checkAccount = {
                check(AppGraph.provider.current == provider && AccountStorage.namespace == owner) {
                    "网盘账号已切换，请重新打开云下载"
                }
            },
        )
    }
    if (showAdd) OfflineAddSheet(onDismiss = { changeAdd(false) }, onFinished = {
        changeAdd(false)
        model.refresh(force = true)
    })
    OfflineCenterContent(
        model, provider, bottomClearance, standalone, showMenu, dismissMenu,
        onAdd = { changeAdd(true) },
        onRetry = { task -> model.perform("正在重试…") { backend.retry(listOf(task.id)); "已提交重试" } },
        onDeleteTasks = { targets, deleteFiles ->
            if (provider == CloudProvider.PAN115 && !deleteFiles) model.clear(targets, null)
            else model.perform("正在删除…") { OfflineTaskActions.deleteTasks(targets, deleteFiles, backend, files).summary() }
        },
        onMoveTasks = { targets, target, label -> model.perform("正在搬运至「$label」…") {
            OfflineTaskActions.moveTaskFiles(targets, target, label, files).summary()
        } },
    )
}

@Composable
internal fun OfflineCenterContent(
    model: OfflineCenterViewModel, provider: CloudProvider, bottomClearance: Dp, standalone: Boolean,
    showMenu: Boolean, dismissMenu: () -> Unit, onAdd: () -> Unit,
    onRetry: (OfflineTask) -> Unit, onDeleteTasks: (List<OfflineTask>, Boolean) -> Unit,
    onMoveTasks: (List<OfflineTask>, String, String) -> Unit,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(model, visible) {
        if (visible) model.refresh()
    }
    val active = model.overview?.items(OfflineFilter.ACTIVE)?.isNotEmpty() == true
    val large = (model.overview?.tasks?.size ?: 0) > 100
    LaunchedEffect(model, visible, active, large, model.busy, model.loadingMore, model.error) {
        if (!visible || !active || model.busy || model.loadingMore || model.error.isNotBlank()) return@LaunchedEffect
        while (isActive) {
            delay(if (large) 30_000L else 10_000L)
            model.refresh(quotaNeeded = false)
        }
    }
    LaunchedEffect(model.notice, model.busy) {
        if (!model.busy && model.notice.startsWith("已清理") && !model.notice.contains("未完成")) {
            delay(2400)
            model.notice = ""
        }
    }
    val reload = { model.refresh(force = true, manual = true) }
    PagePullToRefresh(model.refreshing, model.error.isNotBlank(), reload) {
        OfflineList(
            bottomClearance = bottomClearance, overview = model.overview, quota = model.quota, standalone = standalone,
            showMenu = showMenu, dismissMenu = dismissMenu, error = model.error, onRefresh = reload,
            statusMessage = model.notice, busy = model.busy, partial = model.hasMore,
            loadingMore = model.loadingMore, moreError = model.moreError, onLoadMore = model::loadMore,
            onDismissStatusMessage = { model.notice = "" },
            providerOverride = provider, onAdd = onAdd, onRetry = onRetry, onDeleteTasks = onDeleteTasks,
            onMoveTasks = onMoveTasks, onClear = model::clear,
        )
    }
}
