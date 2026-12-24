package com.voltage.vector.ui.theme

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

private val VectorDarkColors = darkColorScheme(
    primary = Color(0xFF8ECAFF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFF4FD8EB),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF004F58),
    onSecondaryContainer = Color(0xFF97F0FF),
    tertiary = Color(0xFF81D5A3),
    onTertiary = Color(0xFF00391D),
    tertiaryContainer = Color(0xFF00522C),
    onTertiaryContainer = Color(0xFF9DF2BD),
    background = Color(0xFF0C1217),
    onBackground = Color(0xFFDEE3EB),
    surface = Color(0xFF0C1217),
    onSurface = Color(0xFFDEE3EB),
    surfaceVariant = Color(0xFF1A232B),
    onSurfaceVariant = Color(0xFFBAC7D4),
    surfaceContainerLowest = Color(0xFF070C10),
    surfaceContainerLow = Color(0xFF121920),
    surfaceContainer = Color(0xFF172028),
    surfaceContainerHigh = Color(0xFF1E2933),
    surfaceContainerHighest = Color(0xFF26333F),
    outline = Color(0xFF6B7B8A),
    outlineVariant = Color(0xFF2C3A47)
)

private val VectorLightColors = lightColorScheme(
    primary = Color(0xFF0061A4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1E4FF),
    onPrimaryContainer = Color(0xFF001D36),
    secondary = Color(0xFF006874),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF97F0FF),
    onSecondaryContainer = Color(0xFF001F24),
    tertiary = Color(0xFF146C3E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9DF2BD),
    onTertiaryContainer = Color(0xFF00210E),
    background = Color(0xFFF6F9FC),
    onBackground = Color(0xFF181C20),
    surface = Color(0xFFF6F9FC),
    onSurface = Color(0xFF181C20),
    surfaceVariant = Color(0xFFE5EDF5),
    onSurfaceVariant = Color(0xFF424D58),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5FA),
    surfaceContainer = Color(0xFFEAEFF6),
    surfaceContainerHigh = Color(0xFFE3EAF2),
    surfaceContainerHighest = Color(0xFFDCE4EE),
    outline = Color(0xFF707D8A),
    outlineVariant = Color(0xFFC2CFD9)
)

@Composable
fun VoltVectorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> VectorDarkColors
        else -> VectorLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
