package com.agon.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

val Ocean = Color(0xFF087AFA)
val Day = lightColorScheme(
    primary = Color(0xFF0764D8), onPrimary = Color.White, primaryContainer = Color(0xFFE4F1FF), onPrimaryContainer = Color(0xFF075CBF),
    secondary = Color(0xFF19B87D), onSecondary = Color.White,
    background = Color(0xFFF4F5F9), onBackground = Color(0xFF101116),
    surface = Color.White, onSurface = Color(0xFF101116),
    surfaceVariant = Color(0xFFEEF0F5), onSurfaceVariant = Color(0xFF656876),
    surfaceContainer = Color(0xFFE7E9EF), surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFEFF1F5), surfaceContainerLow = Color(0xFFF4F5F9),
    outline = Color(0xFF6B6E7A), outlineVariant = Color(0xFFE2E4EA),
    error = Color(0xFFC82739), onError = Color.White, errorContainer = Color(0xFFFFE8E7),
    inverseSurface = Color(0xFF202329), inverseOnSurface = Color.White,
)
val Night = darkColorScheme(
    primary = Color(0xFF71B3FF), onPrimary = Color(0xFF081C37), primaryContainer = Color(0xFF193A64), onPrimaryContainer = Color(0xFF9CCFFF),
    secondary = Color(0xFF3ADB9B), onSecondary = Color.White,
    background = Color(0xFF090E19), onBackground = Color(0xFFF6F9FF),
    surface = Color(0xFF161E2E), onSurface = Color(0xFFF6F9FF),
    surfaceVariant = Color(0xFF283347), onSurfaceVariant = Color(0xFFADB9D0),
    surfaceContainer = Color(0xFF283449), surfaceContainerHigh = Color(0xFF202A3E),
    surfaceContainerHighest = Color(0xFF303D55), surfaceContainerLow = Color(0xFF111829),
    outline = Color(0xFF8794AE), outlineVariant = Color(0xFF32415A),
    error = Color(0xFFFF716C), onError = Color.White, errorContainer = Color(0xFF4D2329),
    inverseSurface = Color(0xFFE8EAEE), inverseOnSurface = Color(0xFF141518),
)
