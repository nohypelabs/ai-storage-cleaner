package com.aicleaner.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.aicleaner.ui.glass.rememberLiquidGlassAmbientPhase
import dev.chrisbanes.haze.HazeState

private val LightColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Color.White,
    primaryContainer = PaperDeep,
    onPrimaryContainer = Ink,
    secondary = Clay,
    onSecondary = Color.White,
    secondaryContainer = PaperDeep,
    onSecondaryContainer = Ink,
    tertiary = Clay,
    onTertiary = Color.White,
    background = BackgroundLight,
    surface = SurfaceLight,
    surfaceVariant = SurfaceRaisedLight,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = SurfaceLight,
    surfaceContainerLow = BackgroundLight,
    surfaceContainer = Color(0xFFF0EEE8),
    surfaceContainerHigh = PaperDeep,
    surfaceContainerHighest = Color(0xFFE8E6E0),
    onBackground = TextPrimaryLight,
    onSurface = TextPrimaryLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFCFCDC5),
    outlineVariant = Color(0xFFE5E3DC),
    error = AccentRed,
    onError = Color.White,
    errorContainer = AccentRedLight,
    onErrorContainer = Color(0xFF5C1A0F),
)

private val DarkColorScheme = darkColorScheme(
    primary = TextPrimaryDark,
    onPrimary = Ink,
    primaryContainer = SurfaceRaisedDark,
    onPrimaryContainer = TextPrimaryDark,
    secondary = Clay,
    onSecondary = Color.White,
    secondaryContainer = SurfaceRaisedDark,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = Clay,
    onTertiary = Color.White,
    background = BackgroundDark,
    surface = SurfaceDark,
    surfaceVariant = SurfaceRaisedDark,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(0xFF191817),
    surfaceContainerLow = BackgroundDark,
    surfaceContainer = Color(0xFF262523),
    surfaceContainerHigh = SurfaceDark,
    surfaceContainerHighest = SurfaceRaisedDark,
    onBackground = TextPrimaryDark,
    onSurface = TextPrimaryDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = Color(0xFF55534D),
    outlineVariant = Color(0xFF3D3C38),
    error = Color(0xFFFF8A75),
    onError = Color(0xFF3B0A02),
    errorContainer = Color(0xFF4A2019),
    onErrorContainer = Color(0xFFFFDAD3),
)

private val GlassColorScheme = darkColorScheme(
    primary = GlassText,
    onPrimary = Color.Black,
    primaryContainer = GlassSurface,
    onPrimaryContainer = GlassText,
    secondary = Clay,
    onSecondary = Color.White,
    secondaryContainer = GlassSurface,
    onSecondaryContainer = GlassText,
    tertiary = Clay,
    onTertiary = Color.White,
    background = GlassBackground,
    surface = GlassSurface,
    surfaceVariant = GlassSurfaceSoft,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = GlassSheet,
    surfaceContainer = Color(0xFF121214),
    surfaceContainerHigh = Color(0xFF18181B),
    surfaceContainerHighest = Color(0xFF1F1F23),
    onBackground = GlassText,
    onSurface = GlassText,
    onSurfaceVariant = GlassTextSecondary,
    outline = Color(0x40FFFFFF),
    outlineVariant = Color(0x1FFFFFFF),
    error = Color(0xFFFF8A75),
    onError = Color(0xFF3B0A02),
    errorContainer = Color(0xFF4A2019),
    onErrorContainer = Color(0xFFFFDAD3),
)

/** Tema yang bisa dipilih user. [key] disimpan di preferences. */
enum class AppTheme(val key: String, val label: String) {
    SYSTEM("system", "Ikut sistem"),
    GLASS("glass", "Dark Glass");

    companion object {
        fun fromKey(key: String?): AppTheme = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

@Composable
fun AIStorageCleanerTheme(
    theme: AppTheme = AppTheme.SYSTEM,
    darkTheme: Boolean = theme == AppTheme.GLASS || isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        theme != AppTheme.GLASS && dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        theme == AppTheme.GLASS -> GlassColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    // Bar sistem ikut warna latar supaya layar terasa satu bidang
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val glass = theme == AppTheme.GLASS
    val hazeState = remember { HazeState() }
    val ambientPhase = if (glass) rememberLiquidGlassAmbientPhase() else null
    CompositionLocalProvider(
        LocalGlass provides glass,
        LocalHazeState provides if (glass) hazeState else null,
        LocalGlassAmbientPhase provides ambientPhase,
        // Tepi kaca digambar di batas layout, jadi area sentuh tidak boleh lebih besar dari permukaannya
        LocalMinimumInteractiveComponentSize provides
            if (glass) 0.dp else LocalMinimumInteractiveComponentSize.current
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content
        )
    }
}
