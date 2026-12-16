package app.fueltracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colours Material 3 has no slot for. */
@Immutable
data class FuelColors(val warningText: Color, val warningTint: Color)

val LocalFuelColors = staticCompositionLocalOf { FuelColors(LightWarningText, LightWarningTint) }

private val LightScheme = lightColorScheme(
    primary = Accent, onPrimary = Ink,
    background = LightBackground, onBackground = Ink,
    surface = LightBackground, onSurface = Ink,
    surfaceVariant = LightPanel, onSurfaceVariant = LightMuted,
    secondaryContainer = LightPanel, onSecondaryContainer = Ink,
)

private val DarkScheme = darkColorScheme(
    primary = Accent, onPrimary = Ink,
    background = DarkBackground, onBackground = DarkText,
    surface = DarkBackground, onSurface = DarkText,
    surfaceVariant = DarkPanel, onSurfaceVariant = DarkMuted,
    secondaryContainer = DarkPanel, onSecondaryContainer = DarkText,
)

/** Follows the system light/dark setting. No dynamic colour. */
@Composable
fun FuelTrackerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val fuel = if (dark) FuelColors(DarkWarningText, DarkWarningTint) else FuelColors(LightWarningText, LightWarningTint)
    CompositionLocalProvider(LocalFuelColors provides fuel) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
