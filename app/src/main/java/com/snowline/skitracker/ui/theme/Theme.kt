package com.snowline.skitracker.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.snowline.skitracker.data.ThemeMode

private val AlpineDarkColorScheme = darkColorScheme(
    primary = AlpinePine,
    onPrimary = Color(0xFF062113),
    primaryContainer = Color(0xFF133322),
    onPrimaryContainer = AlpinePine,
    secondary = SwissCrimson,
    onSecondary = Color.White,
    secondaryContainer = SwissCrimsonContainer,
    onSecondaryContainer = SwissCrimson,
    tertiary = AlpineOchre,
    background = ObsidianBg,
    onBackground = SummitWhite,
    surface = ObsidianSurface,
    onSurface = SummitWhite,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MistGray,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle
)

private val AlpineLightColorScheme = lightColorScheme(
    primary = AlpinePineDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F2E2),
    onPrimaryContainer = Color(0xFF092A19),
    secondary = SwissCrimsonDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFDE2E2),
    onSecondaryContainer = Color(0xFF5C1111),
    tertiary = AlpineOchreDark,
    background = ChalkBg,
    onBackground = DaylightText,
    surface = ChalkSurface,
    onSurface = DaylightText,
    surfaceVariant = ChalkSurfaceHigh,
    onSurfaceVariant = Color(0xFF5B626C),
    outline = ChalkOutline,
    outlineVariant = ChalkOutlineSubtle
)

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun SnowlineTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = resolveDarkTheme(themeMode)
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (useDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        useDark -> AlpineDarkColorScheme
        else -> AlpineLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SnowlineTypography,
        content = content
    )
}
