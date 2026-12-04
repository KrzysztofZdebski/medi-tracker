package pl.agh.meditracker.data.catalog

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pl.agh.meditracker.BuildConfig
import pl.agh.meditracker.model.MedicationKind

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenFoodFactsClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OpenFoodFactsClient

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        client = OpenFoodFactsClient(OkHttpClient(), server.url("/").toString().trimEnd('/'))
    }

    @After fun tearDown() { server.shutdown() }

    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    @Test
    fun foundProductBecomesSupplementFromOnline() = runBlocking {
        reply("""{"code":"3017620422003","product":{"brands":"Ferrero, Nutella","product_name":" Nutella ","quantity":"400 g"},"status":1,"status_verbose":"product found"}""")
        val product = client.find("3017620422003")!!
        assertEquals("Nutella", product.name)
        assertEquals("Ferrero", product.manufacturer)
        assertEquals("400 g", product.packageSize)
        assertEquals(MedicationKind.Supplement, product.kind)
        assertEquals("3017620422003", product.ean)
        assertEquals(true, product.fromOnline)
        assertNull(product.strength)
        assertNull(product.form)
        assertNull(product.packageCount)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v2/product/3017620422003?fields=product_name_pl,product_name,brands,quantity", request.path)
    }

    @Test
    fun requestCarriesOnlyTheAppUserAgentAndNoUserData() = runBlocking {
        reply("""{"product":{"product_name":"X"},"status":1}""")
        client.find("5902232610949")
        val request = server.takeRequest()
        assertEquals("mediTracker/${BuildConfig.VERSION_NAME} (Android)", request.getHeader("User-Agent"))
        assertTrue(request.getHeader("User-Agent")!!.matches(Regex("mediTracker/\\S+ \\(Android\\)")))
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
    }

    @Test
    fun polishNameWinsAndFillsAnEmptyMainName() = runBlocking {
        reply("""{"product":{"brands":"Dzik","product_name_pl":"Kreatyna Sour Apple","quantity":"369g"},"status":1}""")
        assertEquals("Kreatyna Sour Apple", client.find("5904988311552")!!.name)
        reply("""{"product":{"product_name":"Creatine","product_name_pl":"Kreatyna"},"status":1}""")
        assertEquals("Kreatyna", client.find("5904988311552")!!.name)
    }

    @Test
    fun missingBrandAndQuantityAreNull() = runBlocking {
        reply("""{"product":{"product_name":"Witamina D3","brands":null,"quantity":""},"status":1}""")
        val product = client.find("5902232610949")!!
        assertEquals("Witamina D3", product.name)
        assertNull(product.manufacturer)
        assertNull(product.packageSize)
    }

    @Test
    fun everythingElseIsNoResult() = runBlocking {
        reply("""{"code":"1","status":0,"status_verbose":"no code or invalid code"}""")
        assertNull(client.find("2000000000008"))
        reply("""{"status":0}""", code = 404)
        assertNull(client.find("2000000000008"))
        reply("""{"product":{"product_name":"Ukryte"},"status":1}""", code = 500)
        assertNull(client.find("2000000000008"))
        reply("""{"product":{"product_name":"   "},"status":1}""")
        assertNull(client.find("2000000000008"))
        reply("""{"product":{"brands":"Marka"},"status":1}""")
        assertNull(client.find("2000000000008"))
        reply("""{"product":{"product_name":null},"status":1}""")
        assertNull(client.find("2000000000008"))
        reply("""{"status":1}""")
        assertNull(client.find("2000000000008"))
        reply("to nie jest JSON")
        assertNull(client.find("2000000000008"))
        reply("")
        assertNull(client.find("2000000000008"))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertNull(client.find("2000000000008"))
    }

    @Test
    fun unavailableServerIsNoResult() = runBlocking {
        server.shutdown()
        assertNull(client.find("3017620422003"))
    }

    @Test
    fun nonDigitInputNeverReachesTheNetwork() = runBlocking {
        assertNull(client.find("../../admin"))
        assertNull(client.find(""))
        assertEquals(0, server.requestCount)
    }
}
