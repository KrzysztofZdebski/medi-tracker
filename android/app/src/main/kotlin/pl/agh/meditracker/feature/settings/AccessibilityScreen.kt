package pl.agh.meditracker.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.RawRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.agh.meditracker.R
import pl.agh.meditracker.core.MediTrackerApp
import pl.agh.meditracker.data.settings.AppSettings
import pl.agh.meditracker.data.settings.SettingsStore
import pl.agh.meditracker.feature.addmedication.Caption
import pl.agh.meditracker.ui.components.*
import pl.agh.meditracker.ui.theme.rememberReducedMotion

// Pozycje suwaka: 0 = rozmiar z Androida, dalej kolejne skale z SettingsStore.fontScaleOptions.
private val fontScalePositions: List<Float?> = listOf(null) + SettingsStore.fontScaleOptions

private fun fontScaleLabel(scale: Float?) = if (scale == null) "Systemowy" else "${Math.round(scale * 100)}%"

/** Podsumowanie pod wierszem „Dostępność” w Ustawieniach: włączone odstępstwa od domyślnych. */
internal fun accessibilitySummary(preferences: AppSettings): String =
    listOfNotNull(
        preferences.fontScale?.let { "Tekst ${fontScaleLabel(it)}" },
        "Wysoki kontrast".takeIf { preferences.highContrast },
        "Mniej animacji".takeIf { preferences.reduceMotion },
    ).joinToString(" · ").ifEmpty { "Rozmiar tekstu, kontrast, animacje" }

internal fun openAndroidAccessibilitySettings(context: Context) {
    try { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    catch (_: ActivityNotFoundException) { Toast.makeText(context, "Otwórz ustawienia telefonu i wybierz Dostępność.", Toast.LENGTH_LONG).show() }
}

@Composable
fun AccessibilityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = (context.applicationContext as MediTrackerApp).container.settings
    val preferences by settings.state.collectAsStateWithLifecycle()
    AccessibilityContent(
        preferences = preferences,
        // wartość z Androida, bez ustawienia aplikacji (LocalReducedMotion ma już oba)
        systemReducedMotion = rememberReducedMotion(),
        onFontScale = { settings.fontScale = it },
        onHighContrast = { settings.highContrast = it },
        onReduceMotion = { settings.reduceMotion = it },
        onSystemSettings = { openAndroidAccessibilitySettings(context) },
        onBack = onBack,
    )
}

@Composable
fun AccessibilityContent(
    preferences: AppSettings,
    systemReducedMotion: Boolean,
    onFontScale: (Float?) -> Unit,
    onHighContrast: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onSystemSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background)) {
        AppTopBar("Dostępność", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Caption("Te ustawienia dotyczą tylko aplikacji mediTracker na tym telefonie. Nie zmieniają ustawień Androida i nie trafiają do kopii na koncie.")

            SectionHeading(R.raw.design_a_large_small_24, "Rozmiar tekstu")
            SettingsCard { FontScaleControl(preferences.fontScale, onFontScale) }

            SectionHeading(R.raw.design_contrast_24, "Wysoki kontrast")
            SettingsCard {
                SwitchRow(
                    "Wysoki kontrast", preferences.highContrast, onHighContrast,
                    subtitle = "Mocniejsze kolory tekstu, obramowań i komunikatów",
                )
            }

            SectionHeading(R.raw.design_zap_off_24, "Animacje")
            val reduced = systemReducedMotion || preferences.reduceMotion
            SettingsCard {
                SwitchRow(
                    "Ogranicz animacje", reduced, onReduceMotion,
                    subtitle = when {
                        systemReducedMotion -> "Włączone w ustawieniach Androida"
                        reduced -> "Włączone"
                        else -> "Wyłączone"
                    },
                    enabled = !systemReducedMotion,
                )
            }
            Caption("Dotyczy animacji aplikacji: przejść między ekranami i pojawiania się elementów. Animacje wbudowanych kontrolek systemu zależą od ustawienia Androida.")

            SectionHeading(R.raw.design_accessibility_24, "Czytnik ekranu (TalkBack)")
            SettingsCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    screenReaderSupport.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            SecondaryButton("Otwórz ustawienia dostępności Androida", onSystemSettings)
        }
    }
}

// Zgodne z semantyką w kodzie: nagłówki (AppTopBar i sekcje), karty dawek i leków (Cards.kt), akcje niestandardowe,
// role przełączników i wyborów, regiony na żywo (AppAlert, błędy pól), opis zapasu (Status.kt), opisy ikon i widżetu.
private val screenReaderSupport = listOf(
    "Tytuły ekranów i sekcji są nagłówkami, więc można je przeskakiwać gestem nawigacji po nagłówkach.",
    "Dawka i lek to jedna karta: czytnik podaje godzinę, nazwę i dawkę oraz stan (oczekuje, przyjęta, pominięta, odroczona, najbliższa dawka).",
    "Dawkę można przyjąć lub pominąć, a lek usunąć z menu akcji czytnika, bez przesuwania karty.",
    "Przełączniki, pola wyboru i listy wyboru mają role i stany; pola wymagane są tak opisane.",
    "Ostrzeżenia, potwierdzenia i błędy w formularzach są odczytywane od razu po pojawieniu się.",
    "Poziom zapasu leku jest podany słowami i w procentach, nie tylko kolorem.",
    "Przyciski z ikonami (Wstecz, Powiadomienia) i przycisk przyjęcia dawki w widżecie mają opisy.",
)

@Composable
private fun SectionHeading(@RawRes icon: Int, text: String) {
    Row(
        Modifier.semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DesignIcon(icon, 24.dp, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}

// Suwak zapisuje dopiero po puszczeniu, bo zmiana skali przebudowuje całą aplikację.
@Composable
private fun FontScaleControl(fontScale: Float?, onFontScale: (Float?) -> Unit) {
    val saved = fontScalePositions.indexOf(fontScale).coerceAtLeast(0)
    var position by remember(saved) { mutableFloatStateOf(saved.toFloat()) }
    val label = fontScaleLabel(fontScalePositions[position.roundToInt()])
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onFontScale(fontScalePositions[position.roundToInt()]) },
            valueRange = 0f..fontScalePositions.lastIndex.toFloat(),
            steps = fontScalePositions.size - 2,
            // domyślny nieaktywny tor (secondaryContainer) ginie na tle przy wysokim kontraście
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.semantics {
                contentDescription = "Rozmiar tekstu"
                stateDescription = label
            },
        )
        Caption("Systemowy używa rozmiaru z ustawień Androida. Zmiana działa od razu w całej aplikacji.")
    }
}
