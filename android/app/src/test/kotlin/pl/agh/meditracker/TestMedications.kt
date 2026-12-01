package pl.agh.meditracker

import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.Medication
import pl.agh.meditracker.model.Schedule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

// Wspólny lek testowy: Metformina 500 mg, domyślnie codziennie o 8:00 i 20:00, po jednej tabletce.
fun metformin(
    start: LocalDate,
    times: List<LocalTime> = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
    days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    doseQty: Int = 1,
    stock: Int = 30,
    name: String = "Metformina",
    id: String = "",
    endDate: LocalDate? = null,
) = Medication(
    id = id, name = name, strength = "500 mg", form = "tabletki", unit = DoseUnit.Tablet,
    schedule = Schedule(doseQty, days, times, start, endDate), stock = stock, refillThreshold = 5,
)
