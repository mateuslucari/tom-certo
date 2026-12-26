package io.github.tomcerto

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

private val Dark = darkColorScheme(
    primary = Color(0xFFA995FF),
    onPrimary = Color(0xFF1C0F55),
    primaryContainer = Color(0xFF34277A),
    onPrimaryContainer = Color(0xFFE6E0FF),
    secondaryContainer = Color(0xFF2B2745),
    onSecondaryContainer = Color(0xFFE6E0FF),
    background = Color(0xFF0C0B11),
    onBackground = Color(0xFFF1F0F6),
    surface = Color(0xFF0C0B11),
    onSurface = Color(0xFFF1F0F6),
    surfaceVariant = Color(0xFF22202C),
    onSurfaceVariant = Color(0xFFAAA7B8),
    surfaceContainerLowest = Color(0xFF0C0B11),
    surfaceContainerLow = Color(0xFF13121A),
    surfaceContainer = Color(0xFF16151E),
    surfaceContainerHigh = Color(0xFF1E1C28),
    surfaceContainerHighest = Color(0xFF262432),
)

private val Light = lightColorScheme(
    primary = Color(0xFF5B3FD6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E0FF),
    onPrimaryContainer = Color(0xFF1C0F55),
    secondaryContainer = Color(0xFFEAE6FA),
    onSecondaryContainer = Color(0xFF1C0F55),
    background = Color(0xFFFBFAFF),
    surface = Color(0xFFFBFAFF),
    surfaceContainer = Color(0xFFF2F0FA),
)

/** Degradê da marca, usado no logotipo. */
val BrandGradient = Brush.linearGradient(listOf(Color(0xFF7B5CFF), Color(0xFFFF5C9A)))

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val typography = base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = typography,
        content = content,
    )
}
