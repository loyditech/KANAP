package com.example.kanap

import android.os.SystemClock
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kanap.ui.theme.KANAPTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WalkingNavigationTest {
    @get:Rule val compose = createComposeRule()
    private val start = StallLocation(13.785, 121.073)
    private val end = StallLocation(13.786, 121.074)
    private fun fix() = NavigationLocationState().apply {
        permitted = true; precise = true; enabled = true; foreground = true
        elapsedMillis = SystemClock.elapsedRealtime()
        fix = NavigationFix(start, 8f, elapsedMillis)
    }
    private fun sample() = WalkingRoute(listOf(start, StallLocation(13.786, 121.073), end),
        listOf(WalkingStep("Head north", 0, 1), WalkingStep("Turn right", 1, 2), WalkingStep("Arrive", 2, 2)),
        220.0, 180.0, "openrouteservice")

    @Test fun alreadyAtStallCanFinishWithoutFetchingRoute() {
        val gps = fix()
        var closed = false
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, gps, {}, null, { closed = true }) } }
        compose.onNodeWithText("You’ve arrived").assertDoesNotExist()
        compose.runOnIdle { gps.fix = NavigationFix(end, 8f, gps.elapsedMillis) }
        compose.onNodeWithText("You’ve arrived").assertIsDisplayed()
        compose.onNodeWithTag("start_navigation").assertDoesNotExist()
        compose.onNodeWithText("View break plan").performClick()
        assertTrue(closed)
    }

    @Test fun completedWalkOffersDoneAndFinishesPlan() {
        var finished = false
        compose.setContent { KANAPTheme {
            MealDetails(sampleMeals.first(), "campus", 725, 30, 10000,
                startInPlan = true, onFinish = { finished = true }, onDismiss = {})
        } }
        compose.onNodeWithText("Your break plan").assertIsDisplayed()
        compose.onNodeWithText("Order and eat").assertExists()
        compose.onNodeWithTag("walking_directions").assertDoesNotExist()
        compose.onNodeWithTag("finish_break").performClick()
        assertTrue(finished)
    }

    @Test fun missingConnectionShowsPinWithoutPretendingToNavigate() {
        var closed = false
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, fix(), {}, null, { closed = true }) } }
        compose.onNodeWithTag("navigation_map").assertIsDisplayed()
        compose.onNodeWithTag("navigation_setup_needed").assertIsDisplayed()
        compose.onNodeWithTag("start_navigation").assertIsNotEnabled()
        compose.onNodeWithTag("close_navigation").performClick()
        assertTrue(closed)
    }
    @Test fun approximateAndStaleGpsCannotStartRoute() {
        val gps = fix().apply { precise = false }
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, gps, {}, { _, _ -> sample() }, {}) } }
        compose.onNodeWithTag("start_navigation").assertIsNotEnabled()
        compose.runOnIdle { gps.precise = true; gps.elapsedMillis += 20_000 }
        compose.onNodeWithTag("start_navigation").assertIsNotEnabled()
    }
    @Test fun previewStartStepProgressAndArrivalStayInsideApp() {
        val gps = fix()
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, gps, {}, { _, _ -> sample() }, {}) } }
        compose.waitUntil(7000) { compose.onAllNodesWithText("Start walking").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("start_navigation").performClick()
        compose.onNodeWithTag("navigation_instruction").assertTextEquals("Head north")
        // Check rendered route pixels away from the destination badge, not just Compose text.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bounds = compose.onNodeWithTag("navigation_map").fetchSemanticsNode().boundsInRoot
        var rendered: Bitmap? = null
        compose.waitUntil(15_000) {
            val frame = instrumentation.uiAutomation.takeScreenshot()
            if (frame == null) false else {
                var orangePixels = 0
                val left = (bounds.center.x - bounds.width * 0.1f).toInt().coerceAtLeast(0)
                val right = (bounds.center.x + bounds.width * 0.1f).toInt().coerceAtMost(frame.width - 1)
                val top = (bounds.top + bounds.height * 0.1f).toInt().coerceAtLeast(0)
                val bottom = (bounds.bottom - bounds.height * 0.1f).toInt().coerceAtMost(frame.height - 1)
                for (y in top..bottom step 2) for (x in left..right step 2) {
                    if (frame.getPixel(x, y) and 0x00FFFFFF == 0x00C2410C) orangePixels++
                }
                if (orangePixels > 60) { rendered = frame; true } else { frame.recycle(); false }
            }
        }
        // This screenshot uses a synthetic test route, never a published stall location.
        rendered?.let { image ->
            instrumentation.targetContext.cacheDir.resolve("kanap-navigation-simulation.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            image.recycle()
        }
        compose.runOnIdle { gps.fix = NavigationFix(StallLocation(13.786, 121.073), 8f, gps.elapsedMillis + 1); gps.elapsedMillis += 1 }
        compose.onNodeWithTag("navigation_instruction").assertTextEquals("Turn right")
        compose.runOnIdle { gps.elapsedMillis += 20_000 }
        compose.onNodeWithTag("navigation_instruction").assertDoesNotExist()
        compose.runOnIdle { gps.fix = NavigationFix(end, 8f, gps.elapsedMillis + 1); gps.elapsedMillis += 1 }
        compose.onNodeWithText("You are near the stall. Check the entrance.").assertIsDisplayed()
        compose.onNodeWithTag("stop_navigation").assertDoesNotExist()
    }
    @Test fun routeFailureDoesNotOfferStartWalking() {
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, fix(), {}, { _, _ -> throw WalkingRouteFailure(422) }, {}) } }
        compose.onNodeWithText("No walking route found near these pins. Check the stall entrance location.").assertIsDisplayed()
        compose.onNodeWithText("Start walking").assertDoesNotExist()
    }

    @Test fun threeOffRouteFixesRerouteWithoutOpeningAnotherApp() {
        val gps = fix()
        var clock = SystemClock.elapsedRealtime()
        var requests = 0
        compose.setContent { KANAPTheme {
            WalkingNavigationContent(end, gps, {}, { origin, _ ->
                requests++
                sample().copy(points = listOf(origin, StallLocation(13.786, 121.073), end))
            }, {}, elapsedRealtime = { clock })
        } }
        compose.onNodeWithTag("start_navigation").performClick()
        compose.onNodeWithTag("navigation_instruction").assertIsDisplayed()
        clock += 31_000
        repeat(3) { index ->
            compose.runOnIdle {
                gps.elapsedMillis += 2000
                gps.fix = NavigationFix(StallLocation(13.784 - index * 0.00001, 121.072), 8f, gps.elapsedMillis)
            }
            compose.waitForIdle()
        }
        compose.runOnIdle { assertEquals(2, requests) }
        compose.onNodeWithTag("stop_navigation").assertIsDisplayed()
        compose.onNodeWithTag("stop_navigation").performClick()
        compose.onNodeWithTag("stop_navigation").assertDoesNotExist()
    }

    @Test fun returningFromBackgroundRequiresRestartingGuidance() {
        val gps = fix()
        compose.setContent { KANAPTheme { WalkingNavigationContent(end, gps, {}, { _, _ -> sample() }, {}) } }
        compose.onNodeWithTag("start_navigation").performClick()
        compose.onNodeWithTag("stop_navigation").assertIsDisplayed()
        compose.runOnIdle { gps.foreground = false }
        compose.onNodeWithTag("stop_navigation").assertDoesNotExist()
        compose.onNodeWithTag("start_navigation").assertIsNotEnabled()
        compose.runOnIdle { gps.foreground = true }
        compose.onNodeWithText("Start walking").assertIsDisplayed()
        compose.onNodeWithTag("stop_navigation").assertDoesNotExist()
    }
}
