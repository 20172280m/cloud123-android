package com.cloud123.app.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.cloud123.app.ui.theme.Space
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PreferenceGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    SmallTitle(text = title, modifier = Modifier.padding(top = Space.xs))
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.md), content = content)
}

/** BasicComponent measures the leading slot and inserts its own horizontal gap. */
@Composable
internal fun PreferenceIcon(symbol: VariableSymbol, tint: Color = MiuixTheme.colorScheme.onBackground) {
    Icon(painter = rememberSymbolPainter(symbol), contentDescription = null, tint = tint)
}

@Composable
internal fun PreferenceEntry(
    symbol: VariableSymbol,
    title: String,
    value: String = "",
    summary: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val label: @Composable () -> Unit = {
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (onClick == null) {
        BasicComponent(
            title = title,
            summary = summary,
            startAction = { PreferenceIcon(symbol) },
            endActions = { if (value.isNotEmpty()) label() },
        )
    } else if (value.isEmpty()) {
        ArrowPreference(
            title = title,
            summary = summary,
            startAction = { PreferenceIcon(symbol) },
            onClick = onClick,
        )
    } else {
        ArrowPreference(
            title = title,
            summary = summary,
            startAction = { PreferenceIcon(symbol) },
            endActions = { label() },
            onClick = onClick,
        )
    }
}
