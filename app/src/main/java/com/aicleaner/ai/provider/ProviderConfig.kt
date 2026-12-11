package com.aicleaner.ai.provider

import android.content.SharedPreferences

/**
 * Pengaturan AI yang tersimpan. Dipakai layar chat dan pemeriksaan terjadwal, supaya keduanya
 * bicara ke model yang sama dengan identitas yang sama.
 */
data class ProviderConfig(
    val providerType: String,
    val apiKey: String,
    val model: String,
    val baseUrl: String,
    val installId: String,
    val premiumToken: String,
    val sessionToken: String,
    val appVersion: String
) {
    /** False kalau provider ini butuh API key tapi belum diisi. */
    val usable: Boolean get() = providerType == "mimo" || apiKey.isNotBlank()

    fun create(turnId: String): AIProvider = when (providerType) {
        "mimo" -> ServerProvider(
            serverUrl = baseUrl,
            provider = "", // server yang memilih model (DEFAULT_PROVIDER)
            installId = installId,
            premiumToken = premiumToken,
            sessionToken = sessionToken,
            turnId = turnId,
            appVersion = appVersion,
            name = "Beresin MiMo"
        )
        "openai" -> OpenAICompatibleProvider(
            baseUrl = "https://api.openai.com/v1",
            apiKey = apiKey,
            model = model.ifBlank { "gpt-4o" },
            name = "OpenAI"
        )
        "deepseek" -> OpenAICompatibleProvider(
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = apiKey,
            model = model.ifBlank { "deepseek-chat" },
            name = "DeepSeek"
        )
        "claude" -> ClaudeProvider(
            apiKey = apiKey,
            model = model.ifBlank { "claude-sonnet-4-20250514" }
        )
        else -> OpenAICompatibleProvider(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            name = providerType
        )
    }

    companion object {
        const val PREFS_NAME = "beresin_prefs"
        const val KEY_API_KEY = "api_key"
        const val KEY_PROVIDER = "api_provider"
        const val KEY_MODEL = "api_model"
        const val KEY_BASE_URL = "api_base_url"
        const val KEY_INSTALL_ID = "install_id"
        const val KEY_PREMIUM_TOKEN = "premium_token"
        const val KEY_SESSION_TOKEN = "session_token"

        fun normalizeServerUrl(url: String): String = url.trim().removeSuffix("/v1").removeSuffix("/")

        fun fromPrefs(prefs: SharedPreferences, defaultServerUrl: String, appVersion: String): ProviderConfig {
            val type = prefs.getString(KEY_PROVIDER, "mimo") ?: "mimo"
            val savedUrl = prefs.getString(KEY_BASE_URL, "").orEmpty()
            return ProviderConfig(
                providerType = type,
                apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
                model = prefs.getString(KEY_MODEL, "").orEmpty(),
                baseUrl = if (type == "mimo") normalizeServerUrl(savedUrl.ifBlank { defaultServerUrl }) else savedUrl,
                installId = prefs.getString(KEY_INSTALL_ID, "").orEmpty(),
                premiumToken = prefs.getString(KEY_PREMIUM_TOKEN, "").orEmpty(),
                sessionToken = prefs.getString(KEY_SESSION_TOKEN, "").orEmpty(),
                appVersion = appVersion
            )
        }
    }
}
