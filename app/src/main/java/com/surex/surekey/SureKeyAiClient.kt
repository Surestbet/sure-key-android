package com.surex.surekey

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SureKeyAiClient(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("surekey_ai_session", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun generate(action: String, text: String): String = withContext(Dispatchers.IO) {
        val token = getAccessToken()
        val body = JSONObject().put("action", action).put("text", text).toString().toRequestBody(jsonType)
        val request = Request.Builder()
            .url(BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/surekey-ai")
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val payload = runCatching { JSONObject(raw) }.getOrNull()
            if (!response.isSuccessful) {
                val message = payload?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "AI request failed (" + response.code + ")."
                throw IOException(message)
            }
            payload?.optString("text")?.takeIf { it.isNotBlank() }
                ?: throw IOException("The AI service returned an empty response.")
        }
    }

    private fun getAccessToken(): String {
        val now = System.currentTimeMillis()
        val savedToken = prefs.getString("access_token", null)
        val expiresAt = prefs.getLong("expires_at", 0L)
        if (!savedToken.isNullOrBlank() && expiresAt > now + 60_000L) return savedToken

        val refreshToken = prefs.getString("refresh_token", null)
        if (!refreshToken.isNullOrBlank()) {
            val refreshed = runCatching {
                authRequest("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refreshToken))
            }.getOrNull()
            if (refreshed != null && saveSession(refreshed)) return prefs.getString("access_token", null)!!
        }

        val created = authRequest("/auth/v1/signup", JSONObject().put("data", JSONObject()))
        if (!saveSession(created)) throw IOException("Supabase did not return a sign-in session.")
        return prefs.getString("access_token", null)!!
    }

    private fun authRequest(path: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
            .header("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            .post(payload.toString().toRequestBody(jsonType))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val result = runCatching { JSONObject(raw) }.getOrNull()
            if (!response.isSuccessful || result == null) {
                val detail = result?.optString("msg")?.takeIf { it.isNotBlank() }
                    ?: result?.optString("message")?.takeIf { it.isNotBlank() }
                if (path == "/auth/v1/signup") {
                    throw IOException(detail ?: "Enable Anonymous sign-ins in Supabase Authentication, then try SURE KEY AI again.")
                }
                throw IOException(detail ?: "Could not renew the secure AI session.")
            }
            return result
        }
    }

    private fun saveSession(session: JSONObject): Boolean {
        val access = session.optString("access_token")
        val refresh = session.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) return false
        val expiresIn = session.optLong("expires_in", 3600L)
        prefs.edit()
            .putString("access_token", access)
            .putString("refresh_token", refresh)
            .putLong("expires_at", System.currentTimeMillis() + expiresIn * 1000L)
            .apply()
        return true
    }
}
