package pl.agh.meditracker.data.catalog

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import pl.agh.meditracker.BuildConfig
import pl.agh.meditracker.model.CatalogProduct
import pl.agh.meditracker.model.MedicationKind
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

private const val SCHEMA = 1

// Unsupported: nowszy schemat katalogu wymaga nowszej wersji aplikacji
enum class CatalogSync { Updated, UpToDate, Unsupported, Failed }

class CatalogRepository(
    private val dir: File,
    private val baseUrl: String = "${BuildConfig.SERVER_URL}/catalog",
    // pytanie o kod, którego nie ma w lokalnym katalogu (Open Food Facts); błąd = brak wyniku
    private val fallback: (suspend (String) -> CatalogProduct?)? = null,
) {
    private val db = File(dir, "leki.sqlite")
    private val localVersion = File(dir, "version.json")

    private fun localStan(): String? =
        runCatching { JSONObject(localVersion.readText()).getString("stan_na_dzien") }.getOrNull()

    // suma kontrolna pobranego pliku: katalog z tą samą datą stanu RPL może mieć inną zawartość (np. suplementy)
    private fun localSha(): String? =
        runCatching { JSONObject(localVersion.readText()).getString("sha256") }.getOrNull()

    // data stanu RPL lokalnego katalogu; null, dopóki pierwsza synchronizacja się nie uda
    val asOf: String? get() = localStan()?.takeIf { db.exists() }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 60_000
    }

    // synchronizacja przy starcie i ręczna z ustawień nie mogą pisać naraz do tego samego pliku tymczasowego
    private val syncing = Mutex()

    suspend fun sync(): CatalogSync = syncing.withLock { download() }

    private suspend fun download(): CatalogSync = withContext(Dispatchers.IO) {
        val vc = open("$baseUrl/version.json")
        if (vc.responseCode != 200) return@withContext CatalogSync.Failed
        val versionText = vc.inputStream.use { it.readBytes() }.decodeToString()
        val remote = JSONObject(versionText)
        if (remote.getInt("schema") != SCHEMA) return@withContext CatalogSync.Unsupported
        if (db.exists() && remote.getString("sha256") == localSha()) return@withContext CatalogSync.UpToDate

        val gc = open("$baseUrl/leki.sqlite.gz")
        if (gc.responseCode != 200) return@withContext CatalogSync.Failed
        val tmp = File(dir, "leki.sqlite.tmp")
        val sha = MessageDigest.getInstance("SHA-256")
        DigestInputStream(GZIPInputStream(gc.inputStream), sha).use { input ->
            tmp.outputStream().use { input.copyTo(it) }
        }
        val hash = sha.digest().joinToString("") { "%02x".format(it) }
        if (hash != remote.getString("sha256") || tmp.length() != remote.getLong("size")) {
            tmp.delete()
            return@withContext CatalogSync.Failed
        }
        // renameTo nie nadpisuje istniejącego pliku (Windows), a błąd byłby po cichu zignorowany
        Files.move(tmp.toPath(), db.toPath(), StandardCopyOption.REPLACE_EXISTING)
        localVersion.writeText(versionText)
        CatalogSync.Updated
    }

    suspend fun findByEan(input: String): CatalogProduct? = withContext(Dispatchers.IO) {
        if (!input.matches(Regex("[0-9]{8,14}"))) return@withContext null
        // ponowna próba bez katalogu najpierw go pobiera
        if (!db.exists()) sync()
        check(db.exists()) { "Katalog leków jest niedostępny. Spróbuj ponownie po synchronizacji." }
        SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            d.rawQuery(
                // przy powtórzonym GTIN wygrywa opakowanie niewykreślone z rejestru
                """SELECT p.nazwa, p.moc, p.postac, p.podmiot, o.zawartosc, o.ilosc, k.zrodlo FROM kod k
                   JOIN opakowanie o ON o.id = k.opakowanie_id
                   JOIN produkt p ON p.id = o.produkt_id
                   WHERE k.gtin = ? ORDER BY o.skasowane LIMIT 1""", arrayOf(input.padStart(14, '0'))
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                CatalogProduct(
                    name = c.getString(0),
                    strength = c.getString(1),
                    form = c.getString(2),
                    manufacturer = c.getString(3),
                    packageSize = c.getString(4),
                    packageCount = if (c.isNull(5)) null else c.getDouble(5).toInt(),
                    ean = input,
                    kind = if (c.getString(6) == "off") MedicationKind.Supplement else MedicationKind.Drug,
                )
            }
        } ?: askFallback(input)
    }

    private suspend fun askFallback(ean: String): CatalogProduct? = try {
        fallback?.invoke(ean)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
