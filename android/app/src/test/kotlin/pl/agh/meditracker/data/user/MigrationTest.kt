package pl.agh.meditracker.data.user

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import pl.agh.meditracker.model.DoseStatus
import pl.agh.meditracker.model.MedicationKind
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * Baza utworzona surowym SQL ze schematu 1.json (bez Room), z wierszami sprzed suplementów,
 * otwarta tak jak w aplikacji (UserDatabase.open, automatyczna migracja Room 1→2).
 */
@RunWith(RobolectricTestRunner::class)
// zwykła Application: MediTrackerApp sama otwiera user.db, a tu baza ma powstać ręcznie
@Config(sdk = [35], application = android.app.Application::class)
class MigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val file: File = context.getDatabasePath("user.db")
    private var db: UserDatabase? = null

    @Before fun setUp() {
        useDirectRoomExecutors()
        file.parentFile?.mkdirs()
        file.delete()
    }

    @After fun tearDown() { db?.close(); file.delete() }

    private fun createVersion1() {
        val schema = JSONObject(File("schemas/pl.agh.meditracker.data.user.UserDatabase/1.json").readText()).getJSONObject("database")
        assertEquals(1, schema.getInt("version"))
        val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices")
            for (j in 0 until (indices?.length() ?: 0)) {
                raw.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        raw.execSQL(
            "INSERT INTO medication (id, name, strength, form, unit, manufacturer, ean, package_size, stock, refill_threshold, archived_at) VALUES " +
                "('m1', 'Metformina', '500 mg', 'tabletki', 'Tablet', 'Producent', '5901234123457', '30 tabletek', 25, 5, NULL), " +
                "('m2', 'Apap', '500 mg', 'tabletki', 'Tablet', NULL, NULL, NULL, 10, 2, '2026-11-01T10:00:00')",
        )
        raw.execSQL(
            "INSERT INTO schedule (medication_id, version, valid_from, dose_qty, days, times, start_date, end_date) VALUES " +
                "('m1', 1, NULL, 1, 127, '08:00,20:00', '2026-11-01', NULL), ('m2', 1, NULL, 2, 127, '09:00', '2026-11-01', NULL)",
        )
        raw.execSQL(
            "INSERT INTO dose_log (medication_id, scheduled_date, scheduled_time, status, snoozed_until) VALUES ('m1', '2026-11-06', '08:00', 'Taken', NULL)",
        )
        raw.execSQL(
            "INSERT INTO history_entry (med_id, med_name, med_strength, med_form, med_unit, med_manufacturer, med_ean, med_package_size, med_stock, med_refill_threshold, " +
                "sch_dose_qty, sch_days, sch_times, sch_start_date, sch_end_date, scheduled_date, scheduled_time, status, recorded_at, stock_after) VALUES " +
                "('m1', 'Metformina', '500 mg', 'tabletki', 'Tablet', 'Producent', '5901234123457', '30 tabletek', 26, 5, " +
                "1, 127, '08:00,20:00', '2026-11-01', NULL, '2026-11-06', '08:00', 'Taken', '2026-11-06T08:01:00', 25)",
        )
        raw.version = 1
        raw.close()
    }

    @Test fun rowsSurviveMigrationAsDrugsAndNewSupplementsCanBeSaved() = runBlocking(Dispatchers.IO) {
        createVersion1()
        val opened = UserDatabase.open(context).also { db = it }
        val dao = opened.dao()

        val medications = dao.allMedications()
        assertEquals(listOf("m1", "m2"), medications.map { it.medication.id }.sorted())
        assertTrue(medications.all { it.medication.kind == "Drug" })
        val metformin = medications.single { it.medication.id == "m1" }.medication
        assertEquals("Metformina", metformin.name)
        assertEquals("500 mg", metformin.strength)
        assertEquals(25, metformin.stock)
        assertEquals("2026-11-01T10:00:00", medications.single { it.medication.id == "m2" }.archivedAt)

        val history = dao.history().single()
        assertEquals("Drug", history.medication.kind)
        assertEquals("Metformina", history.medication.name)
        assertEquals(26, history.medication.stock)
        assertEquals(25, history.stockAfter)
        assertEquals("08:00,20:00", history.schedule.times)

        assertEquals(2, dao.schedules().size)
        assertEquals("Taken", dao.doseLogs().single().status)

        // przez RoomMedicationStore stare wiersze wczytują się jako leki
        val loaded = RoomMedicationStore(dao).load()
        assertEquals(MedicationKind.Drug, loaded.medications.single().kind)
        assertEquals(MedicationKind.Drug, loaded.history.single().medication.kind)
        assertEquals(DoseStatus.Taken, loaded.history.single().status)
        assertEquals(LocalDate.of(2026, 11, 6), loaded.history.single().date)
        assertEquals(LocalTime.of(8, 0), loaded.history.single().time)

        // po migracji da się zapisać suplement z pustą mocą
        dao.upsertMedication(MedicationRow(metformin.copy(id = "s1", name = "Witamina C", strength = "", kind = "Supplement")))
        assertEquals("Supplement", dao.allMedications().single { it.medication.id == "s1" }.medication.kind)
        assertEquals("", dao.allMedications().single { it.medication.id == "s1" }.medication.strength)
    }

    @Test fun freshDatabaseAtVersion2NeedsNoMigration() = runBlocking(Dispatchers.IO) {
        val opened = UserDatabase.open(context).also { db = it }
        assertTrue(opened.dao().allMedications().isEmpty())
        opened.close()
        db = UserDatabase.open(context)
        assertTrue(db!!.dao().history().isEmpty())
    }
}
