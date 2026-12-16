package ru.diary.pitaniya.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeCalculatorTest {
    @Test
    fun calculatesWholeRecipeAndOneServing() {
        val recipe = RecipeEntity(id = 1, name = "Тесто", servings = 2.0)
        val nutrition = RecipeCalculator.calculate(recipe, listOf(ingredient(quantity = 400.0)))

        assertEquals(600.0, nutrition.total.calories.knownAmount!!, 0.000001)
        assertEquals(40.0, nutrition.total.protein.knownAmount!!, 0.000001)
        assertEquals(20.0, nutrition.total.fat.knownAmount!!, 0.000001)
        assertEquals(60.0, nutrition.total.carbs.knownAmount!!, 0.000001)
        assertEquals(300.0, nutrition.perServing.calories.knownAmount!!, 0.000001)
        assertEquals(20.0, nutrition.perServing.protein.knownAmount!!, 0.000001)
        assertEquals(10.0, nutrition.perServing.fat.knownAmount!!, 0.000001)
        assertEquals(30.0, nutrition.perServing.carbs.knownAmount!!, 0.000001)
    }

    @Test
    fun changingServingCountChangesPerServingValues() {
        val nutrition = RecipeCalculator.calculate(
            RecipeEntity(id = 1, name = "Тесто", servings = 4.0),
            listOf(ingredient(quantity = 400.0)),
        )

        assertEquals(150.0, nutrition.perServing.calories.knownAmount!!, 0.000001)
        assertEquals(10.0, nutrition.perServing.protein.knownAmount!!, 0.000001)
    }

    @Test
    fun unknownNutrientsRemainIncompleteInsteadOfZero() {
        val nutrition = RecipeCalculator.calculate(
            RecipeEntity(id = 1, name = "Смесь"),
            listOf(
                ingredient(quantity = 100.0),
                ingredient(
                    id = 2,
                    quantity = 100.0,
                    calories = 20.0,
                    protein = null,
                    fat = null,
                    carbs = null,
                ),
            ),
        )

        assertEquals(170.0, nutrition.total.calories.knownAmount!!, 0.000001)
        assertTrue(nutrition.total.calories.isComplete)
        assertEquals(10.0, nutrition.total.protein.knownAmount!!, 0.000001)
        assertFalse(nutrition.total.protein.isComplete)
        assertEquals(1, nutrition.total.protein.unknownCount)
        assertNull(nutrition.total.fiber.knownAmount)
        assertFalse(nutrition.total.fiber.isComplete)
    }

    @Test
    fun cookedWeightControlsCaloriesForEatenWeight() {
        val nutrition = RecipeCalculator.calculate(
            RecipeEntity(id = 1, name = "Запеканка", cookedWeightGrams = 500.0),
            listOf(ingredient(quantity = 400.0)),
        )

        assertEquals(150.0, RecipeCalculator.forCookedWeight(nutrition, 125.0).calories.knownAmount!!, 0.000001)
        assertEquals(120.0, RecipeCalculator.perHundredCookedGrams(nutrition).calories.knownAmount!!, 0.000001)
    }

    @Test
    fun portionsAndEatenWeightMustBePositiveAndWeightNeedsCookedMass() {
        val nutrition = RecipeCalculator.calculate(
            RecipeEntity(id = 1, name = "Рецепт"),
            listOf(ingredient()),
        )

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RecipeCalculator.forPortions(nutrition, 0.0)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RecipeCalculator.forCookedWeight(nutrition, 50.0)
        }
    }

    private fun ingredient(
        id: Long = 1,
        quantity: Double = 100.0,
        calories: Double? = 150.0,
        protein: Double? = 10.0,
        fat: Double? = 5.0,
        carbs: Double? = 15.0,
    ) = RecipeIngredientEntity(
        id = id,
        recipeId = 1,
        productId = id,
        productName = "Продукт $id",
        quantity = quantity,
        unit = "г",
        nutritionUnit = "г",
        unitEquivalent = 1.0,
        caloriesPer100 = calories,
        proteinPer100 = protein,
        fatPer100 = fat,
        carbsPer100 = carbs,
        fiberPer100 = null,
    )
}
