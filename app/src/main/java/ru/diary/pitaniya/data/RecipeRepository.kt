package ru.diary.pitaniya.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Entity(
    tableName = "recipes",
    indices = [Index(value = ["name"])],
)
@Serializable
data class RecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val servings: Double = 1.0,
    val cookedWeightGrams: Double? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
)

@Entity(
    tableName = "recipe_ingredients",
    indices = [Index(value = ["recipeId"]), Index(value = ["productId"])],
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
)
@Serializable
data class RecipeIngredientEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recipeId: Long,
    val productId: Long,
    val productName: String,
    val productBrand: String? = null,
    val quantity: Double,
    val unit: String,
    val nutritionUnit: String,
    val unitEquivalent: Double,
    val densityGramsPerMl: Double? = null,
    val caloriesPer100: Double? = null,
    val proteinPer100: Double? = null,
    val fatPer100: Double? = null,
    val carbsPer100: Double? = null,
    val fiberPer100: Double? = null,
    val sugarPer100: Double? = null,
    val saltPer100: Double? = null,
    val saturatedFatPer100: Double? = null,
)

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipes ORDER BY isFavorite DESC, name COLLATE NOCASE, id")
    fun observeRecipes(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes WHERE id = :id LIMIT 1")
    suspend fun getRecipe(id: Long): RecipeEntity?

    @Query("SELECT * FROM recipes ORDER BY id")
    suspend fun getAllRecipes(): List<RecipeEntity>

    @Insert
    suspend fun insertRecipe(recipe: RecipeEntity): Long

    @Update
    suspend fun updateRecipe(recipe: RecipeEntity)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: Long)

    @Query("DELETE FROM recipes")
    suspend fun deleteAllRecipes()

    @Query("SELECT * FROM recipe_ingredients WHERE recipeId = :recipeId ORDER BY id")
    fun observeIngredients(recipeId: Long): Flow<List<RecipeIngredientEntity>>

    @Query("SELECT * FROM recipe_ingredients WHERE recipeId = :recipeId ORDER BY id")
    suspend fun getIngredients(recipeId: Long): List<RecipeIngredientEntity>

    @Query("SELECT * FROM recipe_ingredients ORDER BY recipeId, id")
    suspend fun getAllIngredients(): List<RecipeIngredientEntity>

    @Query("SELECT * FROM recipe_ingredients WHERE id = :id LIMIT 1")
    suspend fun getIngredient(id: Long): RecipeIngredientEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertIngredient(ingredient: RecipeIngredientEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertIngredients(ingredients: List<RecipeIngredientEntity>)

    @Update
    suspend fun updateIngredient(ingredient: RecipeIngredientEntity)

    @Query("DELETE FROM recipe_ingredients WHERE id = :id")
    suspend fun deleteIngredient(id: Long)
}

class RecipeRepository(private val database: DiaryDatabase) {
    private val recipes = database.recipeDao()
    private val products = database.productDao()
    private val diary = database.diaryDao()

    fun observeRecipes(): Flow<List<RecipeEntity>> = recipes.observeRecipes()

    fun observeIngredients(recipeId: Long): Flow<List<RecipeIngredientEntity>> =
        recipes.observeIngredients(recipeId)

    suspend fun getRecipe(id: Long): RecipeEntity? = recipes.getRecipe(id)

    suspend fun createRecipe(): Long {
        val now = System.currentTimeMillis()
        return recipes.insertRecipe(RecipeEntity(name = "Новый рецепт", createdAtMillis = now, updatedAtMillis = now))
    }

    suspend fun updateRecipe(recipe: RecipeEntity) {
        validateRecipe(recipe)
        val existing = recipes.getRecipe(recipe.id) ?: error("Рецепт больше не найден.")
        recipes.updateRecipe(
            recipe.copy(
                name = recipe.name.trim(),
                createdAtMillis = existing.createdAtMillis,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun setFavorite(id: Long, isFavorite: Boolean) {
        val recipe = recipes.getRecipe(id) ?: error("Рецепт больше не найден.")
        recipes.updateRecipe(recipe.copy(isFavorite = isFavorite, updatedAtMillis = System.currentTimeMillis()))
    }

    suspend fun deleteRecipe(id: Long) {
        recipes.deleteRecipe(id)
    }

    suspend fun addIngredient(
        recipeId: Long,
        productId: Long,
        quantity: Double,
        unit: String,
        explicitEquivalent: Double? = null,
        densityGramsPerMl: Double? = null,
    ): Long = database.withTransaction {
        check(recipes.getRecipe(recipeId) != null) { "Рецепт больше не найден." }
        val product = products.getById(productId) ?: error("Продукт больше не найден в каталоге.")
        val ingredient = ingredientFromProduct(
            recipeId = recipeId,
            product = product,
            quantity = quantity,
            unit = unit,
            explicitEquivalent = explicitEquivalent,
            densityGramsPerMl = densityGramsPerMl,
        )
        val id = recipes.insertIngredient(ingredient)
        recipes.getRecipe(recipeId)?.let {
            recipes.updateRecipe(it.copy(updatedAtMillis = System.currentTimeMillis()))
        }
        id
    }

    suspend fun updateIngredient(
        ingredientId: Long,
        quantity: Double,
        unit: String,
        explicitEquivalent: Double? = null,
        densityGramsPerMl: Double? = null,
    ) = database.withTransaction {
        val current = recipes.getIngredient(ingredientId) ?: error("Ингредиент больше не найден.")
        val equivalent = resolveEquivalent(
            unit = unit,
            nutritionUnit = current.nutritionUnit,
            explicitEquivalent = explicitEquivalent,
            densityGramsPerMl = densityGramsPerMl,
        )
        val baseQuantity = NutritionCalculator.baseQuantity(quantity, equivalent)
        NutritionCalculator.calculate(current.nutritionFactsPer100(), baseQuantity)
        recipes.updateIngredient(
            current.copy(
                quantity = quantity,
                unit = unit.trim(),
                unitEquivalent = equivalent,
                densityGramsPerMl = densityGramsPerMl,
            ),
        )
        recipes.getRecipe(current.recipeId)?.let {
            recipes.updateRecipe(it.copy(updatedAtMillis = System.currentTimeMillis()))
        }
    }

    suspend fun deleteIngredient(ingredientId: Long) {
        val ingredient = recipes.getIngredient(ingredientId) ?: return
        database.withTransaction {
            recipes.deleteIngredient(ingredientId)
            recipes.getRecipe(ingredient.recipeId)?.let {
                recipes.updateRecipe(it.copy(updatedAtMillis = System.currentTimeMillis()))
            }
        }
    }

    suspend fun addToDiary(
        recipeId: Long,
        date: LocalDate,
        meal: String,
        portions: Double? = null,
        eatenWeightGrams: Double? = null,
    ): Long = database.withTransaction {
        require(meal in ProductCatalogRepository.MEAL_TYPES) { "Неизвестный приём пищи." }
        require((portions != null) xor (eatenWeightGrams != null)) {
            "Укажите количество порций или съеденный вес."
        }
        val recipe = recipes.getRecipe(recipeId) ?: error("Рецепт больше не найден.")
        val ingredients = recipes.getIngredients(recipeId)
        require(ingredients.isNotEmpty()) { "Добавьте в рецепт хотя бы один ингредиент." }
        val nutrition = RecipeCalculator.calculate(recipe, ingredients)
        val loggedNutrition: DailyNutrition
        val perUnitNutrition: DailyNutrition
        val quantity: Double
        val unit: String
        val nutritionUnit: String
        if (portions != null) {
            require(portions.isFinite() && portions > 0) { "Количество порций должно быть больше нуля." }
            loggedNutrition = RecipeCalculator.forPortions(nutrition, portions)
            perUnitNutrition = RecipeCalculator.scale(nutrition.perServing, 100.0)
            quantity = portions
            unit = NutritionCalculator.PORTION_UNIT
            nutritionUnit = NutritionCalculator.PORTION_UNIT
        } else {
            val eatenWeight = requireNotNull(eatenWeightGrams)
            require(eatenWeight.isFinite() && eatenWeight > 0) { "Съеденный вес должен быть больше нуля." }
            require(nutrition.cookedWeightGrams != null) { "Для расчёта по весу укажите массу готового блюда." }
            loggedNutrition = RecipeCalculator.forCookedWeight(nutrition, eatenWeight)
            perUnitNutrition = RecipeCalculator.perHundredCookedGrams(nutrition)
            quantity = eatenWeight
            unit = "г"
            nutritionUnit = "г"
        }
        val now = date.atTime(LocalTime.now())
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        diary.insertMeal(loggedNutrition.toMealEntry(
            recipe = recipe,
            quantity = quantity,
            unit = unit,
            nutritionUnit = nutritionUnit,
            perUnitNutrition = perUnitNutrition,
            meal = meal,
            createdAtMillis = now,
            ingredientCount = ingredients.size,
        ))
    }

    private fun ingredientFromProduct(
        recipeId: Long,
        product: ProductEntity,
        quantity: Double,
        unit: String,
        explicitEquivalent: Double?,
        densityGramsPerMl: Double?,
    ): RecipeIngredientEntity {
        val equivalent = resolveEquivalent(
            unit = unit,
            nutritionUnit = product.unit,
            explicitEquivalent = explicitEquivalent,
            densityGramsPerMl = densityGramsPerMl,
        )
        val baseQuantity = NutritionCalculator.baseQuantity(quantity, equivalent)
        NutritionCalculator.calculate(product.nutritionFactsPer100(), baseQuantity)
        return RecipeIngredientEntity(
            recipeId = recipeId,
            productId = product.id,
            productName = product.name,
            productBrand = product.brand,
            quantity = quantity,
            unit = unit.trim(),
            nutritionUnit = product.unit,
            unitEquivalent = equivalent,
            densityGramsPerMl = densityGramsPerMl,
            caloriesPer100 = product.caloriesPer100,
            proteinPer100 = product.proteinPer100,
            fatPer100 = product.fatPer100,
            carbsPer100 = product.carbsPer100,
            fiberPer100 = product.fiberPer100,
            sugarPer100 = product.sugarPer100,
            saltPer100 = product.saltPer100,
            saturatedFatPer100 = product.saturatedFatPer100,
        )
    }

    private fun resolveEquivalent(
        unit: String,
        nutritionUnit: String,
        explicitEquivalent: Double?,
        densityGramsPerMl: Double?,
    ): Double {
        require(unit.isNotBlank()) { "Укажите единицу измерения." }
        require(quantityIsValid(explicitEquivalent) && quantityIsValid(densityGramsPerMl)) {
            "Эквивалент и плотность должны быть положительными числами."
        }
        return NutritionCalculator.equivalentInNutritionUnits(
            quantityUnit = unit.trim(),
            nutritionUnit = nutritionUnit,
            explicitEquivalent = explicitEquivalent,
            densityGramsPerMl = densityGramsPerMl,
        ) ?: throw IllegalArgumentException(
            if (unit in setOf("г", "кг", "мл", "л")) {
                "Для перевода между массой и объёмом укажите плотность продукта."
            } else {
                "Укажите массу или объём одной единицы."
            },
        )
    }

    private fun quantityIsValid(value: Double?): Boolean = value == null || (value.isFinite() && value > 0)

    private fun validateRecipe(recipe: RecipeEntity) {
        require(recipe.id > 0) { "Некорректный идентификатор рецепта." }
        require(recipe.name.isNotBlank()) { "Укажите название рецепта." }
        require(recipe.servings.isFinite() && recipe.servings > 0) { "Количество порций должно быть больше нуля." }
        require(recipe.cookedWeightGrams == null ||
            (recipe.cookedWeightGrams.isFinite() && recipe.cookedWeightGrams > 0)
        ) { "Масса готового блюда должна быть больше нуля." }
    }
}

object RecipeCalculator {
    fun calculate(recipe: RecipeEntity, ingredients: List<RecipeIngredientEntity>): RecipeNutrition {
        require(recipe.servings.isFinite() && recipe.servings > 0) {
            "Количество порций должно быть больше нуля."
        }
        require(recipe.cookedWeightGrams == null ||
            (recipe.cookedWeightGrams.isFinite() && recipe.cookedWeightGrams > 0)
        ) { "Масса готового блюда должна быть больше нуля." }
        val facts = ingredients.map { ingredient ->
            NutritionCalculator.calculate(
                ingredient.nutritionFactsPer100(),
                NutritionCalculator.baseQuantity(ingredient.quantity, ingredient.unitEquivalent),
            )
        }
        fun total(value: (NutritionFacts) -> Double?) =
            NutritionCalculator.total(facts.map(value))
        return RecipeNutrition(
            servings = recipe.servings,
            cookedWeightGrams = recipe.cookedWeightGrams,
            total = DailyNutrition(
                calories = total { it.calories },
                protein = total { it.protein },
                fat = total { it.fat },
                carbs = total { it.carbs },
                fiber = total { it.fiber },
                sugar = total { it.sugar },
                salt = total { it.salt },
                saturatedFat = total { it.saturatedFat },
            ),
        )
    }

    fun forPortions(nutrition: RecipeNutrition, portions: Double): DailyNutrition {
        require(portions.isFinite() && portions > 0) { "Количество порций должно быть больше нуля." }
        return scale(nutrition.total, portions / nutrition.servings)
    }

    fun forCookedWeight(nutrition: RecipeNutrition, eatenWeightGrams: Double): DailyNutrition {
        require(eatenWeightGrams.isFinite() && eatenWeightGrams > 0) {
            "Съеденный вес должен быть больше нуля."
        }
        val cookedWeight = nutrition.cookedWeightGrams
            ?: throw IllegalArgumentException("Для расчёта по весу укажите массу готового блюда.")
        return scale(nutrition.total, eatenWeightGrams / cookedWeight)
    }

    fun perHundredCookedGrams(nutrition: RecipeNutrition): DailyNutrition {
        val cookedWeight = nutrition.cookedWeightGrams
            ?: throw IllegalArgumentException("Для расчёта по весу укажите массу готового блюда.")
        return scale(nutrition.total, 100.0 / cookedWeight)
    }

    internal fun scale(nutrition: DailyNutrition, multiplier: Double): DailyNutrition {
        return DailyNutrition(
            calories = NutritionCalculator.scale(nutrition.calories, multiplier),
            protein = NutritionCalculator.scale(nutrition.protein, multiplier),
            fat = NutritionCalculator.scale(nutrition.fat, multiplier),
            carbs = NutritionCalculator.scale(nutrition.carbs, multiplier),
            fiber = NutritionCalculator.scale(nutrition.fiber, multiplier),
            sugar = NutritionCalculator.scale(nutrition.sugar, multiplier),
            salt = NutritionCalculator.scale(nutrition.salt, multiplier),
            saturatedFat = NutritionCalculator.scale(nutrition.saturatedFat, multiplier),
        )
    }
}

internal fun RecipeIngredientEntity.nutritionFactsPer100() = NutritionFacts(
    calories = caloriesPer100,
    protein = proteinPer100,
    fat = fatPer100,
    carbs = carbsPer100,
    fiber = fiberPer100,
    sugar = sugarPer100,
    salt = saltPer100,
    saturatedFat = saturatedFatPer100,
)

private fun DailyNutrition.toMealEntry(
    recipe: RecipeEntity,
    quantity: Double,
    unit: String,
    nutritionUnit: String,
    perUnitNutrition: DailyNutrition,
    meal: String,
    createdAtMillis: Long,
    ingredientCount: Int,
) = MealEntry(
    name = recipe.name,
    detail = recipe.description.ifBlank { "Рецепт · $ingredientCount ингредиентов" },
    calories = calories.knownAmount,
    protein = protein.knownAmount,
    fat = fat.knownAmount,
    carbs = carbs.knownAmount,
    meal = meal,
    quantity = quantity,
    unit = unit,
    createdAtMillis = createdAtMillis,
    fiber = fiber.knownAmount,
    sugar = sugar.knownAmount,
    salt = salt.knownAmount,
    saturatedFat = saturatedFat.knownAmount,
    caloriesPer100 = perUnitNutrition.calories.knownAmount,
    proteinPer100 = perUnitNutrition.protein.knownAmount,
    fatPer100 = perUnitNutrition.fat.knownAmount,
    carbsPer100 = perUnitNutrition.carbs.knownAmount,
    fiberPer100 = perUnitNutrition.fiber.knownAmount,
    sugarPer100 = perUnitNutrition.sugar.knownAmount,
    saltPer100 = perUnitNutrition.salt.knownAmount,
    saturatedFatPer100 = perUnitNutrition.saturatedFat.knownAmount,
    nutritionUnit = nutritionUnit,
    unitEquivalent = 1.0,
    caloriesIncomplete = !calories.isComplete,
    proteinIncomplete = !protein.isComplete,
    fatIncomplete = !fat.isComplete,
    carbsIncomplete = !carbs.isComplete,
    fiberIncomplete = !fiber.isComplete,
    sugarIncomplete = !sugar.isComplete,
    saltIncomplete = !salt.isComplete,
    saturatedFatIncomplete = !saturatedFat.isComplete,
)
