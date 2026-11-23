package com.example.kanap

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kanap.ui.theme.KANAPTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class MealMapFlowTest {
    @get:Rule val compose = createComposeRule()
    private val preferences get() = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("kanap_local", 0)
    private val key = "stall_pin_Ate’s Food Corner"
    private var original: String? = null

    @Before fun isolatePin() {
        original = preferences.getString(key, null)
        preferences.edit().remove(key).commit()
    }
    @After fun restorePin() {
        val editor = preferences.edit()
        if (original == null) editor.remove(key) else editor.putString(key, original)
        editor.commit()
    }
    private fun results() {
        compose.setContent { KANAPTheme { KanapApp(false, 725) } }
        compose.onNodeWithTag("search_button").performClick()
    }

    @Test fun mapSwitchRetainsSearchAndReturnsToList() {
        results()
        compose.onNodeWithTag("view_map").performScrollTo().performClick()
        compose.onNodeWithTag("meal_map").assertIsDisplayed()
        compose.onNodeWithTag("walking_directions").assertIsNotEnabled()
        compose.onNodeWithTag("view_list").performClick()
        compose.onNodeWithText("Meals within ₱100").assertIsDisplayed()
        compose.onNodeWithText("Fried egg + rice").assertIsDisplayed()
    }

    @Test fun actualCoordinatesEnableDirectionsAndSurviveViewSwitch() {
        results()
        compose.onNodeWithTag("view_map").performScrollTo().performClick()
        compose.onNodeWithTag("set_stall_pin").performClick()
        compose.onNodeWithTag("enter_coordinates").performClick()
        compose.onNodeWithTag("pin_latitude").performTextReplacement("13.785")
        compose.onNodeWithTag("pin_longitude").performTextReplacement("121.073")
        compose.onNodeWithTag("confirm_coordinates").performClick()
        compose.onNodeWithTag("walking_directions").assertIsEnabled()
        compose.onNodeWithTag("walking_directions").performClick()
        if (BuildConfig.SUPABASE_URL.isBlank()) compose.onNodeWithText("Show route").performClick()
        compose.onNodeWithTag("navigation_map").assertIsDisplayed()
        compose.onNodeWithTag("close_navigation").performClick()
        compose.onNodeWithTag("view_list").performClick()
        compose.onNodeWithTag("view_map").performScrollTo().performClick()
        compose.onNodeWithTag("walking_directions").assertIsEnabled()
    }

    @Test fun invalidCoordinatesCannotBeSaved() {
        results()
        compose.onNodeWithTag("view_map").performScrollTo().performClick()
        compose.onNodeWithTag("set_stall_pin").performClick()
        compose.onNodeWithTag("enter_coordinates").performClick()
        compose.onNodeWithTag("pin_latitude").performTextReplacement("NaN")
        compose.onNodeWithTag("pin_longitude").performTextReplacement("121.073")
        compose.onNodeWithTag("confirm_coordinates").assertIsNotEnabled()
    }
}
