package pl.agh.meditracker.feature.addmedication

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.MedicationKind
import java.time.DayOfWeek
import java.time.LocalTime

class ValidationTest {
    @Test
    fun validDetailsHaveNoErrors() {
        assertFalse(validateDetails("Metformina", "500 mg", "").any)
        assertFalse(validateDetails("Metformina", "500 mg", "5901234123457").any)
        assertFalse(validateDetails("Metformina", "500 mg", "59012341").any)
    }

    @Test
    fun blankRequiredFieldsAreReported() {
        val errors = validateDetails(" ", "", "")
        assertEquals("Wpisz nazwę leku.", errors.name)
        assertEquals("Wpisz moc leku.", errors.strength)
        assertNull(errors.ean)
    }

    @Test
    fun eanMustHave8Or13Or14Digits() {
        assertEquals("Wpisz poprawny kod EAN (8, 13 lub 14 cyfr).", validateDetails("A", "1", "5901234").ean)
        assertNull(validateDetails("A", "1", "59012341").ean)
        assertNull(validateDetails("A", "1", "5901234123457").ean)
        // GTIN-14 z cyfrą wskaźnika, jaki może zwrócić eanOf
        assertNull(validateDetails("A", "1", "59012341234570").ean)
        assertTrue(validateDetails("A", "1", "590123412345701").any)
        assertTrue(validateDetails("A", "1", "590123412345").any)
    }

    @Test
    fun strengthIsOptionalOnlyForSupplements() {
        assertEquals("Wpisz moc leku.", validateDetails("Apap", "", "").strength)
        assertEquals("Wpisz moc leku.", validateDetails("Apap", " ", "", MedicationKind.Drug).strength)
        assertFalse(validateDetails("Witamina C", "", "", MedicationKind.Supplement).any)
        val errors = validateDetails(" ", "", "123", MedicationKind.Supplement)
        assertEquals("Wpisz nazwę suplementu.", errors.name)
        assertNull(errors.strength)
        assertTrue(errors.ean != null)
    }

    @Test
    fun scheduleNeedsTimeAndDay() {
        val days = DayOfWeek.entries.toSet()
        assertEquals("Dodaj przynajmniej jedną godzinę.", validateSchedule(days, emptyList()))
        assertEquals("Wybierz przynajmniej jeden dzień.", validateSchedule(emptySet(), listOf(LocalTime.NOON)))
        assertNull(validateSchedule(days, listOf(LocalTime.NOON)))
    }

    @Test
    fun eanInputAccepts8To14Digits() {
        assertTrue(isEanInput("12345678"))
        assertTrue(isEanInput("12345678901234"))
        assertFalse(isEanInput("1234567"))
        assertFalse(isEanInput("12345678a"))
    }

    @Test
    fun catalogFormMapsToUnit() {
        assertEquals(DoseUnit.Tablet, unitForForm("tabletki powlekane"))
        assertEquals(DoseUnit.Capsule, unitForForm("kapsułki twarde"))
        assertEquals(DoseUnit.Sachet, unitForForm("Saszetki"))
        assertEquals(DoseUnit.Drop, unitForForm("krople doustne"))
        assertEquals(DoseUnit.Ml, unitForForm("syrop"))
        assertEquals(DoseUnit.Gummy, unitForForm("Żelki"))
        assertEquals(DoseUnit.Scoop, unitForForm("Proszek"))
        assertEquals(DoseUnit.Capsule, unitForForm("Kapsułki"))
        assertEquals(DoseUnit.Ml, unitForForm("Płyn"))
        assertEquals(DoseUnit.Dose, unitForForm(null))
        assertEquals(DoseUnit.Dose, unitForForm("maść"))
    }

    @Test
    fun initialStockUsesPackageCountThenSizeThenDefault() {
        assertEquals(60, initialStock(60, "30 tabletek"))
        assertEquals(28, initialStock(null, "28 tabletek"))
        assertEquals(30, initialStock(null, ""))
    }

    @Test
    fun supplementStockIsNotGuessedFromWeight() {
        assertEquals(30, initialStock(null, "120 g", MedicationKind.Supplement))
        assertEquals(90, initialStock(90, "90 tabs, 43g", MedicationKind.Supplement))
        assertEquals(120, initialStock(null, "120 g"))
    }

    @Test
    fun newUnitsHaveSensibleForms() {
        assertEquals("2 żelki", DoseUnit.Gummy.format(2))
        assertEquals("5 żelek", DoseUnit.Gummy.format(5))
        assertEquals("1 miarka", DoseUnit.Scoop.format(1))
        assertEquals("3 miarki", DoseUnit.Scoop.format(3))
        assertEquals("Żelki · żelka", DoseUnit.Gummy.pickerLabel)
        assertEquals("Miarki · miarka", DoseUnit.Scoop.pickerLabel)
        assertEquals("5 dawek", DoseUnit.Dose.format(5))
        assertEquals("Dawki · dawka", DoseUnit.Dose.pickerLabel)
        // kolejność jest zapisana w liście wyboru: nowe jednostki tylko na końcu
        assertEquals(listOf(DoseUnit.Tablet, DoseUnit.Capsule, DoseUnit.Sachet, DoseUnit.Drop, DoseUnit.Ml), DoseUnit.entries.take(5))
    }
}
