package com.tamrakar.collector.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.tamrakar.collector.app.prefersReducedMotion
import com.tamrakar.collector.app.wallpaperScheme
import com.tamrakar.collector.settings.AppSettings
import com.tamrakar.collector.settings.Brightness

/** A curated theme. The seed is only a starting point; every surface uses a generated role. */
class CollectorTheme(val id: String, val label: String, val seed: Color, val style: PaletteStyle)

val CuratedThemes = listOf(
    CollectorTheme("tangerine", "Tangerine", Color(0xFFFF5C35), PaletteStyle.Vibrant),
    CollectorTheme("lime", "Electric Lime", Color(0xFFC6E900), PaletteStyle.Vibrant),
    CollectorTheme("blueberry", "Blueberry", Color(0xFF635BFF), PaletteStyle.Vibrant),
    CollectorTheme("bubblegum", "Bubblegum", Color(0xFFFF5C9D), PaletteStyle.Vibrant),
    CollectorTheme("matcha", "Matcha", Color(0xFF7DAD68), PaletteStyle.TonalSpot),
    CollectorTheme("butter", "Butter", Color(0xFFFFCA42), PaletteStyle.Vibrant),
    CollectorTheme("mono", "Monochrome", Color(0xFF777777), PaletteStyle.Monochrome),
)

fun themeById(id: String) = CuratedThemes.firstOrNull { it.id == id } ?: CuratedThemes.first()

class ThemeMode(val dark: Boolean, val amoled: Boolean)

val LocalThemeMode = compositionLocalOf { ThemeMode(dark = false, amoled = false) }
val LocalReducedMotion = compositionLocalOf { false }

@Composable
fun themeMode(settings: AppSettings): ThemeMode {
    val dark = when (settings.brightness) {
        Brightness.SYSTEM -> isSystemInDarkTheme()
        Brightness.LIGHT -> false
        Brightness.DARK, Brightness.AMOLED -> true
    }
    return ThemeMode(dark, settings.brightness == Brightness.AMOLED)
}

/** The full scheme for a curated theme in the current brightness. */
@Composable
fun schemeFor(id: String): ColorScheme {
    val mode = LocalThemeMode.current
    val theme = themeById(id)
    return remember(theme, mode.dark, mode.amoled) {
        dynamicColorScheme(theme.seed, isDark = mode.dark, isAmoled = mode.amoled, style = theme.style, specVersion = ColorSpec.SpecVersion.SPEC_2025)
    }
}

@Composable
fun AppTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val mode = themeMode(settings)
    CompositionLocalProvider(LocalThemeMode provides mode, LocalReducedMotion provides prefersReducedMotion()) {
        val wallpaper = if (settings.theme == AppSettings.WALLPAPER) wallpaperScheme(mode.dark) else null
        MaterialExpressiveTheme(
            colorScheme = wallpaper ?: schemeFor(settings.theme),
            motionScheme = MotionScheme.expressive(),
            typography = collectorTypography(),
            content = content,
        )
    }
}

/** Recolours part of the app, such as one collection's card or canvas. */
@Composable
fun CollectionTheme(id: String, content: @Composable () -> Unit) =
    MaterialExpressiveTheme(
        colorScheme = schemeFor(id),
        motionScheme = MotionScheme.expressive(),
        typography = androidx.compose.material3.MaterialTheme.typography,
        content = content,
    )
