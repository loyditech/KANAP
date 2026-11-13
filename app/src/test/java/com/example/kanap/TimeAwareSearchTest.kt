package com.example.kanap

import org.junit.Assert.*
import org.junit.Test

class TimeAwareSearchTest {
    private val noon = 12 * 60
    private val stall = sampleMeals.first().copy(opensAt = 8 * 60, closesAt = 13 * 60)

    @Test fun walkingEstimateUsesCeilingAndMinimum() {
        assertEquals(1, walkingMinutes(0))
        assertEquals(3, walkingMinutes(140))
        assertEquals(7, walkingMinutes(400))
        assertEquals(5, walkingMinutes(250))
    }

    @Test fun openingIsInclusiveAndClosingIsExclusive() {
        assertFalse(isOpenAt(stall, stall.opensAt - 1))
        assertTrue(isOpenAt(stall, stall.opensAt))
        assertTrue(isOpenAt(stall, stall.closesAt - 1))
        assertFalse(isOpenAt(stall, stall.closesAt))
    }

    @Test fun timeFitIncludesReturnWalkAndFifteenMinutesEating() {
        assertTrue(fitsTime(stall, 5, noon, 25))
        assertFalse(fitsTime(stall, 5, noon, 24))
    }

    @Test fun arrivalMustBeOpenWithTenMinutesBeforeClosing() {
        assertTrue(fitsTime(stall, 5, 12 * 60 + 45, 60))
        assertFalse(fitsTime(stall, 5, 12 * 60 + 46, 60))
        assertFalse(fitsTime(stall, 5, 7 * 60, 60))
        assertFalse(fitsTime(stall, 5, 13 * 60, 60))
    }

    @Test fun midnightOpeningAndArrivalAreHandled() {
        val night = stall.copy(opensAt = 22 * 60, closesAt = 2 * 60)
        assertTrue(isOpenAt(night, 23 * 60))
        assertTrue(isOpenAt(night, 60))
        assertFalse(isOpenAt(night, noon))
        assertTrue(fitsTime(night, 10, 23 * 60 + 55, 35))
        assertEquals(115, minutesUntilClose(night, 24 * 60 + 5))
        assertEquals(30, minutesUntilDeadline(23 * 60 + 50, 20))
        assertEquals("12:05 AM", clockLabel(24 * 60 + 5))
    }

    @Test fun equalOpeningAndClosingIsNotAssumedAlwaysOpen() {
        assertFalse(isOpenAt(stall.copy(opensAt = noon, closesAt = noon), noon))
    }

    @Test fun screenshotFixtureHasThreeMealsForThirtyMinuteBreak() {
        val meals = searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, 30, true, false)
        assertEquals(listOf("egg", "viand", "chicken"), meals.map { it.id })
    }

    @Test fun walkFilterIncludesFiveMinutesAndExcludesSeven() {
        val meals = searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, 30, true, true)
        assertEquals(listOf("egg", "viand"), meals.map { it.id })
    }

    @Test fun anyTimeDoesNotApplyTimeFitAndOpenFilterCanBeRemoved() {
        val all = searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, null, false, false)
        assertEquals(8, all.size)
        val open = searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, null, true, false)
        assertEquals(5, open.size)
    }

    @Test fun filtersNeverIncreaseBudget() {
        val result = searchMeals(sampleMeals, 3500, "campus", MealSort.BEST_FIT, 725, 30, true, false)
        assertEquals(listOf("egg"), result.map { it.id })
        assertTrue(searchMeals(sampleMeals, 2500, "campus", MealSort.CHEAPEST, 725, null, false, false).isEmpty())
    }

    @Test fun expiredOrTooShortBreakHasNoMatches() {
        assertTrue(searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, 0, true, false).isEmpty())
        assertTrue(searchMeals(sampleMeals, 10000, "campus", MealSort.CHEAPEST, 725, 15, true, false).isEmpty())
    }
}
