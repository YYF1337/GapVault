package org.gapvault.shared.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * GapVault 品牌色。
 *
 * 深色为主：石墨底、薄荷绿主色、沙金辅助色；浅色保持同一语义层级。
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF61E7C7),
    onPrimary = Color(0xFF002E27),
    primaryContainer = Color(0xFF0D3B34),
    onPrimaryContainer = Color(0xFFB6FFEC),
    secondary = Color(0xFF9DBCFF),
    onSecondary = Color(0xFF0A2447),
    secondaryContainer = Color(0xFF1A3150),
    onSecondaryContainer = Color(0xFFD9E5FF),
    tertiary = Color(0xFFE9C37D),
    onTertiary = Color(0xFF3B2A08),
    tertiaryContainer = Color(0xFF3A2E15),
    onTertiaryContainer = Color(0xFFFFE6B8),
    background = Color(0xFF06090C),
    onBackground = Color(0xFFE7EDF2),
    surface = Color(0xFF0A1015),
    onSurface = Color(0xFFE7EDF2),
    surfaceVariant = Color(0xFF17212A),
    onSurfaceVariant = Color(0xFF9BABBA),
    surfaceTint = Color(0xFF61E7C7),
    outline = Color(0xFF2A3945),
    outlineVariant = Color(0xFF1A252E),
    error = Color(0xFFFF8F86),
    onError = Color(0xFF4A0500),
    errorContainer = Color(0xFF4D1714),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceDim = Color(0xFF06090C),
    surfaceBright = Color(0xFF26333D),
    surfaceContainerLowest = Color(0xFF04070A),
    surfaceContainerLow = Color(0xFF0D141A),
    surfaceContainer = Color(0xFF111A21),
    surfaceContainerHigh = Color(0xFF16212A),
    surfaceContainerHighest = Color(0xFF1B2832),
    inverseSurface = Color(0xFFE7EDF2),
    inverseOnSurface = Color(0xFF243039),
    inversePrimary = Color(0xFF006B57)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0A6B58),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB6FFEC),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF355C96),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E5FF),
    onSecondaryContainer = Color(0xFF001B3D),
    tertiary = Color(0xFF745A16),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE6B8),
    onTertiaryContainer = Color(0xFF241A00),
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF111C21),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111C21),
    surfaceVariant = Color(0xFFE6EEEC),
    onSurfaceVariant = Color(0xFF4B5B62),
    surfaceTint = Color(0xFF0A6B58),
    outline = Color(0xFFC0CFCC),
    outlineVariant = Color(0xFFDCE7E4),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceDim = Color(0xFFD5DFDD),
    surfaceBright = Color(0xFFFBFDFC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F3),
    surfaceContainer = Color(0xFFEAF1EF),
    surfaceContainerHigh = Color(0xFFE3ECE9),
    surfaceContainerHighest = Color(0xFFDDE7E4),
    inverseSurface = Color(0xFF243039),
    inverseOnSurface = Color(0xFFEDF3F1),
    inversePrimary = Color(0xFF61E7C7)
)

private val GapVaultShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private val GapVaultTypography = Typography().let { base ->
    base.copy(
        displayLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 42.sp,
            lineHeight = 46.sp,
            letterSpacing = (-1.2).sp
        ),
        displayMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 34.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.8).sp
        ),
        displaySmall = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 28.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.6).sp
        ),
        headlineSmall = base.headlineSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        ),
        titleLarge = base.titleLarge.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        ),
        titleMedium = base.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp
        ),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(lineHeight = 24.sp),
        bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
        bodySmall = base.bodySmall.copy(lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(letterSpacing = 0.1.sp),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.3.sp)
    )
}

/** 冷端与观察端共用的品牌主题。默认关闭动态取色，保证视觉一致。 */
@Composable
fun GapVaultTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = GapVaultShapes,
        typography = GapVaultTypography,
        content = content
    )
}

fun gapVaultBackground(darkTheme: Boolean): Brush = if (darkTheme) {
    Brush.verticalGradient(
        listOf(Color(0xFF0B151A), Color(0xFF070B0F), Color(0xFF05080A))
    )
} else {
    Brush.verticalGradient(
        listOf(Color(0xFFEAF4F1), Color(0xFFF6F9F8), Color(0xFFFBFCFC))
    )
}

/** 卡片表面的品牌渐变，用于主视觉卡片。 */
fun gapVaultHeroBrush(darkTheme: Boolean): Brush = if (darkTheme) {
    Brush.linearGradient(
        listOf(Color(0xFF123B35), Color(0xFF10242F), Color(0xFF0D1720))
    )
} else {
    Brush.linearGradient(
        listOf(Color(0xFFD6F5EC), Color(0xFFE7F0FB), Color(0xFFFFFFFF))
    )
}
