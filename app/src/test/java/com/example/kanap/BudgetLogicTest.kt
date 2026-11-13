package com.example.kanap

import org.junit.Assert.*
import org.junit.Test

class BudgetLogicTest {
    @Test fun parsesExactCentavos() {
        assertEquals(10010L, parseBudget("100.10"))
        assertEquals(1L, parseBudget("0.01"))
        assertEquals(5000L, parseBudget(" 50 "))
        assertEquals("₱100.10", pesos(10010))
    }

    @Test fun rejectsInvalidAndOverflowValues() {
        listOf("", "0", "-10", "1.234", "NaN", "1e3", "1,000", "999999999999999999999")
            .forEach { assertNull(it, parseBudget(it)) }
    }

    @Test fun exactBudgetMatchIsIncluded() {
        val meals = affordableMeals(sampleMeals, 3500, "campus", MealSort.CHEAPEST)
        assertEquals(listOf("fishball", "egg"), meals.map { it.id })
        assertTrue(meals.all { it.priceMinor <= 3500 })
    }

    @Test fun emptyResultDoesNotRelaxBudget() {
        assertTrue(affordableMeals(sampleMeals, 2500, "campus", MealSort.CHEAPEST).isEmpty())
    }

    @Test fun selectedAreaFiltersTheDataset() {
        val meals = affordableMeals(sampleMeals, 10000, "dorms", MealSort.CHEAPEST)
        assertEquals(listOf("egg", "siomai", "chicken"), meals.map { it.id })
    }

    @Test fun nearestUsesTheSelectedReference() {
        val meals = affordableMeals(sampleMeals, 10000, "dorms", MealSort.NEAREST)
        assertEquals("chicken", meals.first().id)
    }

    @Test fun bestFitUsesTheSmallestRemainingBudget() {
        val meals = affordableMeals(sampleMeals, 10000, "campus", MealSort.BEST_FIT)
        assertEquals("pork", meals.first().id)
        assertEquals(0L, 10000 - meals.first().priceMinor)
        assertTrue(meals.zipWithNext().all { (first, second) -> first.priceMinor >= second.priceMinor })
    }

    @Test fun sortTiesAreDeterministic() {
        val original = sampleMeals.first()
        val fixtures = listOf(original.copy(id = "b"), original.copy(id = "a"))
        assertEquals(listOf("a", "b"), affordableMeals(fixtures, 10000, "campus", MealSort.CHEAPEST).map { it.id })
    }

    @Test fun malformedPriceIsExcluded() {
        val invalid = sampleMeals.first().copy(priceMinor = -1)
        assertTrue(affordableMeals(listOf(invalid), 10000, "campus", MealSort.CHEAPEST).isEmpty())
    }
}
