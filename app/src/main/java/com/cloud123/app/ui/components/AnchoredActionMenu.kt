package com.cloud123.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.MiuixSymbols
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Call directly inside the button's Box: Miuix reads its parent's bounds as the anchor.
 * Width belongs to the content, not popupModifier (which sizes the full-screen host in rc06).
 * A regular scrollable Column avoids ListPopupColumn's intrinsic-height pass through menu rows.
 */
@Composable
internal fun AnchoredActionMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    width: Dp = 192.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val positionProvider = remember {
        ListPopupDefaults.dropdownPositionProvider(verticalMargin = 6.dp)
    }
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
    OverlayListPopup(
        show = expanded,
        onDismissRequest = onDismissRequest,
        alignment = PopupPositionProvider.Align.End,
        popupPositionProvider = positionProvider,
    ) {
        Column(
            modifier = Modifier
                .width(width * fontScale)
                .semantics {
                    paneTitle = title
                    isTraversalGroup = true
                }
                .focusGroup()
                .verticalScroll(rememberScrollState())
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

/** Compact menu row with a 40dp minimum hit area; text can wrap with system fonts. */
@Composable
internal fun AnchoredActionMenuItem(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    selected: Boolean? = null,
    danger: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val foreground = when {
        danger -> colors.error
        selected == true -> colors.primary
        else -> colors.onSurface
    }
    val interaction = if (selected != null) {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected == true) colors.secondaryContainer else Color.Transparent)
            .then(interaction)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        } else {
            Icon(icon, null, modifier = Modifier.size(20.dp), tint = foreground)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = FontSize.body,
            lineHeight = 22.sp,
            fontWeight = if (selected == true) FontWeight.Medium else FontWeight.Normal,
            color = foreground,
        )
        if (selected != null) {
            Spacer(Modifier.width(12.dp))
            if (selected) {
                Icon(MiuixSymbols.ok, null, modifier = Modifier.size(20.dp), tint = foreground)
            } else {
                Spacer(Modifier.size(20.dp))
            }
        }
    }
}
