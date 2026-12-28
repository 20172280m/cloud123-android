package com.cloud123.app.ui.library

import com.cloud123.app.ui.userMessage
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.TextButton
import androidx.compose.foundation.layout.PaddingValues
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloud123.app.data.LocalLibraryStore
import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件详情内的收藏卡：已收藏时展示收藏时间、分组路径与备注，并提供编辑备注、移动分组。
 * 与鸿蒙 FileFavoriteCard 同口径，收藏变更后随 LocalLibraryStore.revision 立即刷新。
 */
@Composable
fun FileFavoriteCard(file: PanFile) {
    LocalLibraryStore.revision
    val item = LocalLibraryStore.favoriteItem(file.id) ?: return

    var showNote by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var pickerError by remember { mutableStateOf("") }
    var showGroupEdit by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var groupError by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }

    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(1800)
            feedback = ""
        }
    }

    FavoriteCardContent(
        group = LocalLibraryStore.favoriteGroupPath(item.groupId),
        time = item.favoritedAt,
        note = item.note,
        feedback = feedback,
        onNote = { noteDraft = item.note; showNote = true },
        onGroup = { pickerError = ""; showPicker = true },
    )

    if (showNote) {
        FavoriteNoteEditSheet(
            title = file.name,
            value = noteDraft,
            error = "",
            onValueChange = { noteDraft = it },
            onDismiss = { showNote = false },
            onSave = {
                LocalLibraryStore.setFavoriteNote(file.id, noteDraft)
                showNote = false
                feedback = if (noteDraft.isBlank()) "备注已清除" else "备注已保存"
            },
        )
    }

    if (showPicker) {
        FavoriteGroupPickerSheet(
            nodes = LocalLibraryStore.favoriteGroupTree(),
            currentGroupId = item.groupId,
            error = pickerError,
            onDismiss = { showPicker = false },
            onPick = { groupId ->
                try {
                    LocalLibraryStore.moveFavorites(setOf(file.id), groupId)
                    showPicker = false
                    feedback = "已移动到「${LocalLibraryStore.favoriteGroupPath(groupId)}」"
                } catch (error: Exception) {
                    pickerError = error.userMessage("移动分组失败")
                }
            },
            onCreateGroup = {
                showPicker = false
                groupName = ""
                groupError = ""
                showGroupEdit = true
            },
        )
    }

    if (showGroupEdit) {
        FavoriteGroupEditSheet(
            editing = null,
            parentPath = "顶层分组",
            name = groupName,
            error = groupError,
            onNameChange = { groupName = it; groupError = "" },
            onDismiss = { showGroupEdit = false },
            onSave = {
                try {
                    val group = LocalLibraryStore.createFavoriteGroup(groupName)
                    LocalLibraryStore.moveFavorites(setOf(file.id), group.id)
                    showGroupEdit = false
                    feedback = "分组已创建，收藏已移入"
                } catch (error: Exception) {
                    groupError = error.userMessage("创建分组失败")
                }
            },
        )
    }
}

@Composable
private fun FavoriteCardAction(label: String, onClick: () -> Unit) {
    TextButton(
        text = label,
        onClick = onClick,
        insideMargin = PaddingValues(horizontal = Space.sm, vertical = 6.dp),
        minWidth = 0.dp,
        minHeight = 32.dp,
    )
}

private fun formatFavoriteDateTime(ms: Long): String {
    if (ms <= 0) return "时间未知"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}

@Composable
internal fun FavoriteCardContent(
    group: String,
    time: Long,
    note: String,
    feedback: String,
    onNote: () -> Unit,
    onGroup: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.sm)
            .clip(RoundedCornerShape(Radius.lg))
            .background(MiuixTheme.colorScheme.surface)
            .border(Control.hairline, MiuixTheme.colorScheme.dividerLine, RoundedCornerShape(Radius.lg))
            .padding(Space.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(MiuixSymbols.favoritesFill, null, tint = MiuixTheme.colorScheme.onSurface, modifier = Modifier.size(Control.iconMd))
            Spacer(Modifier.width(Space.xs))
            Text("收藏", fontSize = FontSize.headline, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            FavoriteCardAction("备注", onNote)
            Spacer(Modifier.width(Space.xxs))
            FavoriteCardAction("分组", onGroup)
        }
        Spacer(Modifier.height(Space.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                MiuixSymbols.folder,
                null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(Control.iconSm),
            )
            Spacer(Modifier.width(Space.xxs))
            Text(
                group,
                fontSize = FontSize.sub,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Space.xs))
            Text(
                formatFavoriteDateTime(time),
                fontSize = FontSize.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(Space.xxs))
            NoteMarkdownContent(note)
        }
        if (feedback.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            Text(feedback, fontSize = FontSize.caption, color = MiuixTheme.colorScheme.primary)
        }
    }
}
