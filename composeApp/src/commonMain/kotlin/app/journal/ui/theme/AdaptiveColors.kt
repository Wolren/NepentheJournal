package app.journal.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.journal.util.PlatformLock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Generates substance-specific colors from their name.
 * Same substance always gets the same color regardless of theme.
 * Provides both light and dark variants with sufficient contrast.
 *
 * Based on the AdaptiveColor approach from PsychonautWiki Journal:
 * hash the substance name into HSL space, then adjust lightness
 * per theme for readability.
 */
data class SubstanceColor(
    val light: Color,
    val dark: Color
) {
    fun getComposeColor(isDark: Boolean): Color = if (isDark) dark else light
}

object AdaptiveColors {

    // Compose recomposes on one thread per window, and the desktop shell can open more than one.
    private val colorCache = mutableMapOf<String, SubstanceColor>()
    private val cacheLock = PlatformLock()

    fun colorFor(name: String): SubstanceColor {
        val config = ThemeManager.instance.config.value
        val mode = config.substanceAccentMode
        val key = when (mode) {
            SubstanceAccentMode.ADAPTIVE -> name.lowercase()
            SubstanceAccentMode.THEME ->
                "theme:${config.primaryColor}:${config.secondaryColor}:${config.tertiaryColor}:${name.lowercase()}"
            SubstanceAccentMode.MONO -> "mono:${name.lowercase()}"
        }
        cacheLock.withLock { colorCache[key] }?.let { return it }
        val computed = when (mode) {
            SubstanceAccentMode.ADAPTIVE -> adaptiveColor(name)
            SubstanceAccentMode.THEME -> {
                val palette = listOf(config.primary, config.secondary, config.tertiary, config.error)
                val index = (name.hashCode() % palette.size + palette.size) % palette.size
                val color = palette[index]
                SubstanceColor(color, color)
            }
            SubstanceAccentMode.MONO -> SubstanceColor(Color(0xFF5F6B66), Color(0xFFA8B3AE))
        }
        // The value depends only on the key, so a racing writer storing the same colour is harmless.
        return cacheLock.withLock { colorCache.getOrPut(key) { computed } }
    }

    private fun adaptiveColor(name: String): SubstanceColor {
        val hash = abs(name.hashCode())
        val hue = (hash % 360).toFloat()
        // Vary saturation between 55-85% based on hash
        val sat = 55f + (hash / 360) % 31
        // Light: medium lightness (40-60%) for dark text on light bg
        val lightL = 40f + (hash / 7) % 21
        // Dark: lower lightness (25-45%) for light text on dark bg
        val darkL = 25f + (hash / 11) % 21
        return SubstanceColor(
            light = hslToColor(hue, sat / 100f, lightL / 100f),
            dark = hslToColor(hue, sat / 100f, darkL / 100f)
        )
    }

    private fun hslToColor(hue: Float, sat: Float, light: Float): Color {
        val c = (1f - abs(2f * light - 1f)) * sat
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = light - c / 2f
        val (r, g, b) = when {
            hue < 60 -> Triple(c, x, 0f)
            hue < 120 -> Triple(x, c, 0f)
            hue < 180 -> Triple(0f, c, x)
            hue < 240 -> Triple(0f, x, c)
            hue < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color((r + m), (g + m), (b + m))
    }
}

/**
 * Picks black or white for text on top of [color], whichever has better
 * contrast. Hardcoding white text on adaptive substance colors fails WCAG
 * in both themes because the light/dark variants sit at 25-60% lightness.
 */
fun foregroundFor(color: Color): Color = if (color.luminance() > 0.45f) Color.Black else Color.White
