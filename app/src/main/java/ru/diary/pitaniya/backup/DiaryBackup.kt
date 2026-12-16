package ru.diary.pitaniya.backup

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.diary.pitaniya.data.AppSetting
import ru.diary.pitaniya.data.BodyMeasurement
import ru.diary.pitaniya.data.DiaryDatabase
import ru.diary.pitaniya.data.DiaryRepository
import ru.diary.pitaniya.data.MealEntry
import ru.diary.pitaniya.data.NutritionCalculator
import ru.diary.pitaniya.data.ProductCatalogRepository
import ru.diary.pitaniya.data.ProductEntity
import ru.diary.pitaniya.data.RecipeEntity
import ru.diary.pitaniya.data.RecipeIngredientEntity
import ru.diary.pitaniya.data.WaterEntry
import ru.diary.pitaniya.data.WeightEntry
import ru.diary.pitaniya.data.nutritionFactsPer100
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale

@Serializable
data class DiaryBackup(
    val formatVersion: Int,
    val createdAt: String,
    val meals: List<MealEntry>,
    val waterEntries: List<WaterEntry>,
    val settings: List<AppSetting>,
    val products: List<ProductEntity> = emptyList(),
    val recipes: List<RecipeEntity> = emptyList(),
    val recipeIngredients: List<RecipeIngredientEntity> = emptyList(),
    val weightEntries: List<WeightEntry> = emptyList(),
    val bodyMeasurements: List<BodyMeasurement> = emptyList(),
)

open class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

class EmptyBackupException : BackupException("Резервная копия пуста.")

class UnsupportedBackupVersionException(version: Int) :
    BackupException("Версия резервной копии $version не поддерживается.")

class InvalidBackupException(message: String, cause: Throwable? = null) :
    BackupException(message, cause)

object DiaryBackupCodec {
    const val FORMAT_VERSION = 5
    const val MAX_BACKUP_BYTES = 50 * 1024 * 1024

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: DiaryBackup): String {
        validate(backup)
        val content = json.encodeToString(backup)
        if (content.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            throw InvalidBackupException("Резервная копия превышает 50 МБ.")
        }
        return content
    }

    fun decode(content: String): DiaryBackup {
        if (content.isBlank()) throw EmptyBackupException()
        if (content.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            throw InvalidBackupException("Файл резервной копии превышает 20 МБ.")
        }

        val parsed = try {
            json.decodeFromString<DiaryBackup>(content)
        } catch (error: SerializationException) {
            throw InvalidBackupException("Файл резервной копии повреждён или имеет неверный формат.", error)
        }
        val backup = try {
            when (parsed.formatVersion) {
                1 -> parsed.copy(
                    formatVersion = FORMAT_VERSION,
                    products = emptyList(),
                    meals = parsed.meals.map(::upgradeMeal),
                )
                2 -> parsed.copy(
                    formatVersion = FORMAT_VERSION,
                    meals = parsed.meals.map(::upgradeMeal),
                )
                3 -> parsed.copy(formatVersion = FORMAT_VERSION)
                4 -> parsed.copy(formatVersion = FORMAT_VERSION)
                FORMAT_VERSION -> parsed
                else -> throw UnsupportedBackupVersionException(parsed.formatVersion)
            }
        } catch (error: IllegalArgumentException) {
            throw InvalidBackupException("В резервной копии содержатся некорректные данные.", error)
        }
        validate(backup)
        return backup
    }

    fun validate(backup: DiaryBackup) {
        if (backup.formatVersion != FORMAT_VERSION) {
            throw UnsupportedBackupVersionException(backup.formatVersion)
        }
        try {
            Instant.parse(backup.createdAt)
        } catch (error: DateTimeParseException) {
            throw InvalidBackupException("В резервной копии указана некорректная дата.", error)
        }

        if (
            backup.meals.isEmpty() &&
            backup.waterEntries.isEmpty() &&
            backup.products.isEmpty() &&
            backup.recipes.isEmpty() &&
            backup.recipeIngredients.isEmpty() &&
            backup.weightEntries.isEmpty() &&
            backup.bodyMeasurements.isEmpty() &&
            backup.settings.none { it.key != DiaryRepository.DEMO_SEEDED_KEY }
        ) {
            throw EmptyBackupException()
        }
        if (backup.meals.map { it.id }.any { it <= 0 } ||
            backup.meals.map { it.id }.distinct().size != backup.meals.size
        ) {
            throw InvalidBackupException("Идентификаторы продуктов отсутствуют или повторяются.")
        }
        if (backup.waterEntries.map { it.id }.any { it <= 0 } ||
            backup.waterEntries.map { it.id }.distinct().size != backup.waterEntries.size
        ) {
            throw InvalidBackupException("Идентификаторы записей воды отсутствуют или повторяются.")
        }
        if (backup.weightEntries.map { it.id }.any { it <= 0 } ||
            backup.weightEntries.map { it.id }.distinct().size != backup.weightEntries.size ||
            backup.weightEntries.map { it.date }.distinct().size != backup.weightEntries.size
        ) {
            throw InvalidBackupException("Идентификаторы записей веса отсутствуют или повторяются.")
        }
        if (backup.bodyMeasurements.map { it.id }.any { it <= 0 } ||
            backup.bodyMeasurements.map { it.id }.distinct().size != backup.bodyMeasurements.size ||
            backup.bodyMeasurements.map { it.date to it.parameterKey }.distinct().size != backup.bodyMeasurements.size
        ) {
            throw InvalidBackupException("Идентификаторы замеров отсутствуют или повторяются.")
        }
        if (backup.settings.map { it.key }.distinct().size != backup.settings.size) {
            throw InvalidBackupException("В резервной копии повторяются настройки.")
        }
        if (backup.settings.any { it.key.isBlank() || it.value.isBlank() || it.updatedAtMillis < 0 }) {
            throw InvalidBackupException("В резервной копии содержатся некорректные настройки.")
        }
        if (backup.settings.any { setting ->
                setting.key in DAILY_GOAL_KEYS &&
                    setting.value.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } != true
            }
        ) {
            throw InvalidBackupException("В резервной копии указана некорректная дневная цель.")
        }
        if (
            backup.products.map { it.id }.any { it <= 0 } ||
            backup.products.map { it.id }.distinct().size != backup.products.size
        ) {
            throw InvalidBackupException("Идентификаторы каталога продуктов отсутствуют или повторяются.")
        }
        if (
            backup.recipes.map { it.id }.any { it <= 0 } ||
            backup.recipes.map { it.id }.distinct().size != backup.recipes.size
        ) {
            throw InvalidBackupException("Идентификаторы рецептов отсутствуют или повторяются.")
        }
        if (
            backup.recipeIngredients.map { it.id }.any { it <= 0 } ||
            backup.recipeIngredients.map { it.id }.distinct().size != backup.recipeIngredients.size
        ) {
            throw InvalidBackupException("Идентификаторы ингредиентов отсутствуют или повторяются.")
        }
        if (backup.products.mapNotNull { it.barcode }.let { codes ->
                codes.distinct().size != codes.size ||
                    codes.any { ProductCatalogRepository.normalizeBarcode(it) != it }
            }
        ) {
            throw InvalidBackupException("В каталоге есть некорректные или повторяющиеся штрихкоды.")
        }
        if (
            backup.products.mapNotNull { product -> product.sourceId?.let { product.source to it } }
                .distinct().size != backup.products.count { it.sourceId != null }
        ) {
            throw InvalidBackupException("В каталоге повторяются идентификаторы источника.")
        }
        if (backup.products.any { product ->
                product.name.isBlank() ||
                    product.nameKey != ProductCatalogRepository.normalizeSearchText(product.name) ||
                    product.unit !in ProductCatalogRepository.SUPPORTED_UNITS ||
                    product.source.isBlank() ||
                    product.updatedAtMillis < 0 ||
                    listOf(
                        product.caloriesPer100,
                        product.proteinPer100,
                        product.fatPer100,
                        product.carbsPer100,
                        product.fiberPer100,
                        product.sugarPer100,
                        product.saltPer100,
                        product.saturatedFatPer100,
                        product.packageQuantity,
                    ).any { value -> value != null && (!value.isFinite() || value < 0) }
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные записи каталога.")
        }
        val productIds = backup.products.mapTo(mutableSetOf()) { it.id }
        if (backup.meals.any { it.productId != null && it.productId !in productIds }) {
            throw InvalidBackupException("Запись дневника ссылается на отсутствующий продукт.")
        }
        val recipeIds = backup.recipes.mapTo(mutableSetOf()) { it.id }
        if (backup.recipes.any { recipe ->
                recipe.name.isBlank() ||
                    !recipe.servings.isFinite() ||
                    recipe.servings <= 0 ||
                    (recipe.cookedWeightGrams != null &&
                        (!recipe.cookedWeightGrams.isFinite() || recipe.cookedWeightGrams <= 0)) ||
                    recipe.createdAtMillis < 0 ||
                    recipe.updatedAtMillis < 0
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные рецепты.")
        }
        if (backup.recipeIngredients.any { ingredient ->
                ingredient.recipeId !in recipeIds ||
                    ingredient.productId !in productIds ||
                    ingredient.productName.isBlank() ||
                    !ingredient.quantity.isFinite() ||
                    ingredient.quantity <= 0 ||
                    ingredient.unit.isBlank() ||
                    ingredient.nutritionUnit !in setOf("г", "мл") ||
                    !ingredient.unitEquivalent.isFinite() ||
                    ingredient.unitEquivalent <= 0 ||
                    (ingredient.densityGramsPerMl != null &&
                        (!ingredient.densityGramsPerMl.isFinite() || ingredient.densityGramsPerMl <= 0)) ||
                    listOf(
                        ingredient.caloriesPer100,
                        ingredient.proteinPer100,
                        ingredient.fatPer100,
                        ingredient.carbsPer100,
                        ingredient.fiberPer100,
                        ingredient.sugarPer100,
                        ingredient.saltPer100,
                        ingredient.saturatedFatPer100,
                    ).any { value -> value != null && (!value.isFinite() || value < 0) }
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные ингредиенты рецептов.")
        }
        val theme = backup.settings.firstOrNull { it.key == DiaryRepository.THEME_KEY }?.value
        if (theme !in DiaryRepository.SUPPORTED_THEMES) {
            throw InvalidBackupException("В резервной копии отсутствует допустимая тема оформления.")
        }
        if (backup.meals.any {
                it.name.isBlank() ||
                    it.meal !in MEAL_TYPES ||
                    listOf(
                        it.calories, it.protein, it.fat, it.carbs, it.fiber, it.sugar, it.salt,
                        it.saturatedFat, it.caloriesPer100, it.proteinPer100, it.fatPer100,
                        it.carbsPer100, it.fiberPer100, it.sugarPer100, it.saltPer100,
                        it.saturatedFatPer100, it.unitEquivalent, it.densityGramsPerMl,
                    )
                        .any { value -> value != null && (!value.isFinite() || value < 0) } ||
                    !it.quantity.isFinite() ||
                    it.quantity <= 0 ||
                    it.unit.isBlank() ||
                    it.nutritionUnit !in setOf(null, "г", "мл", "порция") ||
                    (it.nutritionUnit != null && (it.unitEquivalent == null || it.unitEquivalent <= 0)) ||
                    (it.nutritionUnit == null && (it.unitEquivalent != null || it.densityGramsPerMl != null)) ||
                    (it.unitEquivalent != null && (!it.unitEquivalent.isFinite() || it.unitEquivalent <= 0)) ||
                    (it.densityGramsPerMl != null && (!it.densityGramsPerMl.isFinite() || it.densityGramsPerMl <= 0)) ||
                    it.createdAtMillis < 0
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные записи продуктов.")
        }
        if (backup.waterEntries.any { it.amountMl <= 0 || it.createdAtMillis < 0 }) {
            throw InvalidBackupException("В резервной копии содержатся некорректные записи воды.")
        }
        if (backup.weightEntries.any {
                !isValidLocalDate(it.date) ||
                    !it.weightKg.isFinite() ||
                    it.weightKg <= 0 ||
                    it.createdAtMillis < 0 ||
                    it.updatedAtMillis < 0
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные записи веса.")
        }
        if (backup.bodyMeasurements.any {
                !isValidLocalDate(it.date) ||
                    it.parameterName.isBlank() ||
                    it.parameterName != it.parameterName.trim().replace(Regex("\\s+"), " ") ||
                    it.parameterName.length > 60 ||
                    it.parameterKey != it.parameterName.lowercase(Locale.ROOT) ||
                    !it.valueCm.isFinite() ||
                    it.valueCm <= 0 ||
                    it.createdAtMillis < 0 ||
                    it.updatedAtMillis < 0
            }
        ) {
            throw InvalidBackupException("В резервной копии содержатся некорректные замеры тела.")
        }
    }

    private fun isValidLocalDate(value: String): Boolean = try {
        java.time.LocalDate.parse(value).toString() == value
    } catch (_: DateTimeParseException) {
        false
    }

    private fun upgradeMeal(meal: MealEntry): MealEntry {
        if (
            meal.nutritionUnit != null ||
            meal.unit !in setOf("г", "мл") ||
            listOf(meal.caloriesPer100, meal.proteinPer100, meal.fatPer100, meal.carbsPer100)
                .all { it == null }
        ) {
            return meal
        }
        val facts = NutritionCalculator.calculate(meal.nutritionFactsPer100(), meal.quantity)
        return meal.copy(
            calories = facts.calories,
            protein = facts.protein,
            fat = facts.fat,
            carbs = facts.carbs,
            nutritionUnit = meal.unit,
            unitEquivalent = 1.0,
        )
    }

    private val MEAL_TYPES = setOf("Завтрак", "Обед", "Ужин", "Перекус")
    private val DAILY_GOAL_KEYS = setOf(
        NutritionCalculator.GOAL_CALORIES,
        NutritionCalculator.GOAL_PROTEIN,
        NutritionCalculator.GOAL_FAT,
        NutritionCalculator.GOAL_CARBS,
    )
}

class DiaryBackupManager(private val database: DiaryDatabase) {
    private val dao = database.diaryDao()
    private val products = database.productDao()

    suspend fun createBackup(): String = withContext(Dispatchers.IO) {
        val backup = database.withTransaction {
            DiaryBackup(
                formatVersion = DiaryBackupCodec.FORMAT_VERSION,
                createdAt = Instant.now().toString(),
                meals = dao.getAllMeals(),
                waterEntries = dao.getAllWaterEntries(),
                settings = dao.getAllSettings(),
                products = products.getAllProducts(),
                recipes = database.recipeDao().getAllRecipes(),
                recipeIngredients = database.recipeDao().getAllIngredients(),
                weightEntries = database.bodyMetricsDao().getAllWeights(),
                bodyMeasurements = database.bodyMetricsDao().getAllMeasurements(),
            )
        }
        DiaryBackupCodec.encode(backup)
    }

    fun parseBackup(content: String): DiaryBackup = DiaryBackupCodec.decode(content)

    suspend fun restoreBackup(backup: DiaryBackup) {
        DiaryBackupCodec.validate(backup)
        withContext(Dispatchers.IO) {
            database.withTransaction {
                database.recipeDao().deleteAllRecipes()
                dao.deleteAllMeals()
                dao.deleteAllWaterEntries()
                database.bodyMetricsDao().deleteAllWeights()
                database.bodyMetricsDao().deleteAllMeasurements()
                dao.deleteAllSettings()
                products.deleteAll()
                products.insertManyIfAbsent(backup.products)
                backup.recipes.forEach { database.recipeDao().insertRecipe(it) }
                if (backup.recipeIngredients.isNotEmpty()) {
                    database.recipeDao().insertIngredients(backup.recipeIngredients)
                }
                dao.insertMeals(backup.meals)
                dao.insertAllWaterEntries(backup.waterEntries)
                database.bodyMetricsDao().insertWeights(backup.weightEntries)
                database.bodyMetricsDao().insertMeasurements(backup.bodyMeasurements)
                val settings = backup.settings
                    .filterNot { it.key == DiaryRepository.DEMO_SEEDED_KEY } +
                    AppSetting(DiaryRepository.DEMO_SEEDED_KEY, "true")
                dao.putSettings(settings)
            }
        }
    }
}
