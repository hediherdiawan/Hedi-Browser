package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val HediDarkColors = darkColorScheme(
    primary = ElectricMint,
    onPrimary = Color(0xFF002117),
    primaryContainer = ElectricMintDark,
    onPrimaryContainer = ElectricMint,
    secondary = SkyCyan,
    onSecondary = Color(0xFF002438),
    secondaryContainer = Color(0xFF102A3A),
    onSecondaryContainer = SkyCyan,
    tertiary = AmberSignal,
    onTertiary = Color(0xFF2B1C00),
    background = ObsidianBg,
    onBackground = InkWhite,
    surface = ObsidianSurface,
    onSurface = InkWhite,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkMuted,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1E2430),
    error = CoralAlert,
    onError = Color.White
)

private val HediIncognitoColors = darkColorScheme(
    primary = IncognitoViolet,
    onPrimary = Color(0xFF1B0C40),
    primaryContainer = IncognitoVioletDark,
    onPrimaryContainer = Color(0xFFEDE9FE),
    secondary = IncognitoPink,
    onSecondary = Color(0xFF34083C),
    secondaryContainer = Color(0xFF2E1436),
    onSecondaryContainer = IncognitoPink,
    tertiary = SkyCyan,
    background = IncognitoBg,
    onBackground = InkWhite,
    surface = IncognitoSurface,
    onSurface = InkWhite,
    surfaceVariant = IncognitoSurfaceHigh,
    onSurfaceVariant = Color(0xFFB8A9D9),
    outline = IncognitoBorder,
    outlineVariant = Color(0xFF261C45),
    error = CoralAlert,
    onError = Color.White
)

private val HediLightColors = lightColorScheme(
    primary = EmeraldDeep,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = Color(0xFF003B2C),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    background = CrispBg,
    onBackground = SlateDark,
    surface = CrispSurface,
    onSurface = SlateDark,
    surfaceVariant = CrispSurfaceHigh,
    onSurfaceVariant = SlateMuted,
    outline = CrispBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White
)

val HediShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun HediBrowserTheme(
    darkTheme: Boolean = true,
    isIncognito: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        isIncognito -> HediIncognitoColors
        darkTheme -> HediDarkColors
        else -> HediLightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = HediTypography,
        shapes = HediShapes,
        content = content
    )
}
