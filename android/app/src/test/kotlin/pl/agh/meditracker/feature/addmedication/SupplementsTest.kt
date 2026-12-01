package pl.agh.meditracker.feature.addmedication

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.agh.meditracker.data.catalog.CatalogRepository
import pl.agh.meditracker.data.catalog.CatalogRow
import pl.agh.meditracker.data.catalog.buildCatalog
import pl.agh.meditracker.data.repository.MedicationRepository
import pl.agh.meditracker.feature.medicationdetails.MedicationDetailsContent
import pl.agh.meditracker.feature.today.TodayContent
import pl.agh.meditracker.feature.today.TodayUiState
import pl.agh.meditracker.model.CatalogProduct
import pl.agh.meditracker.model.Dose
import pl.agh.meditracker.model.DoseStatus
import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.Medication
import pl.agh.meditracker.model.MedicationKind
import pl.agh.meditracker.model.Schedule
import pl.agh.meditracker.ui.theme.MediTrackerTheme
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SupplementsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()
    private val date = LocalDate.now()
    private val repository = MedicationRepository()

    private val supplement = Medication(
        id = "s1", name = "Witamina C", strength = "", form = "żelki", unit = DoseUnit.Gummy,
        manufacturer = "OstroVit", ean = "5902232610949", packageSize = "90 tabs, 43g", kind = MedicationKind.Supplement,
        schedule = Schedule(1, DayOfWeek.entries.toSet(), listOf(LocalTime.of(8, 0)), date),
        stock = 30, refillThreshold = 5,
    )

    private fun catalog(vararg rows: CatalogRow): CatalogRepository {
        val dir = tmp.newFolder()
        buildCatalog(File(dir, "leki.sqlite"), rows.toList())
        return CatalogRepository(dir, "http://localhost:1/catalog")
    }

    private val vitamin = CatalogRow("05902232610949", "VITAMINE B COMPLEX", "off", company = "OstroVit", content = "90 tabs, 43g", id = -5902232610949)
    private val atorvasterol = CatalogRow("05909990077830", "Atorvasterol", "rpl", "10 mg", "Tabletki powlekane", "Zakłady", "30 tabl.", 30.0, id = 7)

    private fun showAdd(model: AddMedicationViewModel) = compose.setContent {
        val state by model.state.collectAsState()
        MediTrackerTheme { Surface { AddMedicationContent(state, model) } }
    }

    private fun lookup(model: AddMedicationViewModel, code: String, until: Step) {
        compose.runOnUiThread { model.lookup(code) }
        compose.waitUntil(15_000) { compose.runOnIdle { model.state.value.step == until } }
        compose.waitForIdle()
    }

    @Test fun scannedSupplementSetsKindAndSavesWithoutStrength() {
        val model = AddMedicationViewModel(repository, catalog(vitamin, atorvasterol))
        showAdd(model)
        lookup(model, "5902232610949", Step.Found)

        val state = model.state.value
        assertEquals(MedicationKind.Supplement, state.kind)
        assertEquals("VITAMINE B COMPLEX", state.name)
        assertEquals("", state.strength)
        assertEquals("OstroVit", state.manufacturer)
        compose.onNodeWithText("Znaleziono dane suplementu").assertIsDisplayed()
        compose.onNodeWithText("Suplement znaleziony").assertIsDisplayed()
        // wynik z lokalnego katalogu: bez alertu o Open Food Facts
        compose.onAllNodesWithText("Dane z Open Food Facts (baza społecznościowa)").assertCountEquals(0)

        compose.onNodeWithText("Dodaj do moich leków").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Step.Dosage, model.state.value.step)
        assertNull(model.state.value.detailsErrors)
        // liczba z tekstu „90 tabs, 43g” nie jest zgadywana, zostaje domyślne 30
        assertEquals(30, model.state.value.stock)

        compose.runOnUiThread { model.submitDosage(); model.save() }
        val saved = repository.medications.value.single()
        assertEquals(MedicationKind.Supplement, saved.kind)
        assertEquals("", saved.strength)
        assertEquals("VITAMINE B COMPLEX", saved.name)
    }

    @Test fun scannedDrugKeepsDrugKind() {
        val model = AddMedicationViewModel(repository, catalog(vitamin, atorvasterol))
        showAdd(model)
        lookup(model, "5909990077830", Step.Found)
        assertEquals(MedicationKind.Drug, model.state.value.kind)
        compose.onNodeWithText("Znaleziono dane leku").assertIsDisplayed()
        compose.onNodeWithText("Lek znaleziony").assertIsDisplayed()
        compose.onAllNodesWithText("Dane z Open Food Facts (baza społecznościowa)").assertCountEquals(0)
    }

    @Test fun onlineResultShowsCommunityDataAlertAndIsStillSupplement() {
        val online = CatalogProduct("Nutella", null, null, "Ferrero", "400 g", null, "3017620422003", MedicationKind.Supplement, fromOnline = true)
        val dir = tmp.newFolder()
        buildCatalog(File(dir, "leki.sqlite"), listOf(atorvasterol))
        val model = AddMedicationViewModel(repository, CatalogRepository(dir, "http://localhost:1/catalog") { online })
        showAdd(model)
        lookup(model, "3017620422003", Step.Found)
        compose.onNodeWithText("Znaleziono dane suplementu").assertIsDisplayed()
        compose.onNodeWithText("Dane z Open Food Facts (baza społecznościowa)").assertIsDisplayed()
        compose.onNodeWithText("Sprawdź je z opakowaniem.").assertIsDisplayed()
        assertEquals(MedicationKind.Supplement, model.state.value.kind)
    }

    @Test fun unknownCodeSaysProductNotFound() {
        val model = AddMedicationViewModel(repository, catalog(atorvasterol))
        showAdd(model)
        lookup(model, "2000000000008", Step.NotFound)
        // tytuł paska i nagłówek ekranu
        compose.onAllNodesWithText("Nie znaleziono produktu").assertCountEquals(2)
        compose.onNodeWithText("Dodaj produkt ręcznie").assertIsDisplayed()
    }

    @Test fun methodStepSpeaksNeutrallyAboutTheProduct() {
        val model = AddMedicationViewModel(repository, catalog(atorvasterol))
        showAdd(model)
        compose.onNodeWithText("Zeskanuj kod kreskowy EAN z opakowania, aby wyszukać dane leku lub suplementu.").assertIsDisplayed()
        compose.onNodeWithText("Dodaj lek").assertIsDisplayed()
    }

    @Test fun manualFormOffersKindChoiceAndMakesStrengthOptionalForSupplements() {
        val model = AddMedicationViewModel(repository, catalog(atorvasterol))
        showAdd(model)
        compose.onNodeWithText("Dodaj ręcznie").performScrollTo().performClick()
        compose.waitForIdle()

        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNodeWithText("Lek").assert(radio).assertIsSelected()
        compose.onNodeWithText("Suplement").assert(radio).assertIsNotSelected()
        compose.onNodeWithText("Moc *").assertIsDisplayed()
        compose.onNodeWithText("Nazwa leku *").assertIsDisplayed()

        compose.onNodeWithText("Suplement").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Suplement").assertIsSelected()
        compose.onNodeWithText("Lek").assertIsNotSelected()
        compose.onNodeWithText("Moc · opcjonalnie").assertIsDisplayed()
        compose.onNodeWithText("Nazwa suplementu *").assertIsDisplayed()
        compose.onNodeWithText("Dane suplementu").assertIsDisplayed()

        compose.runOnUiThread { model.updateDetails(name = "Witamina C") }
        compose.onNodeWithText("Dalej · dawkowanie").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Step.Dosage, model.state.value.step)
        assertFalse(model.state.value.detailsErrors?.any == true)
    }

    @Test fun drugStillNeedsStrength() {
        val model = AddMedicationViewModel(repository, catalog(atorvasterol))
        showAdd(model)
        compose.onNodeWithText("Dodaj ręcznie").performScrollTo().performClick()
        compose.runOnUiThread { model.updateDetails(name = "Apap") }
        compose.onNodeWithText("Dalej · dawkowanie").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wpisz moc leku.").performScrollTo().assertIsDisplayed()
        assertEquals(Step.Details, model.state.value.step)
        // przełączenie na suplement od razu zdejmuje błąd mocy
        compose.onNodeWithText("Suplement").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(model.state.value.detailsErrors?.strength == null)
    }

    @Test fun stockSetByHandSurvivesGoingBackToDetails() {
        val model = AddMedicationViewModel(repository, catalog())
        model.addManually()
        model.updateDetails(name = "Apap", strength = "500 mg", packageSize = "20 tabl.")
        model.submitDetails()
        // dopóki nikt nie ruszył zapasu, podpowiedź idzie za wielkością opakowania
        assertEquals(20, model.state.value.stock)
        model.back()
        model.updateDetails(packageSize = "12 tabl.")
        model.submitDetails()
        assertEquals(12, model.state.value.stock)
        model.submitDosage()
        repeat(9) { model.changeStock(-1) }
        // Wstecz do danych leku i znowu do przodu nie nadpisuje wpisanego zapasu
        model.back()
        model.back()
        assertEquals(Step.Details, model.state.value.step)
        model.submitDetails()
        model.submitDosage()
        assertEquals(Step.Stock, model.state.value.step)
        assertEquals(3, model.state.value.stock)
    }

    @Test fun editingKeepsAndCanChangeKind() {
        val saved = repository.add(supplement)
        val model = AddMedicationViewModel(repository, catalog(atorvasterol), saved.id)
        assertEquals(MedicationKind.Supplement, model.state.value.kind)
        model.submitDetails()
        assertEquals(MedicationKind.Supplement, repository.medications.value.single().kind)
        assertEquals(Exit.Saved, model.state.value.exit)

        val again = AddMedicationViewModel(repository, catalog(atorvasterol), saved.id)
        again.selectKind(MedicationKind.Drug)
        again.submitDetails()
        // lek wymaga mocy, więc nic się nie zapisało
        assertEquals(MedicationKind.Supplement, repository.medications.value.single().kind)
        again.updateDetails(strength = "500 mg")
        again.submitDetails()
        assertEquals(MedicationKind.Drug, repository.medications.value.single().kind)
    }

    @Test fun kindChoiceFitsAtDoubleFontScale() {
        val model = AddMedicationViewModel(repository, catalog(atorvasterol))
        compose.setContent {
            val state by model.state.collectAsState()
            MediTrackerTheme(fontScale = 2f) { Surface { DetailsStep(state.copy(step = Step.Details, kind = MedicationKind.Supplement), model) } }
        }
        compose.onNodeWithText("Lek").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Suplement").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Moc · opcjonalnie").performScrollTo().assertIsDisplayed()
    }

    @Test fun detailsAreMarkedAsSupplementInText() {
        compose.setContent { MediTrackerTheme { Surface { MedicationDetailsContent(supplement, emptyList(), {}, {}, {}, {}) } } }
        compose.onNodeWithText("Szczegóły suplementu").assertIsDisplayed()
        compose.onNodeWithText("Suplement · żelki").assertIsDisplayed()
        compose.onNodeWithText("Informacje o suplemencie").performScrollTo().assertIsDisplayed()
    }

    @Test fun drugDetailsKeepTheirTitle() {
        compose.setContent {
            MediTrackerTheme { Surface { MedicationDetailsContent(supplement.copy(kind = MedicationKind.Drug, strength = "500 mg"), emptyList(), {}, {}, {}, {}) } }
        }
        compose.onNodeWithText("Szczegóły leku").assertIsDisplayed()
        compose.onNodeWithText("500 mg · żelki").assertIsDisplayed()
    }

    @Test fun todayHasNoDanglingSeparatorsWithoutStrength() {
        val dose = Dose(supplement, date, LocalTime.of(23, 59), DoseStatus.Pending)
        val state = TodayUiState(loading = false, date = date, now = LocalTime.of(7, 0), hasMedications = true, doses = listOf(dose))
        compose.setContent { MediTrackerTheme { Surface { TodayContent(state, {}, {}, {}, {}, remindersEnabled = false) } } }
        // karta dawki: sama jednostka, bez „ · ” na początku
        compose.onNodeWithText("1 żelka").assertIsDisplayed()
        compose.onNodeWithText("23:59 · Witamina C").assertIsDisplayed()
    }
}
