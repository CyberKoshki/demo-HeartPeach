package ru.diary.pitaniya.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionCalculatorTest {
    private val facts = NutritionFacts(
        calories = 150.0,
        protein = 10.0,
        fat = 5.0,
        carbs = 15.0,
        fiber = 2.0,
        sugar = 3.0,
        salt = 0.5,
        saturatedFat = 1.0,
    )

    @Test
    fun calculatesValuesAtOneHundredGrams() {
        assertEquals(facts, NutritionCalculator.calculate(facts, 100.0))
    }

    @Test
    fun calculatesAllMacrosForTwoHundredGrams() {
        val result = NutritionCalculator.calculate(facts, 200.0)
        assertEquals(300.0, result.calories!!, 0.0)
        assertEquals(20.0, result.protein!!, 0.0)
        assertEquals(10.0, result.fat!!, 0.0)
        assertEquals(30.0, result.carbs!!, 0.0)
    }

    @Test
    fun retainsFractionalQuantityAndPrecision() {
        val quantity = NutritionCalculator.baseQuantity(125.5, 1.0)
        assertEquals(188.25, NutritionCalculator.calculate(facts, quantity).calories!!, 0.000001)
    }

    @Test
    fun convertsKilogramsToGrams() {
        assertEquals(1000.0, NutritionCalculator.equivalentInNutritionUnits("кг", "г")!!, 0.0)
    }

    @Test
    fun convertsLitersToMilliliters() {
        assertEquals(1000.0, NutritionCalculator.equivalentInNutritionUnits("л", "мл")!!, 0.0)
    }

    @Test
    fun calculatesServingUsingItsExplicitSize() {
        val factor = NutritionCalculator.equivalentInNutritionUnits(
            NutritionCalculator.PORTION_UNIT,
            "г",
            explicitEquivalent = 200.0,
        )!!
        assertEquals(150.0, NutritionCalculator.calculate(facts, 0.5 * factor).calories!!, 0.0)
    }

    @Test
    fun calculatesPieceUsingItsExplicitWeight() {
        val factor = NutritionCalculator.equivalentInNutritionUnits(
            NutritionCalculator.PIECE_UNIT,
            "г",
            explicitEquivalent = 120.0,
        )!!
        assertEquals(270.0, NutritionCalculator.calculate(facts, 1.5 * factor).calories!!, 0.0)
    }

    @Test
    fun preservesUnknownNutrientsAsNull() {
        val result = NutritionCalculator.calculate(NutritionFacts(calories = 0.0, protein = null), 100.0)
        assertEquals(0.0, result.calories!!, 0.0)
        assertNull(result.protein)
    }

    @Test
    fun zeroAndUnknownRemainDifferentInTotals() {
        val zero = NutritionCalculator.total(listOf(0.0))
        val unknown = NutritionCalculator.total(listOf(null))
        assertEquals(0.0, zero.knownAmount!!, 0.0)
        assertTrue(zero.isComplete)
        assertNull(unknown.knownAmount)
        assertFalse(unknown.isComplete)
    }

    @Test
    fun volumeCannotConvertToMassWithoutDensity() {
        assertNull(NutritionCalculator.equivalentInNutritionUnits("мл", "г"))
    }

    @Test
    fun densityEnablesExplicitVolumeToMassConversion() {
        assertEquals(
            1.03,
            NutritionCalculator.equivalentInNutritionUnits("мл", "г", densityGramsPerMl = 1.03)!!,
            0.0,
        )
    }

    @Test
    fun invalidQuantityAndEquivalentAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            NutritionCalculator.calculate(facts, -1.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NutritionCalculator.baseQuantity(1.0, 0.0)
        }
    }

    @Test
    fun totalsReportPartialDataInsteadOfTreatingUnknownAsZero() {
        val total = NutritionCalculator.total(listOf(120.0, null, 0.0))
        assertEquals(120.0, total.knownAmount!!, 0.0)
        assertEquals(1, total.unknownCount)
        assertFalse(total.isComplete)
    }

    @Test
    fun emptyDayHasExactZeroTotals() {
        val total = NutritionCalculator.totals(emptyList()).calories
        assertEquals(0.0, total.knownAmount!!, 0.0)
        assertTrue(total.isComplete)
    }

    @Test
    fun dailyGoalProgressShowsRemainingAndOverage() {
        val remaining = NutritionCalculator.progress(NutritionCalculator.total(listOf(750.0)), 1000.0)!!
        assertEquals(0.75, remaining.fraction, 0.0)
        assertEquals(250.0, remaining.remaining, 0.0)
        assertEquals(0.0, remaining.exceeded, 0.0)

        val exceeded = NutritionCalculator.progress(NutritionCalculator.total(listOf(1100.0)), 1000.0)!!
        assertEquals(100.0, exceeded.exceeded, 0.0)
    }

    @Test
    fun noGoalOrIncompleteTotalHasNoProgressPercentage() {
        assertNull(NutritionCalculator.progress(NutritionCalculator.total(listOf(100.0)), null))
        assertNull(NutritionCalculator.progress(NutritionCalculator.total(listOf(null)), 1000.0))
    }

    @Test
    fun goalsPersistAndBlankGoalsRemainDisabled() {
        val settings = NutritionCalculator.goalSettings(DailyGoals(calories = 1800.0, protein = 90.0))
        val restored = NutritionCalculator.goalsFromSettings(settings)
        assertEquals(1800.0, restored.calories!!, 0.0)
        assertEquals(90.0, restored.protein!!, 0.0)
        assertNull(restored.fat)
        assertNull(restored.carbs)
    }

    @Test
    fun customUnitRequiresExplicitEquivalent() {
        assertNull(NutritionCalculator.equivalentInNutritionUnits("мерная ложка", "г"))
        assertEquals(
            12.5,
            NutritionCalculator.equivalentInNutritionUnits("мерная ложка", "г", 12.5)!!,
            0.0,
        )
    }
}
