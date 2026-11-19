package com.example.kanap

import org.junit.Assert.*
import org.junit.Test

class SearchLocationTest {
    private val origin = StallLocation(13.785, 121.073)
    @Test fun gpsSearchExcludesUnlocatedAndDistantStalls() {
        val near = sampleMeals[1]
        val far = sampleMeals[4]
        val result = mealsFromLocation(listOf(near, far, sampleMeals[0]), origin,
            mapOf(near.stallId to StallLocation(13.786, 121.073), far.stallId to StallLocation(14.0, 121.0)))
        assertEquals(listOf(near.id), result.map { it.id })
        assertTrue(result.single().sampleDistances.getValue("gps") in 110..113)
        assertFalse(result.single().sampleDistances.containsKey("campus"))
    }
    @Test fun movingOriginChangesDistanceAndNearestOrder() {
        val a = sampleMeals[1]
        val b = sampleMeals[4]
        val destination = StallLocation(13.790, 121.073)
        val pins = mapOf(a.stallId to origin, b.stallId to destination)
        val first = affordableMeals(mealsFromLocation(listOf(a,b), origin,pins),10000,"gps",MealSort.NEAREST)
        val second = affordableMeals(mealsFromLocation(listOf(a,b),destination,pins),10000,"gps",MealSort.NEAREST)
        assertEquals(a.id, first.first().id)
        assertEquals(b.id, second.first().id)
    }
    @Test fun absentCoordinatesNeverFallBackToSampleDistances() {
        assertTrue(mealsFromLocation(sampleMeals,origin,emptyMap()).isEmpty())
    }
}
