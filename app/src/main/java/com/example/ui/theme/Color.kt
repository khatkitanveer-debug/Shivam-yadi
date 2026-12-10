package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Exact colors sampled from the user's SHIVAM brand opening image
val ShivamTealTop = Color(0xFF022231)        // Top oceanic teal-navy
val ShivamMidnightMid = Color(0xFF01152C)    // Center royal midnight navy
val ShivamAbyssBottom = Color(0xFF000222)    // Deep abyssal indigo-navy

// Elevated dark navy surfaces & borders matching the brand palette
val ShivamSurfaceCard = Color(0xFF071B30)
val ShivamSurfaceElevated = Color(0xFF0C2742)
val ShivamSurfaceGlass = Color(0xCC081F36)
val ShivamBorderSubtle = Color(0xFF1F3E5C)
val ShivamBorderSilver = Color(0xFF4C6C87)

// Metallic Silver & Platinum Typography Tokens (matching sculpted silver "S / SHIVAM")
val ShivamSilverBright = Color(0xFFF1F5F9)
val ShivamSilverMid = Color(0xFFC2D1DF)
val ShivamSilverMuted = Color(0xFF88A3BA)

// Luminous Ice-Teal Accent harmonizing with the top teal glow
val ShivamAccentCyan = Color(0xFF5CC8E0)
val ShivamAccentCyanDark = Color(0xFF1A6B82)
val ShivamOnAccent = Color(0xFF011421)

// Functional semantic statuses
val ShivamSuccessGreen = Color(0xFF34D399)
val ShivamWarningAmber = Color(0xFFF5B041)
val ShivamDangerCoral = Color(0xFFF87171)
val ShivamDangerContainer = Color(0xFF3B1520)

val ShivamBackgroundBrush = Brush.verticalGradient(
    colors = listOf(
        ShivamTealTop,
        ShivamMidnightMid,
        ShivamAbyssBottom,
    )
)

val ShivamSilverTextBrush = Brush.linearGradient(
    colors = listOf(
        Color(0xFF9EB0C0),
        Color(0xFFF5F8FA),
        Color(0xFFB5C4D1),
    )
)
