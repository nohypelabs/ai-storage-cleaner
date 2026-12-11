package com.aicleaner.auth

import com.aicleaner.ai.provider.QuotaStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Account(val email: String, val name: String)

data class AuthSession(
    val token: String,
    val account: Account,
    val quota: QuotaStatus?
)

/** Server menolak login; [code] adalah kode error dari server (mis. auth_not_configured). */
class AuthException(val code: String, message: String) : Exception(message)

/**
 * Tukar ID token Google dengan sesi akun di server Beresin.
 */
class AuthClient(
    private val serverUrl: String,
    private val installId: String,
    private val appVersion: String
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun signInWithGoogle(idToken: String): AuthSession = withContext(Dispatchers.IO) {
        val request = baseRequest("/api/auth/google")
            .post(JSONObject().put("idToken", idToken).toString().toRequestBody(JSON))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw parseError(response.code, body)
            parseSession(body)
        }
    }

    /** Cabut sesi di server. Gagal jaringan diabaikan: sesi lokal tetap dihapus pemanggil. */
    suspend fun signOut(token: String) = withContext(Dispatchers.IO) {
        runCatching {
            val request = baseRequest("/api/auth/logout")
                .addHeader("Authorization", "Bearer $token")
                .post("{}".toRequestBody(JSON))
                .build()
            client.newCall(request).execute().close()
        }
        Unit
    }

    private fun baseRequest(path: String) = Request.Builder()
        .url("$serverUrl$path")
        .addHeader("X-Beresin-Install-Id", installId)
        .addHeader("X-Beresin-App-Version", appVersion)

    companion object {
        private val JSON = "application/json".toMediaType()

        fun parseSession(body: String): AuthSession {
            val json = JSONObject(body)
            val user = json.getJSONObject("user")
            val quota = json.optJSONObject("quota")?.let { q ->
                QuotaStatus(
                    remaining = q.optInt("remaining"),
                    total = q.optInt("total"),
                    isPremium = q.optBoolean("isPremium"),
                    resetAt = q.optString("resetAt").ifBlank { null }
                )
            }
            return AuthSession(
                token = json.getString("token"),
                account = Account(email = user.getString("email"), name = user.optString("name")),
                quota = quota
            )
        }

        fun parseError(status: Int, body: String): AuthException {
            val json = runCatching { JSONObject(body) }.getOrNull()
            return AuthException(
                code = json?.optString("error").orEmpty().ifBlank { "http_$status" },
                message = json?.optString("message").orEmpty().ifBlank { "Server error $status" }
            )
        }
    }
}
