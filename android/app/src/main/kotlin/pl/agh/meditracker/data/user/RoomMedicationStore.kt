package pl.agh.meditracker.data.user

import pl.agh.meditracker.data.repository.StoredState
import pl.agh.meditracker.model.DoseLog
import pl.agh.meditracker.model.DoseStatus
import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.HistoryEntry
import pl.agh.meditracker.model.Medication
import pl.agh.meditracker.model.MedicationKind
import pl.agh.meditracker.model.Schedule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

// Trwały zapis repozytorium w user.db. Metody są blokujące; repozytorium woła je po kolei poza wątkiem UI.
// open tylko dla testu, który udaje śmierć procesu zaraz po [wipe].
open class RoomMedicationStore(private val dao: UserDao) {
    fun load(): StoredState = storedState(dao.medications(), dao.schedules(), dao.doseLogs(), dao.history())

    // surowy zrzut wszystkich danych (z zarchiwizowanymi lekami) do kopii zapasowej
    fun dump(settings: SyncedSettings) = dao.dump(settings)

    // podmienia wszystkie dane w jednej transakcji; przy błędzie zostają stare
    fun replaceAll(s: Snapshot) = dao.replaceAll(s.medications, s.schedules, s.doseLogs, s.history)

    open fun wipe() = dao.wipe()

    // sam lek, bez harmonogramu (ten ma osobne wersje)
    fun saveMedication(medication: Medication) = dao.upsertMedication(MedicationRow(medication.toColumns()))

    // miękkie usunięcie: wiersze zostają z archived_at, bo odwołuje się do nich historia
    fun archiveMedications(ids: List<String>, at: LocalDateTime) = dao.archiveMedications(ids, at.toString())

    // cofnięcie usunięcia: czyści archived_at
    fun unarchiveMedications(ids: List<String>) = dao.unarchiveMedications(ids)

    fun saveSchedule(medicationId: String, version: Int, validFrom: LocalDateTime, schedule: Schedule) =
        dao.insertSchedule(ScheduleRow(medicationId, version, validFrom.takeIf { it != LocalDateTime.MIN }?.toString(), schedule.toColumns()))

    // jedna transakcja: zapas leku, wpis w dzienniku dawek (null = oczekująca) i wpis historii (null = brak)
    fun saveDose(medication: Medication, date: LocalDate, time: LocalTime, log: DoseLog?, entry: HistoryEntry?) = dao.saveDose(
        MedicationRow(medication.toColumns()),
        log?.let { DoseLogRow(it.medicationId, it.date.toString(), it.time.toString(), it.status.name, it.snoozedUntil?.toString()) },
        Triple(medication.id, date.toString(), time.toString()),
        entry?.let {
            HistoryRow(
                medication = it.medication.toColumns(),
                schedule = it.medication.schedule.toColumns(),
                date = it.date.toString(),
                time = it.time.toString(),
                status = it.status.name,
                recordedAt = it.recordedAt.toString(),
                stockAfter = it.stockAfter,
            )
        },
    )
}

// Wiersze bazy jako stan repozytorium. Rzuca, gdy któraś wartość (data, godzina, enum) nie daje się odczytać;
// SnapshotCodec sprawdza tak kopię zapasową, zanim cokolwiek trafi do bazy.
internal fun storedState(
    medications: List<MedicationRow>,
    schedules: List<ScheduleRow>,
    logs: List<DoseLogRow>,
    history: List<HistoryRow>,
): StoredState {
    val versions = schedules.groupBy({ it.medicationId }) { row ->
        (row.validFrom?.let(LocalDateTime::parse) ?: LocalDateTime.MIN) to row.schedule.toSchedule()
    }
    return StoredState(
        medications = medications.mapNotNull { row ->
            // bez harmonogramu lek nie ma sensu; nie powinno się zdarzyć, bo oba zapisy idą razem
            versions[row.medication.id]?.last()?.second?.let { row.medication.toMedication(it) }
        },
        schedules = versions,
        logs = logs.map {
            DoseLog(it.medicationId, LocalDate.parse(it.date), LocalTime.parse(it.time), DoseStatus.valueOf(it.status), it.snoozedUntil?.let(LocalTime::parse))
        },
        history = history.map {
            HistoryEntry(
                it.medication.toMedication(it.schedule.toSchedule()),
                LocalDate.parse(it.date),
                LocalTime.parse(it.time),
                DoseStatus.valueOf(it.status),
                LocalDateTime.parse(it.recordedAt),
                it.stockAfter,
            )
        },
    )
}

internal fun Schedule.toColumns() = ScheduleColumns(
    doseQty = doseQty,
    days = days.fold(0) { mask, day -> mask or (1 shl (day.value - 1)) },
    times = times.joinToString(","),
    startDate = startDate.toString(),
    endDate = endDate?.toString(),
)

internal fun ScheduleColumns.toSchedule() = Schedule(
    doseQty = doseQty,
    days = DayOfWeek.entries.filter { days and (1 shl (it.value - 1)) != 0 }.toSet(),
    times = times.split(",").filter { it.isNotEmpty() }.map(LocalTime::parse),
    startDate = LocalDate.parse(startDate),
    endDate = endDate?.let(LocalDate::parse),
)

internal fun Medication.toColumns() =
    MedicationColumns(id, name, strength, form, unit.name, manufacturer, ean, packageSize, stock, refillThreshold, kind.name)

internal fun MedicationColumns.toMedication(schedule: Schedule) = Medication(
    id = id,
    name = name,
    strength = strength,
    form = form,
    unit = DoseUnit.valueOf(unit),
    manufacturer = manufacturer,
    ean = ean,
    packageSize = packageSize,
    schedule = schedule,
    stock = stock,
    refillThreshold = refillThreshold,
    kind = MedicationKind.valueOf(kind),
)
