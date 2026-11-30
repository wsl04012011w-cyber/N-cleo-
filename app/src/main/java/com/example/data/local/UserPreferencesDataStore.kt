package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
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
    val flashAttentionMode: String = "ENABLED",
    val useJinjaTemplate: Boolean = true,
    val contextLength: Int = 8192,
    val threadCountOverride: Int = 0,
    val pinBigCoresAffinity: Boolean = true,
    val useExtraBufts: Boolean = true,
    val useMlock: Boolean = false,
    val useMmap: Boolean = true,
    val backendMode: String = "CPU",
    val streamingUpdateIntervalMs: Int = 1000,
    val draftSystemPrompt: String = "",
    val draftTemperature: Float = 0.7f,
    val draftTopP: Float = 0.9f,
    val draftTopK: Int = 40,
    val draftRepeatPenalty: Float = 1.1f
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
        val THREAD_COUNT_OVERRIDE = intPreferencesKey("thread_count_override")
        val PIN_BIG_CORES_AFFINITY = booleanPreferencesKey("pin_big_cores_affinity")
        val USE_EXTRA_BUFTS = booleanPreferencesKey("use_extra_bufts")
        val USE_MLOCK = booleanPreferencesKey("use_mlock")
        val USE_MMAP = booleanPreferencesKey("use_mmap")
        val BACKEND_MODE = stringPreferencesKey("backend_mode")
        val STREAMING_UPDATE_INTERVAL_MS = intPreferencesKey("streaming_update_interval_ms")
        val DRAFT_SYSTEM_PROMPT = stringPreferencesKey("draft_system_prompt")
        val DRAFT_TEMPERATURE = floatPreferencesKey("draft_temperature")
        val DRAFT_TOP_P = floatPreferencesKey("draft_top_p")
        val DRAFT_TOP_K = intPreferencesKey("draft_top_k")
        val DRAFT_REPEAT_PENALTY = floatPreferencesKey("draft_repeat_penalty")
        val MODEL_LOAD_IN_PROGRESS = booleanPreferencesKey("model_load_in_progress")
        val MODEL_RECOVERY_MODE = booleanPreferencesKey("model_recovery_mode")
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
            flashAttentionMode = prefs[Keys.FLASH_ATTENTION_MODE] ?: "ENABLED",
            useJinjaTemplate = prefs[Keys.USE_JINJA_TEMPLATE] ?: true,
            contextLength = (prefs[Keys.CONTEXT_LENGTH] ?: 8192).coerceIn(4096, 131072),
            threadCountOverride = (prefs[Keys.THREAD_COUNT_OVERRIDE] ?: 0).coerceIn(0, 16),
            pinBigCoresAffinity = prefs[Keys.PIN_BIG_CORES_AFFINITY] ?: true,
            useExtraBufts = prefs[Keys.USE_EXTRA_BUFTS] ?: true,
            useMlock = prefs[Keys.USE_MLOCK] ?: false,
            useMmap = prefs[Keys.USE_MMAP] ?: true,
            backendMode = (prefs[Keys.BACKEND_MODE] ?: "CPU").uppercase().let { if (it == "GPU") "GPU" else "CPU" },
            streamingUpdateIntervalMs = (prefs[Keys.STREAMING_UPDATE_INTERVAL_MS] ?: 1000).coerceIn(100, 10_000),
            draftSystemPrompt = prefs[Keys.DRAFT_SYSTEM_PROMPT] ?: "",
            draftTemperature = (prefs[Keys.DRAFT_TEMPERATURE] ?: 0.7f).coerceIn(0f, 2f),
            draftTopP = (prefs[Keys.DRAFT_TOP_P] ?: 0.9f).coerceIn(0.1f, 1f),
            draftTopK = (prefs[Keys.DRAFT_TOP_K] ?: 40).coerceIn(1, 100),
            draftRepeatPenalty = (prefs[Keys.DRAFT_REPEAT_PENALTY] ?: 1.1f).coerceIn(1f, 1.5f)
        )
    }

    /**
     * Durable crash marker: if the process dies inside native model loading, this
     * remains true and the next launch can skip eager preload.
     */
    suspend fun beginModelLoadAttempt() {
        context.dataStore.edit { it[Keys.MODEL_LOAD_IN_PROGRESS] = true }
    }

    suspend fun finishModelLoadAttempt(success: Boolean) {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.MODEL_LOAD_IN_PROGRESS)
            if (success) {
                prefs.remove(Keys.MODEL_RECOVERY_MODE)
            } else {
                prefs[Keys.MODEL_RECOVERY_MODE] = true
                prefs[Keys.USE_MLOCK] = false
            }
        }
    }

    suspend fun consumeInterruptedModelLoad(): Boolean {
        var recoveryRequired = false
        context.dataStore.edit { prefs ->
            if (prefs[Keys.MODEL_LOAD_IN_PROGRESS] == true) {
                prefs[Keys.MODEL_RECOVERY_MODE] = true
            }
            prefs.remove(Keys.MODEL_LOAD_IN_PROGRESS)
            recoveryRequired = prefs[Keys.MODEL_RECOVERY_MODE] == true
            if (recoveryRequired) {
                // MLock can keep too many pages resident after a failed load.
                prefs[Keys.USE_MLOCK] = false
            }
        }
        return recoveryRequired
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

    suspend fun setDraftGenerationSettings(
        systemPrompt: String,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DRAFT_SYSTEM_PROMPT] = systemPrompt
            prefs[Keys.DRAFT_TEMPERATURE] = temperature.coerceIn(0f, 2f)
            prefs[Keys.DRAFT_TOP_P] = topP.coerceIn(0.1f, 1f)
            prefs[Keys.DRAFT_TOP_K] = topK.coerceIn(1, 100)
            prefs[Keys.DRAFT_REPEAT_PENALTY] = repeatPenalty.coerceIn(1f, 1.5f)
        }
    }

    suspend fun setStreamingUpdateIntervalMs(intervalMs: Int) {
        context.dataStore.edit {
            it[Keys.STREAMING_UPDATE_INTERVAL_MS] = intervalMs.coerceIn(100, 10_000)
        }
    }

    suspend fun setEngineRuntimeSettings(
        kvCacheTypeK: String,
        kvCacheTypeV: String,
        flashAttentionMode: String,
        useJinjaTemplate: Boolean,
        contextLength: Int,
        threadCountOverride: Int = 0,
        pinBigCoresAffinity: Boolean = true,
        useExtraBufts: Boolean = true,
        useMlock: Boolean = false,
        useMmap: Boolean = true,
        backendMode: String = "CPU"
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.KV_CACHE_TYPE_K] = kvCacheTypeK
            prefs[Keys.KV_CACHE_TYPE_V] = kvCacheTypeV
            prefs[Keys.FLASH_ATTENTION_MODE] = flashAttentionMode
            prefs[Keys.USE_JINJA_TEMPLATE] = useJinjaTemplate
            prefs[Keys.CONTEXT_LENGTH] = contextLength.coerceIn(4096, 131072)
            prefs[Keys.THREAD_COUNT_OVERRIDE] = threadCountOverride.coerceIn(0, 16)
            prefs[Keys.PIN_BIG_CORES_AFFINITY] = pinBigCoresAffinity
            prefs[Keys.USE_EXTRA_BUFTS] = useExtraBufts
            prefs[Keys.USE_MLOCK] = useMlock
            prefs[Keys.USE_MMAP] = useMmap
            prefs[Keys.BACKEND_MODE] = if (backendMode.equals("GPU", ignoreCase = true)) "GPU" else "CPU"
        }
    }
}
