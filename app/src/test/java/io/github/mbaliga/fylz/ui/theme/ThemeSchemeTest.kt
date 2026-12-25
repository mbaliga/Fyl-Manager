package io.github.mbaliga.fylz.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Eight colours in, a whole Material scheme out. */
class ThemeSchemeTest {

    private val light = ThemeColors(
        primary = 0xFF2F6B4F.toInt(), secondary = 0xFF4F7A8C.toInt(), tertiary = 0xFF8A6D1F.toInt(),
        background = 0xFFF5F8F4.toInt(), surface = 0xFFFFFFFF.toInt(), surfaceVariant = 0xFFE6EDE6.toInt(),
        onBackground = 0xFF16201B.toInt(), onSurface = 0xFF16201B.toInt(),
    )
    private val dark = ThemeColors(
        primary = 0xFF8FD9B0.toInt(), secondary = 0xFF8FC1D6.toInt(), tertiary = 0xFFE3C36B.toInt(),
        background = 0xFF0A1210.toInt(), surface = 0xFF111C18.toInt(), surfaceVariant = 0xFF1C2A25.toInt(),
        onBackground = 0xFFE6F2EB.toInt(), onSurface = 0xFFE6F2EB.toInt(),
    )

    @Test
    fun `the eight colours arrive unchanged`() {
        val s = dark.toColorScheme(dark = true)
        assertEquals(Color(dark.primary), s.primary)
        assertEquals(Color(dark.secondary), s.secondary)
        assertEquals(Color(dark.tertiary), s.tertiary)
        assertEquals(Color(dark.background), s.background)
        assertEquals(Color(dark.surface), s.surface)
        assertEquals(Color(dark.surfaceVariant), s.surfaceVariant)
        assertEquals(Color(dark.onBackground), s.onBackground)
        assertEquals(Color(dark.onSurface), s.onSurface)
    }

    @Test
    fun `text reads on every ground made from them`() {
        for (s in listOf(light.toColorScheme(dark = false), dark.toColorScheme(dark = true))) {
            val pairs = listOf(
                s.onPrimary to s.primary, s.onSecondary to s.secondary, s.onTertiary to s.tertiary,
                s.onPrimaryContainer to s.primaryContainer, s.onSecondaryContainer to s.secondaryContainer,
                s.onTertiaryContainer to s.tertiaryContainer, s.onSurfaceVariant to s.surfaceVariant,
                s.onSurface to s.surfaceContainerHighest, s.inverseOnSurface to s.inverseSurface,
            )
            for ((ink, ground) in pairs) assertTrue("$ink on $ground", contrast(ink.toArgb(), ground.toArgb()) >= 4.5)
        }
    }
}
