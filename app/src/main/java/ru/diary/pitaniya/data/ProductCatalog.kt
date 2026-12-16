package ru.diary.pitaniya.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.Locale

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["barcode"], unique = true),
        Index(value = ["nameKey"]),
        Index(value = ["brandKey"]),
        Index(value = ["source", "sourceId"], unique = true),
    ],
)
@Serializable
data class ProductEntity(
    val barcode: String? = null,
    val name: String,
    val nameKey: String,
    val brand: String? = null,
    val brandKey: String? = null,
    val category: String? = null,
    val caloriesPer100: Double? = null,
    val proteinPer100: Double? = null,
    val fatPer100: Double? = null,
    val carbsPer100: Double? = null,
    val fiberPer100: Double? = null,
    val sugarPer100: Double? = null,
    val saltPer100: Double? = null,
    val saturatedFatPer100: Double? = null,
    val packageQuantity: Double? = null,
    val packageUnit: String? = null,
    val unit: String = "г",
    val source: String,
    val sourceId: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val isManuallyEdited: Boolean = false,
    val isFavorite: Boolean = false,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Dao
interface ProductDao {
    @Query(
        """
        SELECT * FROM products
        WHERE :query = ''
           OR nameKey LIKE '%' || :query || '%'
           OR COALESCE(brandKey, '') LIKE '%' || :query || '%'
        ORDER BY
            CASE
                WHEN nameKey = :query THEN 0
                WHEN nameKey LIKE :query || '%' THEN 1
                WHEN COALESCE(brandKey, '') LIKE :query || '%' THEN 2
                ELSE 3
            END,
            isFavorite DESC,
            name COLLATE NOCASE
        LIMIT :limit
        """,
    )
    fun observeProducts(query: String, limit: Int): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products ORDER BY name COLLATE NOCASE, id")
    suspend fun getAllProducts(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE barcode = :barcode LIMIT 1")
    suspend fun getByBarcode(barcode: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE source = :source AND sourceId = :sourceId LIMIT 1")
    suspend fun getBySourceId(source: String, sourceId: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(product: ProductEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertManyIfAbsent(products: List<ProductEntity>): List<Long>

    @Update
    suspend fun update(product: ProductEntity)

    @Update
    suspend fun updateMany(products: List<ProductEntity>)

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM products")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM products")
    suspend fun count(): Int
}

sealed interface ProductLookup {
    data class Found(
        val product: ProductEntity,
        val fromLocalDatabase: Boolean,
        val warning: String? = null,
    ) : ProductLookup
    data object NotFound : ProductLookup
}

enum class ImportedProductResult {
    ADDED,
    UPDATED,
    SKIPPED,
}

data class UsdaNutrientImport(
    val fdcId: String,
    val nutrientId: Int,
    val amount: Double,
)

class InvalidBarcodeException :
    IllegalArgumentException("Введите корректный GTIN или код формата Code 39.")

class DuplicateProductException :
    IllegalArgumentException("Продукт с таким штрихкодом уже есть в каталоге.")

class ProductCatalogRepository(
    private val database: DiaryDatabase,
    private val remoteSource: ProductRemoteSource,
    private val c0rSource: ProductRemoteSource? = null,
) {
    private val products = database.productDao()
    private val diary = database.diaryDao()

    fun observeProducts(query: String, limit: Int = MAX_SEARCH_RESULTS): Flow<List<ProductEntity>> =
        products.observeProducts(normalizeSearchText(query), limit.coerceIn(1, MAX_SEARCH_RESULTS))

    suspend fun getProduct(id: Long): ProductEntity? = products.getById(id)

    suspend fun getProductBySourceId(source: String, sourceId: String): ProductEntity? =
        products.getBySourceId(source, sourceId)

    suspend fun searchByBarcode(rawBarcode: String): ProductLookup {
        val barcode = normalizeBarcode(rawBarcode) ?: throw InvalidBarcodeException()
        val existing = products.getByBarcode(barcode)
        val isGtin = normalizeGtin(barcode) != null
        if (
            existing != null &&
            (hasCompleteCoreNutrition(existing) || !isGtin || c0rSource == null)
        ) {
            return ProductLookup.Found(existing, fromLocalDatabase = true)
        }
        if (!isGtin) return ProductLookup.NotFound

        val warnings = mutableListOf<String>()
        var offFailure: IOException? = null
        var c0rFailure: IOException? = null
        var sourceIdConflict = false
        val offCandidate = if (existing?.source == ProductSources.OPEN_FOOD_FACTS) {
            null
        } else {
            try {
                remoteSource.findByBarcode(barcode)?.let {
                    normalizeRemoteCandidate(it, barcode, ProductSources.OPEN_FOOD_FACTS)
                }
            } catch (error: IOException) {
                offFailure = error
                warnings += "Open Food Facts недоступен."
                null
            } catch (error: SecurityException) {
                offFailure = IOException("Сетевой запрос к Open Food Facts запрещён.", error)
                warnings += "Open Food Facts недоступен."
                null
            }
        }

        if (existing != null && offCandidate != null && !sameProduct(existing, offCandidate)) {
            return ProductLookup.Found(
                existing,
                fromLocalDatabase = true,
                warning = "Источники вернули разные товары для этого штрихкода; запись каталога не изменена.",
            )
        }

        var candidate = when {
            existing != null && offCandidate != null ->
                mergeMissingProductFields(existing, offCandidate)
            existing != null -> existing
            else -> offCandidate
        }

        if (
            !hasCompleteCoreNutrition(candidate) &&
            c0rSource != null &&
            existing?.source != ProductSources.C0R
        ) {
            val c0rCandidate = try {
                c0rSource.findByBarcode(barcode)?.let {
                    normalizeRemoteCandidate(it, barcode, ProductSources.C0R)
                }
            } catch (error: IOException) {
                c0rFailure = error
                warnings += c0rFailureMessage(error)
                null
            } catch (error: SecurityException) {
                c0rFailure = IOException("Сетевой запрос к C0R запрещён.", error)
                warnings += "C0R недоступен из-за сетевой ошибки."
                null
            }
            if (c0rCandidate != null) {
                val sourceIdOwner = c0rCandidate.sourceId?.let {
                    products.getBySourceId(ProductSources.C0R, it)
                }
                if (
                    sourceIdOwner != null &&
                    normalizeBarcode(sourceIdOwner.barcode.orEmpty()) != barcode
                ) {
                    sourceIdConflict = true
                    warnings += "Идентификатор C0R уже связан с другим штрихкодом; данные C0R не объединены."
                } else if (candidate != null && !sameProduct(candidate, c0rCandidate)) {
                    warnings += "C0R вернул другой товар для этого штрихкода; его данные не объединены."
                } else {
                    candidate = if (candidate == null) {
                        c0rCandidate
                    } else if (existing == null) {
                        mergeRemoteCandidates(candidate, c0rCandidate)
                    } else {
                        mergeMissingProductFields(candidate, c0rCandidate)
                    }
                }
            }
        }

        if (candidate == null) {
            if (existing != null) {
                return ProductLookup.Found(
                    existing,
                    fromLocalDatabase = true,
                    warning = warnings.takeIf { it.isNotEmpty() }?.joinToString(" "),
                )
            }
            if (offFailure != null && c0rFailure != null) {
                throw IOException("Не удалось получить данные из Open Food Facts и C0R.")
            }
            if (sourceIdConflict) throw ProductSourceConflictException()
            if (offFailure != null) throw offFailure
            if (c0rFailure != null) throw c0rFailure
            return ProductLookup.NotFound
        }

        val resolvedCandidate = candidate
        val warning = warnings.takeIf { it.isNotEmpty() }?.joinToString(" ")
        return database.withTransaction {
            val latest = products.getByBarcode(barcode)
            if (latest != null) {
                if (!sameProduct(latest, resolvedCandidate)) {
                    return@withTransaction ProductLookup.Found(
                        latest,
                        fromLocalDatabase = true,
                        warning = "Запись каталога изменилась во время поиска; источники не объединены.",
                    )
                }
                val merged = mergeMissingProductFields(latest, resolvedCandidate)
                if (merged != latest) products.update(merged)
                ProductLookup.Found(merged, fromLocalDatabase = true, warning = warning)
            } else {
                val existingSourceId = resolvedCandidate.sourceId?.let {
                    products.getBySourceId(resolvedCandidate.source, it)
                }
                if (existingSourceId != null) {
                    if (normalizeBarcode(existingSourceId.barcode.orEmpty()) != barcode) {
                        throw ProductSourceConflictException()
                    }
                    val merged = mergeMissingProductFields(existingSourceId, resolvedCandidate)
                    if (merged != existingSourceId) products.update(merged)
                    ProductLookup.Found(merged, fromLocalDatabase = true, warning = warning)
                } else {
                    val normalized = validateAndNormalize(resolvedCandidate.copy(id = 0, isManuallyEdited = false))
                    val insertedId = products.insertIfAbsent(normalized)
                    val saved = products.getByBarcode(barcode)
                        ?: products.getById(insertedId)
                        ?: error("Не удалось сохранить продукт в локальный каталог.")
                    ProductLookup.Found(saved, fromLocalDatabase = false, warning = warning)
                }
            }
        }
    }

    private fun normalizeRemoteCandidate(
        candidate: ProductEntity,
        expectedBarcode: String,
        source: String,
    ): ProductEntity {
        val returnedBarcode = normalizeBarcode(candidate.barcode.orEmpty())
        if (returnedBarcode != expectedBarcode) {
            throw IOException("$source вернул продукт с другим штрихкодом.")
        }
        if (candidate.name.isBlank()) throw IOException("$source не вернул название продукта.")
        return validateAndNormalize(
            candidate.copy(
                id = 0,
                barcode = expectedBarcode,
                source = source,
                sourceId = candidate.sourceId?.takeIf(String::isNotBlank),
                isManuallyEdited = false,
            ),
        )
    }

    private fun mergeRemoteCandidates(
        primary: ProductEntity,
        additional: ProductEntity,
    ): ProductEntity {
        val merged = mergeMissingProductFields(primary, additional)
        return if (merged == primary) primary else {
            merged.copy(source = additional.source, sourceId = additional.sourceId)
        }
    }

    private fun mergeMissingProductFields(
        existing: ProductEntity,
        candidate: ProductEntity,
    ): ProductEntity {
        val existingHasNutrition = listOf(
            existing.caloriesPer100,
            existing.proteinPer100,
            existing.fatPer100,
            existing.carbsPer100,
            existing.fiberPer100,
            existing.sugarPer100,
            existing.saltPer100,
            existing.saturatedFatPer100,
        ).any { it != null }
        val canMergeNutrition = existing.unit == candidate.unit || !existingHasNutrition
        val samePackage = existing.packageQuantity != null &&
            existing.packageQuantity == candidate.packageQuantity
        val merged = existing.copy(
            name = existing.name.takeIf(String::isNotBlank) ?: candidate.name,
            nameKey = existing.name.takeIf(String::isNotBlank)
                ?.let(::normalizeSearchText)
                ?: normalizeSearchText(candidate.name),
            brand = existing.brand?.takeIf(String::isNotBlank) ?: candidate.brand,
            brandKey = existing.brand?.takeIf(String::isNotBlank)
                ?.let(::normalizeSearchText)
                ?: candidate.brand?.let(::normalizeSearchText),
            category = existing.category?.takeIf(String::isNotBlank) ?: candidate.category,
            caloriesPer100 = existing.caloriesPer100
                ?: candidate.caloriesPer100.takeIf { canMergeNutrition },
            proteinPer100 = existing.proteinPer100
                ?: candidate.proteinPer100.takeIf { canMergeNutrition },
            fatPer100 = existing.fatPer100
                ?: candidate.fatPer100.takeIf { canMergeNutrition },
            carbsPer100 = existing.carbsPer100
                ?: candidate.carbsPer100.takeIf { canMergeNutrition },
            fiberPer100 = existing.fiberPer100
                ?: candidate.fiberPer100.takeIf { canMergeNutrition },
            sugarPer100 = existing.sugarPer100
                ?: candidate.sugarPer100.takeIf { canMergeNutrition },
            saltPer100 = existing.saltPer100
                ?: candidate.saltPer100.takeIf { canMergeNutrition },
            saturatedFatPer100 = existing.saturatedFatPer100
                ?: candidate.saturatedFatPer100.takeIf { canMergeNutrition },
            packageQuantity = if (existing.packageQuantity == null && existing.packageUnit == null) {
                candidate.packageQuantity
            } else {
                existing.packageQuantity
            },
            packageUnit = existing.packageUnit ?: if (existing.packageQuantity == null || samePackage) {
                candidate.packageUnit
            } else {
                null
            },
            unit = if (!existingHasNutrition && candidateHasNutrition(candidate)) candidate.unit else existing.unit,
            isFavorite = existing.isFavorite,
            isManuallyEdited = existing.isManuallyEdited,
        )
        return if (merged == existing) existing else merged.copy(updatedAtMillis = System.currentTimeMillis())
    }

    private fun sameProduct(first: ProductEntity, second: ProductEntity): Boolean {
        if (normalizeBarcode(first.barcode.orEmpty()) != normalizeBarcode(second.barcode.orEmpty())) return false
        if (normalizeSearchText(first.name) != normalizeSearchText(second.name)) return false
        val firstBrand = first.brand?.let(::normalizeSearchText)?.takeIf(String::isNotBlank)
        val secondBrand = second.brand?.let(::normalizeSearchText)?.takeIf(String::isNotBlank)
        return firstBrand == null || secondBrand == null || firstBrand == secondBrand
    }

    private fun hasCompleteCoreNutrition(product: ProductEntity?): Boolean =
        product != null && product.name.isNotBlank() &&
            product.caloriesPer100 != null &&
            product.proteinPer100 != null &&
            product.fatPer100 != null &&
            product.carbsPer100 != null

    private fun candidateHasNutrition(product: ProductEntity): Boolean =
        listOf(
            product.caloriesPer100,
            product.proteinPer100,
            product.fatPer100,
            product.carbsPer100,
            product.fiberPer100,
            product.sugarPer100,
            product.saltPer100,
            product.saturatedFatPer100,
        ).any { it != null }

    private fun c0rFailureMessage(error: IOException): String =
        if (error is C0rApiException) error.message ?: "C0R недоступен."
        else "C0R недоступен из-за сетевой ошибки."

    suspend fun createManualProduct(product: ProductEntity): ProductEntity {
        val normalized = validateAndNormalize(product).copy(
            id = 0,
            source = ProductSources.MANUAL,
            sourceId = null,
            isManuallyEdited = true,
            updatedAtMillis = System.currentTimeMillis(),
        )
        if (normalized.barcode != null && products.getByBarcode(normalized.barcode) != null) {
            throw DuplicateProductException()
        }
        val id = products.insertIfAbsent(normalized)
        if (id <= 0) throw DuplicateProductException()
        return products.getById(id) ?: error("Не удалось сохранить продукт.")
    }

    suspend fun updateManualProduct(product: ProductEntity): ProductEntity {
        val existing = products.getById(product.id) ?: error("Продукт больше не найден.")
        val normalized = validateAndNormalize(product).copy(
            id = existing.id,
            source = existing.source,
            sourceId = existing.sourceId,
            isManuallyEdited = true,
            isFavorite = existing.isFavorite,
            updatedAtMillis = System.currentTimeMillis(),
        )
        val collision = normalized.barcode?.let { products.getByBarcode(it) }
        if (collision != null && collision.id != existing.id) throw DuplicateProductException()
        products.update(normalized)
        return normalized
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) {
        val product = products.getById(id) ?: error("Продукт больше не найден.")
        products.update(product.copy(isFavorite = favorite))
    }

    suspend fun fetchRefreshCandidate(id: Long): ProductEntity {
        val current = products.getById(id) ?: error("Продукт больше не найден.")
        val barcode = current.barcode ?: throw InvalidBarcodeException()
        return remoteSource.findByBarcode(barcode)
            ?.let { validateAndNormalize(it.copy(id = current.id)) }
            ?: throw ProductNotFoundException()
    }

    suspend fun applyRefresh(currentId: Long, candidate: ProductEntity, confirmManualChanges: Boolean): ProductEntity {
        val current = products.getById(currentId) ?: error("Продукт больше не найден.")
        if (current.isManuallyEdited && !confirmManualChanges) {
            throw ManualProductOverwriteException()
        }
        val barcode = normalizeBarcode(candidate.barcode.orEmpty()) ?: throw InvalidBarcodeException()
        require(barcode == current.barcode) { "Штрихкод обновлённой записи не совпадает." }
        val updated = validateAndNormalize(candidate).copy(
            id = current.id,
            barcode = barcode,
            source = ProductSources.OPEN_FOOD_FACTS,
            sourceId = null,
            isFavorite = current.isFavorite,
            isManuallyEdited = false,
            updatedAtMillis = System.currentTimeMillis(),
        )
        products.update(updated)
        return updated
    }

    suspend fun addProductToDiary(
        productId: Long,
        quantity: Double,
        unit: String,
        meal: String,
        explicitEquivalent: Double? = null,
        densityGramsPerMl: Double? = null,
        createdAtMillis: Long = System.currentTimeMillis(),
    ): Long {
        require(quantity.isFinite() && quantity > 0) { "Количество должно быть больше нуля." }
        require(meal in MEAL_TYPES) { "Неизвестный приём пищи." }
        require(unit.isNotBlank()) { "Укажите единицу измерения." }
        require(createdAtMillis >= 0) { "Некорректная дата записи." }
        return database.withTransaction {
            val product = products.getById(productId) ?: error("Продукт больше не найден.")
            val equivalent = NutritionCalculator.equivalentInNutritionUnits(
                quantityUnit = unit,
                nutritionUnit = product.unit,
                explicitEquivalent = explicitEquivalent,
                densityGramsPerMl = densityGramsPerMl,
            ) ?: throw IllegalArgumentException(
                if ((unit == "г" || unit == "кг" || unit == "мл" || unit == "л")) {
                    "Для перевода между массой и объёмом укажите плотность продукта."
                } else {
                    "Укажите массу или объём одной единицы."
                },
            )
            val baseQuantity = NutritionCalculator.baseQuantity(quantity, equivalent)
            val facts = NutritionCalculator.calculate(product.nutritionFactsPer100(), baseQuantity)
            diary.insertMeal(
                MealEntry(
                    name = product.name,
                    detail = listOfNotNull(product.brand, product.category).joinToString(" · ")
                        .ifBlank { "Каталог продуктов" },
                    calories = facts.calories,
                    protein = facts.protein,
                    fat = facts.fat,
                    carbs = facts.carbs,
                    meal = meal,
                    quantity = quantity,
                    unit = unit,
                    createdAtMillis = createdAtMillis,
                    productId = product.id,
                    caloriesPer100 = product.caloriesPer100,
                    proteinPer100 = product.proteinPer100,
                    fatPer100 = product.fatPer100,
                    carbsPer100 = product.carbsPer100,
                    fiber = facts.fiber,
                    sugar = facts.sugar,
                    salt = facts.salt,
                    saturatedFat = facts.saturatedFat,
                    fiberPer100 = product.fiberPer100,
                    sugarPer100 = product.sugarPer100,
                    saltPer100 = product.saltPer100,
                    saturatedFatPer100 = product.saturatedFatPer100,
                    nutritionUnit = product.unit,
                    unitEquivalent = equivalent,
                    densityGramsPerMl = densityGramsPerMl,
                ),
            )
        }
    }

    suspend fun importProduct(candidate: ProductEntity): ImportedProductResult =
        importProducts(listOf(candidate)).single()

    suspend fun importProducts(candidates: List<ProductEntity>): List<ImportedProductResult> =
        database.withTransaction { candidates.map { importProductInTransaction(it) } }

    private suspend fun importProductInTransaction(candidate: ProductEntity): ImportedProductResult {
        val normalized = validateAndNormalize(candidate)
        val existingBySource = normalized.sourceId?.let {
            products.getBySourceId(normalized.source, it)
        }
        val existingByBarcode = normalized.barcode?.let { products.getByBarcode(it) }
        if (existingBySource != null && existingByBarcode != null && existingBySource.id != existingByBarcode.id) {
            return ImportedProductResult.SKIPPED
        }
        if (
            existingBySource == null &&
            existingByBarcode != null &&
            (existingByBarcode.isManuallyEdited ||
                existingByBarcode.source != normalized.source ||
                (normalized.sourceId != null && existingByBarcode.sourceId != normalized.sourceId))
        ) {
            return ImportedProductResult.SKIPPED
        }
        val existing = existingBySource ?: existingByBarcode
        if (existing != null) {
            if (existing.isManuallyEdited) return ImportedProductResult.SKIPPED
            val merged = mergeImportedFields(existing, normalized)
            if (merged == existing) return ImportedProductResult.SKIPPED
            products.update(merged)
            return ImportedProductResult.UPDATED
        }

        val id = products.insertIfAbsent(normalized.copy(id = 0, isManuallyEdited = false))
        return if (id <= 0) ImportedProductResult.SKIPPED else ImportedProductResult.ADDED
    }

    suspend fun updateUsdaNutrient(fdcId: String, nutrientId: Int, amount: Double): Boolean =
        updateUsdaNutrients(listOf(UsdaNutrientImport(fdcId, nutrientId, amount))).single()

    suspend fun updateUsdaNutrients(updates: List<UsdaNutrientImport>): List<Boolean> =
        database.withTransaction {
            updates.map { update ->
                val product = products.getBySourceId(ProductSources.USDA, update.fdcId)
                if (product == null || product.isManuallyEdited) return@map false
                val amount = update.amount
                if (!amount.isFinite() || amount < 0) return@map false
                val updated = when (update.nutrientId) {
                    1008 -> product.copy(caloriesPer100 = amount)
                    1003 -> product.copy(proteinPer100 = amount)
                    1004 -> product.copy(fatPer100 = amount)
                    1005 -> product.copy(carbsPer100 = amount)
                    1079 -> product.copy(fiberPer100 = amount)
                    2000, 1063 -> product.copy(sugarPer100 = amount)
                    1093 -> product.copy(saltPer100 = amount * 0.0025)
                    1258 -> product.copy(saturatedFatPer100 = amount)
                    else -> return@map false
                }
                products.update(updated.copy(updatedAtMillis = System.currentTimeMillis()))
                true
            }
        }

    suspend fun deleteProduct(id: Long) {
        products.delete(id)
    }

    fun changedFields(current: ProductEntity, updated: ProductEntity): List<String> = buildList {
        if (current.name != updated.name) add("название")
        if (current.brand != updated.brand) add("бренд")
        if (current.category != updated.category) add("категория")
        if (current.caloriesPer100 != updated.caloriesPer100) add("калории")
        if (current.proteinPer100 != updated.proteinPer100) add("белки")
        if (current.fatPer100 != updated.fatPer100) add("жиры")
        if (current.carbsPer100 != updated.carbsPer100) add("углеводы")
        if (current.fiberPer100 != updated.fiberPer100) add("клетчатка")
        if (current.sugarPer100 != updated.sugarPer100) add("сахар")
        if (current.saltPer100 != updated.saltPer100) add("соль")
        if (current.saturatedFatPer100 != updated.saturatedFatPer100) add("насыщенные жиры")
        if (current.packageQuantity != updated.packageQuantity || current.packageUnit != updated.packageUnit) {
            add("масса или объём упаковки")
        }
    }

    private fun mergeImportedFields(
        existing: ProductEntity,
        candidate: ProductEntity,
    ): ProductEntity {
        val sameNutritionBasis = existing.unit == candidate.unit
        return existing.copy(
            barcode = candidate.barcode ?: existing.barcode,
            name = candidate.name.takeIf(String::isNotBlank) ?: existing.name,
            nameKey = candidate.name.takeIf(String::isNotBlank)?.let(::normalizeSearchText) ?: existing.nameKey,
            brand = candidate.brand ?: existing.brand,
            brandKey = candidate.brand?.let(::normalizeSearchText) ?: existing.brandKey,
            category = candidate.category ?: existing.category,
            caloriesPer100 = candidate.caloriesPer100 ?: existing.caloriesPer100.takeIf { sameNutritionBasis },
            proteinPer100 = candidate.proteinPer100 ?: existing.proteinPer100.takeIf { sameNutritionBasis },
            fatPer100 = candidate.fatPer100 ?: existing.fatPer100.takeIf { sameNutritionBasis },
            carbsPer100 = candidate.carbsPer100 ?: existing.carbsPer100.takeIf { sameNutritionBasis },
            fiberPer100 = candidate.fiberPer100 ?: existing.fiberPer100.takeIf { sameNutritionBasis },
            sugarPer100 = candidate.sugarPer100 ?: existing.sugarPer100.takeIf { sameNutritionBasis },
            saltPer100 = candidate.saltPer100 ?: existing.saltPer100.takeIf { sameNutritionBasis },
            saturatedFatPer100 = candidate.saturatedFatPer100
                ?: existing.saturatedFatPer100.takeIf { sameNutritionBasis },
            packageQuantity = candidate.packageQuantity ?: existing.packageQuantity,
            packageUnit = candidate.packageUnit ?: existing.packageUnit,
            unit = candidate.unit,
            sourceId = candidate.sourceId ?: existing.sourceId,
            isFavorite = existing.isFavorite,
            updatedAtMillis = candidate.updatedAtMillis,
        )
    }

    private fun validateAndNormalize(product: ProductEntity): ProductEntity {
        require(product.name.isNotBlank()) { "Введите название продукта." }
        require(product.unit in SUPPORTED_UNITS) { "Единица измерения должна быть г или мл." }
        val barcode = product.barcode?.takeIf(String::isNotBlank)?.let {
            normalizeBarcode(it) ?: throw InvalidBarcodeException()
        }
        val nutrition = listOf(
            product.caloriesPer100,
            product.proteinPer100,
            product.fatPer100,
            product.carbsPer100,
            product.fiberPer100,
            product.sugarPer100,
            product.saltPer100,
            product.saturatedFatPer100,
            product.packageQuantity,
        )
        require(nutrition.all { it == null || (it.isFinite() && it >= 0.0) }) {
            "Пищевая ценность и масса должны быть неотрицательными числами."
        }
        require(product.updatedAtMillis >= 0) { "Некорректная дата обновления." }
        return product.copy(
            barcode = barcode,
            name = product.name.trim(),
            nameKey = normalizeSearchText(product.name),
            brand = product.brand?.trim()?.takeIf(String::isNotEmpty),
            brandKey = product.brand?.let(::normalizeSearchText)?.takeIf(String::isNotEmpty),
            category = product.category?.trim()?.takeIf(String::isNotEmpty),
        )
    }

    companion object {
        const val MAX_SEARCH_RESULTS = 50
        val SUPPORTED_UNITS = setOf("г", "мл")
        val MEAL_TYPES = setOf("Завтрак", "Обед", "Ужин", "Перекус")

        fun normalizeBarcode(raw: String): String? {
            val compact = raw.trim().uppercase(Locale.ROOT).filterNot(Char::isWhitespace)
            if (compact.isEmpty() || compact.length > MAX_BARCODE_LENGTH) return null
            if (compact.all { it in '0'..'9' || it in GTIN_SEPARATORS }) {
                val digits = compact.filter { it in '0'..'9' }
                return if (digits.length in SUPPORTED_GTIN_LENGTHS) {
                    normalizeGtin(compact)
                } else {
                    digits.takeIf(String::isNotEmpty)
                }
            }
            if (!compact.any { it in 'A'..'Z' } || compact.any { it !in CODE_39_CHARACTERS }) return null
            return compact
        }

        fun normalizeGtin(raw: String): String? {
            if (raw.any { it !in '0'..'9' && it !in GTIN_SEPARATORS }) return null
            val digits = raw.filter { it in '0'..'9' }
            if (digits.length !in SUPPORTED_GTIN_LENGTHS) return null
            val checksum = digits.dropLast(1).reversed().mapIndexed { index, char ->
                char.digitToInt() * if (index % 2 == 0) 3 else 1
            }.sum()
            val checkDigit = (10 - checksum % 10) % 10
            return digits.takeIf { checkDigit == digits.last().digitToInt() }
        }

        fun normalizeSearchText(value: String): String =
            value.trim().replace(WHITESPACE, " ").lowercase(Locale.ROOT)

        fun calculateMealNutrition(product: ProductEntity, quantity: Double): NutritionFacts {
            require(quantity.isFinite() && quantity > 0) { "Количество должно быть больше нуля." }
            return NutritionCalculator.calculate(
                product.nutritionFactsPer100(),
                NutritionCalculator.baseQuantity(quantity, 1.0),
            )
        }

        private val SUPPORTED_GTIN_LENGTHS = setOf(8, 12, 13, 14)
        private const val MAX_BARCODE_LENGTH = 64
        private val GTIN_SEPARATORS = setOf(' ', '-', '(', ')')
        private val CODE_39_CHARACTERS = (
            ('A'..'Z') + ('0'..'9') + listOf('-', '.', '$', '/', '+', '%')
        ).toSet()
        private val WHITESPACE = Regex("\\s+")

    }
}

class ProductNotFoundException : Exception("В Open Food Facts нет продукта с таким штрихкодом.")

class ProductSourceConflictException :
    IOException("Идентификатор источника уже связан с другим товаром.")

fun ProductEntity.nutritionFactsPer100() = NutritionFacts(
    calories = caloriesPer100,
    protein = proteinPer100,
    fat = fatPer100,
    carbs = carbsPer100,
    fiber = fiberPer100,
    sugar = sugarPer100,
    salt = saltPer100,
    saturatedFat = saturatedFatPer100,
)

class ManualProductOverwriteException :
    IllegalStateException("Для замены ручных данных нужно отдельное подтверждение.")

object ProductSources {
    const val OPEN_FOOD_FACTS = "open_food_facts"
    const val C0R = "c0r_food_api"
    const val USDA = "usda_food_data_central"
    const val MANUAL = "manual"
}
