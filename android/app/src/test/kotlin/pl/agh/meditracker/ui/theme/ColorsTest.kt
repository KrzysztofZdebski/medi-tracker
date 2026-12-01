package pl.agh.meditracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.app.Application
import androidx.compose.material3.ColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.agh.meditracker.data.settings.AppTheme
import pl.agh.meditracker.ui.components.AlertTone
import pl.agh.meditracker.ui.components.alertColors
import pl.agh.meditracker.ui.components.statusTextColor
import pl.agh.meditracker.model.DoseStatus

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ColorsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    // obie palety z jednej kompozycji (setContent można wywołać raz na test)
    private fun schemes(): Map<AppTheme, androidx.compose.material3.ColorScheme> {
        val result = mutableMapOf<AppTheme, androidx.compose.material3.ColorScheme>()
        compose.setContent {
            MediTrackerTheme(AppTheme.Light) { result[AppTheme.Light] = MaterialTheme.colorScheme }
            MediTrackerTheme(AppTheme.Dark) { result[AppTheme.Dark] = MaterialTheme.colorScheme }
        }
        compose.waitForIdle()
        return result
    }

    // zaznaczona karta leku używa secondaryContainer; bez własnej wartości był to fiolet z domyślnej palety Material
    @Test fun secondaryContainerIsOurOwnColor() {
        val all = schemes()
        for ((theme, default) in listOf(AppTheme.Light to lightColorScheme(), AppTheme.Dark to darkColorScheme())) {
            val scheme = all.getValue(theme)
            assertNotEquals("$theme", default.secondaryContainer, scheme.secondaryContainer)
            assertTrue("$theme: tekst na zaznaczonej karcie", contrast(scheme.onSurface, scheme.secondaryContainer) >= 4.5f)
        }
    }

    // „Przyjęto” w historii było ciemnozielone na ciemnej karcie
    @Test fun historyStatusTextIsReadableOnCard() {
        for ((theme, scheme) in schemes()) {
            for (status in DoseStatus.entries) {
                val ratio = contrast(statusTextColor(status, scheme, StatusColors.of(dark = theme == AppTheme.Dark, highContrast = false)), scheme.surface)
                assertTrue("$theme $status: $ratio", ratio >= 4.5f)
            }
        }
    }

    // wysoki kontrast: ColorScheme i kolory spoza niej (StatusColors) z jednej kompozycji
    private fun highContrast(): Map<AppTheme, Pair<ColorScheme, StatusColors>> {
        val result = mutableMapOf<AppTheme, Pair<ColorScheme, StatusColors>>()
        compose.setContent {
            for (theme in listOf(AppTheme.Light, AppTheme.Dark)) {
                MediTrackerTheme(theme, highContrast = true) { result[theme] = MaterialTheme.colorScheme to LocalStatusColors.current }
            }
        }
        compose.waitForIdle()
        return result
    }

    @Test fun highContrastPalettesMeetSevenToOne() {
        for ((theme, pair) in highContrast()) {
            val s = pair.first
            val text = mapOf(
                "onSurface/surface" to (s.onSurface to s.surface),
                "onBackground/background" to (s.onBackground to s.background),
                "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
                "onSurfaceVariant/surfaceContainer" to (s.onSurfaceVariant to s.surfaceContainer),
                "primary/surface" to (s.primary to s.surface),
                "primary/background" to (s.primary to s.background),
                "onPrimary/primary" to (s.onPrimary to s.primary),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "primary/primaryContainer" to (s.primary to s.primaryContainer),
                "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "onError/error" to (s.onError to s.error),
                "error/surface" to (s.error to s.surface),
                "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
            )
            for ((name, colors) in text) assertTrue("$theme $name: ${contrast(colors.first, colors.second)}", contrast(colors.first, colors.second) >= 7f)
            for ((name, color) in mapOf("outline" to s.outline, "outlineVariant" to s.outlineVariant)) {
                assertTrue("$theme $name: ${contrast(color, s.surface)}", contrast(color, s.surface) >= 3f)
            }
        }
    }

    @Test fun highContrastStatusColorsMeetSevenToOne() {
        for ((theme, pair) in highContrast()) {
            val (s, p) = pair
            val checks = mapOf(
                "warning/warningContainer" to (p.warning to p.warningContainer),
                "success/successContainer" to (p.success to p.successContainer),
                "error/errorContainer" to (p.error to p.errorContainer),
                "message/warningContainer" to (p.message to p.warningContainer),
                "message/successContainer" to (p.message to p.successContainer),
                "message/errorContainer" to (p.message to p.errorContainer),
                "warning/surface" to (p.warning to s.surface),
                "successText/surface" to (p.successText to s.surface),
            )
            for ((name, colors) in checks) assertTrue("$theme $name: ${contrast(colors.first, colors.second)}", contrast(colors.first, colors.second) >= 7f)
            assertTrue("$theme line: ${contrast(p.line, s.surface)}", contrast(p.line, s.surface) >= 3f)
            for (tone in AlertTone.entries) {
                val c = alertColors(tone, s, p)
                assertTrue("$theme $tone: treść", contrast(c.message, c.container) >= 7f)
                assertTrue("$theme $tone: tytuł", contrast(c.content, c.container) >= 7f)
            }
            for (status in DoseStatus.entries) {
                assertTrue("$theme $status", contrast(statusTextColor(status, s, p), s.surface) >= 7f)
            }
        }
    }

    @Test fun highContrastIsBlackAndWhiteWithGreenPrimary() {
        val all = highContrast()
        val light = all.getValue(AppTheme.Light).first
        val dark = all.getValue(AppTheme.Dark).first
        assertEquals(Color.White, light.surface)
        assertEquals(Color.Black, light.onSurface)
        assertEquals(Color.Black, dark.surface)
        assertEquals(Color.White, dark.onSurface)
        assertTrue("jasny: ciemny primary", light.primary.luminance() < 0.1f)
        assertTrue("ciemny: jasny primary", dark.primary.luminance() > 0.5f)
    }

    @Test fun withoutHighContrastPalettesStayAsBefore() {
        val all = schemes()
        assertNotEquals(Color.Black, all.getValue(AppTheme.Dark).surface)
        assertNotEquals(Color.White, all.getValue(AppTheme.Light).onSurface)
    }

    // treść komunikatu była jasna na jasnym tle w ciemnym motywie
    @Test fun alertTextIsReadableInBothThemes() {
        for ((theme, scheme) in schemes()) {
            for (tone in AlertTone.entries) {
                val c = alertColors(tone, scheme, StatusColors.of(dark = theme == AppTheme.Dark, highContrast = false))
                assertTrue("$theme $tone: treść ${contrast(c.message, c.container)}", contrast(c.message, c.container) >= 4.5f)
                assertTrue("$theme $tone: tytuł ${contrast(c.content, c.container)}", contrast(c.content, c.container) >= 4.5f)
            }
        }
    }
}
