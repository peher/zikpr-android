package fr.peher.zikpr.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ZikprBg = Color(0xFF0D1117)
val ZikprSurface = Color(0xFF161B22)
val ZikprSurfaceAlt = Color(0xFF1F2630)
val ZikprBorder = Color(0xFF30363D)
val ZikprPrimary = Color(0xFF58A6FF)
val ZikprSecondary = Color(0xFFA371F7)
val ZikprGreen = Color(0xFF3FB950)
val ZikprRed = Color(0xFFF85149)
val ZikprText = Color(0xFFE6EDF3)
val ZikprTextMuted = Color(0xFF8B949E)

private val ZikprDarkScheme = darkColorScheme(
    primary = ZikprPrimary,
    onPrimary = Color(0xFF061326),
    primaryContainer = Color(0xFF172B47),
    onPrimaryContainer = Color(0xFFD2E5FF),
    secondary = ZikprSecondary,
    onSecondary = Color(0xFF1E0B3B),
    secondaryContainer = Color(0xFF2B1C47),
    onSecondaryContainer = Color(0xFFE9D8FF),
    tertiary = ZikprGreen,
    onTertiary = Color(0xFF05220C),
    background = ZikprBg,
    onBackground = ZikprText,
    surface = ZikprSurface,
    onSurface = ZikprText,
    surfaceVariant = ZikprSurfaceAlt,
    onSurfaceVariant = ZikprTextMuted,
    outline = ZikprBorder,
    outlineVariant = Color(0xFF242B35),
    error = ZikprRed,
    onError = Color.White
)

private val ZikprTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        color = ZikprText
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = ZikprText
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = ZikprText
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = ZikprText
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = ZikprTextMuted
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun ZikprTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZikprDarkScheme,
        typography = ZikprTypography,
        content = content
    )
}
