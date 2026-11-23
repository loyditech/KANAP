package com.example.kanap

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WalkingRouteTest {
    private val origin = StallLocation(13.785, 121.073)
    private val corner = StallLocation(13.786, 121.073)
    private val destination = StallLocation(13.786, 121.074)
    private fun fixture() = """{
      "features":[{"geometry":{"type":"LineString","coordinates":[[121.073,13.785],[121.073,13.786],[121.074,13.786]]},
      "properties":{"summary":{"distance":220,"duration":180},"segments":[{"steps":[
      {"instruction":"Head north","way_points":[0,1]},
      {"instruction":"Turn right","way_points":[1,2]},
      {"instruction":"Arrive","way_points":[2,2]}]}]}}],
      "metadata":{"attribution":"openrouteservice | OpenStreetMap contributors"}}
    """.trimIndent()
    private fun route() = parseWalkingRoute(fixture(), origin, destination)

    @Test fun publicFootRouterJoinsStepsAtSharedCorners() {
        val json = """{"code":"Ok","routes":[{"distance":220,"duration":180,"legs":[{"steps":[
            {"geometry":{"coordinates":[[121.073,13.785],[121.073,13.786]]},"maneuver":{"type":"depart"},"name":"Gate Road"},
            {"geometry":{"coordinates":[[121.073,13.786],[121.074,13.786]]},"maneuver":{"type":"turn","modifier":"right"},"name":"Campus Road"},
            {"geometry":{"coordinates":[[121.074,13.786],[121.074,13.786]]},"maneuver":{"type":"arrive"},"name":""}
        ]}]}]}"""
        val route = parseFootRoute(json, origin, destination)
        assertEquals(listOf(origin, corner, destination), route.points)
        assertEquals(WalkingStep("Turn right on Campus Road", 1, 2), route.steps[1])
        assertThrows(WalkingRouteFailure::class.java) { parseFootRoute(json, StallLocation(14.0, 121.0), destination) }
    }

    @Test fun readsLongitudeFirstAndKeepsRoadInstructions() {
        val route = route()
        assertEquals(origin, route.points.first())
        assertEquals(destination, route.points.last())
        assertEquals(3, route.steps.size)
        assertEquals(220.0, route.distanceMeters, 0.01)
        assertTrue(route.cumulative.last() in 210.0..225.0)
    }
    @Test fun refusesDistantSnappedEndpoints() {
        assertThrows(IllegalArgumentException::class.java) { parseWalkingRoute(fixture(), StallLocation(14.0, 121.0), destination) }
        assertThrows(IllegalArgumentException::class.java) { parseWalkingRoute(fixture(), origin, StallLocation(14.0, 121.0)) }
    }
    @Test fun refusesMalformedGeometryAndStepIndices() {
        assertThrows(IllegalArgumentException::class.java) { parseWalkingRoute(fixture().replace("LineString", "Polygon"), origin, destination) }
        assertThrows(IllegalArgumentException::class.java) { parseWalkingRoute(fixture().replace("[1,2]", "[1,9]"), origin, destination) }
        assertThrows(IllegalArgumentException::class.java) { parseWalkingRoute(fixture().replace("\"distance\":220", "\"distance\":-1"), origin, destination) }
    }
    @Test fun onlyFreshPreciseFixesCanGuide() {
        assertTrue(usableNavigationFix(12f, 2000, true))
        assertFalse(usableNavigationFix(12f, 2000, false))
        assertFalse(usableNavigationFix(36f, 2000, true))
        assertFalse(usableNavigationFix(12f, 15001, true))
        assertFalse(usableNavigationFix(12f, -1, true))
        assertFalse(usableNavigationFix(Float.NaN, 0, true))
        assertFalse(usableNavigationFix(0f, 0, true))
    }
    @Test fun followsSegmentsAndChangesInstructionAtCorner() {
        val route = route()
        val first = routeProgress(route, StallLocation(13.7855, 121.073), 0.0)
        assertEquals("Head north", first.step.instruction)
        assertEquals(55.6, first.alongMeters, 1.0)
        assertEquals(0.0, first.awayMeters, 1.0)
        val next = routeProgress(route, corner, first.alongMeters)
        assertEquals("Turn right", next.step.instruction)
        val finish = routeProgress(route, destination, next.alongMeters)
        assertEquals("Arrive", finish.step.instruction)
        assertEquals(route.cumulative.last(), finish.alongMeters, 1.0)
    }
    @Test fun measuresDeviationFromPathRatherThanStallDistance() {
        val away = routeProgress(route(), StallLocation(13.7855, 121.072), 30.0)
        assertTrue(away.awayMeters > 100)
    }
    @Test fun guestRequestUsesProxyWithPublishableHeaderAndNoUserToken() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("https://example.supabase.co/functions/v1/walking-route", request.url.toString())
            assertEquals("sb_publishable_example", request.header("apikey"))
            assertNull(request.header("Authorization"))
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            assertEquals(origin.longitude, payload.getJSONArray("origin").getDouble(0), 0.000001)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(fixture().toResponseBody()).build()
        }.build()
        assertEquals(destination, WalkingRouteApi(SupabaseSettings("https://example.supabase.co", "sb_publishable_example"), client)
            .route(origin, destination).points.last())
    }
    @Test fun quotaFailureNeverBecomesStraightLineRoute() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(429).message("Limited")
                .body("{}".toResponseBody()).build()
        }.build()
        try {
            WalkingRouteApi(SupabaseSettings("https://example.supabase.co", "sb_publishable_example"), client).route(origin, destination)
            fail("Expected a quota failure")
        } catch (e: WalkingRouteFailure) { assertEquals(429, e.status) }
    }
}
