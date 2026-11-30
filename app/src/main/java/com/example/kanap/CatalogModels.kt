package com.example.kanap

import androidx.compose.runtime.staticCompositionLocalOf
import java.net.URLEncoder
import org.json.JSONArray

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

/** Cloud rows come from a read-only published catalog view; malformed data never becomes a listing. */
internal fun parseCatalog(raw: String, baseUrl: String): List<MealListing> {
    val rows = JSONArray(raw)
    return (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        val type = when (row.getString("listing_type")) {
            "meal" -> ListingType.MEAL
            "combo" -> ListingType.COMBO
            else -> error("Unsupported listing type")
        }
        val price = row.getLong("price_minor")
        require(price > 0)
        val distancesJson = row.getJSONObject("area_distances")
        val distances = searchAreas.mapNotNull { area ->
            if (distancesJson.has(area.id)) {
                val distance = distancesJson.getInt(area.id)
                require(distance >= 0)
                area.id to distance
            } else null
        }.toMap()
        require(distances.isNotEmpty())
        val opens = row.getInt("opens_at")
        val closes = row.getInt("closes_at")
        require(opens in 0..1439 && closes in 0..1439 && opens != closes)
        val point = if (!row.isNull("latitude") && !row.isNull("longitude"))
            StallLocation(row.getDouble("latitude"), row.getDouble("longitude")) else null
        val status = row.getString("price_status")
        require(status in setOf("verified", "community_reported", "needs_updating", "unconfirmed"))
        MealListing(
            id = row.getString("id").also { require(it.isNotBlank()) },
            name = row.getString("name").also { require(it.isNotBlank()) },
            establishment = row.getString("establishment").also { require(it.isNotBlank()) },
            priceMinor = price, teamChecked = status == "verified", sampleDistances = distances,
            opensAt = opens, closesAt = closes, location = point,
            photoUrl = publicFoodPhotoUrl(baseUrl, row.optString("photo_path").takeUnless { it.isBlank() || it == "null" }),
            listingType = type, includesDrink = row.getBoolean("includes_drink"), priceStatus = status, lastCheckedDate = priceCheckDate(row.optString("last_confirmed_at")),
            stallId = row.getString("stall_id").also { require(it.isNotBlank()) },
        )
    }.also { require(it.map { meal -> meal.id }.distinct().size == it.size) }
}

internal enum class ReportKind(val apiValue: String) {
    PRICE("price_changed"), HOURS("hours_changed"), PIN("wrong_location"), CLOSED("closed")
}
internal data class MealReport(val mealId: String, val kind: ReportKind, val details: String, val proposedPrice: Long?)
internal fun validMealReport(kind: ReportKind, details: String, price: String): Boolean =
    details.trim().length in 10..1000 && (kind != ReportKind.PRICE || parseBudget(price) != null)

internal fun priceCheckDate(timestamp: String): String? {
    val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
    format.isLenient = false
    val date = try {
        format.parse(timestamp.replace(Regex("""\.\d+(?=Z|[+-])"""), ""))
    } catch (_: java.text.ParseException) {
        null
    } ?: return null
    return java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("Asia/Manila")
    }.format(date)
}