package com.cloud123.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.cloud123.app.data.BackupValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class ThemePresetTest {
    @Test fun existingHomeChoiceIsTheFallback() {
        assertEquals(ThemePreset.BLUE, ThemePreset.restore(null, false))
        assertEquals(ThemePreset.GOLD, ThemePreset.restore(null, true))
        assertEquals(ThemePreset.BLUE, ThemePreset.restore("BLUE", true))
        assertEquals(ThemePreset.GOLD, ThemePreset.restore("future", true))
        for (preset in ThemePreset.entries) {
            assertEquals(preset, ThemePreset.restore(preset.name, true))
        }
    }

    @Test fun switchingBetweenSystemColorsAndPresetsKeepsLastChoice() {
        val appearance = MiuixAppearance(null)
        appearance.selectPreset(ThemePreset.JADE)
        appearance.enableMonet(true)
        assertTrue(appearance.monet)
        appearance.enableMonet(false)
        assertEquals(ThemePreset.JADE, appearance.preset)
        appearance.enableMonet(true)
        appearance.selectPreset(ThemePreset.GRAPHITE)
        assertFalse(appearance.monet)
        assertEquals(ThemePreset.GRAPHITE, appearance.preset)
    }

    @Test fun presetsHaveReadableTextInBothModes() {
        fun contrast(a: Color, b: Color): Float {
            val x = a.luminance()
            val y = b.luminance()
            return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
        }
        for (preset in ThemePreset.entries) for (night in listOf(false, true)) {
            val base = if (night) darkColorScheme() else lightColorScheme()
            val colors = preset.colors(base, night)
            val label = "$preset dark=$night"
            assertTrue(label, contrast(colors.onSurface, colors.surfaceContainer) >= 7f)
            assertTrue(label, contrast(colors.primary, colors.surface) >= 4.5f)
            assertTrue(label, contrast(colors.onPrimary, colors.primary) >= 4.5f)
            assertTrue(label, contrast(colors.onSurfaceVariantSummary, colors.surfaceContainer) >= 4.5f)
            assertEquals(base.error, colors.error)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupRejectsNonStringPreset() {
        BackupValidation.validate("miuix_ui", "preset", true)
    }
}
