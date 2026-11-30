package pl.agh.meditracker.ui.components

import androidx.annotation.RawRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.agh.meditracker.model.DoseStatus
import pl.agh.meditracker.ui.theme.AppMotion
import pl.agh.meditracker.ui.theme.LocalStatusColors
import pl.agh.meditracker.ui.theme.MotionDuration
import pl.agh.meditracker.ui.theme.MotionEasing
import pl.agh.meditracker.ui.theme.StatusColors
import pl.agh.meditracker.R

enum class StockLevel { Normal, Low, Empty }

enum class AlertTone { Info, Warning, Error, Success }

internal data class StatusStyle(val label: String, @param:RawRes val icon: Int, val container: Color, val content: Color)

@Composable
internal fun statusStyle(status: DoseStatus): StatusStyle {
    val colors = MaterialTheme.colorScheme
    val palette = LocalStatusColors.current
    return when (status) {
        DoseStatus.Pending -> StatusStyle("Oczekuje", R.raw.design_clock_24, colors.surfaceContainer, colors.onSurfaceVariant)
        DoseStatus.Taken -> StatusStyle("Przyjęto", R.raw.design_check_20, palette.successContainer, palette.success)
        DoseStatus.Skipped -> StatusStyle("Pominięto", R.raw.design_x_24, colors.surfaceContainer, colors.onSurfaceVariant)
        DoseStatus.Snoozed -> StatusStyle("Odroczono", R.raw.design_alarm_clock_24, colors.primaryContainer, colors.primary)
    }
}

/** Kolor podpisu stanu dawki stojącego na tle karty (np. wpis w historii), a nie na tle odznaki. */
fun statusTextColor(
    status: DoseStatus,
    colors: ColorScheme,
    palette: StatusColors = StatusColors.of(dark = colors.surface.luminance() < 0.5f, highContrast = false),
): Color = when (status) {
    DoseStatus.Taken -> palette.successText
    DoseStatus.Snoozed -> colors.primary
    DoseStatus.Pending, DoseStatus.Skipped -> colors.onSurfaceVariant
}

/** Stan dawki dla czytnika ekranu (stateDescription), bo na karcie widać go głównie kolorem i ikoną. */
fun doseStateDescription(status: DoseStatus): String = when (status) {
    DoseStatus.Pending -> "oczekuje"
    DoseStatus.Taken -> "przyjęta"
    DoseStatus.Skipped -> "pominięta"
    DoseStatus.Snoozed -> "odroczona"
}

/** Poziom zapasu słowami; kolor wskaźnika nie może być jedyną informacją. */
fun stockLevelDescription(level: StockLevel): String? = when (level) {
    StockLevel.Normal -> null
    StockLevel.Low -> "Niski zapas"
    StockLevel.Empty -> "Brak zapasu"
}

@Composable
fun AppChip(
    text: String,
    @RawRes icon: Int?,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) DesignIcon(icon, 18.dp, tint = contentColor)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = contentColor)
    }
}

@Composable
fun StatusChip(status: DoseStatus, modifier: Modifier = Modifier) {
    val style = statusStyle(status)
    AppChip(style.label, style.icon, style.container, style.content, modifier)
}

@Composable
fun WarningChip(text: String = "Niski zapas", modifier: Modifier = Modifier) {
    val palette = LocalStatusColors.current
    AppChip(text, R.raw.design_triangle_alert_24, palette.warningContainer, palette.warning, modifier)
}

@Composable
fun StockIndicator(
    text: String,
    level: StockLevel,
    progress: Float,
    daysText: String?,
    modifier: Modifier = Modifier,
) {
    val motion = AppMotion.current
    val palette = LocalStatusColors.current
    val color by animateColorAsState(
        when (level) {
            StockLevel.Normal -> MaterialTheme.colorScheme.primary
            StockLevel.Low -> palette.warning
            StockLevel.Empty -> MaterialTheme.colorScheme.error
        },
        motion.spec(),
        label = "kolorZapasu",
    )
    // pasek dojeżdża do nowej wartości (np. po uzupełnieniu zapasu)
    val fill by animateFloatAsState(progress.coerceIn(0f, 1f), motion.spec(MotionDuration.Long, MotionEasing.Emphasized), label = "pasekZapasu")
    val icon = when (level) {
        StockLevel.Normal -> R.raw.design_box_20
        StockLevel.Low -> R.raw.design_triangle_alert_24
        StockLevel.Empty -> R.raw.design_circle_alert_24
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DesignIcon(icon, 20.dp, stockLevelDescription(level), tint = color)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                // pasek jako postęp poza kartą; w klikalnej karcie leku te właściwości nie są scalane, tam wystarcza tekst zapasu
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
                    stateDescription = "Zapas: ${(progress.coerceIn(0f, 1f) * 100).toInt()}%"
                }
                .clip(CircleShape)
                .background(palette.line),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fill)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        if (daysText != null) {
            Text(daysText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Kolory komunikatu: tło, tytuł z ikoną i treść. */
data class AlertColors(val container: Color, val content: Color, val message: Color)

// Tła ostrzeżenia, błędu i sukcesu są jasne w obu motywach, więc tekst na nich też jest stały i ciemny
// (wcześniej treść brała onSurface, które w ciemnym motywie jest jasne, i była nieczytelna).
// Z wysokim kontrastem w ciemnym motywie kontenery są ciemne, a tekst jasny (patrz StatusColors).
fun alertColors(
    tone: AlertTone,
    colors: ColorScheme,
    palette: StatusColors = StatusColors.of(dark = colors.surface.luminance() < 0.5f, highContrast = false),
): AlertColors = when (tone) {
    AlertTone.Info -> AlertColors(colors.primaryContainer, colors.primary, colors.onSurface)
    AlertTone.Warning -> AlertColors(palette.warningContainer, palette.warning, palette.message)
    AlertTone.Error -> AlertColors(palette.errorContainer, palette.error, palette.message)
    AlertTone.Success -> AlertColors(palette.successContainer, palette.success, palette.message)
}

@Composable
fun AppAlert(title: String, message: String?, tone: AlertTone, modifier: Modifier = Modifier) {
    val (container, content, messageColor) = alertColors(tone, MaterialTheme.colorScheme, LocalStatusColors.current)
    val icon = when (tone) {
        AlertTone.Info -> R.raw.design_info_24
        AlertTone.Warning -> R.raw.design_triangle_alert_24
        AlertTone.Error -> R.raw.design_circle_alert_24
        AlertTone.Success -> R.raw.design_circle_check_24
    }
    // Komunikat jest jednym węzłem TalkBack i regionem na żywo: pojawienie się lub zmiana treści zostanie odczytana
    // (błąd natychmiast, reszta po bieżącej wypowiedzi). Ikona nazywa ton, który inaczej widać tylko kolorem.
    val toneDescription = when (tone) {
        AlertTone.Warning -> "Ostrzeżenie"
        AlertTone.Error -> "Błąd"
        AlertTone.Info, AlertTone.Success -> null
    }
    Surface(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            liveRegion = if (tone == AlertTone.Error) LiveRegionMode.Assertive else LiveRegionMode.Polite
        },
        shape = MaterialTheme.shapes.medium,
        color = container,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DesignIcon(icon, 24.dp, toneDescription, tint = content)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = content)
                if (message != null) {
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = messageColor)
                }
            }
        }
    }
}

@Composable
fun IconBadge(
    @RawRes icon: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(if (size >= 72.dp) MaterialTheme.shapes.large else MaterialTheme.shapes.small)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        DesignIcon(icon, size / 2, tint = contentColor)
    }
}

@Composable
fun EmptyState(
    @RawRes icon: Int,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconBadge(icon, size = 88.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (actionText != null) PrimaryButton(actionText, onAction, Modifier.padding(top = 8.dp))
    }
}
