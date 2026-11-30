package pl.agh.meditracker.data.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.agh.meditracker.model.CatalogProduct
import pl.agh.meditracker.model.MedicationKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private val baseUrl get() = server.url("/catalog").toString().trimEnd('/')

    @Test
    fun usesConfiguredBaseUrl() = runBlocking {
        // schemat inny niż obsługiwany, więc kończy się na version.json
        server.enqueue(MockResponse().setBody("""{"schema":99,"stan_na_dzien":"2026-01-01","sha256":"x","size":1}"""))
        val repo = CatalogRepository(tmp.newFolder(), baseUrl)
        assertEquals(CatalogSync.Unsupported, repo.sync())
        assertEquals("/catalog/version.json", server.takeRequest().path)
    }

    private fun repo(rows: List<CatalogRow>, fallback: (suspend (String) -> CatalogProduct?)? = null): CatalogRepository {
        val dir = tmp.newFolder()
        buildCatalog(File(dir, "leki.sqlite"), rows)
        return CatalogRepository(dir, baseUrl, fallback)
    }

    private val atorvasterol = CatalogRow("05909990077830", "Atorvasterol", "rpl", "10 mg", "Tabletki powlekane", "Zakłady", "30 tabl.", 30.0, id = 7)
    private val vitamin = CatalogRow("05902232610949", "VITAMINE B COMPLEX", "off", company = "OstroVit", content = "90 tabs, 43g", id = -5902232610949)

    @Test
    fun offCodesAreSupplementsAndRplCodesAreDrugs() = runBlocking {
        val repo = repo(listOf(atorvasterol, vitamin))
        val drug = repo.findByEan("5909990077830")!!
        assertEquals(MedicationKind.Drug, drug.kind)
        assertEquals("Atorvasterol", drug.name)
        assertEquals("10 mg", drug.strength)
        assertEquals(30, drug.packageCount)
        assertEquals(false, drug.fromOnline)

        val supplement = repo.findByEan("5902232610949")!!
        assertEquals(MedicationKind.Supplement, supplement.kind)
        assertEquals("VITAMINE B COMPLEX", supplement.name)
        assertNull(supplement.strength)
        assertNull(supplement.form)
        assertEquals("OstroVit", supplement.manufacturer)
        assertEquals("90 tabs, 43g", supplement.packageSize)
        assertNull(supplement.packageCount)
        assertEquals("5902232610949", supplement.ean)
        assertEquals(false, supplement.fromOnline)
    }

    @Test
    fun activePackageWinsOverDeletedOneWithSameGtin() = runBlocking {
        // wykreślone ma niższe id i jest pierwsze w tabeli, więc bez ORDER BY mogłoby wygrać
        val old = atorvasterol.copy(name = "Stary", deleted = true, id = 1)
        val current = atorvasterol.copy(name = "Aktualny", id = 2)
        assertEquals("Aktualny", repo(listOf(old, current)).findByEan("5909990077830")!!.name)
        assertEquals("Aktualny", repo(listOf(current, old)).findByEan("5909990077830")!!.name)
        // sam wykreślony nadal jest znajdowany (stare pudełko)
        assertEquals("Stary", repo(listOf(old)).findByEan("5909990077830")!!.name)
    }

    @Test
    fun fallbackIsAskedOnlyWhenLocalCatalogHasNoResult() = runBlocking {
        val asked = mutableListOf<String>()
        val online = CatalogProduct("Nutella", null, null, "Ferrero", "400 g", null, "3017620422003", MedicationKind.Supplement, fromOnline = true)
        val repo = repo(listOf(atorvasterol, vitamin), fallback = { asked += it; online })
        assertEquals("Atorvasterol", repo.findByEan("5909990077830")!!.name)
        assertEquals("VITAMINE B COMPLEX", repo.findByEan("5902232610949")!!.name)
        assertEquals(emptyList<String>(), asked)

        assertEquals(online, repo.findByEan("3017620422003"))
        assertEquals(listOf("3017620422003"), asked)

        // niepoprawne wejście w ogóle nie trafia do sieci
        assertNull(repo.findByEan("30176204a2003"))
        assertEquals(1, asked.size)
    }

    @Test
    fun fallbackFailureMeansNotFoundButCancellationPasses() = runBlocking {
        assertNull(repo(listOf(atorvasterol), fallback = { throw IllegalStateException("sieć") }).findByEan("3017620422003"))
        assertNull(repo(listOf(atorvasterol)).findByEan("3017620422003"))
        val cancelled = repo(listOf(atorvasterol), fallback = { throw CancellationException("anulowano") })
        try {
            cancelled.findByEan("3017620422003")
            fail("CancellationException powinien przejść dalej")
        } catch (_: CancellationException) {
        }
    }

    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun versionJson(db: ByteArray, stan: String) =
        """{"schema":1,"stan_na_dzien":"$stan","sha256":"${sha256(db)}","size":${db.size}}"""

    @Test
    fun syncDownloadsWhenOnlyTheChecksumChanges() = runBlocking {
        val dir = tmp.newFolder()
        // lokalny katalog bez suplementów i jego version.json zapisany przy pobraniu
        val local = File(dir, "leki.sqlite")
        buildCatalog(local, listOf(atorvasterol))
        File(dir, "version.json").writeText(versionJson(local.readBytes(), "2026-11-20"))
        val fresh = tmp.newFile("nowy.sqlite")
        buildCatalog(fresh, listOf(atorvasterol, vitamin))
        val newBytes = fresh.readBytes()
        val repo = CatalogRepository(dir, baseUrl)

        // ta sama data stanu RPL, inna suma kontrolna
        server.enqueue(MockResponse().setBody(versionJson(newBytes, "2026-11-20")))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(gzip(newBytes))))
        assertEquals(CatalogSync.Updated, repo.sync())
        assertEquals("/catalog/version.json", server.takeRequest().path)
        assertEquals("/catalog/leki.sqlite.gz", server.takeRequest().path)
        assertArrayEquals(newBytes, local.readBytes())
        assertNotNull(repo.findByEan("5902232610949"))
        assertTrue(File(dir, "version.json").readText().contains(sha256(newBytes)))

        // druga synchronizacja: ta sama suma, więc bez pobierania pliku
        server.enqueue(MockResponse().setBody(versionJson(newBytes, "2026-11-20")))
        assertEquals(CatalogSync.UpToDate, repo.sync())
        assertEquals("/catalog/version.json", server.takeRequest().path)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun syncWithSameChecksumIsUpToDateEvenWhenDateDiffers() = runBlocking {
        val dir = tmp.newFolder()
        val file = File(dir, "leki.sqlite")
        buildCatalog(file, listOf(atorvasterol))
        val bytes = file.readBytes()
        File(dir, "version.json").writeText(versionJson(bytes, "2026-11-20"))
        server.enqueue(MockResponse().setBody(versionJson(bytes, "2026-11-25")))
        assertEquals(CatalogSync.UpToDate, CatalogRepository(dir, baseUrl).sync())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun syncDownloadsWhenLocalVersionHasNoChecksum() = runBlocking {
        val dir = tmp.newFolder()
        val file = File(dir, "leki.sqlite")
        buildCatalog(file, listOf(atorvasterol))
        File(dir, "version.json").writeText("""{"schema":1,"stan_na_dzien":"2026-11-20"}""")
        val bytes = file.readBytes()
        server.enqueue(MockResponse().setBody(versionJson(bytes, "2026-11-20")))
        server.enqueue(MockResponse().setBody(okio.Buffer().write(gzip(bytes))))
        assertEquals(CatalogSync.Updated, CatalogRepository(dir, baseUrl).sync())
    }
}
