package com.timeleaf.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF276749),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0EFE5),
    onPrimaryContainer = Color(0xFF153D2A),
    secondary = Color(0xFF496579),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4EDF4),
    onSecondaryContainer = Color(0xFF233E51),
    tertiary = Color(0xFF9A4254),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF8E5EA),
    onTertiaryContainer = Color(0xFF642638),
    error = Color(0xFFBA303C),
    onError = Color.White,
    errorContainer = Color(0xFFFCE5E6),
    onErrorContainer = Color(0xFF761D28),
    background = Color(0xFFF6F7F8),
    onBackground = Color(0xFF202725),
    surface = Color.White,
    onSurface = Color(0xFF202725),
    surfaceVariant = Color(0xFFEDF0F1),
    onSurfaceVariant = Color(0xFF58635F),
    outline = Color(0xFF7A8580),
    outlineVariant = Color(0xFFDDE3DF),
    surfaceDim = Color(0xFFE2E7E4),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F7F8),
    surfaceContainer = Color(0xFFF0F3F2),
    surfaceContainerHigh = Color(0xFFEAEEEC),
    surfaceContainerHighest = Color(0xFFE3E9E6),
    inverseSurface = Color(0xFF29332F),
    inverseOnSurface = Color(0xFFF4F7F5),
    inversePrimary = Color(0xFFA7D7B8),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA7D7B8),
    onPrimary = Color(0xFF113B27),
    primaryContainer = Color(0xFF234C36),
    onPrimaryContainer = Color(0xFFD1EFDC),
    secondary = Color(0xFFB0CBDF),
    onSecondary = Color(0xFF1D3547),
    secondaryContainer = Color(0xFF304858),
    onSecondaryContainer = Color(0xFFD8EAF7),
    tertiary = Color(0xFFECB5C2),
    onTertiary = Color(0xFF592332),
    tertiaryContainer = Color(0xFF713344),
    onTertiaryContainer = Color(0xFFFFD9E2),
    error = Color(0xFFFFB3B8),
    onError = Color(0xFF640E20),
    errorContainer = Color(0xFF8D2534),
    onErrorContainer = Color(0xFFFFDADD),
    background = Color(0xFF151918),
    onBackground = Color(0xFFE4EAE6),
    surface = Color(0xFF1D2320),
    onSurface = Color(0xFFE4EAE6),
    surfaceVariant = Color(0xFF303A34),
    onSurfaceVariant = Color(0xFFB8C5BC),
    outline = Color(0xFF8B9A90),
    outlineVariant = Color(0xFF3D4941),
    surfaceDim = Color(0xFF121614),
    surfaceBright = Color(0xFF343D37),
    surfaceContainerLowest = Color(0xFF101412),
    surfaceContainerLow = Color(0xFF1A201C),
    surfaceContainer = Color(0xFF202822),
    surfaceContainerHigh = Color(0xFF28312B),
    surfaceContainerHighest = Color(0xFF333D35),
    inverseSurface = Color(0xFFE4EAE6),
    inverseOnSurface = Color(0xFF29332F),
    inversePrimary = Color(0xFF276749),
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
            window.statusBarColor = colorScheme.surface.toArgb()
            window.navigationBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(8.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(24.dp),
        ),
        content = content
    )
}
