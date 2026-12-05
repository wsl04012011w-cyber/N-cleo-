package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.system.Os
import com.example.data.local.MessageEntity
import com.example.data.local.MessageRole
import com.example.data.local.ModelSlotEntity
import com.example.util.NucleoLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private data class LoadedTextAttachment(
    val displayName: String,
    val mimeType: String,
    val isImage: Boolean,
    val textContent: String?
)

private data class DecodedRgbImage(
    val displayName: String,
    val width: Int,
    val height: Int,
    val rgbBytes: ByteArray
)

private data class DocumentChunk(
    val fileName: String,
    val partNumber: Int,
    val totalParts: Int,
    val content: String
)

internal val CONTEXT_SIZE_STEPS = listOf(
    4096, 8192, 12288, 16384, 24576, 32768, 49152, 65536, 98304, 131072
)

internal fun kvScaleFactor(kvK: String, kvV: String): Float {
    fun weight(type: String): Float = when (type.uppercase()) {
        "Q8_0" -> 0.54f
        "Q5_1", "Q5_0" -> 0.36f
        "Q4_1", "Q4_0" -> 0.30f
        else -> 1.0f
    }
    return ((weight(kvK) + weight(kvV)) / 2f).coerceIn(0.28f, 1.0f)
}

internal fun estimateRamCeilingContext(
    availMb: Long,
    totalMb: Long,
    modelMb: Long,
    isModelAlreadyMapped: Boolean,
    kvK: String,
    kvV: String,
    flashAttnMode: String
): Int {
    if (availMb <= 0L && totalMb <= 0L) return 32768

    val headroomReserveMb = 380L
    val weightAllowanceMb = if (isModelAlreadyMapped) 0L else (modelMb * 0.55f).toLong()
    val effectiveAvailMb = if (availMb > 0L) {
        (availMb - weightAllowanceMb - headroomReserveMb).coerceAtLeast(160L)
    } else {
        ((totalMb * 0.35f).toLong() - weightAllowanceMb).coerceAtLeast(240L)
    }

    val faMultiplier = if (flashAttnMode == FlashAttentionMode.DISABLED.id) 1.35f else 1.0f
    // Estimativa conservadora de memória KV + workspace por bloco de 8K tokens
    val mbPer8k = (96f * kvScaleFactor(kvK, kvV) * faMultiplier).coerceAtLeast(28f)
    val maxSupportedByFreeRam = ((effectiveAvailMb / mbPer8k) * 8192f).toInt().coerceIn(4096, 131072)

    val deviceHardCap = when {
        totalMb in 1L..4400L -> 32768
        totalMb in 4401L..6600L -> 65536
        else -> 131072
    }

    val limit = minOf(maxSupportedByFreeRam, deviceHardCap)
    return CONTEXT_SIZE_STEPS.lastOrNull { it <= limit } ?: 4096
}

private val THINKING_BLOCK_STRIP_REGEX = Regex(
    "<think>[\\s\\S]*?</think>|<thought>[\\s\\S]*?</thought>|<\\|think\\|>[\\s\\S]*?<\\|/think\\|>|<\\|channel\\|?>(?:thought|thinking|reasoning)[\\s\\S]*?(?:<channel\\|>|<\\|channel\\|>)|<\\|channel\\|>analysis<\\|message\\|>[\\s\\S]*?(?:<\\|end\\|>|<\\|channel\\|>final<\\|message\\|>)",
    RegexOption.IGNORE_CASE
)

internal fun stripThinkingAndChannelBlocks(text: String): String {
    var cleaned = THINKING_BLOCK_STRIP_REGEX.replace(text, " ")
    val closeTags = listOf("</think>", "<|/think|>", "</thought>", "<channel|>")
    for (tag in closeTags) {
        val idx = cleaned.lastIndexOf(tag)
        if (idx >= 0) {
            val after = cleaned.substring(idx + tag.length).trimStart()
            if (after.isNotEmpty()) {
                cleaned = after
            }
        }
    }
    return cleaned
        .replace("<|start|>assistant<|channel|>final<|message|>", "")
        .replace("<|channel|>final<|message|>", "")
        .replace("<turn|>", "")
        .replace("<end_of_turn>", "")
        .trim()
}

internal fun compressHistoryDeterministically(
    olderMessages: List<MessageEntity>,
    maxChars: Int
): String {
    if (olderMessages.isEmpty()) return ""
    val sb = StringBuilder("Resumo do histórico anterior:\n")
    val perLineLimit = (maxChars / olderMessages.size.coerceAtLeast(1)).coerceIn(80, 260)
    for (msg in olderMessages) {
        val roleLabel = when (msg.role) {
            MessageRole.USER -> "Usuário"
            MessageRole.ASSISTANT -> "Assistente"
            else -> "Nota"
        }
        val clean = stripThinkingAndChannelBlocks(msg.content)
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) continue
        val snippet = if (clean.length > perLineLimit) clean.take(perLineLimit) + "..." else clean
        if (sb.length + snippet.length + 20 > maxChars) break
        sb.append("- ").append(roleLabel).append(": ").append(snippet).append('\n')
    }
    return sb.toString().trim()
}

internal fun splitTextIntoChunks(text: String, maxChars: Int): List<String> {
    if (text.isEmpty()) return emptyList()
    val safeLimit = maxChars.coerceAtLeast(500)
    if (text.length <= safeLimit) return listOf(text)

    val chunks = mutableListOf<String>()
    var start = 0
    val len = text.length
    val minSplitFloor = (safeLimit * 0.55f).toInt()

    while (start < len) {
        val hardEnd = (start + safeLimit).coerceAtMost(len)
        if (hardEnd >= len) {
            chunks += text.substring(start)
            break
        }

        var splitAt = -1
        val newlineIdx = text.lastIndexOf('\n', hardEnd - 1)
        if (newlineIdx >= start + minSplitFloor) {
            splitAt = newlineIdx + 1
        } else {
            val spaceIdx = text.lastIndexOf(' ', hardEnd - 1)
            if (spaceIdx >= start + minSplitFloor) {
                splitAt = spaceIdx + 1
            }
        }
        if (splitAt <= start) {
            splitAt = hardEnd
        }

        chunks += text.substring(start, splitAt)
        start = splitAt
    }

    return chunks
}

class LlamaCppInferenceEngine(
    private val context: Context,
    private val termuxAgentClient: TermuxAgentClient = TermuxAgentClient()
) : InferenceEngine {

    @Volatile
    private var lastLoadedPath: String? = null

    @Volatile
    private var lastLoadedMmprojPath: String = ""

    @Volatile
    private var lastLoadedMmprojStamp: String = ""

    @Volatile
    private var lastLoadedCtx: Int = 0

    @Volatile
    private var lastLoadedKvK: String = KvCacheType.F16.id

    @Volatile
    private var lastLoadedKvV: String = KvCacheType.F16.id

    @Volatile
    private var lastLoadedFaMode: String = FlashAttentionMode.ENABLED.id

    @Volatile
    private var lastLoadedThreads: Int = 0

    @Volatile
    private var lastLoadedAffinity: Boolean = true

    @Volatile
    private var lastLoadedExtraBufts: Boolean = true

    @Volatile
    private var lastLoadedMlock: Boolean = false

    private val _status = MutableStateFlow(EngineState.READY)
    override val status: StateFlow<EngineState> = _status.asStateFlow()

    private val _thinkingCapability = MutableStateFlow(ThinkingCapability())
    override val thinkingCapability: StateFlow<ThinkingCapability> = _thinkingCapability.asStateFlow()

    private val _visionReady = MutableStateFlow(false)
    override val visionReady: StateFlow<Boolean> = _visionReady.asStateFlow()

    override val capabilities = EngineCapabilities(
        engineName = "llama.cpp (arm64 + KleidiAI + mtmd)",
        engineVersion = "JNI Native",
        supportsStreaming = true,
        supportsLocalGguf = true,
        supportsSystemPrompts = true,
        isStructuralMode = false
    )

    override fun hasLoadedModel(): Boolean = lastLoadedPath != null && lastLoadedCtx > 0

    override fun clearThinkingCapability() {
        _thinkingCapability.value = ThinkingCapability()
        _visionReady.value = false
    }

    private fun resolveMmprojPath(modelSlot: ModelSlotEntity): String {
        val path = modelSlot.mmprojFilePath ?: return ""
        val file = File(path)
        return if (file.exists() && file.length() > 16L) file.absolutePath else ""
    }

    private fun resolveMmprojStamp(mmprojPath: String): String {
        if (mmprojPath.isBlank()) return ""
        val file = File(mmprojPath)
        return if (file.exists()) "${file.absolutePath}:${file.length()}:${file.lastModified()}" else ""
    }

    private fun refreshCapabilitiesFromNative() {
        val modes = runCatching { LlamaCppNativeBridge.nativeGetThinkingModes().toList() }
            .getOrDefault(emptyList())
            .filter { it.isNotBlank() }
        val defaultMode = when {
            modes.isEmpty() -> "off"
            "on" in modes -> "on"
            "medium" in modes -> "medium"
            else -> modes.last()
        }
        _thinkingCapability.value = ThinkingCapability(
            supportedModes = modes,
            defaultMode = defaultMode
        )
        val visReady = runCatching { LlamaCppNativeBridge.nativeIsVisionReady() }.getOrDefault(false)
        _visionReady.value = visReady
        NucleoLogger.i(
            "Inference",
            "Capacidades nativas: thinking=${modes.isNotEmpty()} modos=$modes padrao=$defaultMode | visionReady=$visReady"
        )
    }

    override suspend fun preloadModel(
        modelSlot: ModelSlotEntity,
        runtimeConfig: EngineRuntimeConfig
    ): Boolean {
        val modelPath = modelSlot.localFilePath
        val modelFile = if (!modelPath.isNullOrBlank()) File(modelPath) else null
        if (modelFile == null || !modelFile.exists() || modelFile.length() <= 0L) {
            NucleoLogger.w("Inference", "Pré-carregamento ignorado: arquivo GGUF ausente (${modelSlot.displayName})")
            clearThinkingCapability()
            return false
        }

        val mmprojPath = resolveMmprojPath(modelSlot)
        val mmprojStamp = resolveMmprojStamp(mmprojPath)
        val ctxSize = computeInitialTargetContext(modelFile, runtimeConfig)
        if (
            lastLoadedPath == modelFile.absolutePath &&
            lastLoadedMmprojPath == mmprojPath &&
            lastLoadedMmprojStamp == mmprojStamp &&
            lastLoadedCtx == ctxSize &&
            lastLoadedKvK == runtimeConfig.kvCacheTypeK &&
            lastLoadedKvV == runtimeConfig.kvCacheTypeV &&
            lastLoadedFaMode == runtimeConfig.flashAttentionMode &&
            lastLoadedThreads == runtimeConfig.threadCountOverride &&
            lastLoadedAffinity == runtimeConfig.pinBigCoresAffinity &&
            lastLoadedExtraBufts == runtimeConfig.useExtraBufts &&
            lastLoadedMlock == runtimeConfig.useMlock &&
            _status.value == EngineState.READY
        ) {
            NucleoLogger.i(
                "Inference",
                "Modelo já pré-carregado em memória: ${modelFile.name} (ctx=$ctxSize, kv=${runtimeConfig.kvCacheTypeK}/${runtimeConfig.kvCacheTypeV}, fa=${runtimeConfig.flashAttentionMode}, mmproj=${mmprojPath.isNotBlank()})"
            )
            refreshCapabilitiesFromNative()
            return true
        }

        _status.value = EngineState.INITIALIZING
        NucleoLogger.i(
            "Inference",
            "Pré-carregando modelo: ${modelFile.name} (ctx=$ctxSize, kv=${runtimeConfig.kvCacheTypeK}/${runtimeConfig.kvCacheTypeV}, fa=${runtimeConfig.flashAttentionMode}, mmproj=${mmprojPath.isNotBlank()})..."
        )

        return try {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val poller = launch {
                        while (isActive) {
                            LlamaCppNativeBridge.drainLogsToLogger()
                            delay(300L)
                        }
                    }
                    try {
                        applyRuntimeEnvironment(runtimeConfig)
                        val loaded = LlamaCppNativeBridge.nativeLoadModel(
                            modelPath = modelFile.absolutePath,
                            mmprojPath = mmprojPath,
                            nCtxRequested = ctxSize,
                            kvTypeK = runtimeConfig.kvCacheTypeK,
                            kvTypeV = runtimeConfig.kvCacheTypeV,
                            flashAttnMode = runtimeConfig.flashAttentionMode
                        )
                        LlamaCppNativeBridge.drainLogsToLogger()
                        if (loaded) {
                            val actualCtx = runCatching { LlamaCppNativeBridge.nativeGetContextSize() }
                                .getOrDefault(ctxSize)
                                .takeIf { it > 0 } ?: ctxSize
                            lastLoadedPath = modelFile.absolutePath
                            lastLoadedMmprojPath = mmprojPath
                            lastLoadedMmprojStamp = mmprojStamp
                            lastLoadedCtx = actualCtx
                            lastLoadedKvK = runtimeConfig.kvCacheTypeK
                            lastLoadedKvV = runtimeConfig.kvCacheTypeV
                            lastLoadedFaMode = runtimeConfig.flashAttentionMode
                            lastLoadedThreads = runtimeConfig.threadCountOverride
                            lastLoadedAffinity = runtimeConfig.pinBigCoresAffinity
                            lastLoadedExtraBufts = runtimeConfig.useExtraBufts
                            lastLoadedMlock = runtimeConfig.useMlock
                            refreshCapabilitiesFromNative()
                            if (_status.value == EngineState.INITIALIZING) {
                                _status.value = EngineState.READY
                            }
                            NucleoLogger.i("Inference", "Pré-carregamento concluído: ${modelFile.name} (ctx=$actualCtx)")
                        } else {
                            resetLoadedState()
                            if (_status.value == EngineState.INITIALIZING) {
                                _status.value = EngineState.ERROR
                            }
                            NucleoLogger.e("Inference", "Pré-carregamento falhou para ${modelFile.name}")
                        }
                        loaded
                    } finally {
                        poller.cancel()
                        LlamaCppNativeBridge.drainLogsToLogger()
                    }
                }
            }
        } catch (ce: CancellationException) {
            NucleoLogger.i("Inference", "Pré-carregamento cancelado (${modelFile.name})")
            if (_status.value == EngineState.INITIALIZING) {
                _status.value = EngineState.READY
            }
            throw ce
        } catch (t: Throwable) {
            NucleoLogger.e("Inference", "Erro inesperado no pré-carregamento", t)
            if (_status.value == EngineState.INITIALIZING) {
                _status.value = EngineState.ERROR
            }
            false
        }
    }

    override fun cancelPreload() {
        if (_status.value == EngineState.INITIALIZING) {
            LlamaCppNativeBridge.nativeCancel()
        }
    }

    private fun resetLoadedState() {
        lastLoadedPath = null
        lastLoadedMmprojPath = ""
        lastLoadedMmprojStamp = ""
        lastLoadedCtx = 0
        lastLoadedKvK = KvCacheType.F16.id
        lastLoadedKvV = KvCacheType.F16.id
        lastLoadedFaMode = FlashAttentionMode.ENABLED.id
        lastLoadedThreads = 0
        lastLoadedAffinity = true
        lastLoadedExtraBufts = true
        lastLoadedMlock = false
        clearThinkingCapability()
    }

    private fun applyRuntimeEnvironment(config: EngineRuntimeConfig) {
        runCatching {
            Os.setenv("NUCLEO_THREADS", config.threadCountOverride.coerceIn(0, 16).toString(), true)
            Os.setenv("NUCLEO_AFFINITY", if (config.pinBigCoresAffinity) "1" else "0", true)
            Os.setenv("NUCLEO_EXTRA_BUFTS", if (config.useExtraBufts) "1" else "0", true)
            Os.setenv("NUCLEO_USE_MLOCK", if (config.useMlock) "1" else "0", true)
        }.onFailure { err ->
            NucleoLogger.w("Inference", "Falha ao configurar variáveis nativas: ${err.message}")
        }
    }

    private fun readThermalStatusLabel(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "N/A"
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return "N/A"
        val status = runCatching { pm.currentThermalStatus }.getOrDefault(-1)
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "NONE(0)"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT(1)"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE(2)"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE(3)"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL(4)"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY(5)"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN(6)"
            else -> "UNKNOWN($status)"
        }
    }

    private fun queryRamCeiling(modelFile: File, runtimeConfig: EngineRuntimeConfig): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        var availMb = -1L
        var totalMb = -1L
        if (am != null) {
            am.getMemoryInfo(memInfo)
            availMb = memInfo.availMem / (1024L * 1024L)
            totalMb = memInfo.totalMem / (1024L * 1024L)
        }
        val modelMb = modelFile.length() / (1024L * 1024L)
        val alreadyMapped = (lastLoadedPath == modelFile.absolutePath)
        val ceiling = estimateRamCeilingContext(
            availMb = availMb,
            totalMb = totalMb,
            modelMb = modelMb,
            isModelAlreadyMapped = alreadyMapped,
            kvK = runtimeConfig.kvCacheTypeK,
            kvV = runtimeConfig.kvCacheTypeV,
            flashAttnMode = runtimeConfig.flashAttentionMode
        )
        NucleoLogger.i(
            "Inference",
            "Memória: livre=${availMb}MB/${totalMb}MB, modelo=${modelMb}MB, mapped=$alreadyMapped, tetoCtx=$ceiling, solicitado=${runtimeConfig.contextLength}"
        )
        return ceiling
    }

    private fun computeInitialTargetContext(modelFile: File, runtimeConfig: EngineRuntimeConfig): Int {
        val ceiling = queryRamCeiling(modelFile, runtimeConfig)
        return runtimeConfig.contextLength.coerceIn(4096, ceiling)
    }

    override fun generateStream(request: InferenceRequest): Flow<GenerationChunk> = callbackFlow {
        val modelPath = request.modelSlot.localFilePath
        val modelFile = if (!modelPath.isNullOrBlank()) File(modelPath) else null

        NucleoLogger.i(
            "Inference",
            "Iniciando inferência: slot=${request.modelSlot.id} (${request.modelSlot.displayName}), path=${modelPath ?: "null"}, exists=${modelFile?.exists() == true}, size=${modelFile?.length() ?: 0L}"
        )

        if (modelFile == null || !modelFile.exists() || modelFile.length() <= 0L) {
            NucleoLogger.w("Inference", "Arquivo GGUF ausente ou vazio para slot=${request.modelSlot.id}")
            _status.value = EngineState.UNCONFIGURED
            trySend(
                GenerationChunk(
                    deltaText = "Modelo **${request.modelSlot.displayName}** ainda não foi baixado para este aparelho.\n\n" +
                        "Abra o menu lateral → **Modelos** e faça o download do arquivo `.gguf` para executar a engine `llama.cpp` localmente.",
                    isFinished = true,
                    tokensGenerated = 0,
                    elapsedMs = 0L
                )
            )
            close()
            return@callbackFlow
        }

        var finishedNormally = false
        val logPoller = launch(Dispatchers.IO) {
            while (isActive) {
                LlamaCppNativeBridge.drainLogsToLogger()
                delay(350L)
            }
        }

        val job = launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            var tokenCount = 0
            var emittedChars = 0
            val thermalStart = readThermalStatusLabel()
            NucleoLogger.i(
                "Telemetry",
                "Térmica início: $thermalStart (modelo=${request.modelSlot.displayName}, quant=${request.modelSlot.quantizationLabel})"
            )
            GenerationForegroundService.start(context, request.modelSlot.displayName)

            try {
                val loadedAttachments = loadAttachmentsContent(request.attachments)
                val imageAttachments = request.attachments.filter { it.isImage }
                val mmprojPath = resolveMmprojPath(request.modelSlot)
                val mmprojStamp = resolveMmprojStamp(mmprojPath)

                val decodedImages = if (imageAttachments.isNotEmpty()) {
                    imageAttachments.mapNotNull { att ->
                        decodeAttachmentToRgb(att.uriString, att.displayName)
                    }
                } else {
                    emptyList()
                }

                if (imageAttachments.isNotEmpty() && decodedImages.isEmpty()) {
                    _status.value = EngineState.READY
                    trySend(
                        GenerationChunk(
                            deltaText = "Não foi possível decodificar a imagem selecionada. Tente enviá-la novamente em formato JPEG ou PNG.",
                            isFinished = true,
                            tokensGenerated = 0,
                            elapsedMs = System.currentTimeMillis() - startedAt
                        )
                    )
                    finishedNormally = true
                    close()
                    return@launch
                }

                val rc = request.runtimeConfig
                val ramCeilingCtx = queryRamCeiling(modelFile, rc)
                val initialCtx = rc.contextLength.coerceIn(4096, ramCeilingCtx)
                val alreadyLoaded = (
                    lastLoadedPath == modelFile.absolutePath &&
                        lastLoadedMmprojPath == mmprojPath &&
                        lastLoadedMmprojStamp == mmprojStamp &&
                        lastLoadedCtx == initialCtx &&
                        lastLoadedKvK == rc.kvCacheTypeK &&
                        lastLoadedKvV == rc.kvCacheTypeV &&
                        lastLoadedFaMode == rc.flashAttentionMode &&
                        lastLoadedThreads == rc.threadCountOverride &&
                        lastLoadedAffinity == rc.pinBigCoresAffinity &&
                        lastLoadedExtraBufts == rc.useExtraBufts &&
                        lastLoadedMlock == rc.useMlock
                    )
                if (!alreadyLoaded) {
                    _status.value = EngineState.INITIALIZING
                    NucleoLogger.i(
                        "Inference",
                        "Carregando/ajustando contexto nativo (ctx=$initialCtx, kv=${rc.kvCacheTypeK}/${rc.kvCacheTypeV}, fa=${rc.flashAttentionMode}, extra_bufts=${rc.useExtraBufts}, mlock=${rc.useMlock}, threads=${rc.threadCountOverride}, mmproj=${mmprojPath.isNotBlank()})..."
                    )
                }

                applyRuntimeEnvironment(rc)
                val loaded = LlamaCppNativeBridge.nativeLoadModel(
                    modelPath = modelFile.absolutePath,
                    mmprojPath = mmprojPath,
                    nCtxRequested = initialCtx,
                    kvTypeK = rc.kvCacheTypeK,
                    kvTypeV = rc.kvCacheTypeV,
                    flashAttnMode = rc.flashAttentionMode
                )
                LlamaCppNativeBridge.drainLogsToLogger()

                if (!loaded) {
                    resetLoadedState()
                    NucleoLogger.e("Inference", "nativeLoadModel retornou false para ${modelFile.absolutePath}")
                    _status.value = EngineState.ERROR
                    trySend(
                        GenerationChunk(
                            deltaText = "Não foi possível carregar o arquivo GGUF em `${modelFile.name}`. Verifique os logs ou reduza o tamanho de contexto.",
                            isFinished = true,
                            tokensGenerated = 0,
                            elapsedMs = System.currentTimeMillis() - startedAt
                        )
                    )
                    finishedNormally = true
                    close()
                    return@launch
                }

                var actualCtx = runCatching { LlamaCppNativeBridge.nativeGetContextSize() }
                    .getOrDefault(initialCtx)
                    .takeIf { it > 0 } ?: initialCtx
                lastLoadedPath = modelFile.absolutePath
                lastLoadedMmprojPath = mmprojPath
                lastLoadedMmprojStamp = mmprojStamp
                lastLoadedCtx = actualCtx
                lastLoadedKvK = rc.kvCacheTypeK
                lastLoadedKvV = rc.kvCacheTypeV
                lastLoadedFaMode = rc.flashAttentionMode
                lastLoadedThreads = rc.threadCountOverride
                lastLoadedAffinity = rc.pinBigCoresAffinity
                lastLoadedExtraBufts = rc.useExtraBufts
                lastLoadedMlock = rc.useMlock
                refreshCapabilitiesFromNative()

                if (decodedImages.isNotEmpty() && !_visionReady.value) {
                    NucleoLogger.w(
                        "Inference",
                        "Imagem enviada sem visão ativa em ${request.modelSlot.displayName} (mmproj=${mmprojPath.isNotBlank()})"
                    )
                    _status.value = EngineState.READY
                    val visionErrorMsg = if (mmprojPath.isBlank()) {
                        "Este GGUF não possui projetor de visão integrado e nenhum **mmproj** foi configurado.\n\n" +
                            "Acesse **Modelos** → **${request.modelSlot.displayName}** e toque em **Baixar mmproj** ou **Anexar .gguf**."
                    } else {
                        "O projetor **mmproj** selecionado não pôde ser inicializado com `${modelFile.name}`. Verifique se o arquivo `mmproj` corresponde exatamente à família e versão do modelo."
                    }
                    trySend(
                        GenerationChunk(
                            deltaText = visionErrorMsg,
                            isFinished = true,
                            tokensGenerated = 0,
                            elapsedMs = System.currentTimeMillis() - startedAt
                        )
                    )
                    finishedNormally = true
                    close()
                    return@launch
                }

                val normalizedTermuxUrl = normalizeTermuxTunnelUrl(request.termuxTunnelUrl)
                val isAgentMode = isValidTermuxTunnelUrl(normalizedTermuxUrl) &&
                    request.termuxAgentToken.isNotBlank()
                val effectiveSystemPrompt = if (isAgentMode) {
                    TermuxAgentPromptAndParser.buildAgenticSystemPrompt(request.systemPrompt)
                } else {
                    request.systemPrompt
                }

                val textAttachments = loadedAttachments.filter { !it.textContent.isNullOrBlank() }
                val totalAttachmentChars = textAttachments.sumOf { it.textContent?.length ?: 0 }
                val cleanHistory = sanitizeHistoryForRequest(request)
                val historyChars = cleanHistory.sumOf { it.content.length }
                val basePromptChars = effectiveSystemPrompt.length + request.userPrompt.length + historyChars
                val totalDirectChars = totalAttachmentChars + basePromptChars

                var singlePassCharBudget = computeSinglePassCharBudget(actualCtx)

                // 1) Adaptação automática de contexto se o conteúdo exceder a janela atual e houver margem de RAM
                if (totalDirectChars > singlePassCharBudget && actualCtx < ramCeilingCtx) {
                    val estimatedRequiredTokens = ((totalDirectChars / 2.3f).toInt() + 1024)
                    val targetAdaptedCtx = CONTEXT_SIZE_STEPS.firstOrNull {
                        it > actualCtx && it <= ramCeilingCtx && it >= estimatedRequiredTokens
                    } ?: ramCeilingCtx

                    if (targetAdaptedCtx > actualCtx) {
                        trySend(
                            GenerationChunk(
                                deltaText = "",
                                contextNotice = ContextAdaptationNotice(
                                    phase = ContextAdaptationPhase.ADAPTING,
                                    message = "Contexto atingido — adaptando..."
                                )
                            )
                        )
                        _status.value = EngineState.INITIALIZING
                        NucleoLogger.i(
                            "Inference",
                            "Contexto atingido ($totalDirectChars chars > $singlePassCharBudget); adaptando n_ctx $actualCtx -> $targetAdaptedCtx (teto RAM=$ramCeilingCtx)"
                        )
                        applyRuntimeEnvironment(rc)
                        val reconfigured = LlamaCppNativeBridge.nativeLoadModel(
                            modelPath = modelFile.absolutePath,
                            mmprojPath = mmprojPath,
                            nCtxRequested = targetAdaptedCtx,
                            kvTypeK = rc.kvCacheTypeK,
                            kvTypeV = rc.kvCacheTypeV,
                            flashAttnMode = rc.flashAttentionMode
                        )
                        LlamaCppNativeBridge.drainLogsToLogger()
                        if (reconfigured) {
                            val newCtx = runCatching { LlamaCppNativeBridge.nativeGetContextSize() }
                                .getOrDefault(actualCtx)
                                .takeIf { it > 0 } ?: actualCtx
                            if (newCtx > actualCtx) {
                                actualCtx = newCtx
                                lastLoadedCtx = actualCtx
                                singlePassCharBudget = computeSinglePassCharBudget(actualCtx)
                                refreshCapabilitiesFromNative()
                                trySend(
                                    GenerationChunk(
                                        deltaText = "",
                                        contextNotice = ContextAdaptationNotice(
                                            phase = ContextAdaptationPhase.ADAPTED,
                                            message = "Contexto adaptado para ${formatContextTokensLabel(actualCtx)}",
                                            adaptedContextTokens = actualCtx
                                        )
                                    )
                                )
                            }
                        }
                    }
                }

                // 2) Compressão automática do histórico se bater no teto de memória/contexto com histórico longo
                var effectiveHistory = cleanHistory
                val currentHistoryChars = effectiveHistory.sumOf { it.content.length }
                val needsHistoryCompression = effectiveHistory.size > 4 && (
                    (effectiveSystemPrompt.length + currentHistoryChars + request.userPrompt.length + totalAttachmentChars) > singlePassCharBudget ||
                        (actualCtx >= ramCeilingCtx && currentHistoryChars > (singlePassCharBudget * 0.45f).toInt())
                    )

                if (needsHistoryCompression) {
                    val keepRecent = effectiveHistory.takeLast(4)
                    val olderTurns = effectiveHistory.dropLast(4)
                    val olderChars = olderTurns.sumOf { it.content.length }
                    if (olderTurns.isNotEmpty() && olderChars > 500) {
                        trySend(
                            GenerationChunk(
                                deltaText = "",
                                contextNotice = ContextAdaptationNotice(
                                    phase = ContextAdaptationPhase.COMPRESSING,
                                    message = "Teto de memória — comprimindo chat..."
                                )
                            )
                        )
                        _status.value = EngineState.GENERATING
                        NucleoLogger.i(
                            "Inference",
                            "Comprimindo histórico do chat (${olderTurns.size} msgs antigas, $olderChars chars) em ctx=$actualCtx..."
                        )
                        val compressedSummary = compressChatHistory(
                            scope = this,
                            channel = this@callbackFlow,
                            olderMessages = olderTurns,
                            maxSummaryChars = (singlePassCharBudget * 0.22f).toInt().coerceIn(700, 3200),
                            useJinja = rc.useJinjaTemplate
                        )
                        if (compressedSummary.isNotBlank()) {
                            val summaryMsg = MessageEntity(
                                conversationId = request.conversationId,
                                role = MessageRole.SYSTEM_NOTE,
                                content = compressedSummary
                            )
                            effectiveHistory = listOf(summaryMsg) + keepRecent
                            trySend(
                                GenerationChunk(
                                    deltaText = "",
                                    contextNotice = ContextAdaptationNotice(
                                        phase = ContextAdaptationPhase.COMPRESSED,
                                        message = "Chat comprimido • contexto em ${formatContextTokensLabel(actualCtx)}",
                                        adaptedContextTokens = actualCtx
                                    )
                                )
                            )
                        }
                    }
                }

                _status.value = EngineState.GENERATING

                val postCompressionHistoryChars = effectiveHistory.sumOf { it.content.length }
                val totalContentToRead = totalAttachmentChars + request.userPrompt.length +
                    effectiveSystemPrompt.length + postCompressionHistoryChars
                val needsChunkedReading = totalContentToRead > singlePassCharBudget &&
                    (textAttachments.isNotEmpty() || request.userPrompt.length > (singlePassCharBudget * 0.65f).toInt())

                val (roles, contents) = if (needsChunkedReading) {
                    NucleoLogger.i(
                        "Inference",
                        "Conteúdo extenso ($totalContentToRead chars > janela $singlePassCharBudget chars em ctx=$actualCtx); iniciando leitura integral em partes..."
                    )
                    val largePastedPrompt = if (request.userPrompt.length > (singlePassCharBudget * 0.55f).toInt()) {
                        request.userPrompt
                    } else {
                        null
                    }
                    val consolidatedContext = processLargeContentInChunks(
                        scope = this,
                        channel = this@callbackFlow,
                        request = request,
                        attachments = loadedAttachments,
                        largePastedPrompt = largePastedPrompt,
                        ctxSize = actualCtx,
                        singlePassCharBudget = singlePassCharBudget
                    )
                    val userPromptForFinalPass = if (largePastedPrompt != null) {
                        "Responda integralmente com base no texto longo colado e analisado acima."
                    } else {
                        request.userPrompt
                    }
                    buildChatArrays(
                        systemPrompt = effectiveSystemPrompt,
                        history = effectiveHistory,
                        userPrompt = userPromptForFinalPass,
                        attachmentContextOverride = consolidatedContext,
                        maxHistoryItems = 6
                    )
                } else {
                    val directContext = buildDirectAttachmentContext(loadedAttachments)
                    buildChatArrays(
                        systemPrompt = effectiveSystemPrompt,
                        history = effectiveHistory,
                        userPrompt = request.userPrompt,
                        attachmentContextOverride = directContext,
                        maxHistoryItems = 16
                    )
                }

                coroutineContext.ensureActive()

                val finalPhaseLabel = when {
                    decodedImages.isNotEmpty() -> "Analisando imagem"
                    needsChunkedReading -> "Consolidando resposta"
                    isAgentMode -> "Agente Termux pensando"
                    else -> "Processando prompt"
                }

                if (isAgentMode) {
                    NucleoLogger.i(
                        "TermuxAgent",
                        "Iniciando ciclo agêntico (url=$normalizedTermuxUrl, msgs=${roles.size}, ctx=$actualCtx)"
                    )
                    val imageRgbs = decodedImages.map { it.rgbBytes }.toTypedArray()
                    val imageWidths = decodedImages.map { it.width }.toIntArray()
                    val imageHeights = decodedImages.map { it.height }.toIntArray()
                    val agentStats = runAgenticGenerationLoop(
                        scope = this,
                        channel = this@callbackFlow,
                        request = request,
                        tunnelUrl = normalizedTermuxUrl,
                        token = request.termuxAgentToken.trim(),
                        initialRoles = roles,
                        initialContents = contents,
                        imageRgbs = imageRgbs,
                        imageWidths = imageWidths,
                        imageHeights = imageHeights,
                        actualCtx = actualCtx,
                        singlePassCharBudget = singlePassCharBudget,
                        initialPhaseLabel = finalPhaseLabel,
                        startedAt = startedAt
                    )
                    tokenCount = agentStats.first
                    emittedChars = agentStats.second
                    finishedNormally = true
                } else {
                    NucleoLogger.i(
                        "Inference",
                        "Disparando nativeGenerateStream final: msgs=${roles.size}, imgs=${decodedImages.size}, promptChars=${contents.sumOf { it.length }}, temp=${request.parameters.temperature}, maxTokens=${request.parameters.maxTokens}, thinking=${request.thinkingMode}, jinja=${rc.useJinjaTemplate}"
                    )

                    val firstTokenReceived = AtomicBoolean(false)
                    val watchdogTriggered = AtomicBoolean(false)
                    val lastActivityAt = AtomicLong(System.currentTimeMillis())
                    var generationStartMs = 0L
                    var prefillStartMs = 0L
                    var prefillLastTokens = 0
                    var prefillTotalTokensMax = 0

                    val watchdogJob = launchWatchdog(
                        firstTokenReceived = firstTokenReceived,
                        watchdogTriggered = watchdogTriggered,
                        lastActivityAt = lastActivityAt,
                        label = "resposta final"
                    )

                    var prefillLastEmitMs = 0L

                    val callback = object : LlamaCppNativeBridge.TokenCallback {
                        override fun onPrefillProgress(processedTokens: Int, totalTokens: Int) {
                            val nowMs = System.currentTimeMillis()
                            if (prefillStartMs == 0L) {
                                prefillStartMs = nowMs
                            }
                            if (processedTokens > prefillLastTokens) {
                                prefillLastTokens = processedTokens
                            }
                            if (totalTokens > prefillTotalTokensMax) {
                                prefillTotalTokensMax = totalTokens
                            }
                            lastActivityAt.set(nowMs)
                            val isEdge = processedTokens == 0 || (totalTokens > 0 && processedTokens >= totalTokens)
                            if (!isEdge && nowMs - prefillLastEmitMs < 180L) {
                                return
                            }
                            prefillLastEmitMs = nowMs
                            trySend(
                                GenerationChunk(
                                    deltaText = "",
                                    isFinished = false,
                                    tokensGenerated = 0,
                                    elapsedMs = nowMs - startedAt,
                                    isPrefill = true,
                                    prefillProcessedTokens = processedTokens,
                                    prefillTotalTokens = totalTokens,
                                    prefillPhaseLabel = finalPhaseLabel
                                )
                            )
                        }

                        override fun onTokenBytes(bytes: ByteArray) {
                            val nowMs = System.currentTimeMillis()
                            lastActivityAt.set(nowMs)
                            if (firstTokenReceived.compareAndSet(false, true)) {
                                generationStartMs = nowMs
                                watchdogJob.cancel()
                            }
                            val piece = String(bytes, StandardCharsets.UTF_8)
                            tokenCount += 1
                            emittedChars += piece.length
                            if (tokenCount == 1) {
                                NucleoLogger.i(
                                    "Inference",
                                    "Primeiro chunk recebido em ${nowMs - startedAt} ms (${piece.length} chars)"
                                )
                            }
                            val decodeElapsed = if (generationStartMs > 0L) {
                                (nowMs - generationStartMs).coerceAtLeast(1L)
                            } else {
                                (nowMs - startedAt).coerceAtLeast(1L)
                            }
                            trySend(
                                GenerationChunk(
                                    deltaText = piece,
                                    isFinished = false,
                                    tokensGenerated = tokenCount,
                                    elapsedMs = decodeElapsed
                                )
                            )
                        }
                    }

                    val imageRgbs = decodedImages.map { it.rgbBytes }.toTypedArray()
                    val imageWidths = decodedImages.map { it.width }.toIntArray()
                    val imageHeights = decodedImages.map { it.height }.toIntArray()

                    val result = try {
                        LlamaCppNativeBridge.nativeGenerateStream(
                            roles = roles,
                            contents = contents,
                            temperature = request.parameters.temperature,
                            topP = request.parameters.topP,
                            topK = request.parameters.topK,
                            repeatPenalty = request.parameters.repeatPenalty,
                            maxTokens = request.parameters.maxTokens,
                            thinkingMode = request.thinkingMode,
                            useJinja = rc.useJinjaTemplate,
                            imageRgbs = imageRgbs,
                            imageWidths = imageWidths,
                            imageHeights = imageHeights,
                            callback = callback
                        )
                    } finally {
                        watchdogJob.cancel()
                    }
                    LlamaCppNativeBridge.drainLogsToLogger()

                    val nowEnd = System.currentTimeMillis()
                    val elapsed = if (generationStartMs > 0L) {
                        (nowEnd - generationStartMs).coerceAtLeast(1L)
                    } else {
                        (nowEnd - startedAt).coerceAtLeast(1L)
                    }
                    val thermalEnd = readThermalStatusLabel()
                    val prefillTokens = maxOf(prefillTotalTokensMax, prefillLastTokens)
                    val prefillMs = if (prefillStartMs > 0L && generationStartMs > prefillStartMs) {
                        (generationStartMs - prefillStartMs).coerceAtLeast(1L)
                    } else {
                        0L
                    }
                    val ppTokPerSec = if (prefillTokens > 0 && prefillMs > 0L) {
                        (prefillTokens * 1000.0) / prefillMs
                    } else {
                        0.0
                    }
                    val finalGenTokens = result.coerceAtLeast(tokenCount)
                    val tgTokPerSec = if (finalGenTokens > 0 && elapsed > 0L) {
                        (finalGenTokens * 1000.0) / elapsed
                    } else {
                        0.0
                    }
                    val threadLabel = if (rc.threadCountOverride > 0) "${rc.threadCountOverride}" else "auto"

                    NucleoLogger.i(
                        "Telemetry",
                        String.format(
                            Locale.US,
                            "Geração: model=%s quant=%s threads=%s affinity=%s ctx=%d kv=%s/%s fa=%s extra_bufts=%s pp=%dtok (%.2f t/s) tg=%dtok (%.2f t/s) thermal=%s->%s",
                            request.modelSlot.displayName,
                            request.modelSlot.quantizationLabel,
                            threadLabel,
                            rc.pinBigCoresAffinity,
                            actualCtx,
                            rc.kvCacheTypeK,
                            rc.kvCacheTypeV,
                            rc.flashAttentionMode,
                            rc.useExtraBufts,
                            prefillTokens,
                            ppTokPerSec,
                            finalGenTokens,
                            tgTokPerSec,
                            thermalStart,
                            thermalEnd
                        )
                    )
                    NucleoLogger.i(
                        "Inference",
                        "nativeGenerateStream retornou result=$result, callbacks=$tokenCount, chars=$emittedChars, decodeElapsed=${elapsed}ms, totalElapsed=${nowEnd - startedAt}ms, watchdog=${watchdogTriggered.get()}"
                    )

                    if (watchdogTriggered.get()) {
                        _status.value = EngineState.ERROR
                        trySend(
                            GenerationChunk(
                                deltaText = "[Tempo limite excedido: 60 s sem progresso do motor durante o prefill/decode. Consulte os logs em Downloads/NucleoChat.]",
                                isFinished = true,
                                tokensGenerated = tokenCount,
                                elapsedMs = elapsed
                            )
                        )
                    } else if (result < 0) {
                        _status.value = EngineState.ERROR
                        val errText = when (result) {
                            -10 -> "Projetor multimodal (`mmproj`) não carregado ou incompatível com este modelo."
                            -11 -> "Não foi possível processar os tokens da imagem no projetor multimodal (`mmproj`)."
                            -12 -> "A imagem mais o histórico excedem o contexto atual (${formatContextTokensLabel(actualCtx)}). Aumente o contexto ou inicie um novo chat."
                            else -> "\n\n[Erro nativo llama.cpp: código $result. Consulte Downloads/NucleoChat]"
                        }
                        trySend(
                            GenerationChunk(
                                deltaText = errText,
                                isFinished = true,
                                tokensGenerated = tokenCount,
                                elapsedMs = elapsed
                            )
                        )
                    } else if (emittedChars == 0 && isActive) {
                        _status.value = EngineState.READY
                        trySend(
                            GenerationChunk(
                                deltaText = "[O modelo não retornou texto visível (tokens=$result). Consulte os detalhes em Downloads/NucleoChat.]",
                                isFinished = true,
                                tokensGenerated = result.coerceAtLeast(tokenCount),
                                elapsedMs = elapsed
                            )
                        )
                    } else {
                        _status.value = EngineState.READY
                        trySend(
                            GenerationChunk(
                                deltaText = "",
                                isFinished = true,
                                tokensGenerated = result.coerceAtLeast(tokenCount),
                                elapsedMs = elapsed
                            )
                        )
                    }
                    finishedNormally = true
                }
            } catch (ce: CancellationException) {
                NucleoLogger.i("Inference", "Inferência cancelada após ${System.currentTimeMillis() - startedAt} ms")
                throw ce
            } catch (t: Throwable) {
                NucleoLogger.e("Inference", "Exceção durante inferência local", t)
                _status.value = EngineState.ERROR
                trySend(
                    GenerationChunk(
                        deltaText = "\n\n[Falha na inferência local: ${t.message ?: "erro desconhecido"}]",
                        isFinished = true,
                        tokensGenerated = tokenCount,
                        elapsedMs = System.currentTimeMillis() - startedAt
                    )
                )
                finishedNormally = true
            } finally {
                GenerationForegroundService.stop(context)
                logPoller.cancel()
                LlamaCppNativeBridge.drainLogsToLogger()
                if (_status.value == EngineState.GENERATING || _status.value == EngineState.INITIALIZING) {
                    _status.value = EngineState.READY
                }
                close()
            }
        }

        awaitClose {
            if (!finishedNormally) {
                LlamaCppNativeBridge.nativeCancel()
            }
            logPoller.cancel()
            job.cancel()
            LlamaCppNativeBridge.drainLogsToLogger()
        }
    }.buffer(Channel.UNLIMITED)

    private suspend fun runAgenticGenerationLoop(
        scope: CoroutineScope,
        channel: ProducerScope<GenerationChunk>,
        request: InferenceRequest,
        tunnelUrl: String,
        token: String,
        initialRoles: Array<String>,
        initialContents: Array<String>,
        imageRgbs: Array<ByteArray>,
        imageWidths: IntArray,
        imageHeights: IntArray,
        actualCtx: Int,
        singlePassCharBudget: Int,
        initialPhaseLabel: String,
        startedAt: Long
    ): Pair<Int, Int> {
        val maxToolRounds = 8
        val workingRoles = initialRoles.toMutableList()
        val workingContents = initialContents.toMutableList()
        val actionLogs = mutableListOf<AgentActionLog>()
        val readFileLineCounts = mutableMapOf<String, Int>()
        var cumulativeTokens = 0
        var cumulativeVisibleChars = 0
        val rc = request.runtimeConfig

        for (step in 1..(maxToolRounds + 1)) {
            scope.coroutineContext.ensureActive()
            trimWorkingConversationForBudget(workingRoles, workingContents, singlePassCharBudget)

            val stepRaw = StringBuilder()
            var stepEmittedVisibleChars = 0
            var stepTokens = 0
            val firstTokenReceived = AtomicBoolean(false)
            val watchdogTriggered = AtomicBoolean(false)
            val toolCallDetected = AtomicBoolean(false)
            val lastActivityAt = AtomicLong(System.currentTimeMillis())
            var generationStartMs = 0L
            var prefillLastEmitMs = 0L

            val phaseLabel = if (step == 1) initialPhaseLabel else "Analisando resultado (${step - 1})"
            val watchdogJob = scope.launchWatchdog(
                firstTokenReceived = firstTokenReceived,
                watchdogTriggered = watchdogTriggered,
                lastActivityAt = lastActivityAt,
                label = "agente passo $step"
            )

            val callback = object : LlamaCppNativeBridge.TokenCallback {
                override fun onPrefillProgress(processedTokens: Int, totalTokens: Int) {
                    val nowMs = System.currentTimeMillis()
                    lastActivityAt.set(nowMs)
                    val isEdge = processedTokens == 0 || (totalTokens > 0 && processedTokens >= totalTokens)
                    if (!isEdge && nowMs - prefillLastEmitMs < 180L) {
                        return
                    }
                    prefillLastEmitMs = nowMs
                    channel.trySend(
                        GenerationChunk(
                            deltaText = "",
                            isFinished = false,
                            tokensGenerated = cumulativeTokens,
                            elapsedMs = nowMs - startedAt,
                            isPrefill = true,
                            prefillProcessedTokens = processedTokens,
                            prefillTotalTokens = totalTokens,
                            prefillPhaseLabel = phaseLabel,
                            agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                        )
                    )
                }

                override fun onTokenBytes(bytes: ByteArray) {
                    val nowMs = System.currentTimeMillis()
                    lastActivityAt.set(nowMs)
                    if (firstTokenReceived.compareAndSet(false, true)) {
                        generationStartMs = nowMs
                        watchdogJob.cancel()
                    }
                    val piece = String(bytes, StandardCharsets.UTF_8)
                    stepRaw.append(piece)
                    stepTokens += 1

                    val currentRaw = stepRaw.toString()
                    val sanitizedVisible = TermuxAgentPromptAndParser.stripToolCallArtifacts(
                        text = currentRaw,
                        isStreaming = true
                    )
                    if (sanitizedVisible.length > stepEmittedVisibleChars) {
                        val rawDelta = sanitizedVisible.substring(stepEmittedVisibleChars)
                        val delta = if (stepEmittedVisibleChars == 0 && cumulativeVisibleChars > 0 && rawDelta.isNotBlank()) {
                            "\n\n$rawDelta"
                        } else {
                            rawDelta
                        }
                        stepEmittedVisibleChars = sanitizedVisible.length
                        cumulativeVisibleChars += delta.length
                        val decodeElapsed = if (generationStartMs > 0L) {
                            (nowMs - generationStartMs).coerceAtLeast(1L)
                        } else {
                            (nowMs - startedAt).coerceAtLeast(1L)
                        }
                        channel.trySend(
                            GenerationChunk(
                                deltaText = delta,
                                isFinished = false,
                                tokensGenerated = cumulativeTokens + stepTokens,
                                elapsedMs = decodeElapsed,
                                agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                            )
                        )
                    }

                    if (step <= maxToolRounds && !toolCallDetected.get()) {
                        val detected = TermuxAgentPromptAndParser.extractNextToolCall(currentRaw)
                        if (detected != null && toolCallDetected.compareAndSet(false, true)) {
                            NucleoLogger.i(
                                "TermuxAgent",
                                "Tool call detectado no passo $step: ${detected.toolName}"
                            )
                            LlamaCppNativeBridge.nativeCancel()
                        }
                    }
                }
            }

            val stepImageRgbs = if (step == 1) imageRgbs else emptyArray()
            val stepImageWidths = if (step == 1) imageWidths else IntArray(0)
            val stepImageHeights = if (step == 1) imageHeights else IntArray(0)

            val result = try {
                LlamaCppNativeBridge.nativeGenerateStream(
                    roles = workingRoles.toTypedArray(),
                    contents = workingContents.toTypedArray(),
                    temperature = request.parameters.temperature,
                    topP = request.parameters.topP,
                    topK = request.parameters.topK,
                    repeatPenalty = request.parameters.repeatPenalty,
                    maxTokens = request.parameters.maxTokens,
                    thinkingMode = request.thinkingMode,
                    useJinja = rc.useJinjaTemplate,
                    imageRgbs = stepImageRgbs,
                    imageWidths = stepImageWidths,
                    imageHeights = stepImageHeights,
                    callback = callback
                )
            } finally {
                watchdogJob.cancel()
            }
            LlamaCppNativeBridge.drainLogsToLogger()

            val stepGenTokens = result.coerceAtLeast(stepTokens)
            cumulativeTokens += stepGenTokens
            val nowEnd = System.currentTimeMillis()
            val totalElapsed = (nowEnd - startedAt).coerceAtLeast(1L)

            if (watchdogTriggered.get()) {
                _status.value = EngineState.ERROR
                channel.trySend(
                    GenerationChunk(
                        deltaText = "[Tempo limite excedido: 60 s sem progresso do motor durante o ciclo do agente.]",
                        isFinished = true,
                        tokensGenerated = cumulativeTokens,
                        elapsedMs = totalElapsed,
                        agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                    )
                )
                return cumulativeTokens to cumulativeVisibleChars
            }

            if (result < 0) {
                _status.value = EngineState.ERROR
                val errText = when (result) {
                    -10 -> "Projetor multimodal (`mmproj`) não carregado ou incompatível com este modelo."
                    -11 -> "Não foi possível processar os tokens da imagem no projetor multimodal (`mmproj`)."
                    -12 -> "O histórico do agente excedeu o contexto atual (${formatContextTokensLabel(actualCtx)}). Aumente o contexto ou inicie um novo chat."
                    else -> "\n\n[Erro nativo llama.cpp: código $result. Consulte Downloads/NucleoChat]"
                }
                channel.trySend(
                    GenerationChunk(
                        deltaText = errText,
                        isFinished = true,
                        tokensGenerated = cumulativeTokens,
                        elapsedMs = totalElapsed,
                        agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                    )
                )
                return cumulativeTokens to cumulativeVisibleChars
            }

            val finalRaw = stepRaw.toString()
            val parsedCall = if (step <= maxToolRounds) {
                TermuxAgentPromptAndParser.extractNextToolCall(
                    rawAssistantOutput = finalRaw,
                    allowUnclosedAtEnd = true
                )
            } else {
                null
            }

            var finalVisible = TermuxAgentPromptAndParser.stripToolCallArtifacts(
                text = finalRaw,
                isStreaming = false
            )
            if (parsedCall != null && parsedCall.rawBlock.isNotEmpty() && finalVisible.contains(parsedCall.rawBlock)) {
                finalVisible = finalVisible.replace(parsedCall.rawBlock, "")
            }

            NucleoLogger.i(
                "TermuxAgent",
                "Passo $step finalizado: rc=$result, tokens=$stepGenTokens, rawChars=${finalRaw.length}, visibleChars=${finalVisible.length}, tool=${parsedCall?.toolName ?: "nenhuma"}"
            )
            if (parsedCall == null) {
                val nonThinkPreview = TermuxAgentPromptAndParser.stripThinkingForToolScan(finalRaw).trim()
                if (nonThinkPreview.contains("{") || nonThinkPreview.contains("tool", ignoreCase = true)) {
                    NucleoLogger.w(
                        "TermuxAgent",
                        "Nenhuma tool detectada no passo $step; prévia fora do thinking: ${nonThinkPreview.take(180).replace('\n', ' ')}"
                    )
                }
            }

            if (finalVisible.length > stepEmittedVisibleChars) {
                val rawDelta = finalVisible.substring(stepEmittedVisibleChars)
                val delta = if (stepEmittedVisibleChars == 0 && cumulativeVisibleChars > 0 && rawDelta.isNotBlank()) {
                    "\n\n$rawDelta"
                } else {
                    rawDelta
                }
                cumulativeVisibleChars += delta.length
                channel.trySend(
                    GenerationChunk(
                        deltaText = delta,
                        isFinished = false,
                        tokensGenerated = cumulativeTokens,
                        elapsedMs = totalElapsed,
                        agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                    )
                )
            }

            if (parsedCall != null) {
                scope.coroutineContext.ensureActive()
                val runningAction = TermuxAgentPromptAndParser.createRunningAction(parsedCall)
                actionLogs += runningAction
                channel.trySend(
                    GenerationChunk(
                        deltaText = "",
                        isFinished = false,
                        tokensGenerated = cumulativeTokens,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                        agentActions = actionLogs.toList()
                    )
                )

                val toolResult = termuxAgentClient.executeTool(
                    tunnelUrl = tunnelUrl,
                    token = token,
                    toolName = parsedCall.toolName,
                    arguments = parsedCall.arguments
                )
                scope.coroutineContext.ensureActive()

                val completedAction = TermuxAgentPromptAndParser.createCompletedAction(
                    running = runningAction,
                    call = parsedCall,
                    result = toolResult,
                    readFileLineCounts = readFileLineCounts
                )
                actionLogs[actionLogs.lastIndex] = completedAction
                channel.trySend(
                    GenerationChunk(
                        deltaText = "",
                        isFinished = false,
                        tokensGenerated = cumulativeTokens,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                        agentActions = actionLogs.toList()
                    )
                )

                workingRoles += "assistant"
                workingContents += parsedCall.rawBlock
                workingRoles += "user"
                val responseMsg = buildString {
                    append(TermuxAgentPromptAndParser.formatToolResponseForModel(parsedCall.toolName, toolResult))
                    if (step == maxToolRounds) {
                        append("\n\nLimite de etapas atingido. Responda ao usuário agora resumindo o que foi feito e encontrado.")
                    }
                }
                workingContents += responseMsg
                continue
            }

            _status.value = EngineState.READY
            val fallbackDelta = if (cumulativeVisibleChars == 0 && scope.isActive) {
                if (actionLogs.isNotEmpty()) {
                    "Ações concluídas no Termux."
                } else {
                    "[O modelo não retornou texto visível (tokens=$result). Consulte os detalhes em Downloads/NucleoChat.]"
                }
            } else {
                ""
            }
            channel.trySend(
                GenerationChunk(
                    deltaText = fallbackDelta,
                    isFinished = true,
                    tokensGenerated = cumulativeTokens,
                    elapsedMs = totalElapsed,
                    agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
                )
            )
            return cumulativeTokens to (cumulativeVisibleChars + fallbackDelta.length)
        }

        _status.value = EngineState.READY
        channel.trySend(
            GenerationChunk(
                deltaText = "",
                isFinished = true,
                tokensGenerated = cumulativeTokens,
                elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                agentActions = actionLogs.toList().takeIf { it.isNotEmpty() }
            )
        )
        return cumulativeTokens to cumulativeVisibleChars
    }

    private fun trimWorkingConversationForBudget(
        roles: MutableList<String>,
        contents: MutableList<String>,
        charBudget: Int
    ) {
        val protectedPrefixCount = if (roles.firstOrNull() == "system") 2 else 1
        while (roles.size > protectedPrefixCount + 2 && contents.sumOf { it.length } > charBudget) {
            val removeIdx = protectedPrefixCount
            if (removeIdx + 1 < roles.size) {
                roles.removeAt(removeIdx)
                contents.removeAt(removeIdx)
                roles.removeAt(removeIdx)
                contents.removeAt(removeIdx)
            } else {
                break
            }
        }
    }

    private fun computeSinglePassCharBudget(ctxSize: Int): Int {
        val reserveTokens = minOf(ctxSize / 4, 2048).coerceAtLeast(512)
        val availablePromptTokens = (ctxSize - reserveTokens).coerceAtLeast(1024)
        return (availablePromptTokens * 2.4f).toInt().coerceAtLeast(3000)
    }

    private fun sanitizeHistoryForRequest(request: InferenceRequest): List<MessageEntity> {
        val recent = request.history.filter { it.content.isNotBlank() }
        return if (
            recent.lastOrNull()?.role == MessageRole.USER &&
            recent.lastOrNull()?.content?.trim() == request.userPrompt.trim()
        ) {
            recent.dropLast(1)
        } else {
            recent
        }
    }

    private suspend fun compressChatHistory(
        scope: CoroutineScope,
        channel: ProducerScope<GenerationChunk>,
        olderMessages: List<MessageEntity>,
        maxSummaryChars: Int,
        useJinja: Boolean
    ): String {
        val deterministicFallback = compressHistoryDeterministically(olderMessages, maxSummaryChars)
        val transcript = olderMessages.joinToString("\n\n") { msg ->
            val role = when (msg.role) {
                MessageRole.USER -> "Usuário"
                MessageRole.ASSISTANT -> "Assistente"
                else -> "Sistema"
            }
            val cleaned = stripCompletedThinking(msg.content).trim()
            "$role: $cleaned"
        }.take(9000)

        if (transcript.isBlank()) return ""

        val llmSummary = runInternalPass(
            scope = scope,
            channel = channel,
            phaseLabel = "Comprimindo histórico",
            systemPrompt = "Resuma a conversa abaixo em tópicos objetivos em português, preservando fatos, decisões, nomes e preferências do usuário.",
            userPrompt = transcript,
            maxTokens = 320,
            useJinja = useJinja
        )
        return if (llmSummary.isNotBlank()) {
            "Resumo do histórico anterior:\n${llmSummary.take(maxSummaryChars)}"
        } else {
            deterministicFallback
        }
    }

    private fun CoroutineScope.launchWatchdog(
        firstTokenReceived: AtomicBoolean,
        watchdogTriggered: AtomicBoolean,
        lastActivityAt: AtomicLong,
        label: String
    ) = launch(Dispatchers.IO) {
        while (!firstTokenReceived.get() && isActive) {
            delay(5_000L)
            val idleMs = System.currentTimeMillis() - lastActivityAt.get()
            if (!firstTokenReceived.get() && idleMs >= 60_000L) {
                watchdogTriggered.set(true)
                NucleoLogger.e(
                    "Inference",
                    "Watchdog: 60 s sem atividade ($label); cancelando llama_decode."
                )
                LlamaCppNativeBridge.nativeCancel()
                LlamaCppNativeBridge.drainLogsToLogger()
                break
            }
        }
    }

    private suspend fun processLargeContentInChunks(
        scope: CoroutineScope,
        channel: ProducerScope<GenerationChunk>,
        request: InferenceRequest,
        attachments: List<LoadedTextAttachment>,
        largePastedPrompt: String?,
        ctxSize: Int,
        singlePassCharBudget: Int
    ): String {
        val chunkCharLimit = ((ctxSize * 0.55f) * 2.4f).toInt().coerceIn(3500, 14000)
        val nonTextNotes = StringBuilder()
        val rawChunks = mutableListOf<Pair<String, String>>()

        if (!largePastedPrompt.isNullOrBlank()) {
            val pastedPieces = splitTextIntoChunks(largePastedPrompt, chunkCharLimit)
            for (piece in pastedPieces) {
                rawChunks += "Texto colado no chat" to piece
            }
        }

        for (att in attachments) {
            if (att.isImage) {
                continue
            } else if (att.textContent.isNullOrBlank()) {
                nonTextNotes.append("[Arquivo anexado: ${att.displayName} (${att.mimeType})]\n")
            } else {
                val pieces = splitTextIntoChunks(att.textContent, chunkCharLimit)
                for (piece in pieces) {
                    rawChunks += att.displayName to piece
                }
            }
        }

        if (rawChunks.isEmpty()) {
            return nonTextNotes.toString().trim()
        }

        val totalParts = rawChunks.size
        val docChunks = rawChunks.mapIndexed { idx, (name, text) ->
            DocumentChunk(
                fileName = name,
                partNumber = idx + 1,
                totalParts = totalParts,
                content = text
            )
        }

        val userQuestion = when {
            largePastedPrompt != null -> "Analise, organize e responda integralmente sobre o texto colado."
            request.userPrompt.isNotBlank() -> request.userPrompt
            else -> "Analise e resuma integralmente todo o conteúdo deste arquivo."
        }
        val extractionTokensPerPart = when {
            totalParts <= 4 -> 768
            totalParts <= 10 -> 512
            else -> 384
        }

        NucleoLogger.i(
            "Inference",
            "Leitura segmentada iniciada: $totalParts partes (chunkCharLimit=$chunkCharLimit, maxExtractTok=$extractionTokensPerPart)"
        )

        val extractedNotes = mutableListOf<String>()
        for (chunk in docChunks) {
            scope.coroutineContext.ensureActive()
            val phaseLabel = "Lendo conteúdo (${chunk.partNumber}/${chunk.totalParts})"
            val extractPrompt = buildString {
                appendLine("Você está analisando a parte ${chunk.partNumber} de ${chunk.totalParts} de \"${chunk.fileName}\".")
                appendLine("Objetivo do usuário: \"$userQuestion\"")
                appendLine("Extraia de forma fiel, objetiva e completa todos os fatos, dados, números, trechos importantes e respostas presentes nesta parte.")
                appendLine()
                appendLine("--- INÍCIO PARTE ${chunk.partNumber}/${chunk.totalParts} (${chunk.fileName}) ---")
                appendLine(chunk.content)
                append("--- FIM PARTE ${chunk.partNumber}/${chunk.totalParts} ---")
            }

            val note = runInternalPass(
                scope = scope,
                channel = channel,
                phaseLabel = phaseLabel,
                systemPrompt = "Você é um leitor técnico preciso. Extraia fielmente as informações relevantes da parte recebida sem inventar dados.",
                userPrompt = extractPrompt,
                maxTokens = extractionTokensPerPart,
                useJinja = request.runtimeConfig.useJinjaTemplate
            )
            extractedNotes += "### ${chunk.fileName} — Parte ${chunk.partNumber}/${chunk.totalParts}\n${note.ifBlank { chunk.content.take(1200) }}"
        }

        var mergedNotes = extractedNotes.joinToString("\n\n")
        var mergeRound = 1
        while (mergedNotes.length > (singlePassCharBudget * 0.85f).toInt() && extractedNotes.size > 1) {
            scope.coroutineContext.ensureActive()
            val noteGroups = splitTextIntoChunks(mergedNotes, chunkCharLimit)
            val nextNotes = mutableListOf<String>()
            noteGroups.forEachIndexed { idx, groupText ->
                scope.coroutineContext.ensureActive()
                val label = "Consolidando notas R$mergeRound (${idx + 1}/${noteGroups.size})"
                val consolidated = runInternalPass(
                    scope = scope,
                    channel = channel,
                    phaseLabel = label,
                    systemPrompt = "Consolide as anotações abaixo preservando todos os fatos, números e detalhes relevantes para o pedido do usuário.",
                    userPrompt = "Objetivo do usuário: \"$userQuestion\"\n\nAnotações extraídas:\n$groupText",
                    maxTokens = 640,
                    useJinja = request.runtimeConfig.useJinjaTemplate
                )
                nextNotes += consolidated.ifBlank { groupText.take(2000) }
            }
            extractedNotes.clear()
            extractedNotes.addAll(nextNotes)
            mergedNotes = extractedNotes.joinToString("\n\n")
            mergeRound++
            if (mergeRound > 3) break
        }

        return buildString {
            if (nonTextNotes.isNotEmpty()) {
                appendLine(nonTextNotes.toString().trim())
                appendLine()
            }
            appendLine("=== LEITURA COMPLETA ($totalParts partes analisadas) ===")
            appendLine(mergedNotes)
            append("=== FIM DO CONTEÚDO ANALISADO ===")
        }.trim()
    }

    private fun runInternalPass(
        scope: CoroutineScope,
        channel: ProducerScope<GenerationChunk>,
        phaseLabel: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        useJinja: Boolean
    ): String {
        val startedAt = System.currentTimeMillis()
        val firstTokenReceived = AtomicBoolean(false)
        val watchdogTriggered = AtomicBoolean(false)
        val lastActivityAt = AtomicLong(startedAt)
        val buffer = StringBuilder()

        val watchdogJob = scope.launchWatchdog(
            firstTokenReceived = firstTokenReceived,
            watchdogTriggered = watchdogTriggered,
            lastActivityAt = lastActivityAt,
            label = phaseLabel
        )

        val callback = object : LlamaCppNativeBridge.TokenCallback {
            override fun onPrefillProgress(processedTokens: Int, totalTokens: Int) {
                lastActivityAt.set(System.currentTimeMillis())
                channel.trySend(
                    GenerationChunk(
                        deltaText = "",
                        isFinished = false,
                        tokensGenerated = 0,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                        isPrefill = true,
                        prefillProcessedTokens = processedTokens,
                        prefillTotalTokens = totalTokens,
                        prefillPhaseLabel = phaseLabel
                    )
                )
            }

            override fun onTokenBytes(bytes: ByteArray) {
                lastActivityAt.set(System.currentTimeMillis())
                if (firstTokenReceived.compareAndSet(false, true)) {
                    watchdogJob.cancel()
                }
                buffer.append(String(bytes, StandardCharsets.UTF_8))
            }
        }

        val rc = try {
            LlamaCppNativeBridge.nativeGenerateStream(
                roles = arrayOf("system", "user"),
                contents = arrayOf(systemPrompt, userPrompt),
                temperature = 0.2f,
                topP = 0.9f,
                topK = 40,
                repeatPenalty = 1.08f,
                maxTokens = maxTokens,
                thinkingMode = "off",
                useJinja = useJinja,
                imageRgbs = emptyArray(),
                imageWidths = IntArray(0),
                imageHeights = IntArray(0),
                callback = callback
            )
        } finally {
            watchdogJob.cancel()
        }
        LlamaCppNativeBridge.drainLogsToLogger()
        NucleoLogger.i(
            "Inference",
            "Passo '$phaseLabel' finalizado: rc=$rc, chars=${buffer.length}, tempo=${System.currentTimeMillis() - startedAt}ms"
        )
        return stripCompletedThinking(buffer.toString()).trim()
    }

    private fun buildChatArrays(
        systemPrompt: String,
        history: List<MessageEntity>,
        userPrompt: String,
        attachmentContextOverride: String,
        maxHistoryItems: Int
    ): Pair<Array<String>, Array<String>> {
        val roles = mutableListOf<String>()
        val contents = mutableListOf<String>()

        if (systemPrompt.isNotBlank()) {
            roles += "system"
            contents += systemPrompt.trim()
        }

        val recentHistory = history
            .filter { it.content.isNotBlank() }
            .takeLast(maxHistoryItems)

        for (msg in recentHistory) {
            val mappedRole = when (msg.role) {
                MessageRole.USER -> "user"
                MessageRole.ASSISTANT -> "assistant"
                MessageRole.SYSTEM_NOTE -> "system"
                else -> "user"
            }
            val cleanedContent = if (msg.role == MessageRole.ASSISTANT) {
                stripCompletedThinking(msg.content)
            } else {
                msg.content
            }
            roles += mappedRole
            contents += cleanedContent
        }

        val finalUserPrompt = buildString {
            if (attachmentContextOverride.isNotBlank()) {
                append(attachmentContextOverride)
                append("\n\n")
            }
            append(userPrompt)
        }.trim().ifBlank { "Descreva detalhadamente o conteúdo enviado." }

        roles += "user"
        contents += finalUserPrompt

        return roles.toTypedArray() to contents.toTypedArray()
    }

    private fun stripCompletedThinking(text: String): String {
        return stripThinkingAndChannelBlocks(text).ifEmpty { text }
    }

    private fun loadAttachmentsContent(attachments: List<ChatAttachment>): List<LoadedTextAttachment> {
        return attachments.map { att ->
            val content = if (att.isImage) null else readFullTextAttachment(att.uriString, att.displayName)
            LoadedTextAttachment(
                displayName = att.displayName,
                mimeType = att.mimeType,
                isImage = att.isImage,
                textContent = content
            )
        }
    }

    private fun buildDirectAttachmentContext(attachments: List<LoadedTextAttachment>): String {
        if (attachments.isEmpty()) return ""
        val sb = StringBuilder()
        for (att in attachments) {
            if (att.isImage) {
                continue
            } else if (att.textContent != null) {
                sb.append("--- Arquivo: ${att.displayName} ---\n")
                sb.append(att.textContent)
                sb.append("\n--- Fim do arquivo ---\n")
            } else {
                sb.append("[Arquivo anexado: ${att.displayName} (${att.mimeType})]\n")
            }
        }
        return sb.toString().trim()
    }

    private fun decodeAttachmentToRgb(
        uriString: String,
        displayName: String,
        maxEdge: Int = 512
    ): DecodedRgbImage? {
        return try {
            val uri = Uri.parse(uriString)
            var bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val srcW = info.size.width
                    val srcH = info.size.height
                    val longest = maxOf(srcW, srcH)
                    if (longest > maxEdge && srcW > 0 && srcH > 0) {
                        val scale = maxEdge.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (srcW * scale).toInt().coerceAtLeast(1),
                            (srcH * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                decodeLegacyBitmapWithExif(uri, maxEdge)
            } ?: return null

            if (bitmap.config != Bitmap.Config.ARGB_8888) {
                val converted = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                if (converted != null) {
                    bitmap.recycle()
                    bitmap = converted
                }
            }

            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) {
                bitmap.recycle()
                return null
            }

            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.recycle()

            val rgb = ByteArray(width * height * 3)
            var outIdx = 0
            for (pixel in pixels) {
                rgb[outIdx++] = ((pixel shr 16) and 0xFF).toByte()
                rgb[outIdx++] = ((pixel shr 8) and 0xFF).toByte()
                rgb[outIdx++] = (pixel and 0xFF).toByte()
            }
            NucleoLogger.i(
                "Inference",
                "Imagem decodificada p/ mtmd: '$displayName' (${width}x$height, ${rgb.size} bytes RGB)"
            )
            DecodedRgbImage(displayName = displayName, width = width, height = height, rgbBytes = rgb)
        } catch (t: Throwable) {
            NucleoLogger.e("Inference", "Falha ao decodificar imagem '$displayName'", t)
            null
        }
    }

    private fun decodeLegacyBitmapWithExif(uri: Uri, maxEdge: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (maxOf(rawW / sampleSize, rawH / sampleSize) > maxEdge * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        }

        if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
                bitmap = rotated
            }
        }

        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val scaled = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled !== bitmap) {
                bitmap.recycle()
                bitmap = scaled
            }
        }
        return bitmap
    }

    private fun readFullTextAttachment(
        uriString: String,
        displayName: String,
        maxBytes: Int = 4 * 1024 * 1024
    ): String? {
        return try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var totalRead = 0
                var truncatedByHardCap = false
                while (totalRead < maxBytes) {
                    val toRead = minOf(buf.size, maxBytes - totalRead)
                    val n = stream.read(buf, 0, toRead)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        if (buf[i].toInt() == 0) {
                            NucleoLogger.i("Inference", "Anexo '$displayName' ignorado como texto (conteúdo binário)")
                            return null
                        }
                    }
                    out.write(buf, 0, n)
                    totalRead += n
                }
                if (totalRead >= maxBytes && stream.read() != -1) {
                    truncatedByHardCap = true
                }
                if (totalRead <= 0) return null
                val decoded = String(out.toByteArray(), StandardCharsets.UTF_8)
                NucleoLogger.i(
                    "Inference",
                    "Anexo lido integralmente: '$displayName' ($totalRead bytes, ${decoded.length} chars, cap4MB=$truncatedByHardCap)"
                )
                decoded
            }
        } catch (t: Throwable) {
            NucleoLogger.e("Inference", "Erro ao ler anexo '$displayName'", t)
            null
        }
    }
}
