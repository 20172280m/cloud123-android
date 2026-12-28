package com.cloud123.app.ui.mount

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import com.cloud123.app.ui.components.PageScaffold
import com.cloud123.app.ui.userMessage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.cloud123.app.AppGraph
import com.cloud123.app.core.formatShortDateTime
import com.cloud123.app.data.WebdavAccount
import com.cloud123.app.data.ToolAuthorization
import com.cloud123.app.data.MountCreatePending
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.rootCrumb
import com.cloud123.app.ui.files.AppSheet
import com.cloud123.app.ui.files.MovePickerSheet
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.launch

@Composable
fun MountScreen(onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var accounts by remember { mutableStateOf<List<WebdavAccount>>(emptyList()) }
    var server by remember { mutableStateOf("") }
    var passport by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<WebdavAccount?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WebdavAccount?>(null) }
    var detail by remember { mutableStateOf<WebdavAccount?>(null) }
    var toolTab by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf<List<ToolAuthorization>>(emptyList()) }
    var toolsLoading by remember { mutableStateOf(false) }
    var toolsError by remember { mutableStateOf("") }
    var revoking by remember { mutableStateOf<ToolAuthorization?>(null) }
    var revokeBusy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var accountsGeneration by remember { mutableStateOf(0L) }
    var toolsGeneration by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard: ClipboardManager = LocalClipboardManager.current

    fun reload() {
        val request = ++accountsGeneration
        loading = true
        error = ""
        scope.launch {
            runCatching { AppGraph.mounts.list() }
                .onSuccess { result ->
                    if (request != accountsGeneration) return@onSuccess
                    accounts = result.accounts
                    server = result.serverAddress
                    passport = result.passport
                    loading = false
                }
                .onFailure { failure ->
                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                    if (request != accountsGeneration) return@onFailure
                    error = failure.userMessage("WebDAV 账号加载失败")
                    loading = false
                }
        }
    }

    fun reloadTools() {
        val request = ++toolsGeneration
        toolsLoading = true; toolsError = ""
        scope.launch {
            try {
                val result = AppGraph.mounts.tools()
                if (request == toolsGeneration) tools = result
            } catch (error: kotlinx.coroutines.CancellationException) { throw error }
            catch (error: Exception) {
                if (request == toolsGeneration) toolsError = error.userMessage("授权列表加载失败")
            } finally {
                if (request == toolsGeneration) toolsLoading = false
            }
        }
    }
    LaunchedEffect(toolTab) { if (toolTab) reloadTools() }
    LaunchedEffect(Unit) { reload() }
    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            kotlinx.coroutines.delay(2200)
            toast = ""
        }
    }

    MountContent(
        accounts = accounts,
        server = server,
        passport = passport,
        loading = loading,
        error = error,
        toolTab = toolTab,
        tools = tools,
        toolsLoading = toolsLoading,
        toolsError = toolsError,
        toast = toast,
        onClose = onClose,
        reload = ::reload,
        onReloadTools = ::reloadTools,
        onCreate = { editing = null; showCreate = true },
        onTab = { toolTab = it },
        onRevoke = { revoking = it },
        onCopy = {
            clipboard.setText(AnnotatedString(server))
            Toast.makeText(context, "已复制服务地址", Toast.LENGTH_SHORT).show()
        },
        onDetail = { detail = it },
        onEdit = { editing = it; showCreate = true },
        onDelete = { deleting = it },
    )

    if (showCreate) {
        CreateWebdavSheet(
            initial = editing,
            onDismiss = { showCreate = false },
            onCreated = { result ->
                showCreate = false
                detail = result
                toast = if (editing == null) "WebDAV 账号已创建" else "WebDAV 账号已更新"
                reload()
            },
        )
    }

    detail?.let { account ->
        var reveal by remember(account.id) { mutableStateOf(false) }
        var copyFeedback by remember(account.id) { mutableStateOf("") }
        OverlayDialog(
            show = true,
            title = "WebDAV · ${account.app}",
            onDismissRequest = { detail = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                        Text("服务地址：$server\n账号：$passport\n授权目录：${account.filePath}\n权限：${if (account.permission == 1) "读写" else "只读"}")
                        Text("密码：${if (reveal) account.password else "••••••••"}")
                        TextButton(
                            text = if (reveal) "隐藏密码" else "显示密码",
                            onClick = { reveal = !reveal },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                        TextButton(
                            text = "复制连接信息（含密码）",
                            enabled = account.password.isNotEmpty(),
                            onClick = {
                            copyFeedback = ""
                            copySensitiveText(context, "WebDAV 连接信息", "服务地址：$server\n账号：$passport\n密码：${account.password}")
                            copyFeedback = "连接信息已复制，请勿分享给他人"
                        },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                        Text("连接信息可访问已授权目录，请妥善保管。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (copyFeedback.isNotEmpty()) {
                        Text(copyFeedback, modifier = Modifier.padding(top = Space.xs), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "关闭",
                            onClick = { detail = null },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }
    revoking?.let { tool ->
        var revokeError by remember(tool.appId) { mutableStateOf("") }
        OverlayDialog(
            show = true,
            title = "撤销第三方授权",
            onDismissRequest = { if (!revokeBusy) revoking = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("撤销「${tool.appName}」后，该应用将不能继续使用此授权访问网盘。此操作不会删除云端文件。")
                    if (revokeError.isNotEmpty()) {
                        Text(revokeError, modifier = Modifier.padding(top = Space.sm), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            enabled = !revokeBusy,
                            onClick = { revoking = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = if (revokeBusy) "撤销中…" else "撤销授权",
                            enabled = !revokeBusy,
                            onClick = {
                            revokeError = ""
                            revokeBusy = true
                            scope.launch {
                                try { AppGraph.mounts.revoke(tool.appId); revoking = null; toast = "授权已撤销"; reloadTools() }
                                catch (error: kotlinx.coroutines.CancellationException) { throw error }
                                catch (error: Exception) { revokeError = error.userMessage("撤销失败") }
                                finally { revokeBusy = false }
                            }
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
            }
        }
    }

    deleting?.let { account ->
        OverlayDialog(
            show = true,
            title = "删除 WebDAV 账号",
            onDismissRequest = { deleting = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    Text("删除后使用该账号的第三方应用将无法访问，确定删除「${account.app}」吗？")
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "取消",
                            onClick = { deleting = null },
                            colors = ButtonDefaults.textButtonColors(),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        TextButton(modifier = Modifier.fillMaxWidth(), 
                            text = "删除",
                            onClick = {
                            val target = account
                            deleting = null
                            scope.launch {
                                runCatching { AppGraph.mounts.delete(target.id) }
                                    .onSuccess { toast = "已删除"; reload() }
                                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; toast = it.userMessage("删除失败") }
                            }
                        },
                            colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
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
private fun CreateWebdavSheet(initial: WebdavAccount?, onDismiss: () -> Unit, onCreated: (WebdavAccount) -> Unit) {
    var app by remember(initial?.id) { mutableStateOf(initial?.app.orEmpty()) }
    var target by remember(initial?.id) { mutableStateOf(Crumb(initial?.folderId?.toString() ?: if (initial == null) "0" else "", initial?.filePath ?: "全部文件")) }
    var permission by remember(initial?.id) { mutableStateOf(initial?.permission ?: 1) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var createOutcomeUnknown by remember(initial?.id) { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var targetLookupGeneration by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()

    if (picking) {
        val currentName = target.name.substringAfterLast(" / ").trim().ifBlank { "已选目录" }
        val startCrumbs = if (target.id.isBlank() || target.id == "0") {
            listOf(rootCrumb())
        } else {
            listOf(rootCrumb(), Crumb(target.id, currentName))
        }
        MovePickerSheet(
            fileName = "WebDAV 授权目录",
            startCrumbs = startCrumbs,
            busy = false,
            serverError = "",
            onDismiss = { picking = false },
            onMove = { id ->
                val request = ++targetLookupGeneration
                if (id == "0") {
                    target = Crumb(id, "全部文件")
                } else {
                    target = Crumb(id, "正在获取目录名称…")
                    scope.launch {
                        val name = try {
                            AppGraph.files.info(id)?.name?.takeIf { it.isNotBlank() } ?: "已选目录"
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            "已选目录"
                        }
                        if (request == targetLookupGeneration && target.id == id) target = Crumb(id, name)
                    }
                }
                picking = false
            },
            title = "选择授权目录",
            confirmText = "使用此目录",
        )
        return
    }

    AppSheet(onDismiss = { if (!busy) onDismiss() }, allowDismiss = !busy) {
        Text(if (initial == null) "新建 WebDAV 账号" else "编辑 WebDAV 账号", fontSize = FontSize.title, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
        Spacer(Modifier.height(Space.sm))
        TextField(
            value = app,
            onValueChange = { app = it; error = "" },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = !busy && !createOutcomeUnknown,
            label = "应用名称" + " · " + "例如 Infuse、nPlayer",
            useLabelAsPlaceholder = false,
        )
        Spacer(Modifier.height(Space.xs))
        ArrowPreference(
            title = "授权目录",
            summary = target.name,
            endActions = { Text("选择", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            onClick = { picking = true },
            enabled = !busy && !createOutcomeUnknown,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            PermissionChip("读写", permission == 1, enabled = !busy && !createOutcomeUnknown) { permission = 1 }
            PermissionChip("只读", permission == 2, enabled = !busy && !createOutcomeUnknown) { permission = 2 }
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(error, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
        }
        if (createOutcomeUnknown && initial == null) {
            TextButton(
                text = "已刷新并确认不存在，仍要重试",
                onClick = {
                    val folderId = target.id.toLongOrNull() ?: return@TextButton
                    if (AppGraph.mounts.clearPendingCreate(app, folderId, permission)) {
                        createOutcomeUnknown = false
                        error = "已解除创建保护，请再次确认后提交"
                    }
                },
                colors = ButtonDefaults.textButtonColors(color = MiuixTheme.colorScheme.error, textColor = MiuixTheme.colorScheme.onPrimary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
        }
        Spacer(Modifier.height(Space.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                minWidth = 0.dp,
            )
            TextButton(
                text = if (busy) "保存中…" else if (initial == null) "创建账号" else "保存修改",
                onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        try {
                            val folderId = target.id.toLongOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("请重新选择授权目录")
                            val result = if (initial == null) AppGraph.mounts.create(app.trim(), folderId, permission)
                            else {
                                AppGraph.mounts.update(initial.id, app.trim(), folderId, permission)
                                AppGraph.mounts.list().accounts.firstOrNull { it.id == initial.id }
                                    ?: throw IllegalStateException("修改已提交但未能确认结果，请刷新列表核对")
                            }
                            onCreated(result)
                        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (failure: Exception) {
                            if (initial == null && failure is MountCreatePending) {
                                createOutcomeUnknown = true
                                error = failure.userMessage("创建结果未知")
                            } else {
                                error = failure.userMessage("保存失败")
                            }
                        }
                        finally { busy = false }
                    }
                },
                modifier = Modifier.weight(1f).height(Control.buttonHeight),
                enabled = !busy && !createOutcomeUnknown && app.isNotBlank(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = PaddingValues(horizontal = 8.dp),
                minWidth = 0.dp,
            )
        }
        Spacer(Modifier.height(Space.xs))
    }
}

@Composable
private fun PermissionChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        text = label,
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            color = if (selected) MiuixTheme.colorScheme.tertiaryContainer else MiuixTheme.colorScheme.secondaryContainer,
            textColor = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        ),
        insideMargin = PaddingValues(horizontal = Space.md, vertical = 7.dp),
        minWidth = 0.dp,
        minHeight = 34.dp,
    )
}

@Composable
private fun ToolAuthorizationList(tools: List<ToolAuthorization>, loading: Boolean, error: String, reload: () -> Unit, revoke: (ToolAuthorization) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(Space.md)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已授权第三方应用", modifier = Modifier.weight(1f), fontSize = FontSize.body, color = MiuixTheme.colorScheme.onSurface)
                TextButton(
                    text = "刷新",
                    onClick = reload,
                    enabled = !loading,
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            Text("仅撤销所选应用的授权，不影响其他挂载账号。", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            if (loading) CircularProgressIndicator(modifier = Modifier.padding(Space.md).size(26.dp), size = 26.dp)
            if (error.isNotEmpty()) Text(error, color = MiuixTheme.colorScheme.error, modifier = Modifier.padding(vertical = Space.sm))
            if (!loading && error.isEmpty() && tools.isEmpty()) Text("暂无第三方应用授权", modifier = Modifier.padding(vertical = Space.md))
        }
        items(tools, key = { it.rowKey }) { tool ->
            Row(Modifier.fillMaxWidth().padding(vertical = Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tool.appName, color = MiuixTheme.colorScheme.onSurface, fontSize = FontSize.body)
                    Text("应用 ID：${tool.appId.ifBlank { "未提供" }}", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (tool.appId.isBlank()) {
                        Text("服务端未提供可撤销的授权 ID", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.error)
                    }
                }
                TextButton(
                    text = "撤销",
                    onClick = { revoke(tool) },
                    enabled = !loading && error.isEmpty() && tool.appId.isNotBlank(),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
        }
    }
}

@Composable
internal fun MountContent(
    accounts: List<WebdavAccount>,
    server: String,
    passport: String,
    loading: Boolean,
    error: String,
    toolTab: Boolean,
    tools: List<ToolAuthorization>,
    toolsLoading: Boolean,
    toolsError: String,
    toast: String,
    onClose: () -> Unit,
    reload: () -> Unit,
    onReloadTools: () -> Unit,
    onCreate: () -> Unit,
    onTab: (Boolean) -> Unit,
    onRevoke: (ToolAuthorization) -> Unit,
    onCopy: () -> Unit,
    onDetail: (WebdavAccount) -> Unit,
    onEdit: (WebdavAccount) -> Unit,
    onDelete: (WebdavAccount) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "第三方挂载",
            onBack = onClose,
            actions = {
                if (!toolTab) Button(
                    onClick = onCreate,
                    colors = ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.tertiaryContainer),
                    insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                ) {
                    Icon(MiuixSymbols.add, null, modifier = Modifier.size(16.dp), tint = MiuixTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    Text("新建", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
                }
            },
        ) {

            TabRowWithContour(
                tabs = listOf("WebDAV 账号", "第三方应用授权"),
                selectedTabIndex = if (toolTab) 1 else 0,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md),
                maxWidth = 360.dp,
                onTabSelected = { onTab(it == 1) },
            )
            when {
                toolTab -> ToolAuthorizationList(tools, toolsLoading, toolsError, onReloadTools, onRevoke)
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
                        size = 26.dp,
                    )
                }
                error.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        TextButton(
                            text = "重试",
                            onClick = { reload() },
                            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            minWidth = 0.dp,
                        )
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.xs),
                ) {
                    if (server.isNotBlank() || passport.isNotBlank()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Radius.md))
                                    .background(MiuixTheme.colorScheme.surface)
                                    .padding(Space.md),
                            ) {
                                Text("WebDAV 服务", fontSize = FontSize.callout, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface)
                                if (server.isNotBlank()) {
                                    Spacer(Modifier.height(Space.xs))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(server, fontSize = FontSize.sub, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.weight(1f))
                                        IconButton(
                                            onClick = onCopy,
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                MiuixSymbols.copy,
                                                "复制服务地址",
                                                modifier = Modifier.size(18.dp),
                                                tint = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                                if (passport.isNotBlank()) {
                                    Spacer(Modifier.height(if (server.isNotBlank()) Space.xxs else Space.xs))
                                    Text("账号：$passport", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                                }
                            }
                            Spacer(Modifier.height(Space.sm))
                        }
                    }
                    item {
                        Text(
                            "把网盘目录挂载到 WebDAV 客户端或第三方应用，按账号权限访问。",
                            fontSize = FontSize.caption,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(vertical = Space.xs),
                        )
                    }
                    if (accounts.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(MiuixSymbols.cloudFill, null, modifier = Modifier.size(54.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                                Spacer(Modifier.height(Space.sm))
                                Text("还没有 WebDAV 账号", fontSize = FontSize.callout, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                Spacer(Modifier.height(Space.xxs))
                                Text("点右上角「新建」创建第一个挂载账号", fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                            }
                        }
                    } else {
                        items(accounts, key = { it.id }) { account ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = Space.sm),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(Radius.sm)).background(MiuixTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(MiuixSymbols.cloudFill, null, modifier = Modifier.size(24.dp), tint = MiuixTheme.colorScheme.primary)
                                }
                                Spacer(Modifier.width(Space.sm))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(account.app, modifier = Modifier.weight(1f), fontSize = FontSize.body, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.width(Space.xs))
                                        Text(
                                            if (account.permission == 1) "读写" else "只读",
                                            fontSize = 10.sp,
                                            color = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MiuixTheme.colorScheme.tertiaryContainer)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(account.filePath, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (account.createdAt > 0) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(formatShortDateTime(account.createdAt), fontSize = FontSize.caption, color = MiuixTheme.colorScheme.onSurfaceVariantActions)
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(
                                        text = "查看",
                                        onClick = { onDetail(account) },
                                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        minWidth = 0.dp,
                                        minHeight = 40.dp,
                                    )
                                    TextButton(
                                        text = "编辑",
                                        onClick = { onEdit(account) },
                                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        minWidth = 0.dp,
                                        minHeight = 40.dp,
                                    )
                                    TextButton(
                                        text = "删除",
                                        onClick = { onDelete(account) },
                                        colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.error),
                                        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        minWidth = 0.dp,
                                        minHeight = 40.dp,
                                    )
                                }
                            }
                            HorizontalDivider(Modifier.padding(start = 56.dp), thickness = Control.hairline, color = MiuixTheme.colorScheme.dividerLine)
                        }
                    }
                }
            }
        }
        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}

private fun copySensitiveText(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    manager.setPrimaryClip(clip)
}
