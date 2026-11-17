package com.example.kanap

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class SupabaseSettings(val url: String, val publishableKey: String) {
    init {
        require(Regex("https://[a-z0-9-]+\\.supabase\\.co").matches(url))
        require(Regex("sb_publishable_[A-Za-z0-9_-]+").matches(publishableKey))
    }
}
internal data class ReportSession(val accessToken: String, val refreshToken: String, val email: String, val expiresAt: Long)
internal class SupabaseFailure(val status: Int) : Exception("Supabase request failed ($status)")

/** Uses the documented Data/Auth REST APIs, preserving this project's Android API 24 support. */
internal class SupabaseApi(
    private val settings: SupabaseSettings,
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build(),
) {
    private suspend fun request(path: String, body: JSONObject? = null, token: String? = null): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(settings.url + path).header("apikey", settings.publishableKey)
            .header("Accept", "application/json")
        // Only a signed-in user's session JWT belongs in the Authorization header.
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (body != null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw SupabaseFailure(response.code)
            response.body?.string().orEmpty()
        }
    }

    suspend fun fetchCatalog(): String {
        val all = JSONArray()
        var offset = 0
        while (true) {
            val page = JSONArray(request("/rest/v1/catalog_meals?select=*&order=id.asc&limit=200&offset=$offset"))
            for (i in 0 until page.length()) all.put(page.getJSONObject(i))
            if (page.length() < 200) return all.toString()
            offset += 200
            require(offset < 10_000) { "Catalog exceeds pilot capacity" }
        }
    }

    suspend fun sendEmailCode(email: String) {
        request("/auth/v1/otp", JSONObject().put("email", email.trim()).put("create_user", true))
    }
    suspend fun verifyEmailCode(email: String, code: String): ReportSession = sessionFrom(
        request("/auth/v1/verify", JSONObject().put("type", "email").put("email", email.trim()).put("token", code.trim())))
    suspend fun refreshSession(session: ReportSession): ReportSession = sessionFrom(
        request("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", session.refreshToken)))
    suspend fun signOut(session: ReportSession) {
        request("/auth/v1/logout", JSONObject(), session.accessToken)
    }
    suspend fun submitReport(session: ReportSession, report: MealReport) {
        require(report.details.trim().length in 10..1000)
        require(if (report.kind == ReportKind.PRICE) (report.proposedPrice ?: 0) > 0 else report.proposedPrice == null)
        val payload = JSONObject().put("meal_id", report.mealId).put("kind", report.kind.apiValue)
            .put("details", report.details.trim())
            .put("proposed_price_minor", report.proposedPrice ?: JSONObject.NULL)
        // reporter_id, status and date are generated/enforced by Postgres, never supplied by the client.
        request("/rest/v1/meal_reports", payload, session.accessToken)
    }
    private fun sessionFrom(raw: String): ReportSession {
        val json = JSONObject(raw)
        return ReportSession(json.getString("access_token"), json.getString("refresh_token"),
            json.getJSONObject("user").getString("email"),
            System.currentTimeMillis() + json.getLong("expires_in").coerceIn(1, 86400) * 1000)
    }
}
