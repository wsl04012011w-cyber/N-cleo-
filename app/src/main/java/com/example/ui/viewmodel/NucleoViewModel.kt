package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.download.ModelDownloadState
import com.example.data.local.AssistantPresetEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ModelSlotEntity
import com.example.data.local.UserPreferences
import com.example.data.repository.NucleoRepository
import com.example.engine.AgentActionLog
import com.example.engine.ChatAttachment
import com.example.engine.ContextAdaptationNotice
import com.example.engine.ContextAdaptationPhase
import com.example.engine.EngineCapabilities
import com.example.engine.EngineState
import com.example.engine.GenerationParameters
import com.example.engine.PromptProcessingProgress
import com.example.engine.TermuxAgentJson
import com.example.engine.TermuxHealthResult
import com.example.engine.ThinkingCapability
import com.example.engine.clampStreamingUpdateIntervalMs
import com.example.ui.theme.AppThemeMode
import com.example.util.NucleoLogger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class AssistantFilter(val label: String) {
    ALL("Todos"),
    FAVORITES("Favoritos"),
    CUSTOM("Personalizados")
}

data class DraftNewChatConfig(
    val assistantId: String? = null,
    val assistantName: String = "Assistente Geral",
    val systemPrompt: String = "",
    val parameters: GenerationParameters = GenerationParameters()
)

data class StreamingMessageUiState(
    val messageId: String,
    val content: String,
    val tokenCount: Int,
    val durationMs: Long,
    val agentActions: List<AgentActionLog> = emptyList()
)

sealed interface TermuxConnectionTestState {
    data object Idle : TermuxConnectionTestState
    data object Testing : TermuxConnectionTestState
    data class Result(val health: TermuxHealthResult) : TermuxConnectionTestState
}

class NucleoViewModel(
    private val repository: NucleoRepository
) : ViewModel() {

    private var activeGenerationJob: Job? = null
    private var preloadJob: Job? = null
    private var preloadingSlotId: String? = null
    private var contextNoticeDismissJob: Job? = null

    private val _noModelPromptEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val noModelPromptEvent: SharedFlow<Unit> = _noModelPromptEvent.asSharedFlow()

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    private val _draftInput = MutableStateFlow("")
    val draftInput: StateFlow<String> = _draftInput.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<ChatAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<ChatAttachment>> = _pendingAttachments.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _historySearchQuery = MutableStateFlow("")
    val historySearchQuery: StateFlow<String> = _historySearchQuery.asStateFlow()

    private val _assistantSearchQuery = MutableStateFlow("")
    val assistantSearchQuery: StateFlow<String> = _assistantSearchQuery.asStateFlow()

    private val _assistantFilter = MutableStateFlow(AssistantFilter.ALL)
    val assistantFilter: StateFlow<AssistantFilter> = _assistantFilter.asStateFlow()

    private val _modelSearchQuery = MutableStateFlow("")
    val modelSearchQuery: StateFlow<String> = _modelSearchQuery.asStateFlow()

    private val _draftNewChatConfig = MutableStateFlow(DraftNewChatConfig())
    val draftNewChatConfig: StateFlow<DraftNewChatConfig> = _draftNewChatConfig.asStateFlow()

    val engineStatus: StateFlow<EngineState> = repository.engineStatus
    val engineCapabilities: EngineCapabilities = repository.engineCapabilities
    val thinkingCapability: StateFlow<ThinkingCapability> = repository.thinkingCapability
    val visionReady: StateFlow<Boolean> = repository.visionReady
    val downloadStates: StateFlow<Map<String, ModelDownloadState>> = repository.downloadStates
    val mmprojDownloadStates: StateFlow<Map<String, ModelDownloadState>> = repository.mmprojDownloadStates

    private val _selectedThinkingMode = MutableStateFlow("off")
    val selectedThinkingMode: StateFlow<String> = _selectedThinkingMode.asStateFlow()

    private val _promptProgress = MutableStateFlow<PromptProcessingProgress?>(null)
    val promptProgress: StateFlow<PromptProcessingProgress?> = _promptProgress.asStateFlow()

    private val _contextAdaptationNotice = MutableStateFlow<ContextAdaptationNotice?>(null)
    val contextAdaptationNotice: StateFlow<ContextAdaptationNotice?> = _contextAdaptationNotice.asStateFlow()

    private val _pendingEngineReload = MutableStateFlow(false)
    val pendingEngineReload: StateFlow<Boolean> = _pendingEngineReload.asStateFlow()

    private val _streamingMessage = MutableStateFlow<StreamingMessageUiState?>(null)
    val streamingMessage: StateFlow<StreamingMessageUiState?> = _streamingMessage.asStateFlow()

    private val _termuxConnectionTestState = MutableStateFlow<TermuxConnectionTestState>(TermuxConnectionTestState.Idle)
    val termuxConnectionTestState: StateFlow<TermuxConnectionTestState> = _termuxConnectionTestState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = repository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val allAssistants: StateFlow<List<AssistantPresetEntity>> = repository.assistantsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredAssistants: StateFlow<List<AssistantPresetEntity>> = combine(
        allAssistants,
        _assistantSearchQuery,
        _assistantFilter
    ) { list, query, filter ->
        list.filter { item ->
            val matchesFilter = when (filter) {
                AssistantFilter.ALL -> true
                AssistantFilter.FAVORITES -> item.isFavorite
                AssistantFilter.CUSTOM -> !item.isBuiltIn
            }
            val q = query.trim()
            val matchesQuery = q.isEmpty() ||
                item.name.contains(q, ignoreCase = true) ||
                item.description.contains(q, ignoreCase = true) ||
                item.systemPrompt.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allModelSlots: StateFlow<List<ModelSlotEntity>> = repository.modelSlotsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredModelSlots: StateFlow<List<ModelSlotEntity>> = combine(
        allModelSlots,
        _modelSearchQuery
    ) { list, query ->
        val q = query.trim()
        if (q.isEmpty()) list
        else list.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.family.contains(q, ignoreCase = true) ||
                it.description.contains(q, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeModelSlot: StateFlow<ModelSlotEntity?> = repository.activeModelSlotFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allConversations: StateFlow<List<ConversationEntity>> = repository.conversationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredConversations: StateFlow<List<ConversationEntity>> = combine(
        allConversations,
        _historySearchQuery
    ) { list, query ->
        val q = query.trim()
        if (q.isEmpty()) list
        else list.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.assistantNameSnapshot.contains(q, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeConversation: StateFlow<ConversationEntity?> = _selectedConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeConversation(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeMessages: StateFlow<List<MessageEntity>> = _selectedConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalConversationsCount: StateFlow<Int> = repository.totalConversationsCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalMessagesCount: StateFlow<Int> = repository.totalMessagesCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    init {
        viewModelScope.launch {
            thinkingCapability.collect { cap ->
                if (!cap.isSupported) {
                    _selectedThinkingMode.value = "off"
                } else if (_selectedThinkingMode.value !in cap.supportedModes) {
                    _selectedThinkingMode.value = cap.defaultMode
                }
            }
        }
        viewModelScope.launch {
            repository.ensureSeeded()
            val defaultAssistant = repository.getDefaultAssistant()
            val prefsMax = preferences.value.defaultMaxTokens
            _draftNewChatConfig.value = DraftNewChatConfig(
                assistantId = defaultAssistant.id,
                assistantName = defaultAssistant.name,
                systemPrompt = defaultAssistant.systemPrompt,
                parameters = GenerationParameters(
                    temperature = defaultAssistant.defaultTemperature,
                    topP = defaultAssistant.defaultTopP,
                    topK = defaultAssistant.defaultTopK,
                    repeatPenalty = defaultAssistant.defaultRepeatPenalty,
                    maxTokens = prefsMax
                )
            )
            repository.getActiveModelSlot()?.let { activeSlot ->
                preloadingSlotId = activeSlot.id
                preloadJob = launch {
                    try {
                        repository.preloadModelSlot(activeSlot.id)
                    } finally {
                        if (preloadingSlotId == activeSlot.id) {
                            preloadingSlotId = null
                        }
                    }
                }
            }
        }
    }

    fun setThinkingMode(mode: String) {
        val cap = thinkingCapability.value
        if (!cap.isSupported) return
        if (mode in cap.supportedModes) {
            _selectedThinkingMode.value = mode
        }
    }

    fun cycleThinkingMode() {
        val modes = thinkingCapability.value.supportedModes
        if (modes.isEmpty()) return
        val idx = modes.indexOf(_selectedThinkingMode.value)
        val nextIdx = if (idx < 0) 0 else (idx + 1) % modes.size
        _selectedThinkingMode.value = modes[nextIdx]
    }

    fun updateDraftInput(text: String) {
        _draftInput.value = text
    }

    fun addAttachment(attachment: ChatAttachment) {
        _pendingAttachments.update { current -> current + attachment }
    }

    fun removeAttachment(id: String) {
        _pendingAttachments.update { current -> current.filterNot { it.id == id } }
    }

    fun updateHistorySearch(query: String) {
        _historySearchQuery.value = query
    }

    fun updateAssistantSearch(query: String) {
        _assistantSearchQuery.value = query
    }

    fun setAssistantFilter(filter: AssistantFilter) {
        _assistantFilter.value = filter
    }

    fun updateModelSearch(query: String) {
        _modelSearchQuery.value = query
    }

    fun selectConversation(conversationId: String) {
        stopGeneration()
        contextNoticeDismissJob?.cancel()
        _contextAdaptationNotice.value = null
        _selectedConversationId.value = conversationId
    }

    fun startNewChat(withAssistant: AssistantPresetEntity? = null) {
        stopGeneration()
        contextNoticeDismissJob?.cancel()
        _contextAdaptationNotice.value = null
        _selectedConversationId.value = null
        viewModelScope.launch {
            val assistant = withAssistant ?: repository.getDefaultAssistant()
            _draftNewChatConfig.value = DraftNewChatConfig(
                assistantId = assistant.id,
                assistantName = assistant.name,
                systemPrompt = assistant.systemPrompt,
                parameters = GenerationParameters(
                    temperature = assistant.defaultTemperature,
                    topP = assistant.defaultTopP,
                    topK = assistant.defaultTopK,
                    repeatPenalty = assistant.defaultRepeatPenalty,
                    maxTokens = preferences.value.defaultMaxTokens
                )
            )
        }
    }

    fun applyAssistantToCurrentOrDraft(assistant: AssistantPresetEntity) {
        val currentConv = activeConversation.value
        if (currentConv == null) {
            _draftNewChatConfig.update {
                it.copy(
                    assistantId = assistant.id,
                    assistantName = assistant.name,
                    systemPrompt = assistant.systemPrompt,
                    parameters = GenerationParameters(
                        temperature = assistant.defaultTemperature,
                        topP = assistant.defaultTopP,
                        topK = assistant.defaultTopK,
                        repeatPenalty = assistant.defaultRepeatPenalty,
                        maxTokens = it.parameters.maxTokens
                    )
                )
            }
        } else {
            viewModelScope.launch {
                repository.updateConversationConfig(
                    conversationId = currentConv.id,
                    assistant = assistant,
                    systemPrompt = assistant.systemPrompt,
                    modelSlotId = currentConv.modelSlotId,
                    params = GenerationParameters(
                        temperature = assistant.defaultTemperature,
                        topP = assistant.defaultTopP,
                        topK = assistant.defaultTopK,
                        repeatPenalty = assistant.defaultRepeatPenalty,
                        maxTokens = currentConv.maxTokens
                    )
                )
            }
        }
    }

    fun applyPromptAndParameters(
        systemPrompt: String,
        params: GenerationParameters
    ) {
        val currentConv = activeConversation.value
        if (currentConv == null) {
            _draftNewChatConfig.update {
                it.copy(
                    systemPrompt = systemPrompt.trim(),
                    parameters = params
                )
            }
        } else {
            viewModelScope.launch {
                repository.updateConversationConfig(
                    conversationId = currentConv.id,
                    assistant = null,
                    systemPrompt = systemPrompt.trim(),
                    modelSlotId = currentConv.modelSlotId,
                    params = params
                )
            }
        }
    }

    fun restoreAssistantDefaults(onRestored: (String, GenerationParameters) -> Unit) {
        viewModelScope.launch {
            val targetId = activeConversation.value?.assistantId ?: _draftNewChatConfig.value.assistantId
            val assistant = targetId?.let { repository.getAssistantById(it) } ?: repository.getDefaultAssistant()
            val params = GenerationParameters(
                temperature = assistant.defaultTemperature,
                topP = assistant.defaultTopP,
                topK = assistant.defaultTopK,
                repeatPenalty = assistant.defaultRepeatPenalty,
                maxTokens = preferences.value.defaultMaxTokens
            )
            onRestored(assistant.systemPrompt, params)
        }
    }

    fun sendMessage(overrideText: String? = null) {
        val text = (overrideText ?: _draftInput.value).trim()
        val attachmentsToSend = if (overrideText == null) _pendingAttachments.value else emptyList()
        if ((text.isEmpty() && attachmentsToSend.isEmpty()) || _isGenerating.value) return

        val effectivePrompt = text.ifEmpty {
            attachmentsToSend.joinToString(", ") { it.displayName }
        }

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val modelSlot = activeModelSlot.value?.takeIf {
                it.isInstalled && !it.localFilePath.isNullOrBlank()
            } ?: repository.getActiveModelSlot()

            if (modelSlot == null) {
                NucleoLogger.i("Chat", "Envio bloqueado: nenhum modelo GGUF instalado/selecionado")
                _noModelPromptEvent.tryEmit(Unit)
                return@launch
            }

            if (overrideText == null) {
                _draftInput.value = ""
                _pendingAttachments.value = emptyList()
            }

            contextNoticeDismissJob?.cancel()
            _contextAdaptationNotice.value = null
            _isGenerating.value = true
            _promptProgress.value = null
            _streamingMessage.value = null
            var assistantMessageId: String? = null
            val streamLock = Any()
            val accumulated = StringBuilder()
            var lastTokens = 0
            var lastElapsed = 0L
            var lastAgentActions: List<AgentActionLog> = emptyList()
            var dirty = false
            var streamTickerJob: Job? = null

            try {
                NucleoLogger.i(
                    "Chat",
                    "Enviando mensagem (${effectivePrompt.length} chars) usando modelo '${modelSlot.displayName}' (installed=${modelSlot.isInstalled}, path=${modelSlot.localFilePath})"
                )
                val existingConv = activeConversation.value
                val conversation = if (existingConv != null) {
                    existingConv
                } else {
                    val draft = _draftNewChatConfig.value
                    val baseAssistant = draft.assistantId?.let { repository.getAssistantById(it) }
                        ?: repository.getDefaultAssistant()
                    val created = repository.createConversation(
                        assistant = baseAssistant.copy(
                            systemPrompt = draft.systemPrompt.ifBlank { baseAssistant.systemPrompt },
                            defaultTemperature = draft.parameters.temperature,
                            defaultTopP = draft.parameters.topP,
                            defaultTopK = draft.parameters.topK,
                            defaultRepeatPenalty = draft.parameters.repeatPenalty
                        ),
                        modelSlot = modelSlot,
                        firstUserPrompt = effectivePrompt,
                        maxTokens = draft.parameters.maxTokens
                    )
                    _selectedConversationId.value = created.id
                    created
                }

                repository.insertUserMessage(conversation.id, text, attachmentsToSend)
                val pending = repository.createPendingAssistantMessage(
                    conversationId = conversation.id,
                    modelLabel = modelSlot.displayName
                )
                assistantMessageId = pending.id
                _streamingMessage.value = StreamingMessageUiState(
                    messageId = pending.id,
                    content = "",
                    tokenCount = 0,
                    durationMs = 0L
                )

                val cap = thinkingCapability.value
                val effectiveThinkingMode = if (cap.isSupported && _selectedThinkingMode.value in cap.supportedModes) {
                    _selectedThinkingMode.value
                } else if (cap.isSupported) {
                    cap.defaultMode
                } else {
                    "off"
                }

                streamTickerJob = launch {
                    while (isActive) {
                        val intervalMs = clampStreamingUpdateIntervalMs(
                            preferences.value.streamingUpdateIntervalMs
                        )
                        delay(intervalMs)
                        val snapshot = synchronized(streamLock) {
                            if (!dirty) {
                                null
                            } else {
                                dirty = false
                                StreamingMessageUiState(
                                    messageId = pending.id,
                                    content = accumulated.toString(),
                                    tokenCount = lastTokens,
                                    durationMs = lastElapsed,
                                    agentActions = lastAgentActions
                                )
                            }
                        }
                        if (snapshot != null) {
                            _streamingMessage.value = snapshot
                        }
                    }
                }

                repository.streamInference(
                    conversation = conversation,
                    userPrompt = effectivePrompt,
                    attachments = attachmentsToSend,
                    modelSlot = modelSlot,
                    thinkingMode = effectiveThinkingMode
                ).collect { chunk ->
                    chunk.contextNotice?.let { notice ->
                        _contextAdaptationNotice.value = notice
                        _pendingEngineReload.value = false
                    }
                    if (chunk.isPrefill) {
                        _promptProgress.value = PromptProcessingProgress(
                            processedTokens = chunk.prefillProcessedTokens,
                            totalTokens = chunk.prefillTotalTokens,
                            phaseLabel = chunk.prefillPhaseLabel
                        )
                        if (chunk.agentActions != null) {
                            val prefillActionsSnapshot = synchronized(streamLock) {
                                lastAgentActions = chunk.agentActions
                                StreamingMessageUiState(
                                    messageId = pending.id,
                                    content = accumulated.toString(),
                                    tokenCount = lastTokens,
                                    durationMs = lastElapsed,
                                    agentActions = lastAgentActions
                                )
                            }
                            _streamingMessage.value = prefillActionsSnapshot
                        }
                        return@collect
                    }
                    if (chunk.contextNotice != null && chunk.deltaText.isEmpty() && chunk.agentActions == null && !chunk.isFinished) {
                        return@collect
                    }

                    if (_promptProgress.value != null) {
                        _promptProgress.value = null
                    }
                    var actionsChanged = false
                    val immediateSnapshot = synchronized(streamLock) {
                        if (chunk.deltaText.isNotEmpty()) {
                            accumulated.append(chunk.deltaText)
                            dirty = true
                        }
                        if (chunk.tokensGenerated != lastTokens || chunk.elapsedMs != lastElapsed) {
                            lastTokens = chunk.tokensGenerated
                            lastElapsed = chunk.elapsedMs
                            dirty = true
                        }
                        if (chunk.agentActions != null && chunk.agentActions != lastAgentActions) {
                            lastAgentActions = chunk.agentActions
                            actionsChanged = true
                            dirty = true
                        }
                        if (chunk.isFinished || actionsChanged) {
                            dirty = false
                            StreamingMessageUiState(
                                messageId = pending.id,
                                content = accumulated.toString(),
                                tokenCount = lastTokens,
                                durationMs = lastElapsed,
                                agentActions = lastAgentActions
                            )
                        } else {
                            null
                        }
                    }
                    if (immediateSnapshot != null) {
                        _streamingMessage.value = immediateSnapshot
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                NucleoLogger.e("Chat", "Erro no fluxo de geração", t)
                synchronized(streamLock) {
                    if (accumulated.isEmpty()) {
                        accumulated.append("[Erro ao gerar resposta: ${t.message ?: "falha inesperada"}]")
                    }
                }
            } finally {
                streamTickerJob?.cancel()
                _promptProgress.value = null
                val currentNotice = _contextAdaptationNotice.value
                if (currentNotice != null) {
                    if (currentNotice.phase == ContextAdaptationPhase.ADAPTED ||
                        currentNotice.phase == ContextAdaptationPhase.COMPRESSED
                    ) {
                        contextNoticeDismissJob?.cancel()
                        contextNoticeDismissJob = viewModelScope.launch {
                            delay(5000L)
                            _contextAdaptationNotice.value = null
                        }
                    } else {
                        _contextAdaptationNotice.value = null
                    }
                }
                val id = assistantMessageId
                val finalState = synchronized(streamLock) {
                    if (id != null && (accumulated.isNotEmpty() || lastAgentActions.isNotEmpty())) {
                        StreamingMessageUiState(
                            messageId = id,
                            content = accumulated.toString(),
                            tokenCount = lastTokens,
                            durationMs = lastElapsed,
                            agentActions = lastAgentActions
                        )
                    } else {
                        null
                    }
                }
                if (id != null && finalState != null) {
                    _streamingMessage.value = finalState
                    val encodedActions = TermuxAgentJson.encodeAgentActions(finalState.agentActions)
                    withContext(NonCancellable) {
                        repository.updateStreamingAssistantMessage(
                            messageId = id,
                            content = finalState.content,
                            tokenCount = finalState.tokenCount,
                            durationMs = finalState.durationMs,
                            agentActionsJson = encodedActions
                        )
                        withTimeoutOrNull(250L) {
                            activeMessages.first { list ->
                                list.any { msg ->
                                    msg.id == id &&
                                        msg.content.length >= finalState.content.length &&
                                        msg.agentActionsJson == encodedActions
                                }
                            }
                        }
                    }
                }
                _streamingMessage.value = null
                _isGenerating.value = false
            }
        }
    }

    fun stopGeneration() {
        if (_isGenerating.value) {
            NucleoLogger.i("Chat", "Geração interrompida pelo usuário")
        }
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _isGenerating.value = false
    }

    fun togglePinConversation(conversation: ConversationEntity) {
        viewModelScope.launch {
            repository.togglePinConversation(conversation.id, conversation.isPinned)
        }
    }

    fun renameConversation(conversationId: String, title: String) {
        viewModelScope.launch {
            repository.renameConversation(conversationId, title)
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (_selectedConversationId.value == conversationId) {
                stopGeneration()
                _selectedConversationId.value = null
            }
            repository.deleteConversation(conversationId)
        }
    }

    fun saveAssistant(
        existingId: String?,
        name: String,
        description: String,
        systemPrompt: String,
        iconKey: String,
        accentTag: String,
        temperature: Float,
        topP: Float,
        topK: Int,
        repeatPenalty: Float,
        isBuiltIn: Boolean,
        isFavorite: Boolean
    ) {
        viewModelScope.launch {
            val entity = AssistantPresetEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                name = name.trim(),
                description = description.trim(),
                systemPrompt = systemPrompt.trim(),
                iconKey = iconKey,
                accentTag = accentTag,
                defaultTemperature = temperature,
                defaultTopP = topP,
                defaultTopK = topK,
                defaultRepeatPenalty = repeatPenalty,
                isBuiltIn = isBuiltIn,
                isFavorite = isFavorite
            )
            repository.saveAssistant(entity)
        }
    }

    fun duplicateAssistant(source: AssistantPresetEntity) {
        viewModelScope.launch {
            repository.saveAssistant(
                source.copy(
                    id = UUID.randomUUID().toString(),
                    name = "${source.name} (Cópia)",
                    isBuiltIn = false,
                    isFavorite = false,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun toggleAssistantFavorite(assistant: AssistantPresetEntity) {
        viewModelScope.launch {
            repository.toggleAssistantFavorite(assistant.id, assistant.isFavorite)
        }
    }

    fun deleteAssistant(id: String) {
        viewModelScope.launch {
            repository.deleteAssistant(id)
        }
    }

    fun selectModelSlot(slotId: String, preload: Boolean = true) {
        val currentActiveId = activeModelSlot.value?.id
        if (currentActiveId == slotId && preload) {
            if (preloadJob?.isActive == true && preloadingSlotId == slotId) {
                return
            }
            if (repository.hasLoadedModel()) {
                preloadJob = viewModelScope.launch {
                    repository.preloadModelSlot(slotId)
                }
                return
            }
        }
        if (preloadingSlotId != slotId) {
            preloadJob?.cancel()
            repository.cancelModelPreload()
        } else if (preloadJob?.isActive == true) {
            return
        }
        _pendingEngineReload.value = false
        preloadingSlotId = if (preload) slotId else null
        preloadJob = viewModelScope.launch {
            try {
                repository.selectModelSlot(slotId)
                if (preload) {
                    repository.preloadModelSlot(slotId)
                }
            } finally {
                if (preloadingSlotId == slotId) {
                    preloadingSlotId = null
                }
            }
        }
    }

    fun startModelDownload(slotId: String) {
        viewModelScope.launch {
            repository.startModelDownload(slotId)
        }
    }

    fun cancelModelDownload(slotId: String) {
        viewModelScope.launch {
            repository.cancelModelDownload(slotId)
        }
    }

    fun clearDownloadError(slotId: String) {
        repository.clearDownloadError(slotId)
    }

    fun importLocalGguf(
        sourceUri: Uri,
        fileName: String,
        sizeBytes: Long,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            repository.importLocalGgufModel(
                sourceUri = sourceUri,
                fileName = fileName,
                sizeBytes = sizeBytes,
                onError = onError
            )
        }
    }

    fun addAndDownloadCustomGguf(
        displayName: String,
        downloadUrl: String,
        quantizationLabel: String
    ) {
        viewModelScope.launch {
            val created = repository.addCustomGgufModel(displayName, downloadUrl, quantizationLabel)
            repository.startModelDownload(created.id)
        }
    }

    fun downloadMmproj(slotId: String, customUrl: String? = null) {
        viewModelScope.launch {
            repository.downloadMmproj(slotId, customUrl)
        }
    }

    fun importLocalMmproj(slotId: String, sourceUri: Uri, onError: (String) -> Unit) {
        viewModelScope.launch {
            repository.importLocalMmproj(slotId, sourceUri, onError)
        }
    }

    fun cancelMmprojDownload(slotId: String) {
        repository.cancelMmprojDownload(slotId)
    }

    fun removeMmproj(slotId: String) {
        viewModelScope.launch {
            repository.removeMmproj(slotId)
        }
    }

    fun uninstallModelSlot(slotId: String) {
        viewModelScope.launch {
            repository.uninstallModelSlot(slotId)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setShowTokenTelemetry(enabled: Boolean) {
        viewModelScope.launch { repository.setShowTokenTelemetry(enabled) }
    }

    fun setDefaultMaxTokens(maxTokens: Int) {
        viewModelScope.launch { repository.setDefaultMaxTokens(maxTokens) }
    }

    fun setStreamingUpdateIntervalMs(intervalMs: Long) {
        viewModelScope.launch {
            repository.setStreamingUpdateIntervalMs(clampStreamingUpdateIntervalMs(intervalMs))
        }
    }

    fun saveTermuxAgentConfig(tunnelUrl: String, token: String) {
        viewModelScope.launch {
            repository.setTermuxAgentConfig(tunnelUrl, token)
            _termuxConnectionTestState.value = TermuxConnectionTestState.Idle
        }
    }

    fun testTermuxConnection(tunnelUrl: String, token: String) {
        viewModelScope.launch {
            _termuxConnectionTestState.value = TermuxConnectionTestState.Testing
            val result = repository.testTermuxConnection(tunnelUrl, token)
            _termuxConnectionTestState.value = TermuxConnectionTestState.Result(result)
        }
    }

    fun clearTermuxTestState() {
        _termuxConnectionTestState.value = TermuxConnectionTestState.Idle
    }

    fun setEngineRuntimeSettings(
        kvCacheTypeK: String,
        kvCacheTypeV: String,
        flashAttentionMode: String,
        useJinjaTemplate: Boolean,
        contextLength: Int,
        threadCountOverride: Int = preferences.value.threadCountOverride,
        pinBigCoresAffinity: Boolean = preferences.value.pinBigCoresAffinity,
        useExtraBufts: Boolean = preferences.value.useExtraBufts,
        useMlock: Boolean = preferences.value.useMlock
    ) {
        val prev = preferences.value
        val engineEdited = prev.kvCacheTypeK != kvCacheTypeK ||
            prev.kvCacheTypeV != kvCacheTypeV ||
            prev.flashAttentionMode != flashAttentionMode ||
            prev.useJinjaTemplate != useJinjaTemplate ||
            prev.contextLength != contextLength ||
            prev.threadCountOverride != threadCountOverride ||
            prev.pinBigCoresAffinity != pinBigCoresAffinity ||
            prev.useExtraBufts != useExtraBufts ||
            prev.useMlock != useMlock
        viewModelScope.launch {
            repository.setEngineRuntimeSettings(
                kvCacheTypeK = kvCacheTypeK,
                kvCacheTypeV = kvCacheTypeV,
                flashAttentionMode = flashAttentionMode,
                useJinjaTemplate = useJinjaTemplate,
                contextLength = contextLength,
                threadCountOverride = threadCountOverride,
                pinBigCoresAffinity = pinBigCoresAffinity,
                useExtraBufts = useExtraBufts,
                useMlock = useMlock
            )
            if (engineEdited && repository.hasLoadedModel()) {
                _pendingEngineReload.value = true
            }
        }
    }

    fun reloadActiveModel() {
        if (_isGenerating.value) return
        viewModelScope.launch {
            val active = repository.getActiveModelSlot()
            if (active == null) {
                _pendingEngineReload.value = false
                return@launch
            }
            preloadJob?.cancel()
            repository.cancelModelPreload()
            _pendingEngineReload.value = false
            preloadJob = launch {
                repository.preloadModelSlot(active.id)
            }
        }
    }

    fun dismissPendingEngineReload() {
        _pendingEngineReload.value = false
    }

    fun clearAllConversations() {
        stopGeneration()
        _selectedConversationId.value = null
        viewModelScope.launch {
            repository.clearAllConversations()
        }
    }

    class Factory(private val repository: NucleoRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(NucleoViewModel::class.java)) {
                return NucleoViewModel(repository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
