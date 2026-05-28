package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = MinimalPrimaryDark,
    onPrimary = MinimalOnPrimaryDark,
    secondary = MinimalSecondaryDark,
    onSecondary = MinimalOnSecondaryDark,
    tertiary = MinimalPrimaryDark,
    onTertiary = MinimalOnPrimaryDark,
    background = MinimalBackgroundDark,
    onBackground = MinimalTextDark,
    surface = MinimalSurfaceDark,
    onSurface = MinimalOnSurfaceDark,
    surfaceVariant = MinimalSurfaceVariantDark,
    onSurfaceVariant = MinimalSecondaryDark,
    error = MinimalErrorDark,
    onError = Color.Black
)

private val LightColorScheme = lightColorScheme(
    primary = MinimalPrimaryLight,
    onPrimary = MinimalOnPrimaryLight,
    secondary = MinimalSecondaryLight,
    onSecondary = MinimalOnSecondaryLight,
    tertiary = MinimalPrimaryLight,
    onTertiary = MinimalOnPrimaryLight,
    background = MinimalBackgroundLight,
    onBackground = MinimalTextLight,
    surface = MinimalSurfaceLight,
    onSurface = MinimalOnSurfaceLight,
    surfaceVariant = MinimalSurfaceVariantLight,
    onSurfaceVariant = MinimalSecondaryLight,
    error = MinimalErrorLight,
    onError = Color.White
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // We default to our custom designed scheme for brand cohesion, bypassing dynamic colors
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    // For alarm apps, deep elegant dark theme is highly preferred, but we respect system settings
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
