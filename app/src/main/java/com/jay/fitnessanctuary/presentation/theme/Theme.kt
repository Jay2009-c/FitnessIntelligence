package com.jay.fitnessanctuary.presentation.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = PremiumDarkAccent,
    onPrimary = Color(0xFF1C1917),
    primaryContainer = Color(0xFF382C24),
    onPrimaryContainer = Color(0xFFF7D9CC),
    secondary = PremiumDarkSecondaryText,
    onSecondary = Color(0xFF1C1917),
    tertiary = Color(0xFF7DAF6A),
    onTertiary = Color(0xFF10250E),
    tertiaryContainer = Color(0xFF283B23),
    onTertiaryContainer = Color(0xFFD4E8CF),
    background = PremiumDarkBackground,
    onBackground = PremiumDarkPrimaryText,
    surface = PremiumDarkCardBackground,
    onSurface = PremiumDarkPrimaryText,
    surfaceVariant = Color(0xFF292723),
    onSurfaceVariant = PremiumDarkSecondaryText,
    outline = PremiumDarkCardBorder,
    error = ZenSoftError,
    onError = Color(0xFF3B1510)
)

private val LightColorScheme = lightColorScheme(
    primary = OrganicLightAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFCEFE8),
    onPrimaryContainer = Color(0xFF422110),
    secondary = OrganicLightSecondaryText,
    onSecondary = Color.White,
    tertiary = Color(0xFF5B9A8B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE2F3EF),
    onTertiaryContainer = Color(0xFF143831),
    background = OrganicLightBackground,
    onBackground = OrganicLightPrimaryText,
    surface = OrganicLightCardBackground,
    onSurface = OrganicLightPrimaryText,
    surfaceVariant = OrganicLightMesh,
    onSurfaceVariant = OrganicLightSecondaryText,
    outline = OrganicLightCardBorder,
    error = Color(0xFFE7775F),
    onError = Color.White
)

@Composable
fun FitnessIntelligenceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
