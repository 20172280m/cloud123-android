package com.cloud123.app.ui.settings

import com.cloud123.app.ui.components.PageMessage
import com.cloud123.app.ui.components.PreferenceGroup
import com.cloud123.app.ui.components.PreferenceEntry
import com.cloud123.app.ui.components.PreferenceIcon
import com.cloud123.app.ui.components.PublicDisclosureDialog
import com.cloud123.app.ui.components.PublicDisclosureDocument
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppData
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.Clear
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import com.cloud123.app.ui.components.PageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.cloud123.app.BuildConfig
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.ThemeMode
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.data.PublicDownloads
import com.cloud123.app.data.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

@Composable
fun SettingsScreen(
    onClose: () -> Unit,
    onLogout: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenBackup: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var disclosure by remember { mutableStateOf<PublicDisclosureDocument?>(null) }

    val updateRepository = remember { UpdateRepository() }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<UpdateRepository.AppUpdate?>(null) }
    var updateSources by remember { mutableStateOf<List<UpdateRepository.MirrorSource>>(emptyList()) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf("") }
    val downloadProgress = remember { MutableStateFlow(DownloadProgress()) }
    val progress by downloadProgress.collectAsStateWithLifecycle()

    var confirmLogout by remember { mutableStateOf(false) }
    if (confirmLogout) LogoutDialog(
        onDismiss = { confirmLogout = false },
        onLogout = onLogout,
    )
    BackHandler { onClose() }

    LaunchedEffect(toast) {
        if (toast.isNotEmpty()) {
            delay(1600)
            toast = ""
        }
    }

    val checkForUpdate: () -> Unit = {
        if (!checkingUpdate && !updateDownloading) {
            checkingUpdate = true
            updateError = ""
            scope.launch {
                try {
                    val result = updateRepository.check(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                    updateSources = result.sources
                    val update = result.update
                    if (update == null) {
                        toast = "已是最新版本"
                    } else {
                        availableUpdate = update
                        downloadProgress.value = DownloadProgress()
                    }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    toast = error.message ?: "检查更新失败，请稍后重试"
                } finally {
                    checkingUpdate = false
                }
            }
        }
    }

    val downloadUpdate: () -> Unit = downloadUpdate@{
        val update = availableUpdate ?: return@downloadUpdate
        if (!updateDownloading) {
            updateDownloading = true
            updateError = ""
            scope.launch {
                try {
                    val destination = File(context.cacheDir, "updates/${update.asset}")
                    val file = updateRepository.download(update, updateSources, destination) { downloaded, total ->
                        downloadProgress.value = DownloadProgress(downloaded, total)
                    }
                    // 更新包也保存到 Download/123云盘，再从那里拉起安装；保存失败直接报错重试，不回退缓存。
                    val uri = withContext(Dispatchers.IO) {
                        PublicDownloads.export(context, file, update.asset)
                    }
                    // 给了所有文件权限时 export 返回 file://，直接塞进 Intent 会 FileUriExposedException；
                    // 必须经 FileProvider 转 content:// 再授权给安装器，转换失败回退缓存里的更新包。
                    val installUri = if (uri.scheme == "file") {
                        runCatching {
                            androidx.core.content.FileProvider.getUriForFile(
                                context,
                                context.packageName + ".fileprovider",
                                File(uri.path.orEmpty()),
                            )
                        }.getOrElse {
                            androidx.core.content.FileProvider.getUriForFile(
                                context,
                                context.packageName + ".fileprovider",
                                file,
                            )
                        }
                    } else {
                        uri
                    }
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                        setDataAndType(installUri, "application/vnd.android.package-archive")
                        clipData = android.content.ClipData.newRawUri("APK", installUri)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = android.content.Intent.createChooser(intent, "选择用什么应用打开 APK").apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                    availableUpdate = null
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    updateError = error.message ?: "下载或校验失败，请重试"
                } finally {
                    updateDownloading = false
                }
            }
        }
    }

    val clearCache: () -> Unit = {
        if (!clearing) {
            clearing = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.imageLoader.memoryCache?.clear()
                        context.imageLoader.diskCache?.clear()
                    }
                    toast = "图片缓存已清理"
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    toast = "图片缓存清理未完成，请重试"
                } finally {
                    clearing = false
                }
            }
        }
    }
    SettingsContent(
        clearing = clearing,
        toast = toast,
        onClose = onClose,
        onOpenAccount = onOpenAccount,
        onOpenTheme = onOpenTheme,
        onOpenBackup = onOpenBackup,
        clearCache = clearCache,
        checkingUpdate = checkingUpdate,
        onCheckUpdate = checkForUpdate,
        onConfirmLogout = { confirmLogout = true },
        onOpenPrivacy = { disclosure = PublicDisclosureDocument.PRIVACY },
        onOpenLicenses = { disclosure = PublicDisclosureDocument.LICENSES },
    )
    disclosure?.let { document ->
        PublicDisclosureDialog(document) { disclosure = null }
    }
    availableUpdate?.let { update ->
        UpdateDialog(
            update = update,
            fastestMirror = updateSources.firstOrNull()?.displayName.orEmpty(),
            downloading = updateDownloading,
            downloadedBytes = progress.downloaded,
            totalBytes = progress.total,
            error = updateError,
            onDismiss = { if (!updateDownloading) availableUpdate = null },
            onDownload = downloadUpdate,
        )
    }
}

private data class DownloadProgress(val downloaded: Long = 0L, val total: Long = 0L)

@Composable
private fun ClearingProgress() {
    CircularProgressIndicator(
        modifier = Modifier.size(18.dp),
        strokeWidth = 2.dp,
        colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = MiuixTheme.colorScheme.primary),
        size = 18.dp,
    )
}

@Composable
internal fun SettingsContent(
    clearing: Boolean,
    toast: String,
    onClose: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenBackup: () -> Unit,
    clearCache: () -> Unit,
    onConfirmLogout: () -> Unit,
    checkingUpdate: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
        PageScaffold(
            title = "设置",
            onBack = onClose,
            scrollState = rememberScrollState(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = Space.xxl),
        ) {
            PreferenceGroup("通用") {
                PreferenceEntry(MiuixIcons.Symbol.Theme, "主题设置", onClick = onOpenTheme)
                PreferenceEntry(MiuixIcons.Symbol.Backup, "备份与还原", onClick = onOpenBackup)
                BasicComponent(
                    title = "清理图片缓存",
                    enabled = !clearing,
                    onClick = clearCache,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Clear) },
                    endActions = { if (clearing) ClearingProgress() },
                )
            }
            PreferenceGroup("账号") {
                PreferenceEntry(MiuixIcons.Symbol.Lock, "账号与安全", onClick = onOpenAccount)
                BasicComponent(
                    title = "退出登录",
                    onClick = onConfirmLogout,
                    titleColor = BasicComponentDefaults.titleColor(MiuixTheme.colorScheme.error),
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Power, MiuixTheme.colorScheme.error) },
                )
            }
            PreferenceGroup("关于") {
                PreferenceEntry(MiuixIcons.Symbol.AppData, "应用", "123云盘 · 第三方客户端")
                PreferenceEntry(MiuixIcons.Symbol.Info, "身份", "非官方，与官方无关联")
                PreferenceEntry(MiuixIcons.Symbol.Info, "隐私说明", onClick = onOpenPrivacy)
                PreferenceEntry(MiuixIcons.Symbol.Info, "第三方许可", onClick = onOpenLicenses)
                PreferenceEntry(MiuixIcons.Symbol.Info, "版本", BuildConfig.VERSION_NAME)
                val context = LocalContext.current
                PreferenceEntry(
                    MiuixIcons.Symbol.Info,
                    "GitHub 仓库",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/ssabv/cloud123-android"),
                                ),
                            )
                        }
                    },
                )
                BasicComponent(
                    title = "检查更新",
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdate,
                    startAction = { PreferenceIcon(MiuixIcons.Symbol.Download) },
                    endActions = {
                        if (checkingUpdate) ClearingProgress()
                        else Text("点击检查", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    },
                )
            }
        }

        if (toast.isNotEmpty()) {
            PageMessage(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
        }
    }
}

@Composable
internal fun LogoutDialog(
    onDismiss: () -> Unit,
    onLogout: () -> Unit,
) {
    OverlayDialog(
        show = true,
        title = "退出登录",
        onDismissRequest = onDismiss,
    ) {
        LogoutContent(
            onDismiss = onDismiss,
            onLogout = onLogout,
        )
    }
}

@Composable
internal fun LogoutContent(
    onDismiss: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            Text("退出将清除当前账号的上传和下载记录及未完成的断点。已保存的文件会保留。")
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.fillMaxWidth(), 
                    text = "取消",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.fillMaxWidth(), 
                    text = "退出登录",
                    onClick = { onDismiss(); onLogout() },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    minWidth = 0.dp,
                )
            }
        }
    }
}
