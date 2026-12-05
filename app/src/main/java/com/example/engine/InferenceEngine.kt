package com.example.engine

import com.example.data.local.MessageEntity
import com.example.data.local.ModelSlotEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

enum class EngineState(val labelPtBr: String) {
    READY_STRUCTURAL("Modo Estrutural"),
    UNCONFIGURED("Engine não conectada"),
    INITIALIZING("Inicializando motor..."),
    READY("Pronto para inferência"),
    GENERATING("Gerando resposta..."),
    ERROR("Erro no motor")
}

enum class KvCacheType(val id: String, val label: String) {
    F16("F16", "F16"),
    Q8_0("Q8_0", "Q8_0"),
    Q5_1("Q5_1", "Q5_1"),
    Q5_0("Q5_0", "Q5_0"),
    Q4_1("Q4_1", "Q4_1"),
    Q4_0("Q4_0", "Q4_0")
}

enum class FlashAttentionMode(val id: String, val label: String) {
    AUTO("AUTO", "Auto"),
    ENABLED("ENABLED", "Ativado"),
    DISABLED("DISABLED", "Desativado")
}

data class EngineRuntimeConfig(
    val kvCacheTypeK: String = KvCacheType.F16.id,
    val kvCacheTypeV: String = KvCacheType.F16.id,
    val flashAttentionMode: String = FlashAttentionMode.ENABLED.id,
    val useJinjaTemplate: Boolean = true,
    val contextLength: Int = 8192,
    val threadCountOverride: Int = 0, // 0 = auto (núcleos grandes)
    val pinBigCoresAffinity: Boolean = true,
    val useExtraBufts: Boolean = true,
    val useMlock: Boolean = false
)

enum class ContextAdaptationPhase {
    ADAPTING,
    ADAPTED,
    COMPRESSING,
    COMPRESSED
}

data class ContextAdaptationNotice(
    val phase: ContextAdaptationPhase,
    val message: String,
    val adaptedContextTokens: Int? = null
)

fun formatContextTokensLabel(tokens: Int): String {
    val safe = tokens.coerceAtLeast(1024)
    return if (safe % 1024 == 0) {
        "${safe / 1024}K"
    } else {
        "${(safe / 1024f).toInt()}K"
    }
}

const val MIN_STREAMING_UPDATE_INTERVAL_MS = 100L
const val MAX_STREAMING_UPDATE_INTERVAL_MS = 10_000L
const val DEFAULT_STREAMING_UPDATE_INTERVAL_MS = 1000L

val STREAMING_INTERVAL_STEPS_MS = listOf(
    100L, 200L, 300L, 500L, 750L, 1000L,
    1500L, 2000L, 3000L, 4000L, 5000L,
    6000L, 7000L, 8000L, 9000L, 10_000L
)

fun clampStreamingUpdateIntervalMs(intervalMs: Long): Long =
    intervalMs.coerceIn(MIN_STREAMING_UPDATE_INTERVAL_MS, MAX_STREAMING_UPDATE_INTERVAL_MS)

fun formatStreamingIntervalLabel(intervalMs: Long): String {
    val safe = clampStreamingUpdateIntervalMs(intervalMs)
    return when {
        safe < 1000L -> "$safe ms"
        safe % 1000L == 0L -> "${safe / 1000L} s"
        else -> String.format(java.util.Locale.US, "%.1f s", safe / 1000f)
    }
}

data class ChatAttachment(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val mimeType: String,
    val uriString: String,
    val isImage: Boolean,
    val sizeBytes: Long = 0L
)

data class GenerationParameters(
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.1f,
    val maxTokens: Int = 4096
)

data class ThinkingCapability(
    val supportedModes: List<String> = emptyList(),
    val defaultMode: String = "off"
) {
    val isSupported: Boolean get() = supportedModes.isNotEmpty()
}

data class PromptProcessingProgress(
    val processedTokens: Int,
    val totalTokens: Int,
    val phaseLabel: String = "Processando prompt"
) {
    val percent: Int
        get() = if (totalTokens > 0) ((processedTokens * 100) / totalTokens).coerceIn(0, 100) else 0
}

data class InferenceRequest(
    val conversationId: String,
    val assistantName: String,
    val systemPrompt: String,
    val history: List<MessageEntity>,
    val userPrompt: String,
    val attachments: List<ChatAttachment> = emptyList(),
    val modelSlot: ModelSlotEntity,
    val parameters: GenerationParameters,
    val thinkingMode: String = "on",
    val runtimeConfig: EngineRuntimeConfig = EngineRuntimeConfig(),
    val termuxTunnelUrl: String = "",
    val termuxAgentToken: String = ""
)

data class GenerationChunk(
    val deltaText: String,
    val isFinished: Boolean = false,
    val tokensGenerated: Int = 0,
    val elapsedMs: Long = 0L,
    val isPrefill: Boolean = false,
    val prefillProcessedTokens: Int = 0,
    val prefillTotalTokens: Int = 0,
    val prefillPhaseLabel: String = "Processando prompt",
    val contextNotice: ContextAdaptationNotice? = null,
    val agentActions: List<AgentActionLog>? = null
)

data class EngineCapabilities(
    val engineName: String,
    val engineVersion: String,
    val supportsStreaming: Boolean,
    val supportsLocalGguf: Boolean,
    val supportsSystemPrompts: Boolean,
    val isStructuralMode: Boolean
)

/**
 * Contrato desacoplado de inferência do Núcleo Chat.
 * Permite plugar futuramente motores como llama.cpp (GGUF local),
 * MediaPipe LLM Inference ou Firebase AI Logic sem alterar telas ou banco Room.
 */
interface InferenceEngine {
    val status: StateFlow<EngineState>
    val capabilities: EngineCapabilities
    val thinkingCapability: StateFlow<ThinkingCapability>
        get() = MutableStateFlow(ThinkingCapability())
    val visionReady: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    fun hasLoadedModel(): Boolean = false
    suspend fun preloadModel(
        modelSlot: ModelSlotEntity,
        runtimeConfig: EngineRuntimeConfig = EngineRuntimeConfig()
    ): Boolean = true
    fun cancelPreload() {}
    fun clearThinkingCapability() {}
    fun generateStream(request: InferenceRequest): Flow<GenerationChunk>
}
