package com.cloud123.app.ui.organize

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.BreadcrumbBar
import top.yukonga.miuix.kmp.basic.BreadcrumbItem
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.graphics.Color
import com.cloud123.app.ui.components.PageIconButton
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.AppGraph
import com.cloud123.app.data.FolderBrowser
import com.cloud123.app.model.Crumb
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield

/** 保留旧调用顺序，臻影等功能只需要选择目标目录。 */
@Composable
internal fun OrganizeFolderPicker(
    title: String,
    onClose: () -> Unit,
    onPick: (String, String) -> Unit,
) = OrganizeFolderPicker(
    title = title,
    selectedId = "",
    onClose = onClose,
    onPick = onPick,
)

/** 媒体库、整理预览和音乐库共用；进入目录与确认选择是两个独立动作。 */
@Composable
internal fun OrganizeFolderPicker(
    title: String = "选择媒体库根目录",
    selectedId: String = "",
    provider: com.cloud123.app.core.CloudProvider = AppGraph.provider.current,
    onClose: () -> Unit,
    onPick: (String, String) -> Unit,
) {
    var path by remember(provider) { mutableStateOf(listOf(Crumb("0", "我的云盘"))) }
    var refresh by remember { mutableIntStateOf(0) }
    val current = path.last()
    val goBack: () -> Unit = {
        if (path.size > 1) path = path.dropLast(1) else onClose()
    }
    BackHandler(onBack = goBack)

    // 以当前目录和刷新序号作为 key：进入下一级或刷新时，旧请求会自动取消。
    val folders = remember(current.id, refresh, provider) { mutableStateListOf<Crumb>() }
    var loading by remember(current.id, refresh, provider) { mutableStateOf(true) }
    var loaded by remember(current.id, refresh, provider) { mutableStateOf(false) }
    var hasMore by remember(current.id, refresh, provider) { mutableStateOf(false) }
    var skipped by remember(current.id, refresh, provider) { mutableIntStateOf(0) }
    var error by remember(current.id, refresh, provider) { mutableStateOf("") }
    val authGateway = remember(provider) { AppGraph.authFor(provider) }
    val fileBackend = remember(provider) { AppGraph.filesFor(provider) }
    val token = remember(current.id, refresh, provider) { authGateway.currentTokenOrNull() }

    LaunchedEffect(current.id, refresh, provider) {
        loading = true
        loaded = false
        hasMore = false
        skipped = 0
        error = ""
        var page = 1
        var scannedRows = 0
        val pageSignatures = mutableSetOf<Pair<Long?, Long?>>()
        val seenIds = mutableSetOf<String>()
        try {
            checkNotNull(token) { "登录已过期，请重新登录" }
            while (true) {
                ensureActive()
                check(page <= FolderBrowser.MAX_PAGES) { "已到浏览页数上限，请刷新后重试" }
                authGateway.ensureCurrent(token)
                val batch = fileBackend.browseFolders(current.id, page)
                ensureActive()
                scannedRows += batch.rowCount
                check(scannedRows <= FolderBrowser.MAX_ENTRIES) { "目录项目超过浏览上限，请在云盘中整理后重试" }
                authGateway.ensureCurrent(token)
                if (batch.hasMore) {
                    check(pageSignatures.add(batch.firstId to batch.lastId)) {
                        "云盘返回了重复分页，请刷新重试"
                    }
                }
                batch.folders.forEach { folder ->
                    if (seenIds.add(folder.id)) folders += folder
                }
                skipped += batch.skipped
                loaded = true
                hasMore = batch.hasMore
                // 先让 Compose 显示已经读到的目录，再继续读下一页。
                yield()
                if (!batch.hasMore) break
                page++
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            error = failure.userMessage("加载目录失败，请重试")
        } finally {
            loading = false
        }
    }

    FolderPickerContent(
        title = title,
        selectedId = selectedId,
        path = path,
        folders = folders,
        loading = loading,
        hasMore = hasMore,
        skipped = skipped,
        error = error,
        enabled = loaded && token != null,
        goBack = goBack,
        onRefresh = { refresh++ },
        onPath = { path = it },
        pick = {
            if (loaded && token != null && token == authGateway.currentTokenOrNull()) onPick(current.id, current.name)
        },
    )
}

@Composable
internal fun FolderPickerContent(
    title: String,
    selectedId: String,
    path: List<Crumb>,
    folders: List<Crumb>,
    loading: Boolean,
    hasMore: Boolean,
    skipped: Int,
    error: String,
    enabled: Boolean,
    goBack: () -> Unit,
    onRefresh: () -> Unit,
    onPath: (List<Crumb>) -> Unit,
    pick: () -> Unit,
) = OrganizeSettingsTheme {
    val current = path.last()
    val colors = MiuixTheme.colorScheme
    PageScaffold(
        title = title,
        onBack = goBack,
        modifier = Modifier.navigationBarsPadding(),
        actions = {
            PageIconButton(onClick = onRefresh, enabled = !loading) {
                Icon(
                    MiuixSymbols.refresh,
                    "刷新当前目录",
                    Modifier.size(23.dp),
                    tint = if (!loading) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSurface,
                )
            }
        },
    ) {

        BreadcrumbBar(
            items = path.map { BreadcrumbItem(path = it.id, text = it.name) },
            onItemClick = { index ->
                if (index in 0 until path.lastIndex) onPath(path.take(index + 1))
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            itemMaxWidth = 220.dp,
        )

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.xs),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(folders, key = { it.id }) { folder ->
                val selected = selectedId == folder.id
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = if (selected) colors.tertiaryContainer else colors.surface),
                ) {
                    ArrowPreference(
                        title = folder.name,
                        endActions = { if (selected) Text("已选", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantActions, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        startAction = {
                            Icon(
                                MiuixSymbols.folder,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.padding(end = Space.sm).size(26.dp),
                            )
                        },
                        onClick = { onPath(path + folder) },
                    )
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = Space.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        loading -> CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = colors.primary),
                            size = 24.dp,
                        )
                        error.isNotBlank() -> {
                            Text(error, color = colors.error, fontSize = FontSize.sub)
                            TextButton(
                                text = "重试",
                                onClick = onRefresh,
                                colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.primary),
                                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                minWidth = 0.dp,
                            )
                        }
                        folders.isEmpty() && skipped == 0 ->
                            Text("没有子文件夹，可选择当前目录", color = colors.onSurfaceVariantSummary, fontSize = FontSize.sub)
                    }
                    if (skipped > 0) Text("有 $skipped 项信息不完整，已跳过", color = colors.onSurfaceVariantActions, fontSize = FontSize.caption)
                    if (hasMore && !loading && error.isBlank()) {
                        Text("目录较多，已加载 ${folders.size} 个文件夹", color = colors.onSurfaceVariantActions, fontSize = FontSize.caption)
                    }
                }
            }
        }

        // 目录本身可随时选中；即使后续页正在读取或需要重试，也不阻塞选择当前层级。
        Box(Modifier.fillMaxWidth().padding(Space.md)) {
            val label = if (current.id == "0") "选择我的云盘根目录" else "选择当前目录"
            TextButton(
                text = label,
                enabled = enabled,
                onClick = pick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}
