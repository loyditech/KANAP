package com.example.kanap

import androidx.compose.runtime.staticCompositionLocalOf
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

internal data class CatalogEnvironment(
    val meals: List<MealListing> = sampleMeals,
    val isDemo: Boolean = true,
    val cached: Boolean = false,
    val onReport: (MealListing) -> Unit = {},
)
internal val LocalCatalog = staticCompositionLocalOf { CatalogEnvironment() }

internal fun publicFoodPhotoUrl(baseUrl: String, path: String?): String? {
    if (path.isNullOrBlank()) return null
    val segments = path.split('/')
    if (segments.any { it.isBlank() || it == "." || it == ".." } || path.contains('\\')) return null
    val encoded = segments.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    return "$baseUrl/storage/v1/object/public/food-photos/$encoded"
}

internal data class CatalogLoad(val meals: List<MealListing>, val skipped: List<String>)

/** Strict parse: any malformed row rejects the whole catalog. */
internal fun parseCatalog(raw: String, baseUrl: String): List<MealListing> {
    val rows = JSONArray(raw)
    return (0 until rows.length()).map { parseCatalogRow(rows.getJSONObject(it), baseUrl) }
        .also { require(it.map { meal -> meal.id }.distinct().size == it.size) }
}

/** Lenient parse for the live app: one bad row is skipped (and reported) instead of hiding every meal. */
internal fun parseCatalogLenient(raw: String, baseUrl: String): CatalogLoad {
    val rows = JSONArray(raw)
    val meals = mutableListOf<MealListing>()
    val skipped = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        val label = row.optString("id").ifBlank { "row ${i + 1}" }
        try {
            val meal = parseCatalogRow(row, baseUrl)
            if (seen.add(meal.id)) meals += meal else skipped += "$label: duplicate id"
        } catch (e: Exception) {
            skipped += "$label: ${e.message ?: e::class.java.simpleName}"
        }
    }
    return CatalogLoad(meals, skipped)
}

private fun JSONObject.intValue(name: String): Int = getDouble(name).toInt()

/** Cloud rows come from a read-only published catalog view; malformed data never becomes a listing. */
private fun parseCatalogRow(row: JSONObject, baseUrl: String): MealListing {
    val type = when (row.getString("listing_type")) {
        "meal" -> ListingType.MEAL
        "combo" -> ListingType.COMBO
        else -> error("Unsupported listing type")
    }
    val price = row.getLong("price_minor")
    require(price > 0) { "price_minor must be above 0 (centavos)" }
    // Tolerate area_distances arriving as a JSON string instead of an object.
    val distancesJson = row.optJSONObject("area_distances") ?: JSONObject(row.getString("area_distances"))
    val distances = searchAreas.mapNotNull { area ->
        if (distancesJson.has(area.id)) {
            val distance = distancesJson.getDouble(area.id).toInt()
            require(distance >= 0) { "negative distance" }
            area.id to distance
        } else null
    }.toMap()
    require(distances.isNotEmpty()) { "area_distances needs campus, gate or dorms" }
    val opens = row.intValue("opens_at")
    val closes = row.intValue("closes_at")
    require(opens in 0..1439 && closes in 0..1439 && opens != closes) { "bad opens_at/closes_at (minutes 0-1439)" }
    val point = if (!row.isNull("latitude") && !row.isNull("longitude"))
        StallLocation(row.getDouble("latitude"), row.getDouble("longitude")) else null
    val status = row.getString("price_status")
    require(status in setOf("verified", "community_reported", "needs_updating", "unconfirmed")) { "bad price_status" }
    return MealListing(
        id = row.getString("id").also { require(it.isNotBlank()) },
        name = row.getString("name").also { require(it.isNotBlank()) },
        establishment = row.getString("establishment").also { require(it.isNotBlank()) },
        priceMinor = price, teamChecked = status == "verified", sampleDistances = distances,
        opensAt = opens, closesAt = closes, location = point,
        photoUrl = publicFoodPhotoUrl(baseUrl, row.optString("photo_path").takeUnless { it.isBlank() || it == "null" }),
        listingType = type, includesDrink = row.getBoolean("includes_drink"), priceStatus = status,
        stallId = row.getString("stall_id").also { require(it.isNotBlank()) },
    )
}

internal enum class ReportKind(val apiValue: String) {
    PRICE("price_changed"), HOURS("hours_changed"), PIN("wrong_location"), CLOSED("closed")
}
internal data class MealReport(val mealId: String, val kind: ReportKind, val details: String, val proposedPrice: Long?)
internal fun validMealReport(kind: ReportKind, details: String, price: String): Boolean =
    details.trim().length in 10..1000 && (kind != ReportKind.PRICE || parseBudget(price) != null)
