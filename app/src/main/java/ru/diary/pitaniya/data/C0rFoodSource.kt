package ru.diary.pitaniya.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

class C0rFoodSource(
    proxyBaseUrl: String,
    private val connectionFactory: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    },
) : ProductRemoteSource {
    private val normalizedProxyBaseUrl = normalizeProxyBaseUrl(proxyBaseUrl)

    override suspend fun findByBarcode(barcode: String): ProductEntity? = withContext(Dispatchers.IO) {
        val normalized = ProductCatalogRepository.normalizeGtin(barcode)
            ?: throw InvalidBarcodeException()
        if (normalizedProxyBaseUrl.isEmpty()) return@withContext null
        val connection = try {
            connectionFactory(URL("$normalizedProxyBaseUrl/v1/barcode/$normalized")).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MILLIS
                readTimeout = READ_TIMEOUT_MILLIS
                setRequestProperty("Accept", "application/json")
            }
        } catch (error: SecurityException) {
            throw IOException("Сетевой запрос к C0R запрещён.", error)
        }
        try {
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) throw C0rApiException(statusCode)
            parseProductResponse(normalized, readLimitedResponse(connection.inputStream))
        } catch (error: SecurityException) {
            throw IOException("Сетевой запрос к C0R запрещён.", error)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MILLIS = 8_000
        private const val READ_TIMEOUT_MILLIS = 8_000
        private const val MAX_RESPONSE_BYTES = 1_048_576

        private fun normalizeProxyBaseUrl(raw: String): String {
            val value = raw.trim().trimEnd('/')
            if (value.isEmpty()) return ""
            val uri = try {
                URI(value)
            } catch (error: URISyntaxException) {
                throw IllegalArgumentException("Адрес C0R-прокси некорректен.", error)
            }
            require(
                uri.scheme.equals("https", ignoreCase = true) &&
                    !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null,
            ) {
                "Адрес C0R-прокси должен быть HTTPS-адресом без логина и параметров."
            }
            return uri.toASCIIString().trimEnd('/')
        }

        internal fun parseProductResponse(barcode: String, response: String): ProductEntity? {
            val expectedBarcode = ProductCatalogRepository.normalizeGtin(barcode)
                ?: throw InvalidBarcodeException()
            val root = try {
                JSONObject(response)
            } catch (error: JSONException) {
                throw IOException("C0R вернул некорректный JSON.", error)
            }
            val found = root.opt("found") as? Boolean
                ?: throw IOException("C0R вернул ответ без признака найденного продукта.")
            if (!found) return null

            val product = root.optJSONObject("product")
                ?: throw IOException("C0R не вернул данные найденного продукта.")
            val returnedBarcode = product.string("barcode")
                ?.let(ProductCatalogRepository::normalizeGtin)
            if (returnedBarcode != expectedBarcode) {
                throw IOException("C0R вернул продукт с другим штрихкодом.")
            }
            val name = product.string("name")
                ?: throw IOException("C0R не вернул название продукта.")
            val sourceId = product.string("id")
                ?: throw IOException("C0R не вернул идентификатор продукта.")
            val nutrition = product.optJSONObject("nutrition")

            return ProductEntity(
                barcode = expectedBarcode,
                name = name,
                nameKey = ProductCatalogRepository.normalizeSearchText(name),
                brand = product.string("brands"),
                brandKey = product.string("brands")
                    ?.let(ProductCatalogRepository::normalizeSearchText),
                category = product.string("food_group"),
                caloriesPer100 = nutrition?.number("calories"),
                proteinPer100 = nutrition?.number("proteins"),
                fatPer100 = nutrition?.number("fats"),
                carbsPer100 = nutrition?.number("carbs"),
                fiberPer100 = nutrition?.number("fiber"),
                sugarPer100 = nutrition?.number("sugar"),
                unit = "г",
                source = ProductSources.C0R,
                sourceId = sourceId,
                updatedAtMillis = System.currentTimeMillis(),
            )
        }

        private fun JSONObject.string(key: String): String? =
            (opt(key) as? String)?.trim()?.takeIf(String::isNotEmpty)

        private fun JSONObject.number(key: String): Double? {
            val raw = opt(key)
            if (raw == null || raw === JSONObject.NULL) return null
            val value = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.toDoubleOrNull()
                else -> null
            } ?: throw IOException("C0R вернул некорректное значение нутриента.")
            if (!value.isFinite() || value < 0.0) {
                throw IOException("C0R вернул недопустимое значение нутриента.")
            }
            return value
        }

        private fun readLimitedResponse(input: java.io.InputStream): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var totalBytes = 0
            input.use {
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    totalBytes += count
                    if (totalBytes > MAX_RESPONSE_BYTES) {
                        throw IOException("Ответ C0R превышает допустимый размер.")
                    }
                    output.write(buffer, 0, count)
                }
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}

class C0rApiException(val statusCode: Int) : IOException(
    when (statusCode) {
        401 -> "Серверный источник отклонил авторизацию (HTTP 401)."
        403 -> "Серверный источник запретил запрос (HTTP 403)."
        429 -> "Серверный источник ограничил частоту запросов (HTTP 429)."
        else -> "Серверный источник вернул HTTP $statusCode."
    },
)
