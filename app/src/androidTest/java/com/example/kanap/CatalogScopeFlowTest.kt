package com.example.kanap

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.kanap.ui.theme.KANAPTheme
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test

class CatalogScopeFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun mealDetailsOmitsReportAction() {
        compose.setContent { KANAPTheme { KanapApp(false, 725) } }
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithTag("meal_egg").performScrollTo().performClick()
        compose.onNodeWithTag("report_meal").assertDoesNotExist()
        compose.onNodeWithTag("submit_report").assertDoesNotExist()
    }

    @Test fun pickerHighlightsAnEligibleMealAndOpensDetails() {
        compose.setContent { KANAPTheme { KanapApp(false, 725) } }
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithTag("pick_meal").performScrollTo().performClick()
        compose.onNodeWithText("Your pick").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("View meal details").performScrollTo().performClick()
        compose.onNodeWithTag("close_details").assertExists()
    }

    @Test fun sharedCatalogHasNoGuestPinEditor() {
        compose.setContent { KANAPTheme {
            CompositionLocalProvider(LocalCatalog provides CatalogEnvironment(sampleMeals, isDemo = false)) {
                KanapApp(false, 725)
            }
        } }
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithTag("view_map").performScrollTo().performClick()
        compose.onNodeWithTag("set_stall_pin").assertDoesNotExist()
        compose.onNodeWithTag("view_list").performClick()
        compose.onNodeWithTag("meal_egg").performScrollTo().performClick()
        compose.onNodeWithTag("detail_set_pin").assertDoesNotExist()
        compose.onNodeWithText("Meal price only · drinks and extras excluded unless listed.").performScrollTo().assertIsDisplayed()
    }

    @Test fun emptySharedCatalogIsDifferentFromFilteredResults() {
        compose.setContent { KANAPTheme {
            CompositionLocalProvider(LocalCatalog provides CatalogEnvironment(emptyList(), isDemo = false)) {
                KanapApp(false, 725)
            }
        } }
        compose.onNodeWithTag("search_button").performClick()
        compose.onNodeWithText("No published meals in this area yet. Try another area or check again later.").assertIsDisplayed()
    }

    @Test fun reportAcknowledgesPendingReviewOnlyAfterServerAcceptsIt() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(201).message("Created")
                .body("".toResponseBody()).build()
        }.build()
        val api = SupabaseApi(SupabaseSettings("https://kanap.supabase.co", "sb_publishable_test"), client)
        compose.setContent { KANAPTheme {
            CommunityReportDialog(sampleMeals[1], api,
                ReportSession("test-session", "refresh", "student@example.com", Long.MAX_VALUE), {}, {})
        } }
        compose.onNodeWithTag("report_price").performScrollTo().performTextReplacement("45")
        compose.onNodeWithTag("report_details").performScrollTo().performTextReplacement("Checked the posted menu this afternoon")
        compose.onNodeWithTag("submit_report").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("report_pending_notice").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Report received · pending team review. The official listing has not changed.").assertIsDisplayed()
    }
}
