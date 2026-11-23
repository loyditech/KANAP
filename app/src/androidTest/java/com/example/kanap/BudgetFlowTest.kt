package com.example.kanap

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import com.example.kanap.ui.theme.KANAPTheme
import org.junit.Rule
import org.junit.Test

class BudgetFlowTest {
    @get:Rule val compose = createComposeRule()

    private fun openApp(intro: Boolean = false) {
        compose.setContent { KANAPTheme { KanapApp(startWithOnboarding = intro, clockMinutes = 725) } }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "ui-review")
        directory.mkdirs()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test fun collectedMenuFiltersByStallAndBudget() {
        compose.setContent { KANAPTheme { KanapApp(false, 725, collected = true) } }
        compose.onNodeWithTag("quick_50").performClick()
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Meals within ₱50").assertIsDisplayed()
        compose.onNodeWithTag("sort_BEST_FIT").performClick()
        compose.onNodeWithText("Chicken only").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Chicken with rice").assertDoesNotExist()
        compose.onNodeWithText("Best fit").assertIsDisplayed()
    }

    @Test fun quantityUpdatesTotalAndRemainingBudget() {
        compose.setContent { KANAPTheme { KanapApp(false, 725, collected = true) } }
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithTag("sort_BEST_FIT").performClick()
        compose.onNodeWithText("Corndog").performScrollTo().performClick()
        compose.onNodeWithText("+").performClick()
        compose.onNodeWithText("Total ₱90").assertIsDisplayed()
        compose.onNodeWithText("₱10 left from ₱100").assertIsDisplayed()
        compose.onNodeWithText("+").assertIsNotEnabled()
    }

    @Test fun budgetSearchShowsAffordableResults() {
        openApp()
        capture("home")
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Meals within ₱100").assertIsDisplayed()
        compose.onNodeWithText("Fried egg + rice").assertIsDisplayed()
        capture("results")
    }

    @Test fun emptyStateRaisesBudgetOnlyAfterExplicitTap() {
        openApp()
        compose.onNodeWithTag("budget_input").performTextReplacement("25")
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Nothing within ₱25 yet").assertIsDisplayed()
        capture("empty")
        compose.onNodeWithTag("try_budget").performClick()
        compose.onNodeWithText("Meals within ₱50").assertIsDisplayed()
    }

    @Test fun invalidBudgetStaysOnHomeWithFeedback() {
        openApp()
        compose.onNodeWithTag("budget_input").performTextReplacement("0")
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Enter an amount greater than zero, with up to 2 decimal places.").assertIsDisplayed()
        compose.onNodeWithTag("search_button").assertIsDisplayed()
    }

    @Test fun choosingAreaKeepsBudget() {
        openApp()
        compose.onNodeWithTag("budget_input").performTextReplacement("75")
        compose.onNodeWithTag("change_area").performScrollTo().performClick()
        compose.onNodeWithTag("area_dorms").performScrollTo().performClick()
        capture("area")
        compose.onNodeWithTag("continue_area").performClick()
        compose.onNodeWithTag("budget_input").assertTextEquals("75")
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Fits your 30 min break · Dormitory area").assertIsDisplayed()
    }

    @Test fun onboardingCanBeSkippedWithoutAnAccount() {
        openApp(intro = true)
        compose.onNodeWithText("How KANAP works").assertIsDisplayed()
        capture("onboarding")
        compose.onNodeWithTag("skip_intro").performClick()
        compose.onNodeWithTag("budget_input").assertIsDisplayed()
    }

    @Test fun customDurationIsAppliedOnlyWhenConfirmed() {
        openApp()
        compose.onNodeWithTag("custom_time").performScrollTo().performClick()
        compose.onNodeWithTag("edit_duration").performClick()
        compose.onNodeWithTag("custom_minutes").performTextReplacement("120")
        capture("custom-time")
        compose.onNodeWithTag("confirm_time").performScrollTo().performClick()
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Fits your 120 min break · Campus area").assertIsDisplayed()
    }

    @Test fun customDurationCanBeCancelled() {
        openApp()
        compose.onNodeWithTag("custom_time").performScrollTo().performClick()
        compose.onNodeWithTag("edit_duration").performClick()
        compose.onNodeWithTag("custom_minutes").performTextReplacement("120")
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("Fits your 30 min break · Campus area").assertIsDisplayed()
    }

    @Test fun invalidCustomDurationCannotBeConfirmed() {
        openApp()
        compose.onNodeWithTag("custom_time").performScrollTo().performClick()
        compose.onNodeWithTag("edit_duration").performClick()
        compose.onNodeWithTag("custom_minutes").performTextReplacement("241")
        compose.onNodeWithTag("confirm_time").assertIsNotEnabled()
    }

    @Test fun shortBreakCanBeRecoveredWithoutRaisingBudget() {
        openApp()
        compose.onNodeWithTag("time_15").performScrollTo().performClick()
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("No matching meals within ₱100").assertIsDisplayed()
        compose.onNodeWithTag("clear_filters").performScrollTo().performClick()
        compose.onNodeWithText("Meals within ₱100").assertIsDisplayed()
        compose.onNodeWithText("Fishball cup (10 pcs)").assertIsDisplayed()
    }

    @Test fun mealCardOpensEstimatedTimeline() {
        openApp()
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithTag("meal_egg").performScrollTo().performClick()
        capture("details")
        compose.onNodeWithTag("plan_break").performClick()
        compose.onNodeWithText("Your break plan").assertIsDisplayed()
        compose.onNodeWithText("12:26 PM").performScrollTo().assertIsDisplayed()
        capture("break-plan")
        compose.onNodeWithTag("close_details").performScrollTo().performClick()
        compose.onNodeWithText("Meals within ₱100").assertIsDisplayed()
    }
}
