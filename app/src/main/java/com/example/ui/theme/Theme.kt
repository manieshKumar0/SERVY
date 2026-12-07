package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalServyDarkTheme = staticCompositionLocalOf { false }

private val LightSteelColorScheme = lightColorScheme(
    primary = Steel800,
    onPrimary = Steel50,
    primaryContainer = Steel200,
    onPrimaryContainer = Steel800,
    secondary = Steel600,
    onSecondary = Steel50,
    secondaryContainer = Steel100,
    onSecondaryContainer = Steel700,
    tertiary = ServyAmber,
    onTertiary = Steel900,
    tertiaryContainer = Steel200,
    onTertiaryContainer = Steel800,
    background = Steel50,
    onBackground = Steel800,
    surface = PureWhite,
    onSurface = Steel800,
    surfaceVariant = Steel100,
    onSurfaceVariant = Steel500,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = Steel50,
    surfaceContainer = Steel100,
    surfaceContainerHigh = Steel200,
    surfaceContainerHighest = Steel300,
    outline = Steel300,
    outlineVariant = Steel200,
    error = SteelAlert,
    onError = PureWhite,
    errorContainer = SteelAlertContainer,
    onErrorContainer = SteelAlert,
)

private val DarkSteelColorScheme = darkColorScheme(
    primary = Steel50,
    onPrimary = Steel800,
    primaryContainer = Steel700,
    onPrimaryContainer = Steel50,
    secondary = Steel300,
    onSecondary = Steel800,
    secondaryContainer = Steel700,
    onSecondaryContainer = Steel100,
    tertiary = ServyAmber,
    onTertiary = Steel900,
    background = Steel900,
    onBackground = Steel50,
    surface = Steel800,
    onSurface = Steel50,
    surfaceVariant = Steel700,
    onSurfaceVariant = Steel400,
    surfaceContainerLowest = Steel900,
    surfaceContainerLow = Steel800,
    surfaceContainer = Steel700,
    surfaceContainerHigh = Steel600,
    surfaceContainerHighest = Steel500,
    outline = Steel600,
    outlineVariant = Steel700,
    error = SteelAlertContainer,
    onError = SteelAlert,
    errorContainer = SteelAlert,
    onErrorContainer = SteelAlertContainer,
)

val SteelShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun SteelDropTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkSteelColorScheme else LightSteelColorScheme

    CompositionLocalProvider(LocalServyDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = SteelShapes,
            content = content,
        )
    }
}
