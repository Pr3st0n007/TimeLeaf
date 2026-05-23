package com.timeleaf.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// TimeLeaf brand colors (aligned with Web app)
private val Green700 = Color(0xFF2E6F40)
private val Green600 = Color(0xFF3B8752)
private val Green500 = Color(0xFF4CAF66)
private val Green400 = Color(0xFF6FC987)
private val Green100 = Color(0xFFE8F5E9)
private val Green50 = Color(0xFFF1F8F2)

private val LightColorScheme = lightColorScheme(
    primary = Green600,
    onPrimary = Color.White,
    primaryContainer = Green100,
    onPrimaryContainer = Green700,
    secondary = Color(0xFF5F6368),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8EAED),
    onSecondaryContainer = Color(0xFF1F1F1F),
    tertiary = Color(0xFF7C4DFF),
    onTertiary = Color.White,
    error = Color(0xFFDC3545),
    onError = Color.White,
    errorContainer = Color(0xFFF8D7DA),
    onErrorContainer = Color(0xFF721C24),
    background = Color(0xFFF9FAFB),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFF3F4F6),
    onSurfaceVariant = Color(0xFF6B7280),
    outline = Color(0xFFD1D5DB),
    outlineVariant = Color(0xFFE5E7EB),
)

private val DarkColorScheme = darkColorScheme(
    primary = Green400,
    onPrimary = Color(0xFF003823),
    primaryContainer = Green700,
    onPrimaryContainer = Green100,
    secondary = Color(0xFFBDC1C6),
    onSecondary = Color(0xFF2D2D2D),
    secondaryContainer = Color(0xFF3C4043),
    onSecondaryContainer = Color(0xFFE8EAED),
    tertiary = Color(0xFFB085FF),
    onTertiary = Color(0xFF381E72),
    error = Color(0xFFF28B82),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF111827),
    onBackground = Color(0xFFE3E3E3),
    surface = Color(0xFF1F2937),
    onSurface = Color(0xFFE3E3E3),
    surfaceVariant = Color(0xFF374151),
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF4B5563),
    outlineVariant = Color(0xFF6B7280),
)

@Composable
fun TimeLeafTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        @Suppress("DEPRECATION")
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
