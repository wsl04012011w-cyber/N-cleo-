package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "nucleo_preferences")

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val showTokenTelemetry: Boolean = true,
    val defaultMaxTokens: Int = 4096,
    val kvCacheTypeK: String = "F16",
    val kvCacheTypeV: String = "F16",
    val flashAttentionMode: String = "AUTO",
    val useJinjaTemplate: Boolean = true,
    val contextLength: Int = 8192
)

class UserPreferencesDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SHOW_TOKEN_TELEMETRY = booleanPreferencesKey("show_token_telemetry")
        val DEFAULT_MAX_TOKENS = intPreferencesKey("default_max_tokens")
        val KV_CACHE_TYPE_K = stringPreferencesKey("kv_cache_type_k")
        val KV_CACHE_TYPE_V = stringPreferencesKey("kv_cache_type_v")
        val FLASH_ATTENTION_MODE = stringPreferencesKey("flash_attention_mode")
        val USE_JINJA_TEMPLATE = booleanPreferencesKey("use_jinja_template")
        val CONTEXT_LENGTH = intPreferencesKey("context_length")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val theme = runCatching { AppThemeMode.valueOf(themeStr) }.getOrDefault(AppThemeMode.DARK)
        UserPreferences(
            themeMode = theme,
            showTokenTelemetry = prefs[Keys.SHOW_TOKEN_TELEMETRY] ?: true,
            defaultMaxTokens = prefs[Keys.DEFAULT_MAX_TOKENS] ?: 4096,
            kvCacheTypeK = prefs[Keys.KV_CACHE_TYPE_K] ?: "F16",
            kvCacheTypeV = prefs[Keys.KV_CACHE_TYPE_V] ?: "F16",
            flashAttentionMode = prefs[Keys.FLASH_ATTENTION_MODE] ?: "AUTO",
            useJinjaTemplate = prefs[Keys.USE_JINJA_TEMPLATE] ?: true,
            contextLength = (prefs[Keys.CONTEXT_LENGTH] ?: 8192).coerceIn(4096, 131072)
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setShowTokenTelemetry(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_TOKEN_TELEMETRY] = enabled }
    }

    suspend fun setDefaultMaxTokens(maxTokens: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_MAX_TOKENS] = maxTokens.coerceIn(256, 8192) }
    }

    suspend fun setEngineRuntimeSettings(
        kvCacheTypeK: String,
        kvCacheTypeV: String,
        flashAttentionMode: String,
        useJinjaTemplate: Boolean,
        contextLength: Int
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.KV_CACHE_TYPE_K] = kvCacheTypeK
            prefs[Keys.KV_CACHE_TYPE_V] = kvCacheTypeV
            prefs[Keys.FLASH_ATTENTION_MODE] = flashAttentionMode
            prefs[Keys.USE_JINJA_TEMPLATE] = useJinjaTemplate
            prefs[Keys.CONTEXT_LENGTH] = contextLength.coerceIn(4096, 131072)
        }
    }
}
