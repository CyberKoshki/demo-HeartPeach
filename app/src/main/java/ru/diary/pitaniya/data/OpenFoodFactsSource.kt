package ru.diary.pitaniya.data

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import ru.diary.pitaniya.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

fun interface ProductRemoteSource {
    suspend fun findByBarcode(barcode: String): ProductEntity?
}

class OpenFoodFactsSource(
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : ProductRemoteSource {
    private val requestMutex = Mutex()
    private var lastRequestStartedAt = 0L

    override suspend fun findByBarcode(barcode: String): ProductEntity? = withContext(Dispatchers.IO) {
        val normalized = ProductCatalogRepository.normalizeGtin(barcode)
            ?: throw InvalidBarcodeException()
        requestMutex.withLock {
            val now = SystemClock.elapsedRealtime()
            val waitMillis = if (lastRequestStartedAt == 0L) 0 else
                MIN_REQUEST_INTERVAL_MILLIS - (now - lastRequestStartedAt)
            if (waitMillis > 0) delay(waitMillis)
            lastRequestStartedAt = SystemClock.elapsedRealtime()
        }
        val url = URL(
            "https://world.openfoodfacts.org/api/v3.6/product/$normalized.json" +
                "?fields=code,product_name,brands,categories_tags,nutriments,quantity,product_quantity,product_quantity_unit",
        )
        val connection = connectionFactory(url).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MILLIS
            readTimeout = READ_TIMEOUT_MILLIS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val statusCode = connection.responseCode
            if (statusCode == HttpURLConnection.HTTP_NOT_FOUND) return@withContext null
            if (statusCode == 429) {
                throw IOException("Open Food Facts ограничил частоту запросов. Попробуйте позже.")
            }
            if (statusCode !in 200..299) {
                throw IOException("Open Food Facts вернул HTTP $statusCode.")
            }
            val body = connection.inputStream.use(::readLimitedResponse)
            parseProductResponse(normalized, body)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        val USER_AGENT: String = BuildConfig.OPEN_FOOD_FACTS_CONTACT_EMAIL
            .takeIf(String::isNotBlank)
            ?.let { "NutritionDiary/1.0 ($it)" }
            ?: "NutritionDiary/1.0 (Android; contact not configured)"
        const val CONNECT_TIMEOUT_MILLIS = 8_000
        const val READ_TIMEOUT_MILLIS = 8_000
        private const val MIN_REQUEST_INTERVAL_MILLIS = 4_000L
        private const val MAX_RESPONSE_BYTES = 1_048_576
        private val json = Json { ignoreUnknownKeys = true }

        fun parseProductResponse(requestedBarcode: String, response: String): ProductEntity? {
            val expected = ProductCatalogRepository.normalizeGtin(requestedBarcode)
                ?: throw InvalidBarcodeException()
            val parsed = try {
                json.parseToJsonElement(response)
            } catch (error: kotlinx.serialization.SerializationException) {
                throw IOException("Open Food Facts вернул некорректный JSON.", error)
            }
            val root = parsed as? JsonObject
                ?: throw IOException("Open Food Facts вернул ответ неожиданной структуры.")
            val status = root["status"]?.jsonPrimitive?.contentOrNull
            val product = root["product"] as? JsonObject
            if (status in setOf("0", "failure", "not_found") || product == null) return null

            val returnedBarcode = product.string("code") ?: root.string("code")
            val normalizedReturned = returnedBarcode?.let(ProductCatalogRepository::normalizeGtin)
            if (normalizedReturned != expected) {
                throw IOException("Open Food Facts вернул запись с другим штрихкодом.")
            }
            return parseProductRecord(product, expected)
        }

        fun parseProductRecord(record: JsonObject): ProductEntity? =
            parseProductRecord(record, expectedBarcode = null)

        private fun parseProductRecord(record: JsonObject, expectedBarcode: String?): ProductEntity? {
            val barcode = record.string("code")
                ?.let(ProductCatalogRepository::normalizeGtin)
                ?: return null
            if (expectedBarcode != null && barcode != expectedBarcode) {
                throw IOException("Open Food Facts вернул запись с другим штрихкодом.")
            }
            val name = record.string("product_name")?.trim().orEmpty()
            if (name.isBlank()) return null

            val nutriments = record["nutriments"] as? JsonObject ?: JsonObject(emptyMap())
            val unitFromPackage = record.string("product_quantity_unit")
                ?: record.string("quantity")?.substringAfterLast(' ')?.takeIf { it in setOf("g", "ml") }
            val hasMlNutrients = nutriments.keys.any { it.endsWith("_100ml") }
            val nutrientUnit = if (hasMlNutrients || (unitFromPackage == "ml" && nutriments.keys.none { it.endsWith("_100g") })) {
                "мл"
            } else {
                "г"
            }
            val suffix = if (nutrientUnit == "мл") "100ml" else "100g"
            fun nutrient(name: String): Double? = nutriments.number("${name}_$suffix")
            val calories = nutrient("energy-kcal")
                ?: nutriments.number("energy-kj_$suffix")?.div(4.184)
            val categories = (record["categories_tags"] as? JsonArray)
                ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                ?.joinToString(", ") { it.substringAfter(':').replace('-', ' ') }
                ?.takeIf(String::isNotBlank)
            val packageQuantity = record.number("product_quantity")
            val packageUnit = unitFromPackage?.takeIf { it in setOf("g", "kg", "ml", "l") }

            return ProductEntity(
                barcode = barcode,
                name = name,
                nameKey = ProductCatalogRepository.normalizeSearchText(name),
                brand = record.string("brands")?.substringBefore(',')?.trim()?.takeIf(String::isNotEmpty),
                brandKey = record.string("brands")
                    ?.substringBefore(',')
                    ?.let(ProductCatalogRepository::normalizeSearchText)
                    ?.takeIf(String::isNotEmpty),
                category = categories,
                caloriesPer100 = calories,
                proteinPer100 = nutrient("proteins"),
                fatPer100 = nutrient("fat"),
                carbsPer100 = nutrient("carbohydrates"),
                fiberPer100 = nutrient("fiber"),
                sugarPer100 = nutrient("sugars"),
                saltPer100 = nutrient("salt"),
                saturatedFatPer100 = nutrient("saturated-fat"),
                packageQuantity = packageQuantity,
                packageUnit = packageUnit,
                unit = nutrientUnit,
                source = ProductSources.OPEN_FOOD_FACTS,
                updatedAtMillis = System.currentTimeMillis(),
            )
        }

        private fun JsonObject.string(key: String): String? =
            this[key]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)

        private fun JsonObject.number(key: String): Double? =
            this[key]?.jsonPrimitive?.let { primitive ->
                primitive.doubleOrNull ?: primitive.contentOrNull?.toDoubleOrNull()
            }?.takeIf { it.isFinite() && it >= 0.0 }

        private fun readLimitedResponse(input: java.io.InputStream): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_RESPONSE_BYTES) throw IOException("Ответ Open Food Facts слишком большой.")
                output.write(buffer, 0, count)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}
