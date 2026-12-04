package pl.agh.meditracker.data.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import pl.agh.meditracker.BuildConfig
import pl.agh.meditracker.model.CatalogProduct
import pl.agh.meditracker.model.MedicationKind
import java.util.concurrent.TimeUnit

/**
 * Zapytanie na żywo do Open Food Facts o kod, którego nie ma w lokalnym katalogu.
 * Wysyła tylko zeskanowany kod; w nagłówku jest nazwa i wersja aplikacji, bez żadnych danych użytkownika.
 * Każdy brak wyniku (404, status 0, błąd sieci, zły JSON, pusta nazwa) to null.
 */
class OpenFoodFactsClient(
    client: OkHttpClient,
    private val baseUrl: String = "https://world.openfoodfacts.org",
) {
    private val userAgent = "mediTracker/${BuildConfig.VERSION_NAME} (Android)"

    // limit czasu całego wywołania, razem z połączeniem i odczytem
    private val http = client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    suspend fun find(ean: String): CatalogProduct? = withContext(Dispatchers.IO) {
        if (!ean.all(Char::isDigit) || ean.isEmpty()) return@withContext null
        try {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/v2/product/$ean")
                .addEncodedQueryParameter("fields", "product_name_pl,product_name,brands,quantity")
                .build()
            val request = Request.Builder().url(url).header("User-Agent", userAgent).get().build()
            val body = http.newCall(request).execute().use { if (it.code == 200) it.body?.string() else null }
            body?.let { parse(it, ean) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun parse(body: String, ean: String): CatalogProduct? {
        val json = JSONObject(body)
        if (json.optInt("status") != 1) return null
        val product = json.optJSONObject("product") ?: return null
        // główna nazwa bywa pusta, gdy produkt ma nazwę tylko po polsku
        val name = product.text("product_name_pl").ifEmpty { product.text("product_name") }.ifEmpty { return null }
        return CatalogProduct(
            name = name,
            strength = null,
            form = null,
            manufacturer = product.text("brands").substringBefore(',').trim().ifEmpty { null },
            packageSize = product.text("quantity").ifEmpty { null },
            packageCount = null,
            ean = ean,
            kind = MedicationKind.Supplement,
            fromOnline = true,
        )
    }

    // optString zamienia JSON null na napis „null”
    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()
}
