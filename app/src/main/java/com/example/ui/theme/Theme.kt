package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CutFlowLightScheme = lightColorScheme(
    primary = CyanPrimaryDark,
    onPrimary = Color.White,
    primaryContainer = HomeActionCardBg,
    onPrimaryContainer = HomeTextPrimary,
    secondary = VioletAudio,
    onSecondary = Color.White,
    background = HomeBg,
    onBackground = HomeTextPrimary,
    surface = HomeSurface,
    onSurface = HomeTextPrimary,
    surfaceVariant = HomeActionCardBgAlt,
    onSurfaceVariant = HomeTextSecondary,
    outline = HomeDivider,
    error = CoralDanger
)

private val CutFlowDarkScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = StudioBg,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanPrimary,
    secondary = VioletAudio,
    onSecondary = Color.White,
    background = StudioBg,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioPanel,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioBorder,
    error = CoralDanger
)

@Composable
fun CutFlowTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) CutFlowDarkScheme else CutFlowLightScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = CutFlowTypography,
        content = content
    )
}
