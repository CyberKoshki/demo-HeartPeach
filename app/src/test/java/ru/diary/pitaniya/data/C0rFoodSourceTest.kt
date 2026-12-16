package ru.diary.pitaniya.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
class C0rFoodSourceTest {
    @Test
    fun missingProxyAddressSkipsC0rWithoutMakingARequest() = runBlocking {
        var requestAttempted = false
        val source = C0rFoodSource("") {
            requestAttempted = true
            error("A request must not be made without a proxy URL.")
        }

        assertNull(source.findByBarcode(TEST_BARCODE))
        assertFalse(requestAttempted)
    }

    @Test
    fun sendsBarcodeToProxyWithoutAnApiKeyHeader() = runBlocking {
        val connection = TestConnection(
            URL("https://proxy.example/v1/barcode/$TEST_BARCODE"),
            """
                {
                  "found": true,
                  "product": {
                    "id": "proxy-product-1",
                    "barcode": "$TEST_BARCODE",
                    "name": "Молоко",
                    "nutrition": {"calories": 52, "proteins": 3, "fats": 2.5, "carbs": 4.7}
                  }
                }
            """.trimIndent(),
        )
        var requestedUrl: URL? = null
        val source = C0rFoodSource("https://proxy.example/") {
            requestedUrl = it
            connection
        }

        val product = source.findByBarcode(TEST_BARCODE)

        assertEquals("https://proxy.example/v1/barcode/$TEST_BARCODE", requestedUrl.toString())
        assertEquals("application/json", connection.capturedHeaders["Accept"])
        assertFalse(connection.capturedHeaders.containsKey("X-API-Key"))
        assertEquals("Молоко", product?.name)
        assertEquals(ProductSources.C0R, product?.source)
        assertEquals("proxy-product-1", product?.sourceId)
        assertEquals("GET", connection.requestMethod)
        assertEquals(true, connection.wasDisconnected)
    }

    @Test(expected = IllegalArgumentException::class)
    fun requiresHttpsProxyAddress() {
        C0rFoodSource("http://proxy.example")
    }

    private class TestConnection(
        url: URL,
        private val responseBody: String,
    ) : HttpURLConnection(url) {
        val capturedHeaders = mutableMapOf<String, String>()
        var wasDisconnected = false
            private set

        override fun connect() = Unit

        override fun disconnect() {
            wasDisconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun getInputStream(): InputStream =
            ByteArrayInputStream(responseBody.toByteArray(Charsets.UTF_8))

        override fun getResponseCode(): Int = 200

        override fun setRequestProperty(key: String, value: String) {
            capturedHeaders[key] = value
        }
    }

    private companion object {
        const val TEST_BARCODE = "4607053473544"
    }
}
