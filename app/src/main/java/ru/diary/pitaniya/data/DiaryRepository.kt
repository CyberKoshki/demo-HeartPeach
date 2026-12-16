package ru.diary.pitaniya.data

import androidx.room.withTransaction

class DiaryRepository(
    private val database: DiaryDatabase,
) {
    private val dao = database.diaryDao()

    fun observeMeals() = dao.observeMeals()

    fun observeWaterEntries() = dao.observeWaterEntries()

    fun observeSettings() = dao.observeSettings()

    suspend fun initialize(savedTheme: String?) {
        val now = System.currentTimeMillis()
        if (dao.getSetting(THEME_KEY) == null) {
            dao.putSetting(AppSetting(THEME_KEY, normalizeTheme(savedTheme), now))
        }
    }

    suspend fun addMeal(entry: MealEntry) {
        require(entry.quantity.isFinite() && entry.quantity > 0) { "Количество должно быть больше нуля." }
        dao.insertMeal(entry.copy(id = 0, createdAtMillis = System.currentTimeMillis()))
    }

    suspend fun updateMeal(entry: MealEntry) {
        val previous = dao.getMeal(entry.id) ?: return
        require(entry.quantity.isFinite() && entry.quantity > 0) { "Количество должно быть больше нуля." }
        require(entry.meal in ProductCatalogRepository.MEAL_TYPES) { "Неизвестный приём пищи." }
        val updated = if (entry.quantity != previous.quantity) {
            val equivalent = previous.unitEquivalent
            if (previous.nutritionUnit != null && equivalent != null) {
                val facts = NutritionCalculator.calculate(
                    previous.nutritionFactsPer100(),
                    NutritionCalculator.baseQuantity(entry.quantity, equivalent),
                )
                entry.copy(
                    calories = facts.calories,
                    protein = facts.protein,
                    fat = facts.fat,
                    carbs = facts.carbs,
                    fiber = facts.fiber,
                    sugar = facts.sugar,
                    salt = facts.salt,
                    saturatedFat = facts.saturatedFat,
                    caloriesPer100 = previous.caloriesPer100,
                    proteinPer100 = previous.proteinPer100,
                    fatPer100 = previous.fatPer100,
                    carbsPer100 = previous.carbsPer100,
                    fiberPer100 = previous.fiberPer100,
                    sugarPer100 = previous.sugarPer100,
                    saltPer100 = previous.saltPer100,
                    saturatedFatPer100 = previous.saturatedFatPer100,
                    nutritionUnit = previous.nutritionUnit,
                    unitEquivalent = previous.unitEquivalent,
                    densityGramsPerMl = previous.densityGramsPerMl,
                    caloriesIncomplete = previous.caloriesIncomplete,
                    proteinIncomplete = previous.proteinIncomplete,
                    fatIncomplete = previous.fatIncomplete,
                    carbsIncomplete = previous.carbsIncomplete,
                    fiberIncomplete = previous.fiberIncomplete,
                    sugarIncomplete = previous.sugarIncomplete,
                    saltIncomplete = previous.saltIncomplete,
                    saturatedFatIncomplete = previous.saturatedFatIncomplete,
                )
            } else {
                entry.copy(
                    calories = null,
                    protein = null,
                    fat = null,
                    carbs = null,
                    fiber = null,
                    sugar = null,
                    salt = null,
                    saturatedFat = null,
                    caloriesPer100 = previous.caloriesPer100,
                    proteinPer100 = previous.proteinPer100,
                    fatPer100 = previous.fatPer100,
                    carbsPer100 = previous.carbsPer100,
                    fiberPer100 = previous.fiberPer100,
                    sugarPer100 = previous.sugarPer100,
                    saltPer100 = previous.saltPer100,
                    saturatedFatPer100 = previous.saturatedFatPer100,
                    nutritionUnit = previous.nutritionUnit,
                    unitEquivalent = previous.unitEquivalent,
                    densityGramsPerMl = previous.densityGramsPerMl,
                    caloriesIncomplete = previous.caloriesIncomplete,
                    proteinIncomplete = previous.proteinIncomplete,
                    fatIncomplete = previous.fatIncomplete,
                    carbsIncomplete = previous.carbsIncomplete,
                    fiberIncomplete = previous.fiberIncomplete,
                    sugarIncomplete = previous.sugarIncomplete,
                    saltIncomplete = previous.saltIncomplete,
                    saturatedFatIncomplete = previous.saturatedFatIncomplete,
                )
            }
        } else {
            entry.copy(
                calories = previous.calories,
                protein = previous.protein,
                fat = previous.fat,
                carbs = previous.carbs,
                fiber = previous.fiber,
                sugar = previous.sugar,
                salt = previous.salt,
                saturatedFat = previous.saturatedFat,
                caloriesPer100 = previous.caloriesPer100,
                proteinPer100 = previous.proteinPer100,
                fatPer100 = previous.fatPer100,
                carbsPer100 = previous.carbsPer100,
                fiberPer100 = previous.fiberPer100,
                sugarPer100 = previous.sugarPer100,
                saltPer100 = previous.saltPer100,
                saturatedFatPer100 = previous.saturatedFatPer100,
                nutritionUnit = previous.nutritionUnit,
                unitEquivalent = previous.unitEquivalent,
                densityGramsPerMl = previous.densityGramsPerMl,
            )
        }
        dao.updateMeal(updated)
    }

    suspend fun deleteMeal(id: Long) {
        dao.deleteMeal(id)
    }

    suspend fun addWater(amountMl: Int) {
        require(amountMl > 0) { "Количество воды должно быть положительным." }
        dao.insertWaterEntry(WaterEntry(amountMl, System.currentTimeMillis()))
    }

    suspend fun removeWater(amountMl: Int) {
        require(amountMl > 0) { "Количество воды должно быть положительным." }
        database.withTransaction {
            var remaining = amountMl
            while (remaining > 0) {
                val latest = dao.getLatestWaterEntry() ?: break
                if (latest.amountMl <= remaining) {
                    dao.deleteWaterEntry(latest.id)
                    remaining -= latest.amountMl
                } else {
                    dao.updateWaterEntry(latest.copy(amountMl = latest.amountMl - remaining))
                    remaining = 0
                }
            }
        }
    }

    suspend fun setTheme(theme: String) {
        require(theme in SUPPORTED_THEMES) { "Неизвестная тема оформления." }
        dao.putSetting(AppSetting(THEME_KEY, theme))
    }

    suspend fun setDailyGoals(goals: DailyGoals) {
        val settings = NutritionCalculator.goalSettings(goals)
        database.withTransaction { dao.putSettings(settings) }
    }

    companion object {
        const val THEME_KEY = "theme"
        const val DEMO_SEEDED_KEY = "demo_seeded"
        val SUPPORTED_THEMES = setOf("pink", "light", "dark")

        private fun normalizeTheme(theme: String?): String =
            theme?.takeIf { it in SUPPORTED_THEMES } ?: "pink"

    }
}
