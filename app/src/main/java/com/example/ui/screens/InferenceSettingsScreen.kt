package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.CONTEXT_SIZE_STEPS
import com.example.engine.FlashAttentionMode
import com.example.engine.GenerationParameters
import com.example.engine.KvCacheType
import com.example.engine.formatContextTokensLabel
import com.example.ui.components.NucleoIcons
import com.example.ui.viewmodel.NucleoViewModel
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun InferenceSettingsScreen(
    viewModel: NucleoViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
    val draftConfig by viewModel.draftNewChatConfig.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val modelRecoveryMode by viewModel.modelRecoveryMode.collectAsStateWithLifecycle()

    val currentSystemPrompt = activeConversation?.activeSystemPrompt ?: draftConfig.systemPrompt
    val currentParams = activeConversation?.let {
        GenerationParameters(
            temperature = it.temperature,
            topP = it.topP,
            topK = it.topK,
            repeatPenalty = it.repeatPenalty,
            maxTokens = it.maxTokens
        )
    } ?: draftConfig.parameters

    var promptText by remember(currentSystemPrompt) { mutableStateOf(currentSystemPrompt) }
    var temperature by remember(currentParams) { mutableFloatStateOf(currentParams.temperature) }
    var repeatPenalty by remember(currentParams) { mutableFloatStateOf(currentParams.repeatPenalty) }
    var topP by remember(currentParams) { mutableFloatStateOf(currentParams.topP) }
    var topK by remember(currentParams) { mutableIntStateOf(currentParams.topK) }
    var maxTokens by remember(currentParams) { mutableIntStateOf(currentParams.maxTokens) }
    var kvTypeK by remember(preferences.kvCacheTypeK) { mutableStateOf(preferences.kvCacheTypeK) }
    var kvTypeV by remember(preferences.kvCacheTypeV) { mutableStateOf(preferences.kvCacheTypeV) }
    var flashAttentionMode by remember(preferences.flashAttentionMode) {
        mutableStateOf(preferences.flashAttentionMode)
    }
    var useJinjaTemplate by remember(preferences.useJinjaTemplate) {
        mutableStateOf(preferences.useJinjaTemplate)
    }
    var contextLength by remember(preferences.contextLength) {
        mutableIntStateOf(
            CONTEXT_SIZE_STEPS.minByOrNull { kotlin.math.abs(it - preferences.contextLength) } ?: 8192
        )
    }
    var threadCountOverride by remember(preferences.threadCountOverride) {
        mutableIntStateOf(preferences.threadCountOverride)
    }
    var pinBigCoresAffinity by remember(preferences.pinBigCoresAffinity) {
        mutableStateOf(preferences.pinBigCoresAffinity)
    }
    var useExtraBufts by remember(preferences.useExtraBufts) {
        mutableStateOf(preferences.useExtraBufts)
    }
    var useMlock by remember(preferences.useMlock) {
        mutableStateOf(preferences.useMlock)
    }
    var useMmap by remember(preferences.useMmap) {
        mutableStateOf(preferences.useMmap)
    }
    var backendMode by remember(preferences.backendMode) {
        mutableStateOf(preferences.backendMode)
    }
    var streamingUpdateIntervalMs by remember(preferences.streamingUpdateIntervalMs) {
        mutableIntStateOf(preferences.streamingUpdateIntervalMs)
    }

    LaunchedEffect(
        promptText, temperature, repeatPenalty, topP, topK, maxTokens,
        kvTypeK, kvTypeV, flashAttentionMode, useJinjaTemplate, contextLength,
        threadCountOverride, pinBigCoresAffinity, useExtraBufts, useMlock,
        useMmap, backendMode
    ) {
        delay(450)
        viewModel.setDefaultMaxTokens(maxTokens)
        viewModel.setEngineRuntimeSettings(
            kvCacheTypeK = kvTypeK,
            kvCacheTypeV = kvTypeV,
            flashAttentionMode = flashAttentionMode,
            useJinjaTemplate = useJinjaTemplate,
            contextLength = contextLength,
            threadCountOverride = threadCountOverride,
            pinBigCoresAffinity = pinBigCoresAffinity,
            useExtraBufts = useExtraBufts,
            useMlock = useMlock,
            useMmap = useMmap,
            backendMode = backendMode
        )
        viewModel.applyPromptAndParameters(
            systemPrompt = promptText,
            params = GenerationParameters(
                temperature = temperature,
                topP = topP,
                topK = topK,
                repeatPenalty = repeatPenalty,
                maxTokens = maxTokens
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.fillMaxWidth().weight(1f).widthIn(max = 720.dp)) {
            // Top bar idêntica à captura Inference settings
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .minimumInteractiveComponentSize()
                        .testTag("inference_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = "Ajustes de inferência",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (modelRecoveryMode) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Modo de recuperação",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "O carregamento anterior foi interrompido. O modelo não será iniciado automaticamente. Ajuste GPU, KV cache, contexto ou MMLock e tente novamente quando estiver pronto.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Button(
                                onClick = { viewModel.retryModelAfterRecovery() },
                                modifier = Modifier.fillMaxWidth().testTag("retry_model_recovery_button")
                            ) {
                                Text("Tentar carregar com estes ajustes")
                            }
                        }
                    }
                }

                Text(
                    text = "Estes valores são aplicados na conversa atual ou quando um assistente não possui ajustes próprios.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AtomicParameterCard(
                    title = "Temperatura",
                    valueDisplay = String.format(Locale.US, "%.2f", temperature),
                    minLabel = "0.00",
                    maxLabel = "2.00",
                    value = temperature,
                    range = 0f..2f,
                    tickCount = 15,
                    description = "Valores maiores produzem respostas mais variadas. Valores menores deixam as respostas mais focadas e determinísticas.",
                    onValueChange = { temperature = (it * 20f).roundToInt() / 20f }
                )

                AtomicParameterCard(
                    title = "Penalidade de repetição",
                    valueDisplay = String.format(Locale.US, "%.2f", repeatPenalty),
                    minLabel = "1.00",
                    maxLabel = "1.50",
                    value = repeatPenalty,
                    range = 1.0f..1.5f,
                    tickCount = 11,
                    description = "Desencoraja o modelo a repetir as mesmas palavras. Valores maiores reduzem repetições.",
                    onValueChange = { repeatPenalty = (it * 20f).roundToInt() / 20f }
                )

                AtomicParameterCard(
                    title = "Top-P (Nucleus)",
                    valueDisplay = String.format(Locale.US, "%.2f", topP),
                    minLabel = "0.10",
                    maxLabel = "1.00",
                    value = topP,
                    range = 0.1f..1.0f,
                    tickCount = 10,
                    description = "Restringe a escolha de tokens ao conjunto cuja probabilidade acumulada atinge o limite definido.",
                    onValueChange = { topP = (it * 20f).roundToInt() / 20f }
                )

                AtomicParameterCard(
                    title = "Top-K",
                    valueDisplay = topK.toString(),
                    minLabel = "1",
                    maxLabel = "100",
                    value = topK.toFloat(),
                    range = 1f..100f,
                    tickCount = 11,
                    description = "Limita a seleção aos K próximos tokens mais prováveis em cada etapa da geração.",
                    onValueChange = { topK = it.roundToInt().coerceIn(1, 100) }
                )

                AtomicParameterCard(
                    title = "Máximo de tokens na resposta",
                    valueDisplay = maxTokens.toString(),
                    minLabel = "512",
                    maxLabel = "8192",
                    value = maxTokens.toFloat(),
                    range = 512f..8192f,
                    tickCount = 15,
                    description = "Define o limite máximo de tokens gerados em uma resposta antes de encerrar.",
                    onValueChange = {
                        val snapped = ((it / 256f).roundToInt() * 256).coerceIn(512, 8192)
                        maxTokens = snapped
                    }
                )

                val ctxStepIdx = CONTEXT_SIZE_STEPS.indexOf(contextLength)
                    .takeIf { it >= 0 } ?: 1
                AtomicParameterCard(
                    title = "Janela de contexto (n_ctx)",
                    valueDisplay = "${formatContextTokensLabel(contextLength)} ($contextLength)",
                    minLabel = "4K",
                    maxLabel = "128K",
                    value = ctxStepIdx.toFloat(),
                    range = 0f..(CONTEXT_SIZE_STEPS.lastIndex).toFloat(),
                    tickCount = CONTEXT_SIZE_STEPS.size,
                    description = "Define o tamanho máximo de contexto (até 128K). Se um envio exceder a janela ou a RAM disponível, o motor adapta o contexto e comprime o chat automaticamente.",
                    onValueChange = { rawIdx ->
                        val idx = rawIdx.roundToInt().coerceIn(0, CONTEXT_SIZE_STEPS.lastIndex)
                        contextLength = CONTEXT_SIZE_STEPS[idx]
                    }
                )

                // Card compacto: Template Jinja + Flash Attention + CPU/KleidiAI/mlock
                EngineExecutionCompactCard(
                    useJinjaTemplate = useJinjaTemplate,
                    flashAttentionMode = flashAttentionMode,
                    threadCountOverride = threadCountOverride,
                    pinBigCoresAffinity = pinBigCoresAffinity,
                    useExtraBufts = useExtraBufts,
                    useMlock = useMlock,
                    onToggleJinja = { useJinjaTemplate = it },
                    onSelectFlashAttention = { mode ->
                        flashAttentionMode = mode
                        if (mode == FlashAttentionMode.DISABLED.id && kvTypeV != KvCacheType.F16.id) {
                            kvTypeV = KvCacheType.F16.id
                        }
                    },
                    onSelectThreadCount = { threadCountOverride = it },
                    onTogglePinAffinity = { pinBigCoresAffinity = it },
                    onToggleExtraBufts = { useExtraBufts = it },
                    onToggleMlock = { useMlock = it }
                )

                BackendAndMmapCard(
                    backendMode = backendMode,
                    useMmap = useMmap,
                    onBackendChange = { backendMode = it },
                    onMmapChange = { useMmap = it }
                )

                // Card compacto: KV Cache (Type K e Type V em Dropdowns)
                KvCacheCompactCard(
                    kvTypeK = kvTypeK,
                    kvTypeV = kvTypeV,
                    onSelectTypeK = { kvTypeK = it },
                    onSelectTypeV = { type ->
                        kvTypeV = type
                        if (type != KvCacheType.F16.id && flashAttentionMode == FlashAttentionMode.DISABLED.id) {
                            flashAttentionMode = FlashAttentionMode.ENABLED.id
                        }
                    }
                )

                // Intervalo configurável para atualização visual do streaming.
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Atualização do streaming",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (streamingUpdateIntervalMs < 1000) {
                                    "${streamingUpdateIntervalMs} ms"
                                } else {
                                    String.format(Locale.US, "%.1f s", streamingUpdateIntervalMs / 1000f)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("streaming_interval_value")
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Define de quanto em quanto tempo o texto aparece na tela. Não altera a velocidade de geração do modelo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = streamingUpdateIntervalMs.toFloat(),
                            onValueChange = { raw ->
                                streamingUpdateIntervalMs = ((raw / 100f).roundToInt() * 100)
                                    .coerceIn(100, 10_000)
                            },
                            onValueChangeFinished = {
                                viewModel.setStreamingUpdateIntervalMs(streamingUpdateIntervalMs)
                            },
                            valueRange = 100f..10_000f,
                            steps = 98,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("streaming_interval_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("100 ms", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("10 s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                // Card de Prompt de Sistema ativo
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Prompt de sistema ativo",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = promptText,
                            onValueChange = { promptText = it },
                            minLines = 3,
                            maxLines = 7,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sheet_system_prompt_input")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            kvTypeK = KvCacheType.F16.id
                            kvTypeV = KvCacheType.F16.id
                            flashAttentionMode = FlashAttentionMode.ENABLED.id
                            useJinjaTemplate = true
                            contextLength = 8192
                            threadCountOverride = 0
                            pinBigCoresAffinity = true
                            useExtraBufts = true
                            useMlock = false
                            useMmap = true
                            backendMode = "CPU"
                            viewModel.restoreAssistantDefaults { restoredPrompt, restoredParams ->
                                promptText = restoredPrompt
                                temperature = restoredParams.temperature
                                repeatPenalty = restoredParams.repeatPenalty
                                topP = restoredParams.topP
                                topK = restoredParams.topK
                                maxTokens = restoredParams.maxTokens
                            }
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("restore_params_button")
                    ) {
                        Text("Restaurar")
                    }

                    Button(
                        onClick = {
                            viewModel.setDefaultMaxTokens(maxTokens)
                            viewModel.setEngineRuntimeSettings(
                                kvCacheTypeK = kvTypeK,
                                kvCacheTypeV = kvTypeV,
                                flashAttentionMode = flashAttentionMode,
                                useJinjaTemplate = useJinjaTemplate,
                                contextLength = contextLength,
                                threadCountOverride = threadCountOverride,
                                pinBigCoresAffinity = pinBigCoresAffinity,
                                useExtraBufts = useExtraBufts,
                                useMlock = useMlock,
                                useMmap = useMmap,
                                backendMode = backendMode
                            )
                            viewModel.applyPromptAndParameters(
                                systemPrompt = promptText,
                                params = GenerationParameters(
                                    temperature = temperature,
                                    topP = topP,
                                    topK = topK,
                                    repeatPenalty = repeatPenalty,
                                    maxTokens = maxTokens
                                )
                            )
                            onBack()
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("apply_params_button")
                    ) {
                        Text("Aplicar")
                    }
                }
            }
        }
    }
}

@Composable
private fun BackendAndMmapCard(
    backendMode: String,
    useMmap: Boolean,
    onBackendChange: (String) -> Unit,
    onMmapChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Backend de inferência",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("CPU", "GPU").forEach { mode ->
                    val selected = backendMode == mode
                    Surface(
                        onClick = { onBackendChange(mode) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                            .testTag("backend_option_${mode.lowercase(Locale.US)}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (mode == "GPU") "GPU · OpenCL" else mode,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            Text(
                text = "GPU usa Vulkan quando o APK e o driver do aparelho oferecem suporte. Se a carga pela GPU falhar, o motor tenta CPU.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "MMAP",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Mapeia o arquivo do modelo na memória para reduzir cópias durante a carga.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = useMmap,
                    onCheckedChange = onMmapChange,
                    modifier = Modifier.testTag("use_mmap_switch")
                )
            }
        }
    }
}

@Composable
private fun EngineExecutionCompactCard(
    useJinjaTemplate: Boolean,
    flashAttentionMode: String,
    threadCountOverride: Int,
    pinBigCoresAffinity: Boolean,
    useExtraBufts: Boolean,
    useMlock: Boolean,
    onToggleJinja: (Boolean) -> Unit,
    onSelectFlashAttention: (String) -> Unit,
    onSelectThreadCount: (Int) -> Unit,
    onTogglePinAffinity: (Boolean) -> Unit,
    onToggleExtraBufts: (Boolean) -> Unit,
    onToggleMlock: (Boolean) -> Unit
) {
    var faExpanded by remember { mutableStateOf(false) }
    var threadsExpanded by remember { mutableStateOf(false) }
    val selectedFaLabel = FlashAttentionMode.entries
        .firstOrNull { it.id == flashAttentionMode }?.label ?: "Ativado"
    val selectedThreadsLabel = if (threadCountOverride <= 0) "Auto (Big)" else "$threadCountOverride threads"
    val threadOptions = listOf(0, 1, 2, 3, 4, 6, 8)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Template Jinja",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Aplica o template nativo (minja) do GGUF",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = useJinjaTemplate,
                    onCheckedChange = onToggleJinja,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("jinja_template_switch")
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Flash Attention (FA)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Reduz memória e habilita KV V quantizado",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    Surface(
                        onClick = { faExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("fa_dropdown")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = selectedFaLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = if (faExpanded) NucleoIcons.ExpandLess else NucleoIcons.ExpandMore,
                                contentDescription = "Selecionar Flash Attention",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = faExpanded,
                        onDismissRequest = { faExpanded = false }
                    ) {
                        FlashAttentionMode.entries.forEach { mode ->
                            val isSelected = mode.id == flashAttentionMode
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    onSelectFlashAttention(mode.id)
                                    faExpanded = false
                                },
                                modifier = Modifier.testTag("fa_option_${mode.id.lowercase(Locale.US)}")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Threads de CPU",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Auto detecta só os núcleos grandes",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    Surface(
                        onClick = { threadsExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("threads_dropdown")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = selectedThreadsLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = if (threadsExpanded) NucleoIcons.ExpandLess else NucleoIcons.ExpandMore,
                                contentDescription = "Selecionar número de threads",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = threadsExpanded,
                        onDismissRequest = { threadsExpanded = false }
                    ) {
                        threadOptions.forEach { count ->
                            val isSelected = count == threadCountOverride
                            val optionLabel = if (count == 0) "Auto (Núcleos grandes)" else "$count threads"
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = optionLabel,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    onSelectThreadCount(count)
                                    threadsExpanded = false
                                },
                                modifier = Modifier.testTag("threads_option_$count")
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Afinidade nos núcleos grandes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Fixa threads de inferência nos cores rápidos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = pinBigCoresAffinity,
                    onCheckedChange = onTogglePinAffinity,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("big_core_affinity_switch")
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Repack KleidiAI (extra bufts)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Usa kernels otimizados ARM dotprod/FP16",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = useExtraBufts,
                    onCheckedChange = onToggleExtraBufts,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("extra_bufts_switch")
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = "Bloquear pesos na RAM (mlock)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Desativado por padrão (evita OOM em 6 GB)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = useMlock,
                    onCheckedChange = onToggleMlock,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("mlock_switch")
                )
            }
        }
    }
}

@Composable
private fun KvCacheCompactCard(
    kvTypeK: String,
    kvTypeV: String,
    onSelectTypeK: (String) -> Unit,
    onSelectTypeV: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cache KV",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "K: $kvTypeK • V: $kvTypeV",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KvTypeDropdownField(
                    label = "Type K",
                    selectedType = kvTypeK,
                    dropdownTag = "kv_k_dropdown",
                    optionTagPrefix = "kv_k_option_",
                    onSelectType = onSelectTypeK,
                    modifier = Modifier.weight(1f)
                )
                KvTypeDropdownField(
                    label = "Type V",
                    selectedType = kvTypeV,
                    dropdownTag = "kv_v_dropdown",
                    optionTagPrefix = "kv_v_option_",
                    onSelectType = onSelectTypeV,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            val noteText = if (kvTypeV != KvCacheType.F16.id) {
                "Type V quantizado ($kvTypeV) mantém FA ativo. Q6_K não é suportado no cache KV."
            } else {
                "Q8/Q5/Q4 reduzem uso de RAM. Q6_K não é suportado no llama.cpp."
            }
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun KvTypeDropdownField(
    label: String,
    selectedType: String,
    dropdownTag: String,
    optionTagPrefix: String,
    onSelectType: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(dropdownTag)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = selectedType,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Icon(
                    imageVector = if (expanded) NucleoIcons.ExpandLess else NucleoIcons.ExpandMore,
                    contentDescription = "Selecionar $label",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            KvCacheType.entries.forEach { kvType ->
                val isSelected = kvType.id == selectedType
                DropdownMenuItem(
                    text = {
                        Text(
                            text = kvType.label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        onSelectType(kvType.id)
                        expanded = false
                    },
                    modifier = Modifier.testTag("$optionTagPrefix${kvType.id.lowercase(Locale.US)}")
                )
            }
        }
    }
}

@Composable
private fun AtomicParameterCard(
    title: String,
    valueDisplay: String,
    minLabel: String,
    maxLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tickCount: Int,
    description: String,
    onValueChange: (Float) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = valueDisplay,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            AtomicTickSlider(
                value = value,
                range = range,
                tickCount = tickCount,
                onValueChange = onValueChange
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = minLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = maxLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AtomicTickSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    tickCount: Int,
    onValueChange: (Float) -> Unit
) {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val thumbWidth = 24.dp
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }
        val thumbWidthPx = with(density) { thumbWidth.toPx() }
        val usableWidthPx = (totalWidthPx - thumbWidthPx).coerceAtLeast(1f)

        val updateFromOffset: (Float) -> Unit = { xPx ->
            val newFrac = ((xPx - thumbWidthPx / 2f) / usableWidthPx).coerceIn(0f, 1f)
            onValueChange(range.start + newFrac * span)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .pointerInput(range) {
                    detectTapGestures { offset -> updateFromOffset(offset.x) }
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        updateFromOffset(change.position.x)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(tickCount) {
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f))
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 2.dp,
            modifier = Modifier
                .offset { IntOffset((fraction * usableWidthPx).roundToInt(), 0) }
                .size(width = thumbWidth, height = 32.dp)
        ) {}
    }
}
