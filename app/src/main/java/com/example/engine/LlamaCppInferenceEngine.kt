package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.example.data.local.MessageRole
import com.example.data.local.ModelSlotEntity
import com.example.util.NucleoLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private data class LoadedTextAttachment(
    val displayName: String,
    val mimeType: String,
    val isImage: Boolean,
    val textContent: String?
)

private data class DocumentChunk(
    val fileName: String,
    val partNumber: Int,
    val totalParts: Int,
    val content: String
)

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
    private val context: Context
) : InferenceEngine {

    @Volatile
    private var lastLoadedPath: String? = null

    @Volatile
    private var lastLoadedCtx: Int = 0

    @Volatile
    private var lastLoadedKvK: String = KvCacheType.F16.id

    @Volatile
    private var lastLoadedKvV: String = KvCacheType.F16.id

    @Volatile
    private var lastLoadedFaMode: String = FlashAttentionMode.AUTO.id

    private val _status = MutableStateFlow(EngineState.READY)
    override val status: StateFlow<EngineState> = _status.asStateFlow()

    private val _thinkingCapability = MutableStateFlow(ThinkingCapability())
    override val thinkingCapability: StateFlow<ThinkingCapability> = _thinkingCapability.asStateFlow()

    override val capabilities = EngineCapabilities(
        engineName = "llama.cpp (arm64 + KleidiAI)",
        engineVersion = "JNI Native",
        supportsStreaming = true,
        supportsLocalGguf = true,
        supportsSystemPrompts = true,
        isStructuralMode = false
    )

    override fun clearThinkingCapability() {
        _thinkingCapability.value = ThinkingCapability()
    }

    private fun refreshThinkingCapabilityFromNative() {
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
        NucleoLogger.i(
            "Inference",
            "Capacidade de thinking pelo template GGUF: suportado=${modes.isNotEmpty()}, modos=$modes, padrao=$defaultMode"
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

        val ctxSize = computeSafeContextSize(modelSlot, modelFile, hasLargeAttachment = false)
        if (
            lastLoadedPath == modelFile.absolutePath &&
            lastLoadedCtx == ctxSize &&
            lastLoadedKvK == runtimeConfig.kvCacheTypeK &&
            lastLoadedKvV == runtimeConfig.kvCacheTypeV &&
            lastLoadedFaMode == runtimeConfig.flashAttentionMode &&
            _status.value == EngineState.READY
        ) {
            NucleoLogger.i(
                "Inference",
                "Modelo já pré-carregado em memória: ${modelFile.name} (ctx=$ctxSize, kv=${runtimeConfig.kvCacheTypeK}/${runtimeConfig.kvCacheTypeV}, fa=${runtimeConfig.flashAttentionMode})"
            )
            if (!_thinkingCapability.value.isSupported) {
                refreshThinkingCapabilityFromNative()
            }
            return true
        }

        _status.value = EngineState.INITIALIZING
        NucleoLogger.i(
            "Inference",
            "Pré-carregando modelo ao iniciar chat: ${modelFile.name} (ctx=$ctxSize, kv=${runtimeConfig.kvCacheTypeK}/${runtimeConfig.kvCacheTypeV}, fa=${runtimeConfig.flashAttentionMode})..."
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
                        val loaded = LlamaCppNativeBridge.nativeLoadModel(
                            modelPath = modelFile.absolutePath,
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
                            lastLoadedCtx = actualCtx
                            lastLoadedKvK = runtimeConfig.kvCacheTypeK
                            lastLoadedKvV = runtimeConfig.kvCacheTypeV
                            lastLoadedFaMode = runtimeConfig.flashAttentionMode
                            refreshThinkingCapabilityFromNative()
                            if (_status.value == EngineState.INITIALIZING) {
                                _status.value = EngineState.READY
                            }
                            NucleoLogger.i("Inference", "Pré-carregamento concluído com sucesso: ${modelFile.name}")
                        } else {
                            lastLoadedPath = null
                            lastLoadedCtx = 0
                            lastLoadedKvK = KvCacheType.F16.id
                            lastLoadedKvV = KvCacheType.F16.id
                            lastLoadedFaMode = FlashAttentionMode.AUTO.id
                            clearThinkingCapability()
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

    private fun computeSafeContextSize(
        modelSlot: ModelSlotEntity,
        modelFile: File,
        hasLargeAttachment: Boolean
    ): Int {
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
        val slotTarget = modelSlot.contextLength.coerceIn(4096, 16384)

        val capCtx = when {
            availMb in 1L..900L -> 4096
            hasLargeAttachment && (availMb >= 1700L || totalMb >= 5200L) -> 16384
            hasLargeAttachment -> 8192
            availMb >= 1400L || totalMb >= 5000L -> maxOf(8192, slotTarget.coerceAtMost(8192))
            modelMb > 2400L && totalMb in 1L..4500L -> 4096
            else -> 8192
        }

        val safeCtx = if (hasLargeAttachment) {
            capCtx.coerceAtLeast(slotTarget.coerceAtMost(16384))
        } else {
            slotTarget.coerceIn(4096, capCtx)
        }
        NucleoLogger.i(
            "Inference",
            "Memória p/ inferência: livre=${availMb}MB/${totalMb}MB, modelo=${modelMb}MB, ctx=$safeCtx (solicitado=${modelSlot.contextLength}, anexoGrande=$hasLargeAttachment)"
        )
        return safeCtx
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

            try {
                val loadedAttachments = loadAttachmentsContent(request.attachments)
                val totalAttachmentChars = loadedAttachments.sumOf { it.textContent?.length ?: 0 }
                val hasLargeAttachment = totalAttachmentChars > 4000

                val rc = request.runtimeConfig
                val ctxSize = computeSafeContextSize(request.modelSlot, modelFile, hasLargeAttachment)
                val alreadyLoaded = (
                    lastLoadedPath == modelFile.absolutePath &&
                        lastLoadedCtx == ctxSize &&
                        lastLoadedKvK == rc.kvCacheTypeK &&
                        lastLoadedKvV == rc.kvCacheTypeV &&
                        lastLoadedFaMode == rc.flashAttentionMode
                    )
                if (!alreadyLoaded) {
                    _status.value = EngineState.INITIALIZING
                    NucleoLogger.i(
                        "Inference",
                        "Carregando/ajustando contexto nativo (ctx=$ctxSize, kv=${rc.kvCacheTypeK}/${rc.kvCacheTypeV}, fa=${rc.flashAttentionMode})..."
                    )
                }
                val loaded = LlamaCppNativeBridge.nativeLoadModel(
                    modelPath = modelFile.absolutePath,
                    nCtxRequested = ctxSize,
                    kvTypeK = rc.kvCacheTypeK,
                    kvTypeV = rc.kvCacheTypeV,
                    flashAttnMode = rc.flashAttentionMode
                )
                LlamaCppNativeBridge.drainLogsToLogger()

                if (!loaded) {
                    lastLoadedPath = null
                    lastLoadedCtx = 0
                    lastLoadedKvK = KvCacheType.F16.id
                    lastLoadedKvV = KvCacheType.F16.id
                    lastLoadedFaMode = FlashAttentionMode.AUTO.id
                    clearThinkingCapability()
                    NucleoLogger.e("Inference", "nativeLoadModel retornou false para ${modelFile.absolutePath}")
                    _status.value = EngineState.ERROR
                    trySend(
                        GenerationChunk(
                            deltaText = "Não foi possível carregar o arquivo GGUF em `${modelFile.name}`. Verifique o log em `Downloads/NucleoChat` ou se há RAM disponível.",
                            isFinished = true,
                            tokensGenerated = 0,
                            elapsedMs = System.currentTimeMillis() - startedAt
                        )
                    )
                    finishedNormally = true
                    close()
                    return@launch
                }

                val actualCtx = runCatching { LlamaCppNativeBridge.nativeGetContextSize() }
                    .getOrDefault(ctxSize)
                    .takeIf { it > 0 } ?: ctxSize
                lastLoadedPath = modelFile.absolutePath
                lastLoadedCtx = actualCtx
                lastLoadedKvK = rc.kvCacheTypeK
                lastLoadedKvV = rc.kvCacheTypeV
                lastLoadedFaMode = rc.flashAttentionMode
                refreshThinkingCapabilityFromNative()
                _status.value = EngineState.GENERATING

                val singlePassCharBudget = computeSinglePassCharBudget(actualCtx)
                val basePromptChars = request.systemPrompt.length +
                    request.userPrompt.length +
                    request.history.takeLast(16).sumOf { it.content.length }

                val totalDirectChars = totalAttachmentChars + basePromptChars
                val textAttachments = loadedAttachments.filter { !it.textContent.isNullOrBlank() }

                val (roles, contents) = if (textAttachments.isNotEmpty() && totalDirectChars > singlePassCharBudget) {
                    NucleoLogger.i(
                        "Inference",
                        "Anexo(s) excedem janela única ($totalDirectChars chars > orçamento $singlePassCharBudget chars em ctx=$actualCtx); iniciando leitura integral em partes..."
                    )
                    val consolidatedAttachmentContext = processLargeAttachmentsInChunks(
                        scope = this,
                        channel = this@callbackFlow,
                        request = request,
                        attachments = loadedAttachments,
                        ctxSize = actualCtx,
                        singlePassCharBudget = singlePassCharBudget
                    )
                    buildChatArrays(
                        request = request,
                        attachmentContextOverride = consolidatedAttachmentContext,
                        maxHistoryItems = 6
                    )
                } else {
                    val directContext = buildDirectAttachmentContext(loadedAttachments)
                    buildChatArrays(
                        request = request,
                        attachmentContextOverride = directContext,
                        maxHistoryItems = 16
                    )
                }

                coroutineContext.ensureActive()

                val finalPhaseLabel = if (textAttachments.isNotEmpty() && totalDirectChars > singlePassCharBudget) {
                    "Consolidando resposta"
                } else {
                    "Processando prompt"
                }

                NucleoLogger.i(
                    "Inference",
                    "Disparando nativeGenerateStream final: msgs=${roles.size}, promptChars=${contents.sumOf { it.length }}, temp=${request.parameters.temperature}, topP=${request.parameters.topP}, topK=${request.parameters.topK}, maxTokens=${request.parameters.maxTokens}, thinking=${request.thinkingMode}, jinja=${rc.useJinjaTemplate}"
                )

                val firstTokenReceived = AtomicBoolean(false)
                val watchdogTriggered = AtomicBoolean(false)
                val lastActivityAt = AtomicLong(System.currentTimeMillis())
                var generationStartMs = 0L

                val watchdogJob = launchWatchdog(
                    firstTokenReceived = firstTokenReceived,
                    watchdogTriggered = watchdogTriggered,
                    lastActivityAt = lastActivityAt,
                    label = "resposta final"
                )

                val callback = object : LlamaCppNativeBridge.TokenCallback {
                    override fun onPrefillProgress(processedTokens: Int, totalTokens: Int) {
                        lastActivityAt.set(System.currentTimeMillis())
                        trySend(
                            GenerationChunk(
                                deltaText = "",
                                isFinished = false,
                                tokensGenerated = 0,
                                elapsedMs = System.currentTimeMillis() - startedAt,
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
                    trySend(
                        GenerationChunk(
                            deltaText = "\n\n[Erro nativo llama.cpp: código $result. Consulte Downloads/NucleoChat]",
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
    }

    private fun computeSinglePassCharBudget(ctxSize: Int): Int {
        val reserveTokens = minOf(ctxSize / 4, 1536).coerceAtLeast(512)
        val availablePromptTokens = (ctxSize - reserveTokens).coerceAtLeast(1024)
        return (availablePromptTokens * 2.4f).toInt().coerceAtLeast(3000)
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

    private suspend fun processLargeAttachmentsInChunks(
        scope: CoroutineScope,
        channel: ProducerScope<GenerationChunk>,
        request: InferenceRequest,
        attachments: List<LoadedTextAttachment>,
        ctxSize: Int,
        singlePassCharBudget: Int
    ): String {
        val chunkCharLimit = ((ctxSize * 0.55f) * 2.4f).toInt().coerceIn(3500, 14000)
        val nonTextNotes = StringBuilder()
        val rawChunks = mutableListOf<Pair<String, String>>()

        for (att in attachments) {
            if (att.isImage) {
                nonTextNotes.append("[Imagem anexada: ${att.displayName} (${att.mimeType}) — projetor multimodal mtmd não carregado]\n")
            } else if (att.textContent.isNullOrBlank()) {
                nonTextNotes.append("[Arquivo anexado: ${att.displayName} (${att.mimeType})]\n")
            } else {
                val pieces = splitTextIntoChunks(att.textContent, chunkCharLimit)
                for (piece in pieces) {
                    rawChunks += att.displayName to piece
                }
            }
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

        val userQuestion = request.userPrompt.ifBlank {
            "Analise e resuma integralmente todo o conteúdo deste arquivo."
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
            val phaseLabel = "Lendo arquivo (${chunk.partNumber}/${chunk.totalParts})"
            val extractPrompt = buildString {
                appendLine("Você está analisando a parte ${chunk.partNumber} de ${chunk.totalParts} do arquivo \"${chunk.fileName}\".")
                appendLine("Pedido do usuário: \"$userQuestion\"")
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
                    userPrompt = "Pedido do usuário: \"$userQuestion\"\n\nAnotações extraídas:\n$groupText",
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
            appendLine("=== LEITURA COMPLETA DOS ARQUIVOS ANEXADOS ($totalParts partes analisadas) ===")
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
        request: InferenceRequest,
        attachmentContextOverride: String,
        maxHistoryItems: Int
    ): Pair<Array<String>, Array<String>> {
        val roles = mutableListOf<String>()
        val contents = mutableListOf<String>()

        if (request.systemPrompt.isNotBlank()) {
            roles += "system"
            contents += request.systemPrompt.trim()
        }

        val recentHistory = request.history
            .filter { it.content.isNotBlank() }
            .takeLast(maxHistoryItems)

        val historyWithoutDuplicateTail = if (
            recentHistory.lastOrNull()?.role == MessageRole.USER &&
            recentHistory.lastOrNull()?.content?.trim() == request.userPrompt.trim()
        ) {
            recentHistory.dropLast(1)
        } else {
            recentHistory
        }

        for (msg in historyWithoutDuplicateTail) {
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
            append(request.userPrompt)
        }.trim()

        roles += "user"
        contents += finalUserPrompt

        return roles.toTypedArray() to contents.toTypedArray()
    }

    private fun stripCompletedThinking(text: String): String {
        val closeTag = "</think>"
        val closeIdx = text.indexOf(closeTag)
        if (closeIdx < 0) return text
        val after = text.substring(closeIdx + closeTag.length).trimStart()
        return after.ifEmpty { text }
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
                sb.append("[Imagem anexada: ${att.displayName} (${att.mimeType}) — projetor multimodal mtmd não carregado]\n")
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
