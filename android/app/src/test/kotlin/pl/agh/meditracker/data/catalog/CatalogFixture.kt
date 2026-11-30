package pl.agh.meditracker.data.catalog

import android.database.sqlite.SQLiteDatabase
import java.io.File

/** Wiersz katalogu: jeden produkt z jednym opakowaniem i jednym kodem (tabele jak w catalog/build.py). */
data class CatalogRow(
    val gtin: String,
    val name: String,
    val zrodlo: String = "rpl",
    val strength: String? = null,
    val form: String? = null,
    val company: String? = null,
    val content: String = "",
    val count: Double? = null,
    val deleted: Boolean = false,
    // id produktu i opakowania; ujemne dla suplementów z OFF
    val id: Long = 1,
)

/** Tworzy plik katalogu z tabelami potrzebnymi do wyszukiwania (produkt, opakowanie, kod). */
fun buildCatalog(file: File, rows: List<CatalogRow>) {
    file.delete()
    val db = SQLiteDatabase.openOrCreateDatabase(file, null)
    db.execSQL("CREATE TABLE produkt (id INTEGER NOT NULL PRIMARY KEY, nazwa TEXT NOT NULL, moc TEXT, postac TEXT, podmiot TEXT, procedura TEXT NOT NULL)")
    db.execSQL("CREATE TABLE opakowanie (id INTEGER NOT NULL PRIMARY KEY, produkt_id INTEGER NOT NULL, zawartosc TEXT NOT NULL, ilosc REAL, skasowane INTEGER NOT NULL)")
    db.execSQL("CREATE TABLE kod (gtin TEXT NOT NULL, opakowanie_id INTEGER NOT NULL, zrodlo TEXT NOT NULL, PRIMARY KEY (gtin, opakowanie_id))")
    rows.forEach { r ->
        db.execSQL(
            "INSERT INTO produkt VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf(r.id, r.name, r.strength, r.form, r.company, if (r.zrodlo == "off") "OFF" else "NAR"),
        )
        db.execSQL("INSERT INTO opakowanie VALUES (?, ?, ?, ?, ?)", arrayOf(r.id, r.id, r.content, r.count, if (r.deleted) 1 else 0))
        db.execSQL("INSERT INTO kod VALUES (?, ?, ?)", arrayOf(r.gtin, r.id, r.zrodlo))
    }
    db.close()
}
