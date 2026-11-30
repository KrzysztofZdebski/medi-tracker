package pl.agh.meditracker.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.agh.meditracker.data.settings.AppTheme

val Primary = Color(0xFF176B5B)
val PrimaryContainer = Color(0xFFD5EDE4)
val OnPrimaryContainer = Color(0xFF123D33)
val Background = Color(0xFFF7FAF8)
val SurfaceContainer = Color(0xFFEDF3EF)
val TextColor = Color(0xFF1A2722)
val Muted = Color(0xFF4A5C53)
val Outline = Color(0xFF718078)
val Line = Color(0xFFD7E1DA)
val Error = Color(0xFFB3261E)
val ErrorContainer = Color(0xFFFCE9E7)
val Warning = Color(0xFF785300)
val WarningContainer = Color(0xFFFFF0C2)
val Success = Color(0xFF21643C)
val SuccessContainer = Color(0xFFDDF1E3)

private val colors = lightColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Color(0xFF4D635B),
    // tło zaznaczonej karty leku; bez tego Material bierze domyślny fiolet
    secondaryContainer = Color(0xFFCDE8DE),
    onSecondaryContainer = OnPrimaryContainer,
    background = Background,
    onBackground = TextColor,
    surface = Color.White,
    onSurface = TextColor,
    surfaceContainer = SurfaceContainer,
    surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = SurfaceContainer,
    onSurfaceVariant = Muted,
    outline = Outline,
    outlineVariant = Line,
    error = Error,
    errorContainer = ErrorContainer,
)

private val darkColors = darkColorScheme(
    primary = Color(0xFF95D5BE), onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF185142), onPrimaryContainer = Color(0xFFD5EDE4),
    secondary = Color(0xFFB2CCC0),
    secondaryContainer = Color(0xFF244A3F), onSecondaryContainer = Color(0xFFD5EDE4),
    background = Color(0xFF101A16), onBackground = Color(0xFFE0EAE3),
    surface = Color(0xFF18241E), onSurface = Color(0xFFE0EAE3),
    surfaceContainer = Color(0xFF223029), surfaceContainerLow = Color(0xFF18241E),
    surfaceContainerHigh = Color(0xFF29382F), surfaceContainerHighest = Color(0xFF304137),
    onSurfaceVariant = Color(0xFFBACCC0), outline = Color(0xFF8B9C90), outlineVariant = Color(0xFF405247),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF642520),
)

// Wysoki kontrast: ColorScheme dla każdego motywu (progi 7:1 dla tekstu i 3:1 dla obramowań sprawdza ColorsTest).
private val highContrastColors = lightColorScheme(
    primary = Color(0xFF0B4A3D), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEFE7), onPrimaryContainer = Color(0xFF052A21),
    secondary = Color(0xFF1F4A3F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFE7DC), onSecondaryContainer = Color(0xFF052A21),
    background = Color.White, onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceContainer = Color(0xFFF0F0F0), surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF2E2E2E), outline = Color(0xFF3D3D3D), outlineVariant = Color(0xFF6B6B6B),
    error = Color(0xFF9B0000), onError = Color.White, errorContainer = Color(0xFFFDE7E7), onErrorContainer = Color(0xFF410000),
)

private val highContrastDarkColors = darkColorScheme(
    primary = Color(0xFF9FE8CF), onPrimary = Color(0xFF00251C),
    primaryContainer = Color(0xFF0B3D31), onPrimaryContainer = Color.White,
    secondary = Color(0xFFBFE3D5), onSecondary = Color(0xFF00251C),
    secondaryContainer = Color(0xFF14463A), onSecondaryContainer = Color.White,
    background = Color.Black, onBackground = Color.White,
    surface = Color.Black, onSurface = Color.White,
    surfaceContainer = Color(0xFF262626), surfaceContainerLow = Color.Black,
    surfaceContainerHigh = Color(0xFF2E2E2E), surfaceContainerHighest = Color(0xFF383838),
    onSurfaceVariant = Color(0xFFE0E0E0), outline = Color(0xFFB3B3B3), outlineVariant = Color(0xFF7A7A7A),
    error = Color(0xFFFFA8A0), onError = Color.Black, errorContainer = Color(0xFF4A0D09), onErrorContainer = Color.White,
)

/**
 * Kolory spoza [androidx.compose.material3.ColorScheme]: ostrzeżenie, błąd i sukces (komunikaty, odznaki, zapas)
 * oraz tor paska zapasu. Normalnie to stałe z góry pliku; z wysokim kontrastem osobne wartości dla jasnego i ciemnego motywu.
 * [message] to tekst na kontenerach, [successText] to „Przyjęto” stojące wprost na tle karty.
 */
@Immutable
class StatusColors(
    val warning: Color, val warningContainer: Color,
    val success: Color, val successContainer: Color, val successText: Color,
    val error: Color, val errorContainer: Color,
    val message: Color, val line: Color,
) {
    companion object {
        private val standard = StatusColors(Warning, WarningContainer, Success, SuccessContainer, Success, Error, ErrorContainer, TextColor, Line)
        // Success jest ciemna (dobrana do jasnej odznaki); na ciemnej karcie potrzebna jasna zieleń
        private val standardDark = StatusColors(Warning, WarningContainer, Success, SuccessContainer, Color(0xFF8FD3A6), Error, ErrorContainer, TextColor, Line)
        private val hcLight = StatusColors(
            Color(0xFF5C3D00), Color(0xFFFFF4CC), Color(0xFF0E4A24), Color(0xFFE0F5E7), Color(0xFF0E4A24),
            Color(0xFF9B0000), Color(0xFFFDE7E7), Color.Black, Color(0xFF6B6B6B),
        )
        // ciemny wysoki kontrast ma ciemne kontenery, więc jasne kolory działają i na nich, i wprost na czarnym tle
        private val hcDark = StatusColors(
            Color(0xFFFFD479), Color(0xFF3A2A00), Color(0xFF8BE0A4), Color(0xFF0C3A1D), Color(0xFF8BE0A4),
            Color(0xFFFFA8A0), Color(0xFF4A0D09), Color.White, Color(0xFF7A7A7A),
        )

        fun of(dark: Boolean, highContrast: Boolean) = when {
            highContrast -> if (dark) hcDark else hcLight
            else -> if (dark) standardDark else standard
        }
    }
}

val LocalStatusColors = staticCompositionLocalOf { StatusColors.of(dark = false, highContrast = false) }

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val typography = Typography(
    displaySmall = style(32, 40),
    headlineMedium = style(28, 36),
    titleLarge = style(22, 28),
    titleMedium = style(20, 28),
    bodyLarge = style(16, 24),
    labelLarge = style(16, 24, FontWeight.Medium),
    bodyMedium = style(14, 20),
    labelMedium = style(14, 20, FontWeight.Medium),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Ustawienia dostępności tylko dla aplikacji: [highContrast] (palety o wysokim kontraście), [fontScale] (`null` = skala z systemu)
 * i [appReducedMotion]. `reducedMotion` domyślnie z ustawień Androida („Usuń animacje”); ruch jest ograniczony,
 * gdy włączone jest któreś z dwóch. Wynik trafia do [LocalReducedMotion].
 */
@Composable
fun MediTrackerTheme(
    theme: AppTheme = AppTheme.Light,
    reducedMotion: Boolean = rememberReducedMotion(),
    highContrast: Boolean = false,
    fontScale: Float? = null,
    appReducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (theme) { AppTheme.System -> isSystemInDarkTheme(); AppTheme.Dark -> true; AppTheme.Light -> false }
    val scheme = when {
        highContrast -> if (dark) highContrastDarkColors else highContrastColors
        else -> if (dark) darkColors else colors
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalReducedMotion provides (reducedMotion || appReducedMotion),
        LocalStatusColors provides StatusColors.of(dark, highContrast),
        LocalDensity provides Density(density.density, fontScale ?: density.fontScale),
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
    }
}
