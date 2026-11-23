package com.example.kanap

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.*

internal data class WalkingStep(val instruction: String, val start: Int, val end: Int)
internal data class WalkingRoute(
    val points: List<StallLocation>, val steps: List<WalkingStep>,
    val distanceMeters: Double, val durationSeconds: Double, val attribution: String,
) {
    val cumulative: List<Double> = buildList {
        add(0.0)
        points.zipWithNext().forEach { (a, b) -> add(last() + metersBetween(a, b)) }
    }
}
internal data class RouteProgress(val alongMeters: Double, val awayMeters: Double, val step: WalkingStep)

internal fun metersBetween(a: StallLocation, b: StallLocation): Double {
    val lat = Math.toRadians(b.latitude - a.latitude)
    val lon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(lat / 2).pow(2) + cos(Math.toRadians(a.latitude)) * cos(Math.toRadians(b.latitude)) * sin(lon / 2).pow(2)
    return 6_371_000 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Project onto nearby segments; avoid jumping ahead where a route crosses itself. */
internal fun routeProgress(route: WalkingRoute, point: StallLocation, previous: Double? = null): RouteProgress {
    var bestDistance = Double.POSITIVE_INFINITY
    var along = previous ?: 0.0
    val scaleX = 111_195.0 * cos(Math.toRadians(point.latitude))
    route.points.zipWithNext().forEachIndexed { i, (a, b) ->
        if (previous != null && (route.cumulative[i + 1] < previous - 25 || route.cumulative[i] > previous + 150)) return@forEachIndexed
        val ax = (a.longitude - point.longitude) * scaleX
        val ay = (a.latitude - point.latitude) * 111_195.0
        val dx = (b.longitude - a.longitude) * scaleX
        val dy = (b.latitude - a.latitude) * 111_195.0
        val t = (-(ax * dx + ay * dy) / (dx * dx + dy * dy).coerceAtLeast(0.0001)).coerceIn(0.0, 1.0)
        val distance = hypot(ax + t * dx, ay + t * dy)
        if (distance < bestDistance) {
            bestDistance = distance
            along = route.cumulative[i] + t * (route.cumulative[i + 1] - route.cumulative[i])
        }
    }
    val step = route.steps.firstOrNull { route.cumulative[it.end] > along + 4 } ?: route.steps.last()
    return RouteProgress(along, bestDistance, step)
}

internal fun usableNavigationFix(accuracy: Float, ageMillis: Long, precise: Boolean): Boolean =
    precise && accuracy.isFinite() && accuracy > 0 && accuracy <= 35 && ageMillis in 0..15_000

internal fun parseWalkingRoute(raw: String, origin: StallLocation, destination: StallLocation): WalkingRoute {
    val json = JSONObject(raw)
    val feature = json.getJSONArray("features").getJSONObject(0)
    val geometry = feature.getJSONObject("geometry")
    require(geometry.getString("type") == "LineString")
    val coords = geometry.getJSONArray("coordinates")
    require(coords.length() in 2..50_000)
    val points = (0 until coords.length()).map {
        val pair = coords.getJSONArray(it)
        StallLocation(pair.getDouble(1), pair.getDouble(0)) // GeoJSON: longitude, latitude.
    }
    require(metersBetween(origin, points.first()) <= 75 && metersBetween(destination, points.last()) <= 75)
    val properties = feature.getJSONObject("properties")
    val summary = properties.getJSONObject("summary")
    val distance = summary.getDouble("distance")
    val duration = summary.getDouble("duration")
    require(distance.isFinite() && distance in 1.0..20_000.0 && duration.isFinite() && duration in 1.0..86_400.0)
    val segments = properties.getJSONArray("segments")
    val steps = buildList<WalkingStep> {
        for (i in 0 until segments.length()) {
            val items = segments.getJSONObject(i).getJSONArray("steps")
            for (j in 0 until items.length()) {
                val item = items.getJSONObject(j)
                val indices = item.getJSONArray("way_points")
                val start = indices.getInt(0)
                val end = indices.getInt(1)
                val text = item.getString("instruction").trim()
                require(start in points.indices && end in start..points.lastIndex && text.length in 1..500)
                require(isEmpty() || start >= last().start)
                add(WalkingStep(text, start, end))
            }
        }
    }
    require(steps.isNotEmpty())
    val attribution = json.optJSONObject("metadata")?.optString("attribution").orEmpty().take(500)
    return WalkingRoute(points, steps, distance, duration, attribution).also { require(it.cumulative.last() >= 1) }
}

internal class WalkingRouteFailure(val status: Int) : IOException("Walking route unavailable ($status)")

/** The provider key stays on the server. Guest navigation does not need an account. */
internal class WalkingRouteApi(
    private val settings: SupabaseSettings?,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build(),
) {
    private companion object {
        val publicRequests = Mutex()
        var lastPublicRequestNanos: Long? = null
    }

    suspend fun route(origin: StallLocation, destination: StallLocation): WalkingRoute {
        require(metersBetween(origin, destination) <= 10_000)
        fun coordinate(p: StallLocation) = org.json.JSONArray().put(p.longitude).put(p.latitude)
        val payload = JSONObject().put("origin", coordinate(origin)).put("destination", coordinate(destination))
        val request = if (settings == null) {
            val coords = "${origin.longitude},${origin.latitude};${destination.longitude},${destination.latitude}"
            Request.Builder().url("https://routing.openstreetmap.de/routed-foot/route/v1/foot/$coords?steps=true&geometries=geojson&overview=false")
                .header("User-Agent", "KANAP-Alangilan/1.0 (https://github.com/loyditech/KANAP)").build()
        } else Request.Builder().url(settings.url + "/functions/v1/walking-route")
            .header("apikey", settings.publishableKey)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        if (settings == null) publicRequests.withLock {
            lastPublicRequestNanos?.let { previous ->
                delay((1001 - (System.nanoTime() - previous) / 1_000_000).coerceAtLeast(0))
            }
            lastPublicRequestNanos = System.nanoTime()
        }
        val raw = suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (!continuation.isCancelled) continuation.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            if (!it.isSuccessful) throw WalkingRouteFailure(it.code)
                            val body = it.body ?: throw IOException("Empty route")
                            if (body.contentLength() > 4_000_000) throw IOException("Route too large")
                            val source = body.source()
                            source.request(4_000_001)
                            if (source.buffer.size > 4_000_000) throw IOException("Route too large")
                            val text = source.readUtf8()
                            if (!continuation.isCancelled) continuation.resume(text)
                        } catch (e: Exception) { if (!continuation.isCancelled) continuation.resumeWithException(e) }
                    }
                }
            })
        }
        return withContext(Dispatchers.Default) {
            if (settings == null) parseFootRoute(raw, origin, destination) else parseWalkingRoute(raw, origin, destination)
        }
    }
}

internal fun parseFootRoute(raw: String, origin: StallLocation, destination: StallLocation): WalkingRoute {
    val json = JSONObject(raw)
    if (json.optString("code") != "Ok") throw WalkingRouteFailure(422)
    val route = json.getJSONArray("routes").getJSONObject(0)
    val segments = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
    val points = mutableListOf<StallLocation>()
    val steps = mutableListOf<WalkingStep>()
    for (i in 0 until segments.length()) {
        val segment = segments.getJSONObject(i)
        val coordinates = segment.getJSONObject("geometry").getJSONArray("coordinates")
        require(coordinates.length() > 0)
        val start = points.lastIndex.coerceAtLeast(0)
        for (j in 0 until coordinates.length()) {
            val pair = coordinates.getJSONArray(j)
            val point = StallLocation(pair.getDouble(1), pair.getDouble(0))
            if (point != points.lastOrNull()) points.add(point)
        }
        val maneuver = segment.getJSONObject("maneuver")
        val modifier = maneuver.optString("modifier")
        val road = segment.optString("name")
        val action = when (maneuver.getString("type")) {
            "depart" -> "Start walking"
            "arrive" -> "Arrive at the stall"
            "roundabout", "rotary" -> "Follow the roundabout"
            else -> if (modifier.isBlank() || modifier == "straight") "Continue straight" else "Turn $modifier"
        }
        steps.add(WalkingStep(if (road.isBlank() || maneuver.getString("type") == "arrive") action else "$action on $road", start, points.lastIndex))
    }
    if (points.size < 2 || steps.isEmpty() || metersBetween(points.first(), origin) > 75 ||
        metersBetween(points.last(), destination) > 75) throw WalkingRouteFailure(422)
    return WalkingRoute(points, steps, route.getDouble("distance"), route.getDouble("duration"), "FOSSGIS · © OpenStreetMap contributors")
}
