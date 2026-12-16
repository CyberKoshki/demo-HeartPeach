package ru.diary.pitaniya.data

object WaterTracker {
    const val STEP_ML = 250
    const val GOAL_ML = 2_000
    const val MAX_ML = 2_500

    fun nextAddition(currentMl: Int): Int {
        val current = currentMl.coerceAtLeast(0)
        return (MAX_ML - current).coerceIn(0, STEP_ML)
    }

    fun nextRemoval(currentMl: Int): Int {
        val current = currentMl.coerceAtLeast(0)
        return current.coerceAtMost(STEP_ML)
    }

    fun goalFraction(currentMl: Int): Float =
        (currentMl.coerceAtLeast(0).toFloat() / GOAL_ML).coerceIn(0f, 1f)
}
