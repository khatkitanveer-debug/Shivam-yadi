package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ShivamColorScheme = darkColorScheme(
    primary = ShivamAccentCyan,
    onPrimary = ShivamOnAccent,
    primaryContainer = ShivamAccentCyanDark,
    onPrimaryContainer = ShivamSilverBright,
    secondary = ShivamSilverMid,
    onSecondary = ShivamMidnightMid,
    secondaryContainer = ShivamSurfaceElevated,
    onSecondaryContainer = ShivamSilverBright,
    tertiary = ShivamWarningAmber,
    onTertiary = ShivamAbyssBottom,
    background = ShivamAbyssBottom,
    onBackground = ShivamSilverBright,
    surface = ShivamMidnightMid,
    onSurface = ShivamSilverBright,
    surfaceVariant = ShivamSurfaceCard,
    onSurfaceVariant = ShivamSilverMuted,
    surfaceContainerLow = ShivamSurfaceCard,
    surfaceContainer = ShivamSurfaceCard,
    surfaceContainerHigh = ShivamSurfaceElevated,
    outline = ShivamBorderSilver,
    outlineVariant = ShivamBorderSubtle,
    error = ShivamDangerCoral,
    onError = ShivamAbyssBottom,
    errorContainer = ShivamDangerContainer,
    onErrorContainer = ShivamDangerCoral
)

@Composable
fun ShivamYadiTheme(
    content: @Composable () -> Unit
) {
    // Strictly preserve the SHIVAM deep oceanic teal & midnight navy brand palette
    MaterialTheme(
        colorScheme = ShivamColorScheme,
        typography = Typography,
        content = content
    )
}
