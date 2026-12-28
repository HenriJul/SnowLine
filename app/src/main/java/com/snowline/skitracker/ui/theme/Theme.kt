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

private val GlacierDarkColorScheme = darkColorScheme(
    primary = GlacierCyan,
    onPrimary = Color(0xFF002022),
    primaryContainer = Color(0xFF0E3E44),
    onPrimaryContainer = GlacierCyan,
    secondary = AlpineOrange,
    onSecondary = Color(0xFF2B0E00),
    secondaryContainer = AlpineOrangeContainer,
    onSecondaryContainer = AlpineOrange,
    tertiary = LiftAmber,
    background = GlacierSlateBg,
    onBackground = SummitWhite,
    surface = GlacierSlateSurface,
    onSurface = SummitWhite,
    surfaceVariant = GlacierSlateSurfaceHigh,
    onSurfaceVariant = MistGray,
    outline = GlacierSlateOutline,
    outlineVariant = Color(0xFF1F3040)
)

private val DaylightColorScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC5F2F5),
    onPrimaryContainer = Color(0xFF002022),
    secondary = AlpineOrange,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE5D5),
    onSecondaryContainer = Color(0xFF5A2100),
    tertiary = Color(0xFFB46900),
    background = DaylightBg,
    onBackground = DaylightText,
    surface = DaylightSurface,
    onSurface = DaylightText,
    surfaceVariant = DaylightSurfaceHigh,
    onSurfaceVariant = Color(0xFF4B6070),
    outline = DaylightOutline,
    outlineVariant = Color(0xFFD5E1EA)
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
        useDark -> GlacierDarkColorScheme
        else -> DaylightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SnowlineTypography,
        content = content
    )
}
