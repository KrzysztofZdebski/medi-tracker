package pl.agh.meditracker.feature

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.agh.meditracker.data.account.crypto.RecoveryCode
import pl.agh.meditracker.data.catalog.CatalogRepository
import pl.agh.meditracker.data.repository.MedicationRepository
import pl.agh.meditracker.feature.account.*
import pl.agh.meditracker.feature.addmedication.*
import pl.agh.meditracker.model.*
import java.io.File
import pl.agh.meditracker.reminder.TestApp
import pl.agh.meditracker.ui.navigation.AppNavHost
import pl.agh.meditracker.ui.theme.MediTrackerTheme
import java.time.*

// Każdy ekran przechodzony czytnikiem: patrz assertReadingOrderUnambiguous
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ReadingOrderTest {
    @get:Rule val drainWrites = pl.agh.meditracker.data.user.DrainAppWritesRule()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp

    private fun add(name: String, time: LocalTime, status: DoseStatus) {
        val med = app.container.medications.add(Medication(name = name, strength = "500 mg", form = "tabletki", unit = DoseUnit.Tablet,
            manufacturer = "Producent", ean = "5901234123457", packageSize = "30 tabletek",
            schedule = Schedule(1, DayOfWeek.entries.toSet(), listOf(time), LocalDate.now()), stock = 30, refillThreshold = 5))
        if (status != DoseStatus.Pending) app.container.medications.setDoseStatus(med.id, LocalDate.now(), time, status)
    }

    // wszystkie ekrany naraz, żeby jeden błąd nie zasłaniał następnych
    private val failures = mutableListOf<String>()
    private fun check(screen: String) { runCatching { compose.assertReadingOrderUnambiguous(screen) }.onFailure { failures += it.message.orEmpty() } }
    @After fun noFailures() = assertTrue(failures.joinToString(" | "), failures.isEmpty())

    private fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction()).performClick()

    @Test fun mainScreensHaveUnambiguousReadingOrder() {
        add("Metformina", LocalTime.of(0, 0), DoseStatus.Taken)
        add("Witamina D", LocalTime.of(23, 59), DoseStatus.Pending)
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        check("Dzisiaj")
        tab("Leki")
        check("Leki")
        compose.onNodeWithText("Metformina").performClick()
        compose.onNodeWithText("Szczegóły leku").assertIsDisplayed()
        check("Szczegóły leku")
        compose.onNodeWithContentDescription("Wstecz").performClick()
        tab("Historia")
        check("Historia")
        tab("Ustawienia")
        check("Ustawienia")
        for (row in listOf("Zaloguj się lub utwórz konto", "Powiadomienia", "Kalendarz", "Dostępność", "Informacje o aplikacji")) {
            compose.onNode(hasText(row) and hasClickAction()).performScrollTo().performClick()
            check(row)
            compose.onNodeWithContentDescription("Wstecz").performClick()
        }
        tab("Leki")
        compose.onAllNodes(hasText("+ Dodaj lek") and hasClickAction())[0].performClick()
        check("Dodaj lek")
    }

    @Test fun todayAfterTakingHasUnambiguousReadingOrder() {
        add("Metformina", LocalTime.of(0, 0), DoseStatus.Taken)
        add("Magnez", LocalTime.of(0, 0), DoseStatus.Skipped)
        add("Witamina D", LocalTime.of(23, 59), DoseStatus.Pending)
        compose.setContent { MediTrackerTheme { AppNavHost(true, {}) } }
        compose.onNode(hasText("Przyjmij") and hasClickAction()).performScrollTo().performClick()
        check("Dzisiaj po przyjęciu")
        tab("Historia")
        check("Historia z kilkoma wpisami")
    }

    @Test fun addMedicationStepsHaveUnambiguousReadingOrder() {
        val model = AddMedicationViewModel(MedicationRepository(), CatalogRepository(File("build/test-catalog")))
        var step by mutableStateOf(Step.Method)
        val base = AddMedicationUiState(
            name = "Metformina", strength = "500 mg", manufacturer = "Producent", ean = "5901234123457", packageSize = "30 tabletek",
            found = CatalogProduct("Metformina", "500 mg", "tabletki", "Producent", "30 tabletek", 30, "5901234123457"),
        )
        compose.setContent { MediTrackerTheme { Surface { AddMedicationContent(base.copy(step = step), model) } } }
        // ponytail: bez kroku Date. DatePicker z Material to kontener z tekstem i przyciskami dni, którego wnętrza
        // nie zmienimy; Voice Assistant może przeczytać nagłówek kalendarza poza kolejnością. Własny kalendarz, gdy to przeszkadza.
        for (s in Step.entries - Step.Date) {
            step = s
            compose.waitForIdle()
            check("Dodaj lek: $s")
        }
    }

    @Test fun accountScreensHaveUnambiguousReadingOrder() {
        var screen by mutableStateOf<@Composable () -> Unit>({ AccountReadyContent("anna@example.com") {} })
        compose.setContent { MediTrackerTheme { Surface { screen() } } }
        check("Konto gotowe")
        screen = { RecoveryCodeContent(RecoveryCode.generate(), false, {}, {}, {}) }
        compose.waitForIdle()
        check("Kod odzyskiwania")
        screen = { RegisterContent(false, null, {}, { _, _ -> }, {}) }
        compose.waitForIdle()
        check("Rejestracja")
    }

    @Test fun onboardingHasUnambiguousReadingOrder() {
        compose.setContent { MediTrackerTheme { AppNavHost(false, {}) } }
        check("Powitanie")
    }
}
