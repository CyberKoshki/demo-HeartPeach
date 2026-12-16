package ru.diary.pitaniya.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackReader
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

data class ProductImportReport(
    val scanned: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0,
    val errors: Int = 0,
    val errorSamples: List<String> = emptyList(),
)

data class ProductImportProgress(
    val report: ProductImportReport,
    val isComplete: Boolean,
)

class ProductCatalogImportManager(
    private val repository: ProductCatalogRepository,
) {
    fun import(input: InputStream, displayName: String): Flow<ProductImportProgress> = flow {
        val report = MutableImportReport()
        val name = displayName.lowercase(Locale.ROOT)
        val buffered = BufferedInputStream(input)
        buffered.mark(2)
        val firstByte = buffered.read()
        val secondByte = buffered.read()
        buffered.reset()
        val stream = try {
            if (firstByte == 0x1f && secondByte == 0x8b) GZIPInputStream(buffered) else buffered
        } catch (error: IOException) {
            buffered.close()
            throw error
        }
        try {
            when {
                name.endsWith(".jsonl") || name.endsWith(".ndjson") ||
                    name.endsWith(".jsonl.gz") || name.endsWith(".ndjson.gz") -> {
                    importOpenFoodFactsJsonLines(stream, report) { emit(ProductImportProgress(it, false)) }
                }
                name.endsWith(".csv") || name.endsWith(".csv.gz") -> {
                    importUsdaCsv(name.substringAfterLast('\\').substringAfterLast('/'), stream, report) {
                        emit(ProductImportProgress(it, false))
                    }
                }
                else -> throw IOException(
                    "Поддерживаются Open Food Facts JSONL/JSONL.GZ и отдельные CSV-файлы USDA food.csv, branded_food.csv, food_nutrient.csv.",
                )
            }
        } finally {
            stream.close()
        }
        emit(ProductImportProgress(report.snapshot(), true))
    }.flowOn(Dispatchers.IO)

    private suspend fun importOpenFoodFactsJsonLines(
        input: InputStream,
        report: MutableImportReport,
        onProgress: suspend (ProductImportReport) -> Unit,
    ) {
        val batch = mutableListOf<ProductEntity>()
        suspend fun flushBatch() {
            if (batch.isEmpty()) return
            repository.importProducts(batch).forEach(report::record)
            batch.clear()
        }
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            var lineNumber = 0
            while (true) {
                coroutineContext.ensureActive()
                val line = reader.readLine() ?: break
                lineNumber++
                if (line.isBlank()) {
                    report.skipped++
                    report.scanned++
                    continue
                }
                try {
                    val record = Json.parseToJsonElement(line).jsonObject
                    val product = OpenFoodFactsSource.parseProductRecord(record)
                    if (product == null) {
                        report.skipped++
                    } else {
                        batch += product
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    report.addError("строка $lineNumber: ${error.message ?: "некорректная запись"}")
                }
                report.scanned++
                if (batch.size >= IMPORT_BATCH_SIZE) flushBatch()
                if (report.scanned % PROGRESS_INTERVAL == 0) onProgress(report.snapshot())
            }
        }
        flushBatch()
    }

    private suspend fun importUsdaCsv(
        fileName: String,
        input: InputStream,
        report: MutableImportReport,
        onProgress: suspend (ProductImportReport) -> Unit,
    ) {
        val kind = when (fileName.substringBefore(".").lowercase(Locale.ROOT)) {
            "food" -> UsdaFileKind.FOOD
            "branded_food" -> UsdaFileKind.BRANDED_FOOD
            "food_nutrient" -> UsdaFileKind.FOOD_NUTRIENT
            else -> throw IOException(
                "Неизвестный CSV-файл USDA. Нужен food.csv, branded_food.csv или food_nutrient.csv.",
            )
        }
        val reader = CsvRecordReader(BufferedReader(InputStreamReader(input, Charsets.UTF_8)))
        val header = reader.nextRecord()?.map { it.trim().lowercase(Locale.ROOT) }
            ?: throw IOException("CSV-файл пуст.")
        val required = when (kind) {
            UsdaFileKind.FOOD -> setOf("fdc_id", "description", "data_type")
            UsdaFileKind.BRANDED_FOOD -> setOf("fdc_id")
            UsdaFileKind.FOOD_NUTRIENT -> setOf("fdc_id", "nutrient_id", "amount")
        }
        val columns = header.withIndex().associate { it.value to it.index }
        val missing = required - columns.keys
        if (missing.isNotEmpty()) throw IOException("В CSV отсутствуют столбцы: ${missing.joinToString()}.")

        val productBatch = mutableListOf<ProductEntity>()
        val nutrientBatch = mutableListOf<UsdaNutrientImport>()
        suspend fun flushBatch() {
            if (productBatch.isNotEmpty()) {
                repository.importProducts(productBatch).forEach(report::record)
                productBatch.clear()
            }
            if (nutrientBatch.isNotEmpty()) {
                repository.updateUsdaNutrients(nutrientBatch).forEach { updated ->
                    if (updated) report.updated++ else report.skipped++
                }
                nutrientBatch.clear()
            }
        }
        var rowNumber = 1
        while (true) {
            coroutineContext.ensureActive()
            val row = try {
                reader.nextRecord()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                report.addError("строка ${rowNumber + 1}: ${error.message ?: "ошибка CSV"}")
                break
            } ?: break
            rowNumber++
            report.scanned++
            try {
                val value: (String) -> String = { key -> row.getOrNull(columns[key] ?: -1).orEmpty().trim() }
                when (kind) {
                    UsdaFileKind.FOOD -> {
                        if (!value("data_type").contains("branded", ignoreCase = true)) {
                            report.skipped++
                        } else {
                            val fdcId = value("fdc_id")
                            val description = value("description")
                            if (fdcId.isBlank() || description.isBlank()) {
                                report.skipped++
                            } else {
                                productBatch += ProductEntity(
                                    name = description,
                                    nameKey = ProductCatalogRepository.normalizeSearchText(description),
                                    source = ProductSources.USDA,
                                    sourceId = fdcId,
                                )
                            }
                        }
                    }
                    UsdaFileKind.BRANDED_FOOD -> {
                        val fdcId = value("fdc_id")
                        val brand = value("brand_name").ifBlank { value("brand_owner") }
                        val fallbackName = brand.ifBlank { "USDA FDC $fdcId" }
                        val existing = fdcId.takeIf(String::isNotBlank)?.let {
                            repository.getProductBySourceId(ProductSources.USDA, it)
                        }
                        val productName = existing?.name ?: fallbackName
                        val barcode = value("gtin_upc")
                            .takeIf(String::isNotBlank)
                            ?.let(ProductCatalogRepository::normalizeBarcode)
                        val packageInfo = parsePackage(value("package_weight"))
                        if (fdcId.isBlank()) {
                            report.skipped++
                        } else {
                            productBatch += ProductEntity(
                                barcode = barcode,
                                name = productName,
                                nameKey = ProductCatalogRepository.normalizeSearchText(productName),
                                brand = brand.takeIf(String::isNotBlank),
                                brandKey = brand.takeIf(String::isNotBlank)
                                    ?.let(ProductCatalogRepository::normalizeSearchText),
                                category = value("branded_food_category").takeIf(String::isNotBlank),
                                packageQuantity = packageInfo.first,
                                packageUnit = packageInfo.second,
                                source = ProductSources.USDA,
                                sourceId = fdcId,
                            )
                        }
                    }
                    UsdaFileKind.FOOD_NUTRIENT -> {
                        val fdcId = value("fdc_id")
                        val nutrientId = value("nutrient_id").toIntOrNull()
                        val amount = value("amount").replace(',', '.').toDoubleOrNull()
                        if (fdcId.isBlank() || nutrientId == null || amount == null || !amount.isFinite() || amount < 0) {
                            report.skipped++
                        } else {
                            nutrientBatch += UsdaNutrientImport(fdcId, nutrientId, amount)
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                report.addError("строка $rowNumber: ${error.message ?: "некорректная запись"}")
            }
            if (productBatch.size + nutrientBatch.size >= IMPORT_BATCH_SIZE) flushBatch()
            if (report.scanned % PROGRESS_INTERVAL == 0) {
                flushBatch()
                onProgress(report.snapshot())
            }
        }
        flushBatch()
    }

    private fun parsePackage(value: String): Pair<Double?, String?> {
        val match = PACKAGE_PATTERN.matchEntire(value.trim()) ?: return null to null
        val quantity = match.groupValues[1].replace(',', '.').toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0 }
            ?: return null to null
        val rawUnit = match.groupValues[2].lowercase(Locale.ROOT)
        val unit = when (rawUnit) {
            "g", "gram", "grams", "г" -> "г"
            "kg", "kilogram", "кг" -> "кг"
            "ml", "milliliter", "мл" -> "мл"
            "l", "liter", "л" -> "л"
            else -> return null to null
        }
        return quantity to unit
    }

    private class MutableImportReport {
        var scanned = 0
        var added = 0
        var updated = 0
        var skipped = 0
        var errors = 0
        private val errorSamples = mutableListOf<String>()

        fun record(result: ImportedProductResult) {
            when (result) {
                ImportedProductResult.ADDED -> added++
                ImportedProductResult.UPDATED -> updated++
                ImportedProductResult.SKIPPED -> skipped++
            }
        }

        fun addError(message: String) {
            errors++
            if (errorSamples.size < MAX_ERROR_SAMPLES) errorSamples += message.take(MAX_ERROR_LENGTH)
        }

        fun snapshot() = ProductImportReport(scanned, added, updated, skipped, errors, errorSamples.toList())
    }

    private enum class UsdaFileKind { FOOD, BRANDED_FOOD, FOOD_NUTRIENT }

    private class CsvRecordReader(private val reader: BufferedReader) {
        private val input = PushbackReader(reader, 1)

        fun nextRecord(): List<String>? {
            val fields = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var sawAnything = false
            while (true) {
                val read = input.read()
                if (read < 0) {
                    if (quoted) throw IOException("Незакрытая кавычка в CSV.")
                    if (!sawAnything && fields.isEmpty() && field.isEmpty()) return null
                    fields += field.toString()
                    return fields
                }
                val char = read.toChar()
                sawAnything = true
                if (quoted) {
                    if (char == '"') {
                        val next = input.read()
                        if (next == '"'.code) {
                            field.append('"')
                        } else {
                            quoted = false
                            if (next >= 0) input.unread(next)
                        }
                    } else {
                        field.append(char)
                    }
                } else {
                    when (char) {
                        '"' -> {
                            if (field.isNotEmpty()) throw IOException("Кавычка внутри некавыченного поля CSV.")
                            quoted = true
                        }
                        ',' -> {
                            fields += field.toString()
                            field.setLength(0)
                        }
                        '\n' -> {
                            fields += field.toString()
                            return fields
                        }
                        '\r' -> {
                            val next = input.read()
                            if (next >= 0 && next != '\n'.code) input.unread(next)
                            fields += field.toString()
                            return fields
                        }
                        else -> field.append(char)
                    }
                }
            }
        }
    }

    companion object {
        private const val PROGRESS_INTERVAL = 100
        private const val IMPORT_BATCH_SIZE = 100
        private const val MAX_ERROR_SAMPLES = 5
        private const val MAX_ERROR_LENGTH = 180
        private val PACKAGE_PATTERN = Regex("""^\s*([0-9]+(?:[.,][0-9]+)?)\s*([a-zA-Zа-яА-Я]+)\s*$""")
    }
}
