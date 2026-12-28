package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.auth.AuthState
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.core.formatSize
import com.cloud123.app.data.OfflineApi
import com.cloud123.app.data.OfflineSubmitPending
import com.cloud123.app.data.ResourceSearchItem
import com.cloud123.app.data.ResourceSearchService
import com.cloud123.app.data.WhatsLinkPreview
import com.cloud123.app.data.WhatsLinkService
import com.cloud123.app.data.pikpak.PikPakInstantItem
import com.cloud123.app.data.pikpak.PikPakInstantPreview
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cloud123.app.ui.components.SelectionCheck
import com.cloud123.app.ui.organize.OrganizeFolderPicker
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 点击磁力条目后的跨网盘保存面板：
 * - 无需切换全局当前网盘，可直接在 123 云盘 / 光鸭云盘 之间选择保存目标；
 * - 支持通过 OrganizeFolderPicker(provider = targetProvider) 直接浏览目标网盘的任意文件夹；
 * - 提交时自动解析资源并带目标目录 ID 发起离线下载。
 */
@Composable
fun SaveMagnetSheet(
    item: ResourceSearchItem,
    onDismiss: () -> Unit,
    onSaved: (CloudProvider, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val activeProvider by AppGraph.provider.state.collectAsStateWithLifecycle()
    val cloud123State by AppGraph.authFor(CloudProvider.CLOUD123).state.collectAsStateWithLifecycle()
    val guangyaState by AppGraph.authFor(CloudProvider.GUANGYA).state.collectAsStateWithLifecycle()
    val pan115State by AppGraph.authFor(CloudProvider.PAN115).state.collectAsStateWithLifecycle()
    val pikpakState by AppGraph.authFor(CloudProvider.PIKPAK).state.collectAsStateWithLifecycle()
    val cloud123LoggedIn = cloud123State is AuthState.LoggedIn
    val guangyaLoggedIn = guangyaState is AuthState.LoggedIn
    val pan115LoggedIn = pan115State is AuthState.LoggedIn
    val pikpakLoggedIn = pikpakState is AuthState.LoggedIn
    val cloud123Namespace = remember(cloud123State) { AppGraph.verifiedNamespace(CloudProvider.CLOUD123).orEmpty() }
    val guangyaNamespace = remember(guangyaState) { AppGraph.verifiedNamespace(CloudProvider.GUANGYA).orEmpty() }
    val pan115Namespace = remember(pan115State) { AppGraph.verifiedNamespace(CloudProvider.PAN115).orEmpty() }
    val pikpakNamespace = remember(pikpakState) { AppGraph.verifiedNamespace(CloudProvider.PIKPAK).orEmpty() }

    var targetProvider by remember {
        val saved = ResourceSourcePrefs.loadLastSaveProvider()
        val fallbackActive = if (activeProvider == CloudProvider.BAIDU || activeProvider == CloudProvider.QUARK) {
            when {
                pikpakLoggedIn -> CloudProvider.PIKPAK
                cloud123LoggedIn -> CloudProvider.CLOUD123
                guangyaLoggedIn -> CloudProvider.GUANGYA
                pan115LoggedIn -> CloudProvider.PAN115
                else -> CloudProvider.CLOUD123
            }
        } else {
            activeProvider
        }
        val initial = when {
            saved == CloudProvider.PIKPAK && pikpakLoggedIn -> CloudProvider.PIKPAK
            saved == CloudProvider.GUANGYA && guangyaLoggedIn -> CloudProvider.GUANGYA
            saved == CloudProvider.PAN115 && pan115LoggedIn -> CloudProvider.PAN115
            saved == CloudProvider.CLOUD123 && cloud123LoggedIn -> CloudProvider.CLOUD123
            else -> fallbackActive
        }
        mutableStateOf(initial)
    }
    var targetFolderByProvider by remember(cloud123Namespace, guangyaNamespace, pan115Namespace, pikpakNamespace) {
        mutableStateOf(
            mapOf(
                CloudProvider.CLOUD123 to ResourceSourcePrefs.loadLastSaveFolder(CloudProvider.CLOUD123, cloud123Namespace),
                CloudProvider.GUANGYA to ResourceSourcePrefs.loadLastSaveFolder(CloudProvider.GUANGYA, guangyaNamespace),
                CloudProvider.PAN115 to ResourceSourcePrefs.loadLastSaveFolder(CloudProvider.PAN115, pan115Namespace),
                CloudProvider.PIKPAK to ResourceSourcePrefs.loadLastSaveFolder(CloudProvider.PIKPAK, pikpakNamespace),
            ),
        )
    }
    var pickingFolder by remember { mutableStateOf(false) }

    var magnet by remember(item.id) { mutableStateOf(item.magnet) }
    var resolvingMagnet by remember(item.id) { mutableStateOf(false) }
    var resolvedInfo by remember(item.id, targetProvider) { mutableStateOf<OfflineApi.Resolved?>(null) }
    var pikpakPreview by remember(item.id, magnet) { mutableStateOf<PikPakInstantPreview?>(null) }
    var pikpakPreviewChecked by remember(item.id, magnet) { mutableStateOf(false) }
    var pikpakResolvingInstant by remember(item.id, magnet) { mutableStateOf(false) }
    var pikpakSelectedPaths by remember(item.id, magnet) { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }
    var whatsLinkExpanded by remember(item.id, magnet) { mutableStateOf(false) }
    var whatsLinkLoading by remember(item.id, magnet) { mutableStateOf(false) }
    var whatsLinkPreview by remember(item.id, magnet) { mutableStateOf<WhatsLinkPreview?>(null) }
    var whatsLinkError by remember(item.id, magnet) { mutableStateOf("") }

    fun loadWhatsLinkPreview(force: Boolean = false) {
        val cleanMagnet = magnet.trim()
        if (!cleanMagnet.startsWith("magnet:", ignoreCase = true) || whatsLinkLoading) return
        whatsLinkExpanded = true
        if (!force && whatsLinkPreview != null) return
        whatsLinkLoading = true
        whatsLinkError = ""
        scope.launch {
            try {
                whatsLinkPreview = WhatsLinkService.fetchPreview(cleanMagnet, forceRefresh = force)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                whatsLinkError = err.message ?: "获取内容预览失败"
            } finally {
                whatsLinkLoading = false
            }
        }
    }

    val targetLoggedIn = when (targetProvider) {
        CloudProvider.GUANGYA -> guangyaLoggedIn
        CloudProvider.PAN115 -> pan115LoggedIn
        CloudProvider.CLOUD123 -> cloud123LoggedIn
        CloudProvider.PIKPAK -> pikpakLoggedIn
        CloudProvider.BAIDU, CloudProvider.QUARK -> false
    }
    val (targetDirId, targetDirName) = targetFolderByProvider[targetProvider] ?: ("0" to "根目录")

    // 若列表页未直接带磁力，打开面板时自动抓取详情页提取
    LaunchedEffect(item.id) {
        if (magnet.startsWith("magnet:", ignoreCase = true)) return@LaunchedEffect
        resolvingMagnet = true
        errorText = ""
        try {
            magnet = ResourceSearchService.resolveMagnetIfNeeded(item)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            errorText = err.message ?: "提取磁力链接失败"
        } finally {
            resolvingMagnet = false
        }
    }

    if (pickingFolder) {
        BackHandler { pickingFolder = false }
        OrganizeFolderPicker(
            title = "保存到${targetProvider.displayName}目录",
            selectedId = targetDirId,
            provider = targetProvider,
            onClose = { pickingFolder = false },
            onPick = { id, name ->
                val cleanId = id.ifBlank { "0" }
                val cleanName = if (cleanId == "0") "根目录" else name.ifBlank { cleanId }
                targetFolderByProvider = targetFolderByProvider + (targetProvider to (cleanId to cleanName))
                val ns = when (targetProvider) {
                    CloudProvider.GUANGYA -> guangyaNamespace
                    CloudProvider.PAN115 -> pan115Namespace
                    CloudProvider.CLOUD123 -> cloud123Namespace
                    CloudProvider.PIKPAK -> pikpakNamespace
                    CloudProvider.BAIDU, CloudProvider.QUARK -> ""
                }
                ResourceSourcePrefs.saveLastSaveFolder(targetProvider, ns, cleanId, cleanName)
                pickingFolder = false
            },
        )
        return
    }

    fun submitToCloud() {
        if (busy || resolvingMagnet) return
        if (!targetLoggedIn) {
            errorText = "${targetProvider.displayName}尚未登录，请先前往登录页或登录凭证管理登录"
            return
        }
        val cleanMagnet = magnet.trim()
        if (!cleanMagnet.startsWith("magnet:", ignoreCase = true)) {
            errorText = "未获取到有效磁力链接"
            return
        }
        busy = true
        errorText = ""
        statusText = "正在向${targetProvider.displayName}解析并提交…"
        val selectedProvider = targetProvider
        val dirId = targetDirId
        val dirName = targetDirName
        scope.launch {
            try {
                when (selectedProvider) {
                    CloudProvider.GUANGYA -> {
                        // 光鸭 create_task 支持直接携带 parentId 提交磁力
                        AppGraph.guangyaOffline.submitToFolder(cleanMagnet, emptyList(), dirId)
                    }
                    CloudProvider.PAN115 -> {
                        // 115 lixianssp / add_task_url 支持直接携带 wp_path_id 提交磁力
                        AppGraph.pan115Offline.submitToFolder(cleanMagnet, emptyList(), dirId)
                    }
                    CloudProvider.PIKPAK -> {
                        AppGraph.pikpakOffline.submitToFolder(cleanMagnet, emptyList(), dirId)
                    }
                    CloudProvider.CLOUD123 -> {
                        val account = AppGraph.verifiedNamespace(CloudProvider.CLOUD123)
                            ?: error("123 云盘账号状态未验证，请重新登录后再试")
                        val resolved = resolvedInfo ?: AppGraph.cloud123Offline.resolve(cleanMagnet).also { resolvedInfo = it }
                        AppGraph.cloud123Offline.submitToFolderForAccount(
                            resourceId = resolved.resourceId,
                            fileIds = resolved.fileIds,
                            targetParentId = dirId,
                            account = account,
                        )
                    }
                    CloudProvider.BAIDU -> {
                        error("百度网盘不支持离线下载")
                    }
                    CloudProvider.QUARK -> {
                        error("夸克网盘网页协议暂不支持磁力离线下载")
                    }
                }
                ResourceSourcePrefs.saveLastSaveProvider(selectedProvider)
                val ns = when (selectedProvider) {
                    CloudProvider.GUANGYA -> guangyaNamespace
                    CloudProvider.PAN115 -> pan115Namespace
                    CloudProvider.CLOUD123 -> cloud123Namespace
                    CloudProvider.PIKPAK -> pikpakNamespace
                    CloudProvider.BAIDU, CloudProvider.QUARK -> ""
                }
                ResourceSourcePrefs.saveLastSaveFolder(selectedProvider, ns, dirId, dirName)
                onSaved(selectedProvider, "已提交至${selectedProvider.displayName}「$dirName」")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (pending: OfflineSubmitPending) {
                errorText = pending.message ?: "提交结果待核对，请到传输页离线列表确认"
            } catch (err: Exception) {
                errorText = err.message ?: "提交离线任务失败"
            } finally {
                busy = false
                statusText = ""
            }
        }
    }

    fun resolvePikPakInstant() {
        if (busy || pikpakResolvingInstant || !pikpakLoggedIn) return
        val cleanMagnet = magnet.trim()
        if (!cleanMagnet.startsWith("magnet:", ignoreCase = true)) {
            errorText = "未获取到有效磁力链接"
            return
        }
        pikpakResolvingInstant = true
        errorText = ""
        statusText = "正在查询 PikPak 秒转索引…"
        scope.launch {
            try {
                val preview = AppGraph.pikpakInstant.resolvePreview(cleanMagnet)
                pikpakPreview = preview
                pikpakPreviewChecked = true
                pikpakSelectedPaths = preview?.files
                    ?.filter { it.canInstant }
                    ?.mapTo(linkedSetOf()) { it.path }
                    .orEmpty()
                statusText = if (preview == null) "未收录秒转索引，可改点「提交离线」" else ""
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                errorText = err.message ?: "解析秒转索引失败"
                statusText = ""
            } finally {
                pikpakResolvingInstant = false
            }
        }
    }

    fun submitPikPakInstant() {
        if (busy || resolvingMagnet || !pikpakLoggedIn) return
        val preview = pikpakPreview ?: return
        val chosen = preview.files.filter { it.canInstant && it.path in pikpakSelectedPaths }
        if (chosen.isEmpty()) {
            errorText = "请至少勾选一个可秒转的文件"
            return
        }
        busy = true
        errorText = ""
        val dirId = targetDirId
        val dirName = targetDirName
        scope.launch {
            try {
                val result = AppGraph.pikpakInstant.instantCreateSelected(
                    items = chosen,
                    targetParentId = dirId,
                ) { done, total, name ->
                    statusText = "正在秒转 $done/$total：$name"
                }
                ResourceSourcePrefs.saveLastSaveProvider(CloudProvider.PIKPAK)
                ResourceSourcePrefs.saveLastSaveFolder(CloudProvider.PIKPAK, pikpakNamespace, dirId, dirName)
                if (result.unavailableNames.isEmpty() && result.failedMessages.isEmpty()) {
                    onSaved(CloudProvider.PIKPAK, "已免离线秒转 ${result.createdCount} 个文件至「$dirName」")
                } else {
                    val parts = buildList {
                        if (result.createdCount > 0) add("已秒转 ${result.createdCount} 个")
                        if (result.unavailableNames.isNotEmpty()) add("${result.unavailableNames.size} 个索引未就绪（可改走离线）")
                        if (result.failedMessages.isNotEmpty()) add("失败 ${result.failedMessages.size} 个：${result.failedMessages.first()}")
                    }
                    errorText = parts.joinToString("；")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                errorText = err.message ?: "免离线秒转失败"
            } finally {
                busy = false
                statusText = ""
            }
        }
    }

    SaveMagnetSheetDialog(
        item = item,
        magnet = magnet,
        resolvingMagnet = resolvingMagnet,
        targetProvider = targetProvider,
        cloud123LoggedIn = cloud123LoggedIn,
        guangyaLoggedIn = guangyaLoggedIn,
        pan115LoggedIn = pan115LoggedIn,
        pikpakLoggedIn = pikpakLoggedIn,
        targetDirName = targetDirName,
        resolvedInfo = resolvedInfo,
        busy = busy,
        statusText = statusText,
        errorText = errorText,
        pikpakPreview = pikpakPreview,
        pikpakPreviewChecked = pikpakPreviewChecked,
        pikpakResolvingInstant = pikpakResolvingInstant,
        pikpakSelectedPaths = pikpakSelectedPaths,
        onResolvePikPakInstant = ::resolvePikPakInstant,
        onTogglePikPakItem = { path ->
            pikpakSelectedPaths = if (path in pikpakSelectedPaths) {
                pikpakSelectedPaths - path
            } else {
                pikpakSelectedPaths + path
            }
        },
        onToggleAllPikPakItems = {
            val allInstant = pikpakPreview?.files?.filter { it.canInstant }?.map { it.path }.orEmpty().toSet()
            pikpakSelectedPaths = if (allInstant.isNotEmpty() && pikpakSelectedPaths.containsAll(allInstant)) {
                emptySet()
            } else {
                allInstant
            }
        },
        onSubmitPikPakInstant = ::submitPikPakInstant,
        onSelectProvider = { provider ->
            targetProvider = provider
            ResourceSourcePrefs.saveLastSaveProvider(provider)
            errorText = ""
        },
        onCopyMagnet = {
            clipboard.setText(AnnotatedString(magnet))
            statusText = "已复制磁力链接"
        },
        onPickFolder = { pickingFolder = true },
        onDismiss = onDismiss,
        onSubmit = ::submitToCloud,
        whatsLinkExpanded = whatsLinkExpanded,
        whatsLinkLoading = whatsLinkLoading,
        whatsLinkPreview = whatsLinkPreview,
        whatsLinkError = whatsLinkError,
        onToggleWhatsLink = {
            if (whatsLinkExpanded && !whatsLinkLoading && whatsLinkError.isBlank()) {
                whatsLinkExpanded = false
            } else {
                loadWhatsLinkPreview(force = whatsLinkError.isNotBlank())
            }
        },
    )
}

@Composable
internal fun SaveMagnetSheetDialog(
    item: ResourceSearchItem,
    magnet: String,
    resolvingMagnet: Boolean,
    targetProvider: CloudProvider,
    cloud123LoggedIn: Boolean,
    guangyaLoggedIn: Boolean,
    pan115LoggedIn: Boolean = false,
    pikpakLoggedIn: Boolean = false,
    targetDirName: String,
    resolvedInfo: OfflineApi.Resolved?,
    busy: Boolean,
    statusText: String,
    errorText: String,
    onSelectProvider: (CloudProvider) -> Unit,
    onCopyMagnet: () -> Unit,
    onPickFolder: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
    pikpakPreview: PikPakInstantPreview? = null,
    pikpakPreviewChecked: Boolean = false,
    pikpakResolvingInstant: Boolean = false,
    pikpakSelectedPaths: Set<String> = emptySet(),
    onResolvePikPakInstant: () -> Unit = {},
    onTogglePikPakItem: (String) -> Unit = {},
    onToggleAllPikPakItems: () -> Unit = {},
    onSubmitPikPakInstant: () -> Unit = {},
    whatsLinkExpanded: Boolean = false,
    whatsLinkLoading: Boolean = false,
    whatsLinkPreview: WhatsLinkPreview? = null,
    whatsLinkError: String = "",
    onToggleWhatsLink: () -> Unit = {},
) {
    val context = LocalContext.current
    val previewShots = remember(whatsLinkPreview) {
        whatsLinkPreview?.screenshots?.take(8).orEmpty()
    }
    var zoomedShotIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(previewShots) {
        if (previewShots.isEmpty()) {
            zoomedShotIndex = null
        } else if (zoomedShotIndex != null && zoomedShotIndex !in previewShots.indices) {
            zoomedShotIndex = null
        }
    }
    val targetLoggedIn = when (targetProvider) {
        CloudProvider.GUANGYA -> guangyaLoggedIn
        CloudProvider.PAN115 -> pan115LoggedIn
        CloudProvider.CLOUD123 -> cloud123LoggedIn
        CloudProvider.PIKPAK -> pikpakLoggedIn
        CloudProvider.BAIDU, CloudProvider.QUARK -> false
    }
    OverlayDialog(
        show = true,
        title = "保存磁力到云盘",
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Text(
                text = item.title,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // 磁力预览与复制
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    .padding(horizontal = Space.sm, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                if (resolvingMagnet) {
                    CircularProgressIndicator(size = 14.dp, strokeWidth = 2.dp)
                    Text("正在提取磁力链接…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                } else {
                    Text(
                        text = magnet.ifBlank { "未提取到磁力链接" },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (magnet.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f))
                                .clickable(onClick = onCopyMagnet)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("复制", color = MiuixTheme.colorScheme.primary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // 按需折叠的内容预览（WhatsLink：文件名 / 大小 / 文件数 / 截图）
            if (!resolvingMagnet && magnet.startsWith("magnet:", ignoreCase = true)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                        .padding(horizontal = Space.sm, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !whatsLinkLoading, onClick = onToggleWhatsLink),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Text(
                            text = when {
                                whatsLinkLoading -> "正在查询内容预览…"
                                whatsLinkExpanded && whatsLinkPreview != null -> "内容预览 · 收起"
                                whatsLinkError.isNotBlank() -> "内容预览 · 重试"
                                else -> "内容预览"
                            },
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (whatsLinkLoading) {
                            CircularProgressIndicator(size = 13.dp, strokeWidth = 1.8.dp)
                        } else if (whatsLinkPreview != null && !whatsLinkExpanded) {
                            val meta = buildList {
                                if (whatsLinkPreview.sizeBytes > 0L) add(formatSize(whatsLinkPreview.sizeBytes))
                                if (whatsLinkPreview.fileCount > 0) add("${whatsLinkPreview.fileCount} 文件")
                            }.joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                Text(meta, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 11.sp)
                            }
                        }
                    }
                    if (whatsLinkExpanded && !whatsLinkLoading) {
                        if (whatsLinkError.isNotBlank()) {
                            Text(
                                text = whatsLinkError,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.5.sp,
                            )
                        } else if (whatsLinkPreview != null) {
                            val summary = buildList {
                                if (whatsLinkPreview.sizeBytes > 0L) add(formatSize(whatsLinkPreview.sizeBytes))
                                if (whatsLinkPreview.fileCount > 0) add("${whatsLinkPreview.fileCount} 个文件")
                                if (whatsLinkPreview.fileType.isNotBlank()) add(whatsLinkPreview.fileType)
                            }.joinToString(" · ")
                            if (whatsLinkPreview.name.isNotBlank()) {
                                Text(
                                    text = whatsLinkPreview.name,
                                    color = MiuixTheme.colorScheme.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (summary.isNotBlank()) {
                                Text(
                                    text = summary,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 11.sp,
                                )
                            }
                            if (previewShots.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    previewShots.forEachIndexed { idx, shot ->
                                        AsyncImage(
                                            model = remember(shot.url) {
                                                ImageRequest.Builder(context)
                                                    .data(shot.url)
                                                    .crossfade(true)
                                                    .build()
                                            },
                                            contentDescription = "磁力预览图 ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .width(120.dp)
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(Radius.sm))
                                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                                                .clickable { zoomedShotIndex = idx },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 选择目标云盘
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("目标云盘", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    listOf(
                        CloudProvider.CLOUD123 to cloud123LoggedIn,
                        CloudProvider.GUANGYA to guangyaLoggedIn,
                        CloudProvider.PAN115 to pan115LoggedIn,
                        CloudProvider.PIKPAK to pikpakLoggedIn,
                    ).chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            pair.forEach { (provider, loggedIn) ->
                                val selected = targetProvider == provider
                                val canSwitch = !busy && !resolvingMagnet
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(Radius.md))
                                        .background(
                                            if (selected) MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                                        )
                                        .border(
                                            width = if (selected) 1.dp else Control.hairline,
                                            color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.dividerLine,
                                            shape = RoundedCornerShape(Radius.md),
                                        )
                                        .clickable(enabled = canSwitch) { onSelectProvider(provider) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = provider.displayName,
                                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (loggedIn) "已登录" else "未登录",
                                color = if (loggedIn) Color(0xFF15803D) else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 11.sp,
                            )
                        }
                            }
                        }
                    }
                }
            }

            // 选择目标保存目录
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("保存位置", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        .clickable(enabled = targetLoggedIn && !busy, onClick = onPickFolder)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(MiuixSymbols.folder, null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        text = targetDirName,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (targetLoggedIn) "选择目录" else "需先登录",
                        color = if (targetLoggedIn) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                    )
                }
            }

            // PikPak 专属：免离线索引解析与文件勾选秒转
            if (targetProvider == CloudProvider.PIKPAK && targetLoggedIn && magnet.startsWith("magnet:", ignoreCase = true)) {
                if (pikpakPreview == null) {
                    TextButton(
                        text = when {
                            pikpakResolvingInstant -> "正在查询秒转索引…"
                            pikpakPreviewChecked -> "重新查询秒转索引"
                            else -> "解析秒转（免离线选文件）"
                        },
                        enabled = !busy && !resolvingMagnet && !pikpakResolvingInstant,
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.secondaryContainer,
                            textColor = MiuixTheme.colorScheme.primary,
                        ),
                        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onResolvePikPakInstant,
                    )
                } else {
                    val instantPaths = pikpakPreview.files.filter { it.canInstant }.map { it.path }.toSet()
                    val selectedCount = pikpakSelectedPaths.intersect(instantPaths).size
                    val allPicked = instantPaths.isNotEmpty() && selectedCount == instantPaths.size
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.md))
                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.md))
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "秒转候选 $selectedCount/${instantPaths.size}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (instantPaths.isNotEmpty()) {
                                Text(
                                    text = if (allPicked) "清空" else "全选",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(Radius.pill))
                                        .clickable(enabled = !busy) { onToggleAllPikPakItems() }
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (pikpakPreview.truncated) {
                            Text(
                                text = "资源超过 500 项，仅显示前 500 项；完整转存请改走离线。",
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            pikpakPreview.files.forEach { rf: PikPakInstantItem ->
                                val picked = rf.canInstant && rf.path in pikpakSelectedPaths
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(Radius.sm))
                                        .clickable(enabled = rf.canInstant && !busy) { onTogglePikPakItem(rf.path) }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SelectionCheck(selected = picked) {
                                        if (rf.canInstant && !busy) onTogglePikPakItem(rf.path)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = rf.path.ifBlank { rf.name },
                                            fontSize = 12.sp,
                                            color = if (rf.canInstant) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (rf.canInstant) formatSize(rf.size) else "${formatSize(rf.size)} · 索引未收录（需离线）",
                                            fontSize = 10.5.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = "秒转免排队，但会消耗上传额度（约文件大小 15%）。",
                            fontSize = 10.5.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            if (resolvedInfo != null) {
                Text(
                    text = "已解析：${resolvedInfo.name} · ${formatSize(resolvedInfo.size)} · ${resolvedInfo.fileIds.size} 个文件",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 11.5.sp,
                )
            }

            if (statusText.isNotBlank()) {
                Text(statusText, color = MiuixTheme.colorScheme.primary, fontSize = 12.sp)
            }

            if (errorText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MiuixTheme.colorScheme.error.copy(alpha = 0.10f))
                        .padding(horizontal = Space.sm, vertical = Space.xs),
                ) {
                    Text(errorText, color = MiuixTheme.colorScheme.error, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }

            val usePikPakInstant = targetProvider == CloudProvider.PIKPAK &&
                pikpakPreview != null &&
                pikpakPreview.instantCount > 0
            val pikpakInstantSelectedCount = if (usePikPakInstant) {
                pikpakPreview!!.files.count { it.canInstant && it.path in pikpakSelectedPaths }
            } else {
                0
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                TextButton(
                    text = if (usePikPakInstant) "改走离线" else "取消",
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = if (usePikPakInstant) onSubmit else onDismiss,
                )
                TextButton(
                    text = when {
                        busy && usePikPakInstant -> "秒转中…"
                        busy -> "提交中…"
                        usePikPakInstant -> "秒转 $pikpakInstantSelectedCount 项"
                        else -> "提交离线"
                    },
                    enabled = !busy && !resolvingMagnet && magnet.startsWith("magnet:", ignoreCase = true) && targetLoggedIn &&
                        (!usePikPakInstant || pikpakInstantSelectedCount > 0),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = Space.md, vertical = 10.dp),
                    modifier = Modifier.weight(1f),
                    onClick = if (usePikPakInstant) onSubmitPikPakInstant else onSubmit,
                )
            }
        }
    }

    val startShotIdx = zoomedShotIndex
    if (startShotIdx != null && previewShots.isNotEmpty()) {
        val safeStart = startShotIdx.coerceIn(0, previewShots.lastIndex)
        key(safeStart, previewShots) {
            val pagerState = rememberPagerState(initialPage = safeStart, pageCount = { previewShots.size })
            val dialogTitle = if (previewShots.size > 1) {
                "预览截图 ${pagerState.currentPage + 1} / ${previewShots.size}"
            } else {
                "预览截图"
            }
            OverlayDialog(
                show = true,
                title = dialogTitle,
                onDismissRequest = { zoomedShotIndex = null },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(Radius.md))
                            .background(Color.Black.copy(alpha = 0.88f)),
                    ) { page ->
                        val shot = previewShots[page]
                        AsyncImage(
                            model = remember(shot.url) {
                                ImageRequest.Builder(context)
                                    .data(shot.url)
                                    .crossfade(true)
                                    .build()
                            },
                            contentDescription = "放大预览截图 ${page + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (previewShots.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            previewShots.indices.forEach { idx ->
                                val active = idx == pagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .height(6.dp)
                                        .width(if (active) 16.dp else 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (active) MiuixTheme.colorScheme.primary
                                            else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                                        ),
                                )
                            }
                        }
                    }
                    TextButton(
                        text = "关闭",
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(),
                        onClick = { zoomedShotIndex = null },
                    )
                }
            }
        }
    }
}
