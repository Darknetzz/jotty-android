package com.jotty.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.jotty.android.data.api.ServerTheme

/** A [ColorScheme] built from the Jotty server theme, and whether it is a dark one. */
data class ServerColorScheme(
    val scheme: ColorScheme,
    val dark: Boolean,
)

/**
 * Parses a Jotty theme value: space or comma separated RGB (`12 20 53`, optionally `/ alpha`,
 * which is ignored) or `#RRGGBB`. Null for anything else.
 */
internal fun parseServerThemeColor(value: String?): Color? {
    val raw = value?.trim().orEmpty()
    if (raw.isEmpty()) return null
    if (raw.startsWith("#")) return parseThemeAccentHex(raw)
    val parts =
        raw
            .substringBefore('/')
            .split(' ', ',')
            .filter { it.isNotBlank() }
            .map { it.toFloatOrNull() ?: return null }
    if (parts.size != 3 || parts.any { it < 0f || it > 255f }) return null
    return Color(red = parts[0] / 255f, green = parts[1] / 255f, blue = parts[2] / 255f)
}

/**
 * Maps the server theme's CSS custom properties to a Material 3 scheme. A `system` theme has a
 * light and a dark palette and follows [preferDark]; a fixed theme has one palette, so
 * [preferDark] is ignored and darkness comes from its background. Null when [theme] is missing
 * or lacks a usable background, foreground or primary colour.
 */
fun serverColorScheme(
    theme: ServerTheme?,
    preferDark: Boolean,
): ServerColorScheme? {
    theme ?: return null
    val palette =
        theme.darkVariables?.takeIf { preferDark && it.isNotEmpty() }
            ?: theme.variables
            ?: return null

    fun color(name: String): Color? = parseServerThemeColor(palette[name])

    val background = color("--background") ?: return null
    val foreground = color("--foreground") ?: return null
    val primary = color("--primary") ?: return null
    val dark = background.luminance() < 0.5f

    val onPrimary = color("--primary-foreground") ?: foreground
    val card = color("--card") ?: background
    val onCard = color("--card-foreground") ?: foreground
    val secondary = color("--secondary") ?: color("--background-secondary") ?: lerp(background, foreground, 0.08f)
    val onSecondary = color("--secondary-foreground") ?: foreground
    val muted = color("--muted") ?: secondary
    val onMuted = color("--muted-foreground") ?: lerp(foreground, background, 0.35f)
    val accent = color("--accent") ?: secondary
    val onAccent = color("--accent-foreground") ?: foreground
    val border = color("--border") ?: lerp(background, foreground, 0.2f)
    val destructive = color("--destructive") ?: Color(0xFFEF4444)
    val onDestructive = color("--destructive-foreground") ?: Color.White
    val primaryContainer = lerp(background, primary, 0.3f)
    val errorContainer = lerp(background, destructive, 0.3f)

    // Jotty has no elevation tones; step from the background towards the foreground instead.
    fun tone(amount: Float): Color = lerp(secondary, foreground, amount)

    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme =
        base.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = foreground,
            inversePrimary = primary,
            secondary = primary,
            onSecondary = onPrimary,
            secondaryContainer = lerp(accent, primary, 0.25f),
            onSecondaryContainer = onAccent,
            tertiary = primary,
            onTertiary = onPrimary,
            tertiaryContainer = primaryContainer,
            onTertiaryContainer = foreground,
            background = background,
            onBackground = foreground,
            surface = card,
            onSurface = onCard,
            surfaceVariant = muted,
            onSurfaceVariant = onMuted,
            surfaceTint = primary,
            inverseSurface = foreground,
            inverseOnSurface = background,
            error = destructive,
            onError = onDestructive,
            errorContainer = errorContainer,
            onErrorContainer = foreground,
            outline = lerp(border, foreground, 0.25f),
            outlineVariant = border,
            surfaceDim = background,
            surfaceBright = tone(0.16f),
            surfaceContainerLowest = background,
            surfaceContainerLow = lerp(background, secondary, 0.5f),
            surfaceContainer = secondary,
            surfaceContainerHigh = tone(0.06f),
            surfaceContainerHighest = tone(0.12f),
        )
    return ServerColorScheme(scheme = scheme, dark = dark)
}

/** Theme colour id that follows the active Jotty server's theme. */
const val THEME_COLOR_SERVER = "server"
