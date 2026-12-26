package com.cloud123.app.ui.cleanup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.data.IndexedCloudFile
import com.cloud123.app.data.StorageCleanupScanner
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.FolderNavigationTarget
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.rootCrumb
import com.cloud123.app.ui.files.DeleteConfirmSheet
import com.cloud123.app.ui.files.FastlinkSheet
import com.cloud123.app.ui.files.FileDetailSheet
import com.cloud123.app.ui.files.GuangyaTo123Sheet
import com.cloud123.app.ui.files.PikPakToGuangyaSheet
import com.cloud123.app.ui.files.MovePickerSheet
import com.cloud123.app.ui.files.NameInputSheet
import com.cloud123.app.ui.files.ShareSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed interface DupDetailSubSheet {
    data object Rename : DupDetailSubSheet
    data object Move : DupDetailSubSheet
    data object Copy : DupDetailSubSheet
    data object Share : DupDetailSubSheet
    data object Delete : DupDetailSubSheet
    data object Fastlink : DupDetailSubSheet
    data object TransferTo123 : DupDetailSubSheet
    data object TransferToGuangya : DupDetailSubSheet
}

/**
 * 查重结果点击 ⓘ 图标后打开的独立「详细信息 / 文件属性」页：
 * - 展示完整文件属性、蓝色可点「位置」（如 `根目录 > 新刮削整理 > ...`），点击直达对应目录；
 * - 内置重命名、移动、复制、分享、下载、删除（移入回收站）、秒传、收藏、标签与备注操作。
 */
@Composable
internal fun DuplicateFileDetailOverlay(
    entry: IndexedCloudFile,
    onDismiss: () -> Unit,
    onOpenDirectory: ((FolderNavigationTarget) -> Unit)? = null,
    onRenamed: (fileId: String, newName: String) -> Unit = { _, _ -> },
    onTrashed: (fileId: String) -> Unit = {},
    onFilesChanged: () -> Unit = {},
    onToast: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val provider by AppGraph.provider.state.collectAsStateWithLifecycle()

    var currentFile by remember(entry.file.id) { mutableStateOf(entry.file) }
    LaunchedEffect(entry.file) { currentFile = entry.file }

    var resolvedCrumbs by remember(entry.file.id) { mutableStateOf(entry.parentCrumbs) }
    var resolvedLocation by remember(entry.file.id) { mutableStateOf(entry.detailLocation()) }

    LaunchedEffect(entry.file.id, entry.file.parentId) {
        val pid = entry.file.parentId.ifBlank { "0" }
        if (resolvedCrumbs.isEmpty() || resolvedCrumbs.last().id != pid) {
            val fetched = StorageCleanupScanner.resolveFolderCrumbs(
                backend = AppGraph.files,
                folderId = pid,
                fallbackName = entry.parentFolderName(),
            )
            resolvedCrumbs = fetched
            resolvedLocation = fetched.joinToString(" > ") { it.name }.ifBlank { "根目录" }
        }
    }

    var subSheet by remember(entry.file.id) { mutableStateOf<DupDetailSubSheet?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf("") }

    fun closeSub() {
        if (!busy) {
            subSheet = null
            actionError = ""
        }
    }

    FileDetailSheet(
        file = currentFile,
        location = resolvedLocation,
        onDismiss = onDismiss,
        onOpenLocation = onOpenDirectory?.let { openDir ->
            {
                val pid = currentFile.parentId.ifBlank { "0" }
                val target = FolderNavigationTarget(
                    folderId = pid,
                    folderName = resolvedCrumbs.lastOrNull()?.name ?: entry.parentFolderName(),
                    crumbs = resolvedCrumbs,
                )
                onDismiss()
                openDir(target)
            }
        },
        onOpenDirectory = onOpenDirectory?.let { openDir ->
            { target ->
                onDismiss()
                openDir(target)
            }
        },
        onDownload = {
            AppGraph.downloads.enqueue(currentFile)
                .onSuccess { onToast("已加入下载") }
                .onFailure { onToast(it.message ?: "下载失败") }
        },
        onRename = {
            actionError = ""
            subSheet = DupDetailSubSheet.Rename
        },
        onMove = {
            actionError = ""
            subSheet = DupDetailSubSheet.Move
        },
        onCopy = {
            actionError = ""
            subSheet = DupDetailSubSheet.Copy
        },
        onShare = { subSheet = DupDetailSubSheet.Share },
        onDelete = {
            actionError = ""
            subSheet = DupDetailSubSheet.Delete
        },
        onFastlink = { subSheet = DupDetailSubSheet.Fastlink },
        onTransferTo123 = if (provider == CloudProvider.GUANGYA) {
            { subSheet = DupDetailSubSheet.TransferTo123 }
        } else null,
        onTransferToGuangya = if (provider == CloudProvider.PIKPAK) {
            { subSheet = DupDetailSubSheet.TransferToGuangya }
        } else null,
        enableDuplicateCheck = false,
        onFilesChanged = onFilesChanged,
    )

    when (subSheet) {
        DupDetailSubSheet.Rename -> NameInputSheet(
            title = "重命名",
            initial = currentFile.name,
            placeholder = "请输入新名称",
            confirmText = "保存",
            busy = busy,
            serverError = actionError,
            onDismiss = ::closeSub,
            onConfirm = { newName ->
                busy = true
                actionError = ""
                scope.launch {
                    try {
                        AppGraph.files.rename(currentFile.id, newName)
                        currentFile = currentFile.copy(name = newName)
                        onRenamed(currentFile.id, newName)
                        onFilesChanged()
                        onToast("已重命名")
                        subSheet = null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        actionError = err.message ?: "重命名失败"
                    } finally {
                        busy = false
                    }
                }
            },
        )

        DupDetailSubSheet.Move -> MovePickerSheet(
            fileName = currentFile.name,
            excludeIds = setOf(currentFile.id),
            sourceParentId = currentFile.parentId,
            startCrumbs = listOf(rootCrumb()),
            busy = busy,
            serverError = actionError,
            onDismiss = ::closeSub,
            onMove = { targetParentId ->
                busy = true
                actionError = ""
                scope.launch {
                    try {
                        AppGraph.files.move(listOf(currentFile.id), targetParentId)
                        currentFile = currentFile.copy(parentId = targetParentId)
                        val updatedCrumbs = StorageCleanupScanner.resolveFolderCrumbs(AppGraph.files, targetParentId)
                        resolvedCrumbs = updatedCrumbs
                        resolvedLocation = updatedCrumbs.joinToString(" > ") { it.name }.ifBlank { "根目录" }
                        onFilesChanged()
                        onToast("已移动")
                        subSheet = null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        actionError = err.message ?: "移动失败"
                    } finally {
                        busy = false
                    }
                }
            },
        )

        DupDetailSubSheet.Copy -> MovePickerSheet(
            fileName = currentFile.name,
            excludeIds = setOf(currentFile.id),
            sourceParentId = null,
            startCrumbs = listOf(rootCrumb()),
            title = "复制到",
            confirmText = "复制到这里",
            busy = busy,
            serverError = actionError,
            onDismiss = ::closeSub,
            onMove = { targetParentId ->
                busy = true
                actionError = ""
                scope.launch {
                    try {
                        AppGraph.files.copyBatch(listOf(currentFile), targetParentId)
                        onFilesChanged()
                        onToast("已复制")
                        subSheet = null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        actionError = err.message ?: "复制失败"
                    } finally {
                        busy = false
                    }
                }
            },
        )

        DupDetailSubSheet.Share -> ShareSheet(
            files = listOf(currentFile),
            onDismiss = ::closeSub,
        )

        DupDetailSubSheet.Delete -> DeleteConfirmSheet(
            file = currentFile,
            busy = busy,
            error = actionError,
            onDismiss = ::closeSub,
            onConfirm = {
                busy = true
                actionError = ""
                scope.launch {
                    try {
                        AppGraph.files.trash(listOf(currentFile.id))
                        subSheet = null
                        onTrashed(currentFile.id)
                        onFilesChanged()
                        onToast("已将「${currentFile.name}」移入回收站")
                        onDismiss()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        actionError = err.message ?: "移入回收站失败"
                    } finally {
                        busy = false
                    }
                }
            },
        )

        DupDetailSubSheet.Fastlink -> FastlinkSheet(
            files = listOf(currentFile),
            onDismiss = ::closeSub,
            onToast = onToast,
        )

        DupDetailSubSheet.TransferTo123 -> GuangyaTo123Sheet(
            files = listOf(currentFile),
            onDismiss = ::closeSub,
            onToast = onToast,
        )

        DupDetailSubSheet.TransferToGuangya -> PikPakToGuangyaSheet(
            files = listOf(currentFile),
            onDismiss = ::closeSub,
            onToast = onToast,
        )

        null -> Unit
    }
}
