package ru.diary.pitaniya.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.diary.pitaniya.backup.DiaryBackupCodec
import ru.diary.pitaniya.backup.DiaryBackupManager
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class RecipePersistenceTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()
    private val databaseNames = mutableListOf<String>()
    private val databases = mutableListOf<DiaryDatabase>()

    @After
    fun closeDatabases() {
        databases.forEach { it.close() }
        databaseNames.forEach { context.deleteDatabase(it) }
    }

    @Test
    fun recipeIngredientsCanBeAddedUpdatedRemovedAndPersisted() = runBlocking {
        val name = "recipes-${UUID.randomUUID()}.db"
        val database = openDatabase(name)
        val productId = insertProduct(database, calories = 150.0)
        val repository = RecipeRepository(database)
        val recipeId = repository.createRecipe()
        repository.updateRecipe(
            repository.getRecipe(recipeId)!!.copy(name = "Тесто", servings = 2.0, cookedWeightGrams = 500.0),
        )
        val ingredientId = repository.addIngredient(recipeId, productId, 400.0, "г")

        assertEquals(1, database.productDao().count())
        assertEquals(400.0, database.recipeDao().getIngredients(recipeId).single().quantity, 0.0)
        repository.updateIngredient(ingredientId, 200.0, "г")
        val updated = database.recipeDao().getIngredients(recipeId).single()
        assertEquals(200.0, updated.quantity, 0.0)
        assertEquals(300.0, RecipeCalculator.calculate(
            repository.getRecipe(recipeId)!!,
            listOf(updated),
        ).total.calories.knownAmount!!, 0.000001)

        database.close()
        val reopened = openDatabase(name)
        assertEquals("Тесто", reopened.recipeDao().getRecipe(recipeId)?.name)
        assertEquals(200.0, reopened.recipeDao().getIngredients(recipeId).single().quantity, 0.0)

        RecipeRepository(reopened).deleteIngredient(ingredientId)
        assertTrue(reopened.recipeDao().getIngredients(recipeId).isEmpty())
        assertNotNull(reopened.recipeDao().getRecipe(recipeId))
    }

    @Test
    fun recipeCanBeLoggedAsPortionsOrCookedWeightWithoutChangingOldSnapshot() = runBlocking {
        val name = "diary-recipe-${UUID.randomUUID()}.db"
        val database = openDatabase(name)
        val productId = insertProduct(database, calories = 150.0)
        val repository = RecipeRepository(database)
        val recipeId = repository.createRecipe()
        repository.updateRecipe(
            repository.getRecipe(recipeId)!!.copy(
                name = "Запеканка",
                servings = 2.0,
                cookedWeightGrams = 500.0,
            ),
        )
        repository.addIngredient(recipeId, productId, 400.0, "г")

        val portionEntryId = repository.addToDiary(
            recipeId = recipeId,
            date = LocalDate.of(2026, 12, 16),
            meal = "Завтрак",
            portions = 1.0,
        )
        val portionEntry = database.diaryDao().getMeal(portionEntryId)!!
        assertEquals(300.0, portionEntry.calories!!, 0.000001)
        assertEquals("порция", portionEntry.unit)
        assertEquals(30000.0, portionEntry.caloriesPer100!!, 0.000001)

        val weightEntryId = repository.addToDiary(
            recipeId = recipeId,
            date = LocalDate.of(2026, 12, 16),
            meal = "Обед",
            eatenWeightGrams = 125.0,
        )
        assertEquals(150.0, database.diaryDao().getMeal(weightEntryId)!!.calories!!, 0.000001)

        repository.updateRecipe(repository.getRecipe(recipeId)!!.copy(name = "Изменённый рецепт", servings = 4.0))
        val unchanged = database.diaryDao().getMeal(portionEntryId)!!
        assertEquals("Запеканка", unchanged.name)
        assertEquals(300.0, unchanged.calories!!, 0.000001)

        DiaryRepository(database).updateMeal(unchanged.copy(quantity = 2.0))
        assertEquals(600.0, database.diaryDao().getMeal(portionEntryId)!!.calories!!, 0.000001)

        database.close()
        val reopened = openDatabase(name)
        assertEquals(1, reopened.recipeDao().getAllRecipes().size)
        assertEquals(2, reopened.diaryDao().getAllMeals().size)
        assertEquals(600.0, reopened.diaryDao().getMeal(portionEntryId)!!.calories!!, 0.000001)
    }

    @Test
    fun unknownIngredientNutrientsRemainIncompleteInRecipeAndDiary() = runBlocking {
        val database = openDatabase()
        val unknownProteinId = insertProduct(database, calories = 30.0, protein = null)
        val knownProteinId = insertProduct(database, calories = 20.0, protein = 5.0)
        val repository = RecipeRepository(database)
        val recipeId = repository.createRecipe()
        repository.updateRecipe(repository.getRecipe(recipeId)!!.copy(name = "Неизвестный состав"))
        repository.addIngredient(recipeId, unknownProteinId, 100.0, "г")
        repository.addIngredient(recipeId, knownProteinId, 100.0, "г")

        val ingredients = database.recipeDao().getIngredients(recipeId)
        val nutrition = RecipeCalculator.calculate(repository.getRecipe(recipeId)!!, ingredients)
        assertEquals(50.0, nutrition.total.calories.knownAmount!!, 0.0)
        assertEquals(5.0, nutrition.total.protein.knownAmount!!, 0.0)
        assertFalse(nutrition.total.protein.isComplete)

        val entryId = repository.addToDiary(
            recipeId = recipeId,
            date = LocalDate.of(2026, 12, 16),
            meal = "Ужин",
            portions = 1.0,
        )
        val entry = database.diaryDao().getMeal(entryId)!!
        assertEquals(50.0, entry.calories!!, 0.0)
        assertEquals(5.0, entry.protein!!, 0.0)
        assertTrue(entry.proteinIncomplete)
        val total = NutritionCalculator.totals(listOf(entry))
        assertEquals(5.0, total.protein.knownAmount!!, 0.0)
        assertFalse(total.protein.isComplete)
    }

    @Test
    fun backupRestoresRecipesAndLegacyVersionsRemainReadable() = runBlocking {
        val source = openDatabase()
        val productId = insertProduct(source)
        val repository = RecipeRepository(source)
        val recipeId = repository.createRecipe()
        repository.updateRecipe(
            repository.getRecipe(recipeId)!!.copy(
                name = "Суп",
                description = "Домашний",
                servings = 3.0,
                cookedWeightGrams = 900.0,
                isFavorite = true,
            ),
        )
        repository.addIngredient(recipeId, productId, 250.0, "г")
        val mealId = repository.addToDiary(
            recipeId = recipeId,
            date = LocalDate.of(2026, 12, 16),
            meal = "Обед",
            portions = 1.0,
        )
        source.diaryDao().putSetting(AppSetting(DiaryRepository.THEME_KEY, "pink"))

        val backupText = DiaryBackupManager(source).createBackup()
        val backup = DiaryBackupCodec.decode(backupText)
        assertEquals(5, backup.formatVersion)
        assertEquals(1, backup.recipes.size)
        assertEquals(1, backup.recipeIngredients.size)

        val destination = openDatabase()
        DiaryBackupManager(destination).restoreBackup(backup)
        assertEquals(backup.recipes, destination.recipeDao().getAllRecipes())
        assertEquals(backup.recipeIngredients, destination.recipeDao().getAllIngredients())
        assertEquals(
            source.diaryDao().getMeal(mealId),
            destination.diaryDao().getMeal(mealId),
        )

        val restoredRecipe = destination.recipeDao().getRecipe(recipeId)!!
        val loggedId = RecipeRepository(destination).addToDiary(
            recipeId = restoredRecipe.id,
            date = LocalDate.of(2026, 12, 16),
            meal = "Перекус",
            portions = 1.0,
        )
        assertNotNull(destination.diaryDao().getMeal(loggedId))

        (1..4).forEach { version ->
            val legacy = """
                {
                  "formatVersion": $version,
                  "createdAt": "2026-12-16T00:00:00Z",
                  "meals": [{
                    "name": "Старый продукт", "detail": "", "calories": 100,
                    "protein": 3, "fat": 2, "carbs": 12, "meal": "Завтрак",
                    "quantity": 100, "unit": "г", "createdAtMillis": 1, "id": 1
                  }],
                  "waterEntries": [],
                  "settings": [{"key":"theme","value":"pink","updatedAtMillis":1}]
                }
            """.trimIndent()
            val decoded = DiaryBackupCodec.decode(legacy)
            assertEquals(5, decoded.formatVersion)
            assertTrue(decoded.recipes.isEmpty())
            assertTrue(decoded.recipeIngredients.isEmpty())
        }
    }

    private suspend fun insertProduct(
        database: DiaryDatabase,
        calories: Double? = 80.0,
        protein: Double? = 4.0,
    ): Long {
        val product = ProductEntity(
            name = "Продукт",
            nameKey = "продукт",
            caloriesPer100 = calories,
            proteinPer100 = protein,
            fatPer100 = 2.0,
            carbsPer100 = 10.0,
            unit = "г",
            source = ProductSources.MANUAL,
            isManuallyEdited = true,
        )
        return database.productDao().insertIfAbsent(product)
    }

    private fun openDatabase(name: String = "recipes-${UUID.randomUUID()}.db"): DiaryDatabase {
        databaseNames += name
        return Room.databaseBuilder(context, DiaryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()
            .also(databases::add)
    }
}
