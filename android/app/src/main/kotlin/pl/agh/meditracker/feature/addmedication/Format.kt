package pl.agh.meditracker.feature.addmedication

import java.util.Locale
import pl.agh.meditracker.model.DoseUnit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import pl.agh.meditracker.ui.components.shortDayLabels

private val shortDate = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val longDate = DateTimeFormatter.ofPattern("EEE, d MMMM", Locale.forLanguageTag("pl"))
private val clock = DateTimeFormatter.ofPattern("HH:mm")

fun formatDate(date: LocalDate): String = date.format(shortDate)

// „Czw., 22 października”
fun formatLongDate(date: LocalDate): String = date.format(longDate).replaceFirstChar { it.uppercase() }

fun formatTime(time: LocalTime): String = time.format(clock)

fun formatTimes(times: List<LocalTime>): String {
    val labels = times.map(::formatTime)
    return if (labels.size < 2) labels.joinToString() else labels.dropLast(1).joinToString(", ") + " i " + labels.last()
}

fun formatDays(days: Set<DayOfWeek>): String =
    if (days.size == 7) "codziennie" else days.sorted().joinToString(", ") { shortDayLabels[it.ordinal] }

fun formatDaysLeft(days: Int) = if (days == 1) "Około 1 dnia stosowania" else "Około $days dni stosowania"

val DoseUnit.label
    get() = when (this) {
        DoseUnit.Tablet -> "Tabletki"
        DoseUnit.Capsule -> "Kapsułki"
        DoseUnit.Sachet -> "Saszetki"
        DoseUnit.Drop -> "Krople"
        DoseUnit.Ml -> "Płyn"
        DoseUnit.Gummy -> "Żelki"
        DoseUnit.Scoop -> "Miarki"
        DoseUnit.Dose -> "Dawki"
    }

val DoseUnit.pickerLabel get() = "$label · $one"
