package pl.agh.meditracker.feature

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.runtime.collectAsState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import pl.agh.meditracker.data.account.AccountState
import pl.agh.meditracker.data.notifications.NotificationAccess
import pl.agh.meditracker.data.settings.AppSettings
import pl.agh.meditracker.data.settings.SettingsStore
import pl.agh.meditracker.feature.settings.AccessibilityContent
import pl.agh.meditracker.feature.settings.SettingsContent
import pl.agh.meditracker.feature.settings.openAndroidAccessibilitySettings
import pl.agh.meditracker.ui.theme.MediTrackerTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h859dp-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccessibilityScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun screenshot(name: String) {
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last()
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val directory = File("build/reports/design-screens").apply { mkdirs() }
            File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun heading(text: String) = hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun slider() = compose.onNode(hasContentDescription("Rozmiar tekstu"))

    private fun sliderState() = slider().fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    // ekran podpięty do prawdziwego SettingsStore, tak jak w aplikacji
    private fun show(settings: SettingsStore, systemReducedMotion: Boolean = false, fontScale: Float? = null, actions: MutableList<String> = mutableListOf()) {
        compose.setContent {
            val preferences by settings.state.collectAsState()
            MediTrackerTheme(fontScale = fontScale) {
                AccessibilityContent(
                    preferences, systemReducedMotion,
                    onFontScale = { settings.fontScale = it },
                    onHighContrast = { settings.highContrast = it },
                    onReduceMotion = { settings.reduceMotion = it },
                    onSystemSettings = { actions += "system" },
                    onBack = { actions += "back" },
                )
            }
        }
    }

    private fun store() = SettingsStore(RuntimeEnvironment.getApplication())

    @Test fun settingsRowOpensAccessibilityScreenAndSummarisesChoices() {
        var opened = 0
        compose.setContent { MediTrackerTheme {
            SettingsContent(AppSettings(fontScale = 1.5f, highContrast = true), NotificationAccess(allowed = true), "0.3", AccountState.LoggedOut, {}, {}, {}, {}, {}, {},
                onAccessibility = { opened++ })
        } }
        compose.onNodeWithText("Wygląd").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Tekst 150% · Wysoki kontrast").assertIsDisplayed()
        compose.onNodeWithText("Dostępność").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test fun settingsRowWithoutChoicesListsTopics() {
        compose.setContent { MediTrackerTheme {
            SettingsContent(AppSettings(), NotificationAccess(allowed = true), "0.3", AccountState.LoggedOut, {}, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithText("Rozmiar tekstu, kontrast, animacje").assertIsDisplayed()
    }

    @Test fun screenHasFourHeadedSections() {
        val actions = mutableListOf<String>()
        show(store(), actions = actions)
        screenshot("settings-accessibility")
        compose.onNode(heading("Dostępność")).assertIsDisplayed()
        for (section in listOf("Rozmiar tekstu", "Wysoki kontrast", "Animacje", "Czytnik ekranu (TalkBack)")) {
            compose.onNode(heading(section)).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("Wstecz").performClick()
        compose.onNodeWithText("Otwórz ustawienia dostępności Androida").performScrollTo().performClick()
        assertEquals(listOf("back", "system"), actions)
    }

    @Test fun screenReaderSectionDescribesWhatTheAppDoes() {
        show(store())
        compose.onNodeWithText("Dawkę można przyjąć lub pominąć, a lek usunąć z menu akcji czytnika, bez przesuwania karty.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Poziom zapasu leku jest podany słowami i w procentach, nie tylko kolorem.").performScrollTo().assertIsDisplayed()
    }

    @Test fun highContrastSwitchSavesImmediately() {
        val settings = store()
        show(settings)
        compose.onNode(hasText("Wysoki kontrast") and isToggleable()).assertIsOff().performClick()
        assertTrue(settings.highContrast)
        compose.onNode(hasText("Wysoki kontrast") and isToggleable()).assertIsOn()
        assertTrue(store().highContrast)
        compose.onNode(hasText("Wysoki kontrast") and isToggleable()).performClick()
        assertFalse(store().highContrast)
    }

    @Test fun reduceMotionSwitchSavesImmediately() {
        val settings = store()
        show(settings)
        compose.onNode(hasText("Ogranicz animacje") and isToggleable()).performScrollTo().assertIsOff().assertIsEnabled().performClick()
        assertTrue(store().reduceMotion)
        compose.onNodeWithText("Włączone").assertIsDisplayed()
        compose.onNodeWithText("Dotyczy animacji aplikacji", substring = true).assertIsDisplayed()
    }

    @Test fun androidReducedMotionLocksSwitchOn() {
        val settings = store()
        show(settings, systemReducedMotion = true)
        compose.onNodeWithText("Włączone w ustawieniach Androida").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Ogranicz animacje") and isToggleable()).assertIsOn().assertIsNotEnabled()
        assertFalse(settings.reduceMotion)
    }

    @Test fun fontScaleSliderDescribesAndSavesChoice() {
        val settings = store()
        show(settings)
        assertEquals("Systemowy", sliderState())
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        compose.waitForIdle()
        assertEquals("150%", sliderState())
        assertEquals(1.5f, settings.fontScale)
        assertEquals(1.5f, store().fontScale)
        compose.onNodeWithText("150%").assertIsDisplayed()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.waitForIdle()
        assertEquals("Systemowy", sliderState())
        assertNull(store().fontScale)
    }

    @Test fun sliderShowsSavedScale() {
        val settings = store().apply { fontScale = 1.15f }
        show(settings)
        assertEquals("115%", sliderState())
    }

    @Test fun screenFitsAtDoubleFontScale() {
        val actions = mutableListOf<String>()
        show(store(), fontScale = 2f, actions = actions)
        screenshot("settings-accessibility-2x")
        for (section in listOf("Rozmiar tekstu", "Wysoki kontrast", "Animacje", "Czytnik ekranu (TalkBack)")) {
            compose.onNode(heading(section)).performScrollTo().assertIsDisplayed()
        }
        compose.onNode(hasText("Ogranicz animacje") and isToggleable()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Otwórz ustawienia dostępności Androida").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("system"), actions)
    }

    @Test fun systemAccessibilityButtonOpensAndroidSettings() {
        val activity = compose.activity
        openAndroidAccessibilitySettings(activity)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
    }

    @Test fun missingSystemSettingsScreenDoesNotCrash() {
        val activity = compose.activity
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        openAndroidAccessibilitySettings(activity)
        assertNull(shadowOf(activity).nextStartedActivity)
    }
}
