package com.agon.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.agon.app.R

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_display, FontWeight.ExtraBold),
)
private fun style(size: Int, height: Int, weight: FontWeight, spacing: Double = 0.0) = TextStyle(
    fontFamily = Inter, fontSize = size.sp, lineHeight = height.sp,
    fontWeight = weight, letterSpacing = spacing.sp,
)
private val DaymarkType = Typography(
    displayLarge = style(42, 48, FontWeight.ExtraBold, -0.8),
    displayMedium = style(36, 42, FontWeight.ExtraBold, -0.55),
    displaySmall = style(30, 36, FontWeight.Bold, -0.45),
    headlineLarge = style(28, 34, FontWeight.Bold, -0.45),
    headlineMedium = style(25, 31, FontWeight.Bold, -0.3),
    headlineSmall = style(23, 28, FontWeight.Bold, -0.2),
    titleLarge = style(20, 26, FontWeight.Bold, -0.15),
    titleMedium = style(17, 22, FontWeight.SemiBold, -0.1),
    titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 22, FontWeight.Normal),
    bodyMedium = style(15, 21, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(16, 21, FontWeight.SemiBold),
    labelMedium = style(14, 19, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

@Composable
fun AgonAppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Night else Day, typography = DaymarkType, content = content)
}
