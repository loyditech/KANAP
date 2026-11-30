package com.example.kanap

import java.math.BigDecimal
import kotlin.math.ceil
import kotlin.math.max

/** Use integer centavos so exact-budget matches remain accurate. */

internal const val MAX_BUDGET_MINOR = 50_000L

internal fun parseBudget(raw: String): Long? {
    val value = raw.trim()
    if (!Regex("[0-9]+(?:\\.[0-9]{1,2})?").matches(value)) return null
    return try {
        BigDecimal(value).movePointRight(2).longValueExact().takeIf { it in 1L..MAX_BUDGET_MINOR  }
    } catch (_: ArithmeticException) { null }
}

internal fun pesos(centavos: Long): String =
    "₱" + if (centavos % 100L == 0L) {
        (centavos / 100L).toString()
    } else {
        BigDecimal.valueOf(centavos, 2).toPlainString()
    }

internal enum class MealSort { CHEAPEST, NEAREST, BEST_FIT }
internal enum class ListingType { MEAL, COMBO, DRINK }
internal data class SearchArea(val id: String, val name: String, val shortName: String)
internal val searchAreas = listOf(
    SearchArea("campus", "University main campus", "Campus area"),
    SearchArea("gate", "Main gate and highway strip", "Main gate"),
    SearchArea("dorms", "Dormitory area", "Dormitory area"),
)
internal data class MealListing(
    val id: String, val name: String, val establishment: String,
    val priceMinor: Long, val teamChecked: Boolean, val sampleDistances: Map<String, Int>,
    val opensAt: Int = 8 * 60, val closesAt: Int = 18 * 60,
    val location: StallLocation? = null,
    val photoUrl: String? = null,
    val listingType: ListingType = ListingType.MEAL,
    val includesDrink: Boolean = false,
    val priceStatus: String = if (teamChecked) "verified" else "community_reported",
    val stallId: String = establishment,
    val lastCheckedDate: String? = null,
)

/** Demo catalog used when the shared catalog is not configured; stall coordinates are omitted. */
internal val sampleMeals = listOf(
    MealListing("fishball", "Fishball cup (10 pcs)", "Manong’s Cart", 3000, false, mapOf("campus" to 90, "gate" to 60), 14 * 60, 20 * 60),
    MealListing("egg", "Fried egg + rice", "Ate’s Food Corner", 3500, true, mapOf("campus" to 140, "gate" to 190, "dorms" to 120)),
    MealListing("hotdog", "Hotdog sandwich + drink", "Manong’s Cart", 4500, true, mapOf("campus" to 90, "gate" to 60), 14 * 60, 20 * 60,
        listingType = ListingType.COMBO, includesDrink = true),
    MealListing("siomai", "Siomai rice", "Ate’s Food Corner", 5000, true, mapOf("campus" to 140, "dorms" to 120), 14 * 60, 20 * 60),
    MealListing("viand", "Rice with viand", "Campus Carinderia", 6500, true, mapOf("campus" to 250, "gate" to 210), 8 * 60, 12 * 60 + 30),
    MealListing("pancit", "Pancit + rice", "Campus Kitchen", 7000, false, mapOf("campus" to 450)),
    MealListing("chicken", "Tapsilog", "Student Tapsihan", 8500, false, mapOf("campus" to 410, "dorms" to 80), 8 * 60, 13 * 60),
    MealListing("pork", "Pork rice meal", "Main Gate Eatery", 10000, true, mapOf("campus" to 600, "gate" to 110)),
)

internal fun affordableMeals(
    meals: List<MealListing>, budgetMinor: Long, areaId: String, sort: MealSort,
): List<MealListing> {
    require(budgetMinor > 0)
    val distance = compareBy<MealListing> { it.sampleDistances[areaId] ?: Int.MAX_VALUE }
    val ordering = when (sort) {
        MealSort.CHEAPEST -> compareBy<MealListing> { it.priceMinor }.then(distance)
        MealSort.NEAREST -> distance.thenBy { it.priceMinor }
        MealSort.BEST_FIT -> compareBy<MealListing> { budgetMinor - it.priceMinor }.then(distance)
    }.thenBy { it.id }
    return meals.filter {
        it.listingType != ListingType.DRINK && it.priceMinor > 0 && it.priceMinor <= budgetMinor && areaId in it.sampleDistances
    }.sortedWith(ordering)
}

/** Straight-line estimate, not a route or live ETA. */
internal fun walkingMinutes(distanceMeters: Int): Int {
    require(distanceMeters >= 0)
    return max(1, ceil(distanceMeters * 1.3 / 80).toInt())
}

internal fun clockLabel(minutes: Int): String {
    val dayMinute = Math.floorMod(minutes, 1440)
    val hour = dayMinute / 60
    return "%d:%02d %s".format(java.util.Locale.US,
        if (hour % 12 == 0) 12 else hour % 12, dayMinute % 60, if (hour < 12) "AM" else "PM")
}

/** Half-open daily interval; also supports stalls that close after midnight. */
internal fun isOpenAt(meal: MealListing, minute: Int): Boolean {
    val current = Math.floorMod(minute, 1440)
    return when {
        meal.opensAt == meal.closesAt -> false // no valid range, not implicitly 24 hours
        meal.opensAt < meal.closesAt -> current >= meal.opensAt && current < meal.closesAt
        else -> current >= meal.opensAt || current < meal.closesAt
    }
}

internal fun minutesUntilClose(meal: MealListing, minute: Int): Int? =
    if (isOpenAt(meal, minute)) Math.floorMod(meal.closesAt - minute, 1440) else null

internal fun fitsTime(meal: MealListing, walk: Int, now: Int, available: Int): Boolean =
    available >= walk * 2 + 15 && isOpenAt(meal, now + walk) &&
        (minutesUntilClose(meal, now + walk) ?: 0) >= 10

internal fun minutesUntilDeadline(now: Int, deadline: Int): Int = Math.floorMod(deadline - now, 1440)

internal fun searchMeals(
    meals: List<MealListing>, budgetMinor: Long, areaId: String, sort: MealSort,
    now: Int, available: Int?, openNow: Boolean, withinFiveMinutes: Boolean,
): List<MealListing> = affordableMeals(meals, budgetMinor, areaId, sort).filter { meal ->
    val walk = walkingMinutes(meal.sampleDistances.getValue(areaId))
    (!openNow || isOpenAt(meal, now)) && (!withinFiveMinutes || walk <= 5) &&
        (available == null || fitsTime(meal, walk, now, available))
}
