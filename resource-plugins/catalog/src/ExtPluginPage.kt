package com.cloud123.app.ui.resource

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.core.ResourceSource
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.core.ResourceSiteParser
import com.cloud123.app.data.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val pluginEase = CubicBezierEasing(0.2833f, 0.99f, 0.31833f, 0.99f)
internal fun pluginEnter() = slideInHorizontally(tween(500, easing = pluginEase)) { it }
internal fun pluginExit() = slideOutHorizontally(tween(320, easing = pluginEase)) { it }
internal fun pluginTransition(push: Boolean): ContentTransform = if (push) {
    ContentTransform(pluginEnter(), slideOutHorizontally(tween(500, easing = pluginEase)) { -it / 4 } +
        fadeOut(tween(500), targetAlpha = 0.8f), 1f)
} else {
    ContentTransform(slideInHorizontally(tween(320, easing = pluginEase)) { -it / 4 } +
        fadeIn(tween(320), initialAlpha = 0.8f), pluginExit(), -1f)
}

@Composable
internal fun PluginLaunchButton(open: () -> Unit) {
    val accent = rememberExtAccentPalette()
    Box(Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).background(accent.pinkSoft)
        .clickable(onClick = open).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
        Text("插件", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = accent.pink)
    }
}

private enum class PluginPanel { SETTINGS, SOURCE, ACCOUNT, DATA, CLOUD }

/** 保持片库根页面在栈底。详情、账号和网页各自处理返回，不销毁已经浏览过的列表。 */
@Composable
internal fun ExtPluginPage(
    onExit: () -> Unit,
    onPick: (ResourceSearchItem) -> Unit,
    onSave: (ResourceSearchItem) -> Unit,
    onGlobalSearch: (String) -> Unit,
    onShowToast: (String) -> Unit,
    settingsOnly: Boolean = false,
) {
    val revision = ResourceSourcePrefs.revision
    val plugin = remember(revision) { ExtSourcePluginEngine.activeOrNull() }
    val base = plugin?.let { it.webBaseUrl.ifBlank { it.baseUrl } }.orEmpty()
    val title = plugin?.name?.ifBlank { null } ?: "插件"
    val sourceKey = plugin?.let { ExtCatalogSessionCache.buildSourceKey(it.baseUrl, it.id, it.rawJson) }.orEmpty()
    val target = LocalShelfTarget.current
    val requested = remember(target) { target?.let { ExtCatalogItemCodec.decodeList(it.payload).firstOrNull() } }
    var stack by remember(sourceKey) { mutableStateOf<List<ExtOverlayEntry>>(
        if (!settingsOnly && requested != null) listOf(ExtOverlayEntry.Detail(requested)) else
        if (sourceKey.isNotEmpty() && CatalogSession.pluginKey == sourceKey)
            CatalogSession.extOverlayStack else emptyList(),
    ) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(stack.lastOrNull()?.key) {
        if (!settingsOnly && stack.lastOrNull() is ExtOverlayEntry.Detail) ResourceShelf(context).touchCatalog()
    }
    var reload by remember { mutableIntStateOf(CatalogSession.extCatalogReloadSignal) }
    var search by remember(sourceKey) { mutableStateOf("") }
    var panel by remember { mutableStateOf<PluginPanel?>(if (settingsOnly) PluginPanel.SETTINGS else null) }
    var loginTarget by remember(sourceKey) { mutableStateOf<PluginLoginTarget?>(null) }
    var verify by remember(sourceKey) { mutableStateOf("") }
    var accountFromGate by remember(sourceKey) { mutableStateOf("") }
    var authRevision by remember { mutableIntStateOf(0) }
    val colors = MiuixTheme.colorScheme
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp
    val depth = stack.size
    val overlay = panel != null || depth != 0 || verify.isNotEmpty()
    val shift by animateFloatAsState(if (overlay) -0.25f else 0f, tween(if (overlay) 500 else 320, easing = pluginEase), label = "pluginParallax")
    val frame = stack.lastOrNull()?.let { ExtOverlayFrame(it, depth) }
    fun clearPages() {
        ExtCatalogSessionCache.clear()
        extActorPageCache.evictAll()
        collectionPageCache.evictAll()
        extDetailPageCache.evictAll()
        reload++
        authRevision++
    }
    fun authenticate(url: String) {
        val target = url.ifBlank { base }
        if (ExtSourcePluginEngine.isLoginRedirectUrl(target)) {
            PluginAccountStatus.forget(base)
            accountFromGate = target
            panel = PluginPanel.ACCOUNT
            authRevision++
        } else { loginTarget = null; verify = target }
    }
    fun pop() { if (stack.isNotEmpty()) stack = stack.dropLast(1) }
    fun closePanel() {
        if (settingsOnly && panel == PluginPanel.SETTINGS) { onExit(); return }
        panel = if (panel == PluginPanel.SETTINGS || accountFromGate.isNotEmpty()) null else PluginPanel.SETTINGS
        accountFromGate = ""
    }
    if (!settingsOnly) SideEffect {
        CatalogSession.extOverlayStack = stack
        CatalogSession.pluginKey = sourceKey
        CatalogSession.extCatalogReloadSignal = reload
    }
    BackHandler { onExit() }
    Box(Modifier.fillMaxSize().background(colors.background).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent() }
    }) {
        if (!settingsOnly) {
        Box(Modifier.fillMaxSize().then(if (overlay) Modifier.clearAndSetSemantics {} else Modifier).graphicsLayer { translationX = size.width * shift }.statusBarsPadding()) {
            ExtCatalogSection(
                siteName = title, baseUrl = base, bottomClearance = bottom, reloadSignal = reload,
                externalSearchQuery = search, onConsumeExternalSearch = { search = "" },
                onExit = onExit, onOpenSettings = { panel = PluginPanel.SETTINGS },
                onOpenImportPlugin = { panel = PluginPanel.SOURCE },
                onOpenDetail = { stack = listOf(ExtOverlayEntry.Detail(it)) },
                onOpenActor = { actor, ref -> stack = listOf(ExtOverlayEntry.Actor(actor, ref)) },
                onOpenCollection = { stack = listOf(ExtOverlayEntry.Collection(it)) },
                onOpenGlobalMagnetSearch = onGlobalSearch, onVerifySite = ::authenticate, onShowToast = onShowToast,
            )
        }
        if (shift != 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = -shift * 0.8f)))
        AnimatedContent(
            targetState = frame, contentKey = { it?.let { f -> "${f.depth}:${f.entry.key}" } },
            transitionSpec = { pluginTransition((targetState?.depth ?: 0) >= (initialState?.depth ?: 0)) },
            label = "pluginDetailStack",
        ) { screen ->
            if (screen != null) Box(Modifier.fillMaxSize().background(colors.background)) {
                when (val entry = screen.entry) {
                    is ExtOverlayEntry.Detail -> ExtCatalogDetailScreen(
                        title, base, entry, bottom, reload, ::pop, onPick, onSave,
                        onOpenRelated = { stack = stack + ExtOverlayEntry.Detail(it) },
                        onOpenActor = { actor, ref -> stack = stack + ExtOverlayEntry.Actor(actor, ref) },
                        onOpenCollection = { stack = stack + ExtOverlayEntry.Collection(it) },
                        onSearchKeyword = { stack = emptyList(); search = it },
                        onVerifySite = ::authenticate, onShowToast = onShowToast,
                    )
                    is ExtOverlayEntry.Actor -> ExtCatalogActorScreen(
                        title, base, entry.actor, entry.referer, bottom, reload, ::pop,
                        { stack = stack + ExtOverlayEntry.Detail(it) }, ::authenticate, onShowToast,
                    )
                    is ExtOverlayEntry.Collection -> ExtCatalogCollectionScreen(
                        title, base, entry.collection, bottom, reload, ::pop,
                        { stack = stack + ExtOverlayEntry.Detail(it) }, ::authenticate, onShowToast,
                    )
                }
            } else Spacer(Modifier.fillMaxSize())
        }
        }
        AnimatedContent(targetState = panel, label = "pluginPanels", transitionSpec = {
            pluginTransition((targetState?.ordinal ?: -1) > (initialState?.ordinal ?: -1))
        }) { page ->
            if (page != null) Box(Modifier.fillMaxSize().background(colors.background)) {
                BackHandler { closePanel() }
                when (page) {
                    PluginPanel.SETTINGS -> PluginSettings(plugin, ::closePanel,
                        account = { panel = PluginPanel.ACCOUNT },
                        data = { panel = PluginPanel.DATA }, cloud = { panel = PluginPanel.CLOUD }, onImport = { panel = PluginPanel.SOURCE },
                        refresh = { clearPages(); if (!settingsOnly) panel = null }, onShowToast = onShowToast)
                    PluginPanel.ACCOUNT -> if (plugin != null) PluginAccountPage(plugin, accountFromGate, authRevision, ::closePanel,
                        open = { url, fill -> loginTarget = fill; verify = url },
                        onClear = { clearPages(); onShowToast("已清除当前站点在本机的登录状态") }, onMessage = onShowToast)
                    PluginPanel.SOURCE -> CatalogOptions(::closePanel)
                    PluginPanel.DATA -> PluginDataPage(::closePanel, onShowToast)
                    PluginPanel.CLOUD -> if (plugin != null) PluginCloudBackup(plugin.id, ::closePanel)
                }
            } else Spacer(Modifier.fillMaxSize())
        }
        if (verify.isNotBlank()) {
            ResourceVerifyWebViewOverlay(
                source = ResourceSource(id = "ext_catalog", name = title, baseUrl = base, parser = ResourceSiteParser.GENERIC_HTML),
                verifyUrl = verify,
                loginTarget = loginTarget,
                onDismiss = { verify = ""; loginTarget = null },
                onVerified = { saved ->
                    if (saved) {
                        ExtSessionCookieStore.clearForUrls(listOf(verify, base))
                        clearPages()
                        if (accountFromGate.isNotEmpty()) { panel = null; accountFromGate = "" }
                    } else onShowToast("尚未完成站点验证")
                },
            )
        }
    }
}
