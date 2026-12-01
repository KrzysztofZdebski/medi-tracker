package pl.agh.meditracker.data.user

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import pl.agh.meditracker.data.repository.MedicationRepository
import pl.agh.meditracker.data.repository.StoredState
import pl.agh.meditracker.data.settings.AppTheme
import pl.agh.meditracker.data.settings.SettingsStore
import pl.agh.meditracker.metformin
import pl.agh.meditracker.model.DoseStatus
import pl.agh.meditracker.model.DoseUnit
import pl.agh.meditracker.model.MedicationKind
import pl.agh.meditracker.reminder.TestApp
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestApp::class)
class SnapshotTest {
    private val app = RuntimeEnvironment.getApplication()
    private val db = inMemoryUserDatabase(app)
    private val other = inMemoryUserDatabase(app)
    private val store = RoomMedicationStore(db.dao())
    private val otherStore = RoomMedicationStore(other.dao())
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 11, 6)
    private val clock = Clock.fixed(today.atTime(9, 0).atZone(zone).toInstant(), zone)
    private val morning = LocalTime.of(8, 0)
    private val evening = LocalTime.of(20, 0)
    private val settings = SyncedSettings(AppTheme.Dark, 30)
    private val metformina = metformin(today, listOf(morning, evening), setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)).copy(manufacturer = "Producent")

    @After fun close() { db.close(); other.close() }

    private fun gzip(text: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()
    private fun json(snapshot: Snapshot) = String(GZIPInputStream(SnapshotCodec.encode(snapshot).inputStream()).readBytes())

    // dwa leki (jeden zarchiwizowany), kilka wersji harmonogramu, dziennik i historia
    private fun seed(): MedicationRepository {
        val repo = MedicationRepository(clock, store)
        val med = repo.add(metformina)
        val removed = repo.add(metformina.copy(name = "Apap", ean = "5901234123457"))
        repo.update(med.copy(schedule = med.schedule.copy(doseQty = 2, endDate = today.plusDays(30))))
        repo.setDoseStatus(med.id, today, morning, DoseStatus.Taken)
        repo.setDoseStatus(med.id, today, evening, DoseStatus.Snoozed, LocalTime.of(20, 15))
        repo.setDoseStatus(removed.id, today, morning, DoseStatus.Skipped)
        repo.remove(removed.id)
        runBlocking { repo.awaitWrites() }
        return repo
    }

    @Test fun exportImportRoundTrip() {
        seed()
        val original = store.dump(settings)
        assertEquals(2, original.medications.size)
        assertTrue(original.medications.any { it.archivedAt != null })

        val decoded = SnapshotCodec.decode(SnapshotCodec.encode(original))
        assertEquals(original, decoded)

        otherStore.replaceAll(decoded)
        assertEquals(store.load(), otherStore.load())
        assertEquals(original.medications.toSet(), other.dao().allMedications().toSet())
        assertEquals(original, otherStore.dump(settings))
    }

    @Test fun supplementWithEmptyStrengthRoundTrips() {
        val repo = MedicationRepository(clock, store)
        val supplement = repo.add(metformina.copy(name = "Witamina C", strength = "", form = "żelki", unit = DoseUnit.Gummy, kind = MedicationKind.Supplement))
        repo.setDoseStatus(supplement.id, today, morning, DoseStatus.Taken)
        runBlocking { repo.awaitWrites() }
        val original = store.dump(settings)
        assertEquals(listOf("Supplement"), original.medications.map { it.medication.kind })
        assertEquals(listOf("Supplement"), original.history.map { it.medication.kind })

        val decoded = SnapshotCodec.decode(SnapshotCodec.encode(original))
        assertEquals(original, decoded)
        otherStore.replaceAll(decoded)
        val loaded = otherStore.load()
        assertEquals(MedicationKind.Supplement, loaded.medications.single().kind)
        assertEquals("", loaded.medications.single().strength)
        assertEquals(DoseUnit.Gummy, loaded.medications.single().unit)
        assertEquals(MedicationKind.Supplement, loaded.history.single().medication.kind)
    }

    @Test fun oldBackupWithoutKindLoadsAsDrugs() {
        seed()
        // kopia sprzed suplementów: JSON bez żadnego klucza „kind” ani „med_kind”
        val old = Regex(",\"(med_)?kind\":\"Drug\"").replace(json(store.dump(settings)), "")
        assertTrue(!old.contains("kind"))
        val decoded = SnapshotCodec.decode(gzip(old))
        assertTrue(decoded.medications.all { it.medication.kind == "Drug" })
        assertTrue(decoded.history.all { it.medication.kind == "Drug" })
        assertEquals(store.dump(settings), decoded)
    }

    // kopie zapisane przed usunięciem znacznika czasu mają klucz exportedAt; nowe go nie mają
    @Test fun backupWithAndWithoutExportedAtDecodesTheSame() {
        seed()
        val snapshot = store.dump(settings)
        val current = json(snapshot)
        assertTrue(!current.contains("exportedAt"))
        val older = JSONObject(current).put("exportedAt", "2026-11-11T10:00:00Z").toString()
        assertEquals(snapshot, SnapshotCodec.decode(gzip(older)))
        assertEquals(snapshot, SnapshotCodec.decode(gzip(current)))
    }

    @Test fun decodeRejectsUnknownKind() {
        seed()
        val text = json(store.dump(settings))
        assertRejected { SnapshotCodec.decode(gzip(text.replace("\"kind\":\"Drug\"", "\"kind\":\"Vitamin\""))) }
        // także w leku zarchiwizowanym, którego load() nie czyta
        assertTrue(text.contains("\"name\":\"Apap\""))
        assertRejected { SnapshotCodec.decode(gzip(Regex("(\"name\":\"Apap\".*?\"unit\":\")Tablet").replaceFirst(text, "$1Pill"))) }
    }

    @Test fun decodeRejectsUnknownFormat() {
        val valid = JSONObject(
            """{"format":2,"exportedAt":"2026-11-11T10:00:00Z","medications":[],"schedules":[],"doseLogs":[],"history":[],
            "settings":{"theme":"System","snoozeMinutes":15}}""",
        )
        assertRejected { SnapshotCodec.decode(gzip(valid.toString())) }
        valid.put("format", 1)
        assertEquals(Snapshot(emptyList(), emptyList(), emptyList(), emptyList(), SyncedSettings()), SnapshotCodec.decode(gzip(valid.toString())))
        valid.remove("history")
        assertRejected { SnapshotCodec.decode(gzip(valid.toString())) }
        assertRejected { SnapshotCodec.decode(gzip("{not json")) }
        assertRejected { SnapshotCodec.decode(gzip("""{"medications":[]}""")) }
        assertRejected { SnapshotCodec.decode(ByteArray(64) { (it * 7).toByte() }) }
        assertRejected { SnapshotCodec.decode(ByteArray(0)) }
    }

    @Test fun decodeRejectsUnparsableValues() {
        seed()
        val text = json(store.dump(settings))
        assertRejected { SnapshotCodec.decode(gzip(text.replace("2026-11-06", "not-a-date"))) }
        assertRejected { SnapshotCodec.decode(gzip(text.replace("\"status\":\"Taken\"", "\"status\":\"Eaten\""))) }
        assertRejected { SnapshotCodec.decode(gzip(text.replace("08:00", "8 rano"))) }
    }

    @Test fun replaceAllKeepsOldDataOnFailure() {
        seed()
        val before = store.load()
        val snapshot = store.dump(settings)
        val clash = snapshot.schedules.first()
        val broken = snapshot.copy(
            medications = snapshot.medications.map { it.copy(medication = it.medication.copy(name = "ZMIENIONY")) },
            schedules = snapshot.schedules + clash,
        )
        runCatching { store.replaceAll(broken) }.also { assertTrue(it.isFailure) }
        assertEquals(before, store.load())
        assertEquals(snapshot, store.dump(settings))
    }

    @Test fun wipeEmptiesAllTables() {
        seed()
        store.wipe()
        val dump = store.dump(settings)
        assertTrue(dump.medications.isEmpty() && dump.schedules.isEmpty() && dump.doseLogs.isEmpty() && dump.history.isEmpty())
        assertEquals(StoredState(), store.load())
    }

    @Test fun reloadUpdatesFlows() = runBlocking {
        val repo = seed()
        val target = MedicationRepository(clock, otherStore)
        assertTrue(target.medications.value.isEmpty())
        target.replaceAllFrom(store.dump(settings))
        assertEquals(repo.medications.value, target.medications.value)
        assertEquals(repo.history.value, target.history.value)
        assertEquals(repo.dosesFor(today).first(), target.dosesFor(today).first())
        target.wipeAll()
        assertTrue(target.medications.value.isEmpty() && target.history.value.isEmpty())
        assertTrue(target.dosesFor(today).first().isEmpty())
    }

    @Test fun changesEmitsOnWrite() = runBlocking {
        val repo = MedicationRepository(clock, store)
        val emissions = mutableListOf<Unit>()
        val job = launch(Dispatchers.Unconfined) { repo.changes.collect { emissions += it } }
        repo.add(metformina)
        assertEquals(1, emissions.size)
        repo.wipeAll()
        assertEquals(1, emissions.size)
        job.cancel()
        repo.awaitWrites()
    }

    @Test fun queuedWriteBeforeWipeDoesNotResurrect() = runBlocking {
        val repo = MedicationRepository(clock, store)
        repeat(20) { repo.add(metformina.copy(name = "Lek $it")) }
        repo.wipeAll()
        assertEquals(StoredState(), store.load())
        assertTrue(store.dump(settings).medications.isEmpty())
        assertTrue(repo.medications.value.isEmpty())
        assertTrue(repo.dosesFor(today).first().isEmpty())
    }

    @Test fun queuedWriteBeforeReplaceAllDoesNotLeak() = runBlocking {
        seed()
        val snapshot = store.dump(settings)
        val repo = MedicationRepository(clock, otherStore)
        repeat(20) { repo.add(metformina.copy(name = "Lek $it")) }
        repo.replaceAllFrom(snapshot)
        assertEquals(snapshot, otherStore.dump(settings))
        assertEquals(otherStore.load().medications, repo.medications.value)
        assertEquals(2, snapshot.medications.size)
    }

    @Test fun dosesForNeverThrowsDuringConcurrentReload() = runBlocking {
        seed()
        val full = store.dump(settings)
        val repo = MedicationRepository(clock, otherStore)
        var failure: Throwable? = null
        var last: List<pl.agh.meditracker.model.Dose> = emptyList()
        val collector = launch(Dispatchers.Default) {
            try { repo.dosesFor(today).collect { last = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { failure = e }
        }
        withContext(Dispatchers.Default) {
            repeat(200) { if (it % 2 == 0) repo.replaceAllFrom(full) else repo.wipeAll() }
            repo.replaceAllFrom(full)
        }
        val expected = repo.dosesFor(today).first()
        kotlinx.coroutines.delay(200)
        collector.cancel()
        assertNull(failure)
        assertEquals(expected, last)
        assertTrue(expected.isNotEmpty())
    }

    @Test fun syncedSettingsRoundTripAndReset() {
        val settingsStore = SettingsStore(app)
        settingsStore.remindersEnabled = true
        settingsStore.applySynced(SyncedSettings(AppTheme.Dark, 60))
        assertEquals(AppTheme.Dark, settingsStore.theme)
        assertEquals(60, settingsStore.snoozeMinutes)
        assertTrue(settingsStore.remindersEnabled)
        settingsStore.resetSynced()
        assertEquals(AppTheme.System, settingsStore.theme)
        assertEquals(15, settingsStore.snoozeMinutes)
        assertTrue(settingsStore.remindersEnabled)
    }

    // decode odrzuca kopię wyjątkiem, zanim cokolwiek trafi do bazy
    private fun assertRejected(block: () -> Unit) {
        assertTrue(runCatching(block).exceptionOrNull() is Exception)
    }
}
