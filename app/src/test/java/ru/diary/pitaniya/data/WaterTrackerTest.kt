package ru.diary.pitaniya.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WaterTrackerTest {
    @Test
    fun addsAFullGlassUntilTheDailyCap() {
        assertEquals(250, WaterTracker.nextAddition(0))
        assertEquals(250, WaterTracker.nextAddition(1_750))
        assertEquals(0f, WaterTracker.goalFraction(0))
        assertEquals(0.875f, WaterTracker.goalFraction(1_750), 0.0001f)
    }

    @Test
    fun lastAdditionFillsOnlyTheRemainingRoomUnderTheCap() {
        assertEquals(100, WaterTracker.nextAddition(2_400))
        assertEquals(0, WaterTracker.nextAddition(2_500))
        assertEquals(0, WaterTracker.nextAddition(2_800))
        assertEquals(1f, WaterTracker.goalFraction(2_400))
    }

    @Test
    fun removalStopsAtZeroAndShrinksTheLastPartialGlass() {
        assertEquals(0, WaterTracker.nextRemoval(0))
        assertEquals(100, WaterTracker.nextRemoval(100))
        assertEquals(250, WaterTracker.nextRemoval(1_000))
    }
}
