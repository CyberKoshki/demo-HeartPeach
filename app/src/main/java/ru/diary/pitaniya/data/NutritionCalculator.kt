package ru.diary.pitaniya.data

data class NutritionFacts(
    val calories: Double? = null,
    val protein: Double? = null,
    val fat: Double? = null,
    val carbs: Double? = null,
    val fiber: Double? = null,
    val sugar: Double? = null,
    val salt: Double? = null,
    val saturatedFat: Double? = null,
)

data class NutrientTotal(
    val knownAmount: Double?,
    val isComplete: Boolean,
    val unknownCount: Int,
)

data class DailyNutrition(
    val calories: NutrientTotal,
    val protein: NutrientTotal,
    val fat: NutrientTotal,
    val carbs: NutrientTotal,
    val fiber: NutrientTotal,
    val sugar: NutrientTotal,
    val salt: NutrientTotal,
    val saturatedFat: NutrientTotal,
)

data class DailyGoals(
    val calories: Double? = null,
    val protein: Double? = null,
    val fat: Double? = null,
    val carbs: Double? = null,
)

data class GoalProgress(
    val fraction: Double,
    val remaining: Double,
    val exceeded: Double,
)

data class RecipeNutrition(
    val servings: Double,
    val cookedWeightGrams: Double?,
    val total: DailyNutrition,
) {
    val perServing: DailyNutrition
        get() = RecipeCalculator.scale(total, 1.0 / servings)
}

object NutritionCalculator {
    const val PORTION_UNIT = "порция"
    const val PIECE_UNIT = "шт."
    const val CUSTOM_UNIT = "своя"

    fun equivalentInNutritionUnits(
        quantityUnit: String,
        nutritionUnit: String,
        explicitEquivalent: Double? = null,
        densityGramsPerMl: Double? = null,
    ): Double? {
        require(nutritionUnit == "г" || nutritionUnit == "мл") {
            "Основа пищевой ценности должна быть указана в г или мл."
        }
        explicitEquivalent?.let {
            require(it.isFinite() && it > 0) { "Эквивалент единицы должен быть больше нуля." }
        }
        densityGramsPerMl?.let {
            require(it.isFinite() && it > 0) { "Плотность должна быть больше нуля." }
        }

        if (quantityUnit == PORTION_UNIT || quantityUnit == PIECE_UNIT || quantityUnit == CUSTOM_UNIT) {
            return explicitEquivalent
        }
        if (quantityUnit !in STANDARD_UNITS) return explicitEquivalent

        val quantityIsMass = quantityUnit == "г" || quantityUnit == "кг"
        val quantityIsVolume = quantityUnit == "мл" || quantityUnit == "л"
        val quantityScale = if (quantityUnit == "кг" || quantityUnit == "л") 1000.0 else 1.0
        val basisIsMass = nutritionUnit == "г"

        return when {
            quantityIsMass && basisIsMass -> quantityScale
            quantityIsVolume && !basisIsMass -> quantityScale
            quantityIsVolume && basisIsMass -> densityGramsPerMl?.times(quantityScale)
            quantityIsMass && !basisIsMass -> densityGramsPerMl?.let { quantityScale / it }
            else -> null
        }
    }

    fun baseQuantity(quantity: Double, equivalentInNutritionUnits: Double): Double {
        require(quantity.isFinite() && quantity > 0) { "Количество должно быть больше нуля." }
        require(equivalentInNutritionUnits.isFinite() && equivalentInNutritionUnits > 0) {
            "Эквивалент единицы должен быть больше нуля."
        }
        return (quantity * equivalentInNutritionUnits).also {
            require(it.isFinite() && it > 0) { "Получилось некорректное количество." }
        }
    }

    fun calculate(per100: NutritionFacts, baseQuantity: Double): NutritionFacts {
        require(baseQuantity.isFinite() && baseQuantity > 0) {
            "Количество в базовых единицах должно быть больше нуля."
        }
        return scale(per100, baseQuantity / 100.0)
    }

    fun scale(facts: NutritionFacts, multiplier: Double): NutritionFacts {
        require(multiplier.isFinite() && multiplier >= 0) {
            "Коэффициент пересчёта должен быть неотрицательным числом."
        }
        fun scale(value: Double?): Double? {
            if (value == null) return null
            require(value.isFinite() && value >= 0) { "Нутриент должен быть неотрицательным числом." }
            return (value * multiplier).also {
                require(it.isFinite()) { "Расчёт нутриента вышел за допустимый диапазон." }
            }
        }
        return NutritionFacts(
            calories = scale(facts.calories),
            protein = scale(facts.protein),
            fat = scale(facts.fat),
            carbs = scale(facts.carbs),
            fiber = scale(facts.fiber),
            sugar = scale(facts.sugar),
            salt = scale(facts.salt),
            saturatedFat = scale(facts.saturatedFat),
        )
    }

    fun scale(total: NutrientTotal, multiplier: Double): NutrientTotal {
        require(multiplier.isFinite() && multiplier >= 0) {
            "Коэффициент пересчёта должен быть неотрицательным числом."
        }
        val amount = total.knownAmount?.times(multiplier)
        require(amount == null || amount.isFinite()) { "Расчёт нутриента вышел за допустимый диапазон." }
        return total.copy(knownAmount = amount)
    }

    fun total(values: List<Double?>, incomplete: List<Boolean> = emptyList()): NutrientTotal {
        if (values.isEmpty()) return NutrientTotal(0.0, isComplete = true, unknownCount = 0)
        require(incomplete.isEmpty() || incomplete.size == values.size) {
            "Количество признаков неполноты не совпадает с количеством значений."
        }
        val known = values.filterNotNull()
        val unknownCount = values.indices.count { index ->
            values[index] == null || incomplete.getOrElse(index) { false }
        }
        val knownAmount = known.takeIf { it.isNotEmpty() }?.sum()
        require(knownAmount == null || knownAmount.isFinite()) { "Сумма нутриента вышла за допустимый диапазон." }
        return NutrientTotal(
            knownAmount = knownAmount,
            isComplete = unknownCount == 0,
            unknownCount = unknownCount,
        )
    }

    fun totals(entries: List<MealEntry>): DailyNutrition {
        val facts = entries.map { entry ->
            if (entry.nutritionUnit == null || entry.unitEquivalent == null) {
                NutritionFacts()
            } else {
                NutritionFacts(
                    calories = entry.calories,
                    protein = entry.protein,
                    fat = entry.fat,
                    carbs = entry.carbs,
                    fiber = entry.fiber,
                    sugar = entry.sugar,
                    salt = entry.salt,
                    saturatedFat = entry.saturatedFat,
                )
            }
        }
        val trustedEntries = entries.map { it.nutritionUnit != null && it.unitEquivalent != null }
        fun aggregate(value: (NutritionFacts) -> Double?, incomplete: (MealEntry) -> Boolean) =
            NutritionCalculator.total(facts.map(value), entries.indices.map { index ->
                trustedEntries[index] && incomplete(entries[index])
            })
        return DailyNutrition(
            calories = aggregate({ it.calories }) { it.caloriesIncomplete },
            protein = aggregate({ it.protein }) { it.proteinIncomplete },
            fat = aggregate({ it.fat }) { it.fatIncomplete },
            carbs = aggregate({ it.carbs }) { it.carbsIncomplete },
            fiber = aggregate({ it.fiber }) { it.fiberIncomplete },
            sugar = aggregate({ it.sugar }) { it.sugarIncomplete },
            salt = aggregate({ it.salt }) { it.saltIncomplete },
            saturatedFat = aggregate({ it.saturatedFat }) { it.saturatedFatIncomplete },
        )
    }

    fun progress(total: NutrientTotal, goal: Double?): GoalProgress? {
        if (goal == null || !goal.isFinite() || goal <= 0 || !total.isComplete) return null
        val amount = total.knownAmount ?: return null
        val difference = goal - amount
        return GoalProgress(
            fraction = (amount / goal).coerceIn(0.0, 1.0),
            remaining = difference.coerceAtLeast(0.0),
            exceeded = (-difference).coerceAtLeast(0.0),
        )
    }

    fun goalsFromSettings(settings: List<AppSetting>): DailyGoals = DailyGoals(
        calories = settings.goal(GOAL_CALORIES),
        protein = settings.goal(GOAL_PROTEIN),
        fat = settings.goal(GOAL_FAT),
        carbs = settings.goal(GOAL_CARBS),
    )

    fun goalSettings(goals: DailyGoals): List<AppSetting> = listOf(
        GOAL_CALORIES to goals.calories,
        GOAL_PROTEIN to goals.protein,
        GOAL_FAT to goals.fat,
        GOAL_CARBS to goals.carbs,
    ).map { (key, value) ->
        require(value == null || (value.isFinite() && value > 0)) { "Цель должна быть положительным числом." }
        AppSetting(key, value?.toString() ?: "0")
    }

    private fun List<AppSetting>.goal(key: String): Double? =
        firstOrNull { it.key == key }?.value?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 0 }

    private val STANDARD_UNITS = setOf("г", "кг", "мл", "л")
    const val GOAL_CALORIES = "goal_calories"
    const val GOAL_PROTEIN = "goal_protein_g"
    const val GOAL_FAT = "goal_fat_g"
    const val GOAL_CARBS = "goal_carbs_g"
}

fun MealEntry.nutritionFactsPer100() = NutritionFacts(
    calories = caloriesPer100,
    protein = proteinPer100,
    fat = fatPer100,
    carbs = carbsPer100,
    fiber = fiberPer100,
    sugar = sugarPer100,
    salt = saltPer100,
    saturatedFat = saturatedFatPer100,
)

