package io.github.mbaliga.fylz.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.mbaliga.fylz.model.AccentPreset
import io.github.mbaliga.fylz.model.ThemeMode

private data class AccentColors(
    val lightPrimary: Color,
    val lightSecondary: Color,
    val darkPrimary: Color,
    val darkSecondary: Color,
)

private fun AccentPreset.colors(): AccentColors = when (this) {
    AccentPreset.MOSS -> AccentColors(
        lightPrimary = Color(0xFF315F49),
        lightSecondary = Color(0xFF52645A),
        darkPrimary = Color(0xFF9BD3B3),
        darkSecondary = Color(0xFFB9CCBF),
    )
    AccentPreset.INK -> AccentColors(
        lightPrimary = Color(0xFF3E5268),
        lightSecondary = Color(0xFF565E68),
        darkPrimary = Color(0xFFA8C9EA),
        darkSecondary = Color(0xFFBEC7D2),
    )
    AccentPreset.CLAY -> AccentColors(
        lightPrimary = Color(0xFF84523D),
        lightSecondary = Color(0xFF705A50),
        darkPrimary = Color(0xFFFFB69A),
        darkSecondary = Color(0xFFE1BFB1),
    )
    AccentPreset.ELECTRIC -> AccentColors(
        lightPrimary = Color(0xFF4D57A7),
        lightSecondary = Color(0xFF5D5D72),
        darkPrimary = Color(0xFFBEC2FF),
        darkSecondary = Color(0xFFC6C4DD),
    )
}

private val FylzTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

/**
 * A theme file's eight colours as the whole Material scheme. What the file doesn't name is mixed
 * from what it does, so no default purple is left showing. Errors keep Material's own red.
 */
internal fun ThemeColors.toColorScheme(dark: Boolean): ColorScheme {
    fun raised(amount: Float) = Color(mix(surface, surfaceVariant, amount))
    val primaryContainer = mix(background, primary, 0.3f)
    val secondaryContainer = mix(background, secondary, 0.3f)
    val tertiaryContainer = mix(background, tertiary, 0.3f)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(primary),
        onPrimary = Color(inkOn(primary)),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(inkOn(primaryContainer)),
        inversePrimary = Color(primaryContainer),
        secondary = Color(secondary),
        onSecondary = Color(inkOn(secondary)),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(inkOn(secondaryContainer)),
        tertiary = Color(tertiary),
        onTertiary = Color(inkOn(tertiary)),
        tertiaryContainer = Color(tertiaryContainer),
        onTertiaryContainer = Color(inkOn(tertiaryContainer)),
        background = Color(background),
        onBackground = Color(onBackground),
        surface = Color(surface),
        onSurface = Color(onSurface),
        surfaceVariant = Color(surfaceVariant),
        onSurfaceVariant = Color(mix(surfaceVariant, onSurface, 0.75f)),
        surfaceTint = Color(primary),
        inverseSurface = Color(mix(surface, onSurface, 1f)),
        inverseOnSurface = Color(surface),
        outline = Color(mix(surface, onSurface, 0.5f)),
        outlineVariant = Color(mix(surface, onSurface, 0.2f)),
        surfaceBright = Color(surface),
        surfaceDim = Color(surface),
        surfaceContainerLowest = Color(surface),
        surfaceContainerLow = raised(0.25f),
        surfaceContainer = raised(0.5f),
        surfaceContainerHigh = raised(0.75f),
        surfaceContainerHighest = raised(1f),
    )
}

/** @param themeFile the person's own theme. It wins over [dynamicColor]; [themeMode] picks its half. */
@Composable
fun FylzTheme(
    themeMode: ThemeMode,
    accentPreset: AccentPreset,
    dynamicColor: Boolean,
    themeFile: ThemeFile? = null,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val view = LocalView.current
    // A theme file's dark half may still be pale, so its own ground decides.
    val lightGround = themeFile?.let { luminance((if (darkTheme) it.dark else it.light).background) > 0.18 } ?: !darkTheme
    // The clock and battery sit on this theme's colours, which need not be the system's.
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightGround
            isAppearanceLightNavigationBars = lightGround
        }
    }
    val accent = accentPreset.colors()

    val colorScheme = when {
        themeFile != null -> remember(themeFile, darkTheme) {
            (if (darkTheme) themeFile.dark else themeFile.light).toColorScheme(darkTheme)
        }
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme ->
            dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme(
            primary = accent.darkPrimary,
            secondary = accent.darkSecondary,
            surface = Color(0xFF111413),
            surfaceContainer = Color(0xFF191D1B),
            surfaceContainerHigh = Color(0xFF232825),
            background = Color(0xFF0E1110),
        )
        else -> lightColorScheme(
            primary = accent.lightPrimary,
            secondary = accent.lightSecondary,
            surface = Color(0xFFFAFCFA),
            surfaceContainer = Color(0xFFF1F4F1),
            surfaceContainerHigh = Color(0xFFE8ECE8),
            background = Color(0xFFFDFEFD),
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FylzTypography,
        content = content,
    )
}
