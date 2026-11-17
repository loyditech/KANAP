package com.example.kanap

import org.junit.Assert.*
import org.junit.Test

class CatalogModelsTest {
    private val row = """[{"id":"meal-1","stall_id":"stall-1","name":"Rice meal","establishment":"Campus stall",
      "price_minor":4510,"listing_type":"meal","includes_drink":false,"photo_path":null,
      "price_status":"unconfirmed","area_distances":{"campus":140},"opens_at":480,"closes_at":1080,
      "latitude":null,"longitude":null}]"""

    @Test fun photoAndCoordinatesAreOptionalWithoutInventedDefaults() {
        val meal = parseCatalog(row, "https://kanap.supabase.co").single()
        assertEquals(4510L, meal.priceMinor)
        assertNull(meal.photoUrl)
        assertNull(meal.location)
        assertFalse(meal.includesDrink)
        assertEquals("unconfirmed", meal.priceStatus)
    }
    @Test fun optionalPhotoPathsAreEncodedAndCannotTraverseStorage() {
        assertEquals("https://kanap.supabase.co/storage/v1/object/public/food-photos/meals/rice%20meal.webp",
            publicFoodPhotoUrl("https://kanap.supabase.co", "meals/rice meal.webp"))
        assertNull(publicFoodPhotoUrl("https://kanap.supabase.co", "../private.jpg"))
        assertNull(publicFoodPhotoUrl("https://kanap.supabase.co", "/absolute.jpg"))
        assertNull(publicFoodPhotoUrl("https://kanap.supabase.co", null))
    }
    @Test fun standaloneDrinksAreExcludedEvenIfAffordable() {
        val drink = sampleMeals.first().copy(listingType = ListingType.DRINK, priceMinor = 1000)
        assertTrue(affordableMeals(listOf(drink), 10000, "campus", MealSort.CHEAPEST).isEmpty())
        val combo = drink.copy(listingType = ListingType.COMBO, includesDrink = true)
        assertEquals(listOf(combo), affordableMeals(listOf(combo), 10000, "campus", MealSort.CHEAPEST))
    }
    @Test fun malformedCloudRowsAreRejected() {
        assertTrue(runCatching { parseCatalog(row.replace("4510", "-1"), "https://kanap.supabase.co") }.isFailure)
        assertTrue(runCatching { parseCatalog(row.replace("\"meal\"", "\"drink\""), "https://kanap.supabase.co") }.isFailure)
        assertTrue(runCatching { parseCatalog(row.replace("1080", "480"), "https://kanap.supabase.co") }.isFailure)
    }
    @Test fun priceReportsNeedPositiveCentavosAndUsefulDetails() {
        assertFalse(validMealReport(ReportKind.PRICE, "Price changed today", "0"))
        assertFalse(validMealReport(ReportKind.PRICE, "short", "45"))
        assertTrue(validMealReport(ReportKind.PRICE, "Checked the posted menu today", "45.10"))
        assertTrue(validMealReport(ReportKind.PIN, "Pin is on the other side of the road", ""))
        assertFalse(validMealReport(ReportKind.HOURS, "x".repeat(1001), ""))
    }
    @Test fun androidConfigOnlyAcceptsPublicProjectCredentials() {
        assertTrue(runCatching { SupabaseSettings("https://kanap.supabase.co", "sb_secret_example") }.isFailure)
        assertTrue(runCatching { SupabaseSettings("http://kanap.supabase.co", "sb_publishable_example") }.isFailure)
        assertTrue(runCatching { SupabaseSettings("https://kanap.supabase.co", "sb_publishable_example") }.isSuccess)
    }
}
