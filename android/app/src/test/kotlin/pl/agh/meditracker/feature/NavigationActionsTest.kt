package pl.agh.meditracker.feature

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import pl.agh.meditracker.model.*
import pl.agh.meditracker.reminder.TestApp
import pl.agh.meditracker.ui.navigation.AppNavHost
import pl.agh.meditracker.ui.theme.MediTrackerTheme
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class NavigationActionsTest {
    @get:org.junit.Rule val drainWrites = pl.agh.meditracker.data.user.DrainAppWritesRule()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp

    private fun addMedication(status: DoseStatus = DoseStatus.Pending) {
        val time = LocalTime.of(8, 0)
        val med = app.container.medications.add(Medication(name = "Metformina", strength = "500 mg", form = "tabletki", unit = DoseUnit.Tablet,
            schedule = Schedule(1, DayOfWeek.entries.toSet(), listOf(time), LocalDate.now()), stock = 30, refillThreshold = 5))
        if (status != DoseStatus.Pending) app.container.medications.setDoseStatus(med.id, LocalDate.now(), time, status)
    }

    @Test fun everyMainTabBellOpensNotificationsAndBackReturnsToTab() {
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        listOf("Dzisiaj", "Leki", "Historia", "Ustawienia").forEach { tab ->
            compose.onNode(hasText(tab) and hasClickAction()).performClick()
            compose.onNodeWithContentDescription("Powiadomienia").performClick()
            compose.onNodeWithText("Powiadomienia\nsą wyłączone").assertIsDisplayed()
            compose.onNodeWithContentDescription("Wstecz").performClick()
            compose.onNode(hasText(tab) and hasClickAction()).assertIsDisplayed()
        }
        compose.onNodeWithText("Informacje o aplikacji").performScrollTo().performClick()
        compose.onNodeWithText("mediTracker").assertIsDisplayed()
    }

    // ponowny wybór bieżącej zakładki podmieniał wpis nawigacji: ViewModel czyszczony, ekran zamrożony
    @Test fun reselectingCurrentTabKeepsScreenLive() {
        addMedication()
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        for (tab in listOf("Leki", "Historia", "Ustawienia", "Dzisiaj")) {
            compose.onNode(hasText(tab) and hasClickAction()).performClick()
            compose.onNode(hasText(tab) and hasClickAction()).performClick()
        }
        compose.onNode(hasText("Przyjmij") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Zapisano przyjęcie").assertIsDisplayed()
    }

    @Test fun completedDoseStatusOpensMedicationDetails() {
        addMedication(DoseStatus.Taken)
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        compose.onNodeWithText("Przyjęto", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithText("Szczegóły leku").assertIsDisplayed()
    }

    // usunięcie w szczegółach wraca na listę leków ze snackbarem „Cofnij”
    private fun removeInDetailsAndUndo() {
        compose.onNodeWithText("Szczegóły leku").assertIsDisplayed()
        compose.onNodeWithText("Usuń lek").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onAllNodesWithText("Usuń lek")[1].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Moje leki").assertIsDisplayed()
        compose.onNodeWithText("Usunięto Metformina").assertIsDisplayed()
        assertTrue(app.container.medications.medications.value.isEmpty())

        compose.onNodeWithText("Cofnij").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Metformina"), app.container.medications.medications.value.map { it.name })
        compose.onNodeWithText("Metformina").assertIsDisplayed()
    }

    @Test fun removingFromDetailsReturnsToListWithUndo() {
        addMedication()
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        compose.onNode(hasText("Leki") and hasClickAction()).performClick()
        compose.onNodeWithText("Metformina").performClick()
        removeInDetailsAndUndo()
        // wynik nawigacji został zużyty: kolejny powrót na listę nie pokazuje snackbara ponownie
        compose.onNodeWithText("Metformina").performClick()
        compose.onNodeWithContentDescription("Wstecz").performClick()
        compose.onAllNodesWithText("Usunięto Metformina").assertCountEquals(0)
    }

    @Test fun removingFromDetailsOpenedFromTodayGoesToMedicationsTab() {
        addMedication(DoseStatus.Taken)
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        compose.onNodeWithText("Przyjęto", useUnmergedTree = true).performScrollTo().performClick()
        removeInDetailsAndUndo()
    }

    @Test fun snoozeUsesDefaultFromSettingsAndReturnsVisibleFeedback() {
        addMedication()
        app.container.settings.snoozeMinutes = 30
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        compose.onNodeWithText("Metformina").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Przypomnij później").performScrollTo().assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Zapisz · za 30 minut").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Dawka odroczona").assertIsDisplayed()
    }
}
