package com.cloud123.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.ThemeMode
import com.cloud123.app.ui.theme.Control
import com.cloud123.app.ui.theme.FontSize
import com.cloud123.app.ui.theme.LocalAppearance
import com.cloud123.app.ui.theme.MiuixSymbols
import com.cloud123.app.ui.theme.Radius
import com.cloud123.app.ui.theme.Space
import com.cloud123.app.ui.theme.ThemePreset
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Both retained tabs read the same appearance state. Only popup visibility is local. */
@Composable
internal fun ThemeShortcut(onOpenTheme: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val appearance = LocalAppearance.current
    val mode = AppearanceStore.mode
    val name = if (appearance.monet) "系统取色" else appearance.preset.label
    val colors = MiuixTheme.colorScheme
    Box {
        Box(
            modifier = Modifier.size(Control.topControlSize).clip(CircleShape).combinedClickable(
                role = Role.Button, onClick = { expanded = true },
                onLongClickLabel = "主题设置", onLongClick = onOpenTheme,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MiuixSymbols.themePalette, "切换主题，${mode.label}，$name", Modifier.size(23.dp), tint = colors.onSurface)
        }
        AnchoredActionMenu(expanded, { expanded = false }, "切换主题", width = 276.dp) {
            Row(Modifier.fillMaxWidth().selectableGroup().padding(Space.xxs)) {
                ThemeMode.entries.forEach { option ->
                    val selected = option == mode
                    val tint = if (selected) colors.primary else colors.onSurface
                    val icon = when (option) {
                        ThemeMode.SYSTEM -> MiuixSymbols.autoAppearance
                        ThemeMode.LIGHT -> MiuixSymbols.displayBrightness
                        ThemeMode.DARK -> MiuixSymbols.moon
                    }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(Radius.sm))
                            .background(if (selected) colors.secondaryContainer else Color.Transparent)
                            .selectable(selected, role = Role.RadioButton) { AppearanceStore.select(option) }
                            .padding(vertical = Space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(icon, null, Modifier.size(Control.iconMd), tint = tint)
                        Spacer(Modifier.height(Space.xxs))
                        Text(option.label, fontSize = FontSize.footnote, color = tint)
                    }
                }
            }
            ThemeSwatches()
            Spacer(Modifier.padding(horizontal = Space.sm).fillMaxWidth().height(Control.hairline).background(colors.dividerLine))
            AnchoredActionMenuItem("主题设置", MiuixSymbols.settings, onClick = {
                expanded = false
                onOpenTheme()
            })
        }
    }
}

@Composable
internal fun ThemeSwatches() {
    val appearance = LocalAppearance.current
    val colors = MiuixTheme.colorScheme
    val choices = remember { ThemePreset.entries.toList() + listOf(null) }
    Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = Space.xxs)) {
        choices.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { preset ->
                    val selected = if (appearance.monet) preset == null else preset == appearance.preset
                    val swatch = preset?.swatch
                    val stops = if (swatch == null) listOf(Color(0xFF669DF7), Color(0xFF53B697), Color(0xFFF5BF5D))
                        else listOf(lerp(swatch, Color.White, .32f), swatch, lerp(swatch, Color.Black, .12f))
                    Column(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(Radius.sm))
                            .selectable(selected, role = Role.RadioButton) {
                                if (preset == null) appearance.enableMonet(true) else appearance.selectPreset(preset)
                            }.padding(vertical = Space.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.xxs),
                    ) {
                        Box(Modifier.size(30.dp).background(Brush.linearGradient(stops), CircleShape), contentAlignment = Alignment.Center) {
                            if (selected) Icon(MiuixSymbols.ok, null, Modifier.size(18.dp), tint = Color.White)
                        }
                        Text(preset?.label ?: "系统取色", fontSize = FontSize.footnote,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.primary else colors.onSurface)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
