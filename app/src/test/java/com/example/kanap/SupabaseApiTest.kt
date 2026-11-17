package com.example.kanap

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SupabaseApiTest {
    private val settings = SupabaseSettings("https://kanap.supabase.co", "sb_publishable_test")

    @Test fun emailCodeVerificationReturnsAnExpiringUserSession() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            checkNotNull(chain.request().body).writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            assertEquals("/auth/v1/verify", chain.request().url.encodedPath)
            assertEquals("email", payload.getString("type"))
            assertEquals("student@example.com", payload.getString("email"))
            assertEquals("123456", payload.getString("token"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"access_token":"test-user-token","refresh_token":"test-refresh","expires_in":3600,"user":{"email":"student@example.com"}}""".toResponseBody()).build()
        }.build()
        val session = SupabaseApi(settings, client).verifyEmailCode(" student@example.com ", "123456")
        assertEquals("test-user-token", session.accessToken)
        assertTrue(session.expiresAt > System.currentTimeMillis())
    }

    @Test fun guestCatalogUsesApiKeyWithoutPretendingItIsASessionJwt() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("sb_publishable_test", chain.request().header("apikey"))
            assertNull(chain.request().header("Authorization"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("[]".toResponseBody()).build()
        }.build()
        assertEquals("[]", SupabaseApi(settings, client).fetchCatalog())
    }
    @Test fun signedInReportCannotSupplyApprovalOrReporterIdentity() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            assertEquals("Bearer user-session", chain.request().header("Authorization"))
            val buffer = okio.Buffer()
            checkNotNull(chain.request().body).writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            assertFalse(payload.has("status")); assertFalse(payload.has("reporter_id"))
            assertFalse(payload.has("created_at")); assertFalse(payload.has("report_day"))
            assertEquals(4510L, payload.getLong("proposed_price_minor"))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(201).message("Created")
                .body("".toResponseBody()).build()
        }.build()
        SupabaseApi(settings, client).submitReport(ReportSession("user-session", "refresh", "test@example.com", Long.MAX_VALUE),
            MealReport("meal-1", ReportKind.PRICE, "Confirmed on the menu today", 4510))
    }
    @Test fun rejectedReportDoesNotReturnFalseSuccess() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden")
                .body("{}".toResponseBody()).build()
        }.build()
        val result = runCatching {
            SupabaseApi(settings, client).submitReport(ReportSession("token", "refresh", "test@example.com", 0),
                MealReport("meal-1", ReportKind.PIN, "The pin points to the wrong street", null))
        }
        assertEquals(403, (result.exceptionOrNull() as SupabaseFailure).status)
    }
}
