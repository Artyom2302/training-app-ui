package com.example.kbell.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val KbellColors = darkColorScheme(
    primary = Color(0xFFF2B134),
    onPrimary = Color(0xFF1A1400),
    primaryContainer = Color(0xFF5A4400),
    onPrimaryContainer = Color(0xFFFFE08D),
    secondary = Color(0xFF8FBF9F),
    onSecondary = Color(0xFF0E2A18),
    tertiary = Color(0xFFEF8A62),
    onTertiary = Color(0xFF2E1004),
    error = Color(0xFFFFB4AB),
    background = Color(0xFF101410),
    onBackground = Color(0xFFE6E6E0),
    surface = Color(0xFF181C18),
    onSurface = Color(0xFFE6E6E0),
    surfaceVariant = Color(0xFF232823),
    onSurfaceVariant = Color(0xFFB9C0B8),
    outline = Color(0xFF5A615A),
)

/** Dark theme: the screens are mostly camera preview, which reads better without bright panels. */
@Composable
fun KbellTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KbellColors,
        typography = Typography(),
        content = content,
    )
}
