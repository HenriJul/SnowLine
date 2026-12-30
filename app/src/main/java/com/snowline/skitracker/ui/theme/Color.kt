package com.snowline.skitracker.ui.theme

import androidx.compose.ui.graphics.Color

// Obsidian Graphite OLED Dark Palette (neutral charcoal, zero blue cast)
val ObsidianBg = Color(0xFF0E0F11)
val ObsidianSurface = Color(0xFF17191C)
val ObsidianSurfaceHigh = Color(0xFF22252A)
val ObsidianOutline = Color(0xFF32373F)
val ObsidianOutlineSubtle = Color(0xFF262A30)

// Alpine Chalk Light Palette
val ChalkBg = Color(0xFFF4F5F6)
val ChalkSurface = Color(0xFFFFFFFF)
val ChalkSurfaceHigh = Color(0xFFEAECEF)
val ChalkOutline = Color(0xFFCFD5DC)
val ChalkOutlineSubtle = Color(0xFFE2E6EB)

// Outdoor Accents: Alpine Pine + Swiss Crimson + Warm Ochre
val AlpinePine = Color(0xFF34C77B)
val AlpinePineDark = Color(0xFF16794B)
val SwissCrimson = Color(0xFFE5484D)
val SwissCrimsonDark = Color(0xFFC92A2A)
val SwissCrimsonContainer = Color(0xFF3B1719)
val AlpineOchre = Color(0xFFD9A441)
val AlpineOchreDark = Color(0xFFA67518)

val SummitWhite = Color(0xFFF2F4F7)
val MistGray = Color(0xFF949BA4)
val DaylightText = Color(0xFF111315)

// Compatibility aliases mapped to the new palette
val GlacierSlateBg = ObsidianBg
val GlacierSlateSurface = ObsidianSurface
val GlacierSlateSurfaceHigh = ObsidianSurfaceHigh
val GlacierSlateOutline = ObsidianOutline
val GlacierCyan = AlpinePine
val GlacierCyanDim = AlpinePineDark
val AlpineOrange = SwissCrimson
val AlpineOrangeContainer = SwissCrimsonContainer
val DaylightBg = ChalkBg
val DaylightSurface = ChalkSurface
val DaylightSurfaceHigh = ChalkSurfaceHigh
val DaylightOutline = ChalkOutline
val DaylightPrimary = AlpinePineDark

// Standard Ski Piste Difficulty Colors (kept faithful to international signage)
val PisteGreen = Color(0xFF2FB872)
val PisteBlue = Color(0xFF2E86DE)
val PisteRed = Color(0xFFE03E36)
val PisteBlack = Color(0xFF22262E)
val PisteFreeride = Color(0xFFD99026)

// Semantic telemetry accents
val LiftAmber = AlpineOchre
val ColdWarningAmber = Color(0xFFE0A94B)
val SuccessMint = AlpinePine
