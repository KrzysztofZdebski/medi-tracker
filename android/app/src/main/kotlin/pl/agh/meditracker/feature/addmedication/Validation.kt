package pl.agh.meditracker.feature.addmedication

import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.MedicationKind
import java.time.DayOfWeek
import java.time.LocalTime

data class DetailsErrors(val name: String? = null, val strength: String? = null, val ean: String? = null) {
    val any get() = name != null || strength != null || ean != null
}

// moc jest wymagana tylko dla leku; suplementy z katalogu jej nie mają
fun validateDetails(name: String, strength: String, ean: String, kind: MedicationKind = MedicationKind.Drug) = DetailsErrors(
    name = if (name.isBlank()) "Wpisz nazwę ${if (kind == MedicationKind.Drug) "leku" else "suplementu"}." else null,
    strength = if (kind == MedicationKind.Drug && strength.isBlank()) "Wpisz moc leku." else null,
    ean = if (ean.isNotEmpty() && !ean.matches(Regex("[0-9]{8}|[0-9]{13}|[0-9]{14}"))) "Wpisz poprawny kod EAN (8, 13 lub 14 cyfr)." else null,
)

fun validateSchedule(days: Set<DayOfWeek>, times: List<LocalTime>): String? = when {
    times.isEmpty() -> "Dodaj przynajmniej jedną godzinę."
    days.isEmpty() -> "Wybierz przynajmniej jeden dzień."
    else -> null
}

fun isEanInput(input: String) = input.matches(Regex("[0-9]{8,14}"))

fun unitForForm(form: String?): DoseUnit {
    val text = form?.lowercase().orEmpty()
    return when {
        "tabl" in text -> DoseUnit.Tablet
        "kaps" in text -> DoseUnit.Capsule
        "sasz" in text -> DoseUnit.Sachet
        "krop" in text -> DoseUnit.Drop
        "żel" in text -> DoseUnit.Gummy
        "prosz" in text -> DoseUnit.Scoop
        listOf("płyn", "syrop", "roztw", "zawies", "ml").any { it in text } -> DoseUnit.Ml
        else -> DoseUnit.Tablet
    }
}

// suplement bez liczby sztuk ma tekst typu „120 g”: z niego nie zgadujemy zapasu
fun initialStock(packageCount: Int?, packageSize: String, kind: MedicationKind = MedicationKind.Drug): Int {
    val fromText = if (kind == MedicationKind.Drug) Regex("[0-9]+").find(packageSize)?.value?.toIntOrNull() else null
    return packageCount ?: fromText ?: 30
}
