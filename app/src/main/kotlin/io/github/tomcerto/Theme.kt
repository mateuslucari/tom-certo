package io.github.tomcerto

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB454),
    onPrimary = Color(0xFF2B1A00),
    primaryContainer = Color(0xFF5C3D00),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondaryContainer = Color(0xFF3A3328),
    onSecondaryContainer = Color(0xFFF3E6D1),
    background = Color(0xFF101114),
    onBackground = Color(0xFFEDEDF0),
    surface = Color(0xFF101114),
    onSurface = Color(0xFFEDEDF0),
    surfaceVariant = Color(0xFF25272D),
    onSurfaceVariant = Color(0xFFB4B6BF),
    surfaceContainer = Color(0xFF181A1F),
    surfaceContainerHigh = Color(0xFF202228),
    surfaceContainerHighest = Color(0xFF282B32),
)

private val Light = lightColorScheme(
    primary = Color(0xFF8A5300),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB0),
    onPrimaryContainer = Color(0xFF2B1A00),
    secondaryContainer = Color(0xFFF6E7D0),
    onSecondaryContainer = Color(0xFF261A04),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
