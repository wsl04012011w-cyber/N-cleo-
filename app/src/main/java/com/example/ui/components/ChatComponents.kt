package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageRole
import com.example.engine.AgentActionLog
import com.example.engine.AgentActionStatus
import com.example.engine.ChatAttachment
import com.example.engine.ContextAdaptationNotice
import com.example.engine.ContextAdaptationPhase
import com.example.engine.EngineState
import com.example.engine.PromptProcessingProgress
import com.example.engine.ThinkingCapability
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TagAmberBg
import com.example.ui.theme.TagAmberFg
import com.example.ui.theme.TagGreenBg
import com.example.ui.theme.TagGreenFg
import java.util.Locale

@Composable
fun SilverShimmerLoadingText(
    text: String = "Carregando modelo...",
    style: TextStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
    modifier: Modifier = Modifier
) {
    val baseColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val midSilver = Color(0xFFC2C7D1)
    val brightSilver = Color(0xFFF5F7FA)

    val infiniteTransition = rememberInfiniteTransition(label = "silver_shimmer")
    val progress by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_sweep"
    )

    var textWidthPx by remember { mutableFloatStateOf(320f) }
    val bandWidth = (textWidthPx * 0.40f).coerceAtLeast(84f)
    val startX = progress * (textWidthPx + bandWidth) - bandWidth

    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            baseColor,
            midSilver,
            brightSilver,
            midSilver,
            baseColor
        ),
        start = Offset(startX, 0f),
        end = Offset(startX + bandWidth, 0f)
    )

    Text(
        text = text,
        style = style.copy(brush = shimmerBrush),
        onTextLayout = { layout ->
            val measured = layout.size.width.toFloat()
            if (measured > 0f) {
                textWidthPx = measured
            }
        },
        modifier = modifier
    )
}

@Composable
fun AtomicAsteriskEmblem(
    color: Color = MaterialTheme.colorScheme.onBackground,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val barWidth = w * 0.20f
        val barHeight = h * 0.86f
        val angles = listOf(0f, 45f, 90f, 135f)
        for (angle in angles) {
            rotate(degrees = angle, pivot = Offset(w / 2f, h / 2f)) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset((w - barWidth) / 2f, (h - barHeight) / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
    }
}

@Composable
fun ModelPrismIcon(
    color: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.08f)
            lineTo(w * 0.86f, h * 0.54f)
            lineTo(w * 0.5f, h * 0.92f)
            lineTo(w * 0.14f, h * 0.54f)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = w * 0.11f)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.12f),
            end = Offset(w * 0.5f, h * 0.88f),
            strokeWidth = w * 0.09f
        )
    }
}

@Composable
fun DrawerLinesIcon(
    color: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        drawLine(
            color = color,
            start = Offset(size.width * 0.15f, size.height * 0.36f),
            end = Offset(size.width * 0.85f, size.height * 0.36f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.15f, size.height * 0.64f),
            end = Offset(size.width * 0.62f, size.height * 0.64f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun AtomicTopBar(
    showDrawerButton: Boolean,
    showNewChatButton: Boolean,
    activeModelName: String,
    activeModelFamily: String,
    onOpenDrawer: () -> Unit,
    onOpenModelSelector: () -> Unit,
    onOpenInferenceSettings: () -> Unit,
    onNewChat: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (showDrawerButton) {
            Surface(
                onClick = onOpenDrawer,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("open_history_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    DrawerLinesIcon(color = MaterialTheme.colorScheme.onSurface)
                }
            }
        } else {
            Spacer(modifier = Modifier.size(44.dp))
        }

        Surface(
            onClick = onOpenModelSelector,
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .heightIn(min = 42.dp)
                .widthIn(max = 220.dp)
                .testTag("top_model_selector_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModelBrandIcon(
                    family = activeModelFamily,
                    size = 17.dp,
                    tintFallback = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = activeModelName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = NucleoIcons.ExpandMore,
                    contentDescription = "Selecionar modelo",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onOpenInferenceSettings,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("open_params_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = NucleoIcons.Tune,
                        contentDescription = "Ajustes de inferência",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (showNewChatButton) {
                Surface(
                    onClick = onNewChat,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("new_chat_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Novo chat",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AtomicEmptyState(
    activeAssistantName: String,
    isDefaultAssistant: Boolean,
    isModelLoading: Boolean = false,
    isTermuxAgentActive: Boolean = false,
    onSelectAssistantChip: () -> Unit,
    onSelectStarterPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val starters = remember {
        listOf(
            "Surpreenda-me",
            "Resumir um texto",
            "Planejar meu dia",
            "Escrever código",
            "Revisar e-mail"
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1f))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(64.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                AtomicAsteriskEmblem(
                    color = MaterialTheme.colorScheme.onBackground,
                    size = 38.dp
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "Como posso ajudar?",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 26.sp
            ),
            color = MaterialTheme.colorScheme.onBackground
        )

        if (!isDefaultAssistant || isTermuxAgentActive) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isDefaultAssistant) {
                    Surface(
                        onClick = onSelectAssistantChip,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = NucleoIcons.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = activeAssistantName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (isTermuxAgentActive) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = TagGreenBg,
                        border = BorderStroke(1.dp, TagGreenFg.copy(alpha = 0.35f)),
                        modifier = Modifier.testTag("termux_agent_active_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = NucleoIcons.Code,
                                contentDescription = null,
                                tint = TagGreenFg,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Agente Termux ativo",
                                style = MaterialTheme.typography.labelLarge,
                                color = TagGreenFg
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        AnimatedVisibility(visible = isModelLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                SilverShimmerLoadingText(
                    text = "Carregando modelo...",
                    modifier = Modifier.testTag("loading_model_shimmer")
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(starters.size) { index ->
                val prompt = starters[index]
                Surface(
                    onClick = { onSelectStarterPrompt(prompt) },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("starter_prompt_$index")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AtomicMessageItem(
    message: MessageEntity,
    isCurrentlyStreaming: Boolean,
    showTelemetry: Boolean,
    onCopyContent: (String) -> Unit,
    engineStatus: EngineState = EngineState.GENERATING,
    promptProgress: PromptProcessingProgress? = null,
    agentActions: List<AgentActionLog> = emptyList()
) {
    val isUser = message.role == MessageRole.USER

    if (isUser) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceHighOrContainer(),
                modifier = Modifier.widthIn(max = 320.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (message.attachmentsSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = NucleoIcons.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = message.attachmentsSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (message.content.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                    if (message.content.isNotBlank()) {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    } else {
        val split = remember(message.content, isCurrentlyStreaming) {
            splitAssistantContent(message.content, isCurrentlyStreaming)
        }
        val isThinkingComplete = split.isThinking && (!split.isThinkingInProgress || !isCurrentlyStreaming)
        var expandedDetails by remember(message.id) {
            mutableStateOf(!isThinkingComplete)
        }
        var autoCollapsed by remember(message.id) {
            mutableStateOf(isThinkingComplete)
        }
        LaunchedEffect(isCurrentlyStreaming, split.isThinkingInProgress, split.isThinking) {
            val activeNow = isCurrentlyStreaming && split.isThinkingInProgress
            if (split.isThinking && !activeNow && !autoCollapsed) {
                expandedDetails = false
                autoCollapsed = true
            }
        }

        val showCursorInThinking = isCurrentlyStreaming &&
            split.mainBody.isBlank() &&
            split.collapsibleBody.isNotBlank() &&
            split.isThinkingInProgress

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (agentActions.isNotEmpty()) {
                AgentActivityChecklistCard(
                    actions = agentActions,
                    isCurrentlyStreaming = isCurrentlyStreaming
                )
            }

            if (split.headerTitle.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandedDetails = !expandedDetails }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = NucleoIcons.Lightbulb,
                        contentDescription = null,
                        tint = if (split.isThinkingInProgress && isCurrentlyStreaming) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = split.headerTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expandedDetails) NucleoIcons.ExpandLess else NucleoIcons.ExpandMore,
                        contentDescription = "Alternar detalhes",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = expandedDetails && split.collapsibleBody.isNotBlank()) {
                    val thinkingScrollState = rememberScrollState()
                    LaunchedEffect(split.collapsibleBody.length, isCurrentlyStreaming, split.isThinkingInProgress) {
                        if (isCurrentlyStreaming && split.isThinkingInProgress && expandedDetails) {
                            thinkingScrollState.scrollTo(thinkingScrollState.maxValue)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(thinkingScrollState)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            val thinkingText = buildString {
                                append(split.collapsibleBody)
                                if (showCursorInThinking) {
                                    append(" ▌")
                                }
                            }
                            Text(
                                text = thinkingText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            val hasRunningTool = isCurrentlyStreaming && agentActions.any { it.status == AgentActionStatus.RUNNING }
            if (isCurrentlyStreaming && split.mainBody.isBlank() && split.headerTitle.isBlank()) {
                if (engineStatus == EngineState.INITIALIZING) {
                    SilverShimmerLoadingText(
                        text = "Carregando modelo...",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                    )
                } else if (promptProgress != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val progressLabel = if (promptProgress.totalTokens > 0) {
                            "${promptProgress.phaseLabel} • ${promptProgress.percent}% (${promptProgress.processedTokens}/${promptProgress.totalTokens} tok)"
                        } else {
                            "${promptProgress.phaseLabel}..."
                        }
                        Text(
                            text = progressLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (promptProgress.totalTokens > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (promptProgress.processedTokens.toFloat() / promptProgress.totalTokens.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }
                    }
                } else if (!hasRunningTool) {
                    Text(
                        text = "Gerando resposta...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (split.mainBody.isNotBlank()) {
                MarkdownFormattedText(
                    markdown = split.mainBody,
                    appendCursor = if (isCurrentlyStreaming) " ▌" else "",
                    baseStyle = MaterialTheme.typography.bodyLarge,
                    textColor = MaterialTheme.colorScheme.onBackground
                )
            }

            val telemetryText = remember(message.tokenCountEstimate, message.durationMs, showTelemetry) {
                if (!showTelemetry || message.tokenCountEstimate <= 0) {
                    null
                } else {
                    val sec = message.durationMs / 1000.0
                    val tokSec = if (sec > 0.1) message.tokenCountEstimate / sec else 0.0
                    if (tokSec > 0.0) {
                        String.format(Locale.US, "%d tok • %.1f tok/s", message.tokenCountEstimate, tokSec)
                    } else {
                        "${message.tokenCountEstimate} tok"
                    }
                }
            }

            if (isCurrentlyStreaming && message.content.isNotBlank() && telemetryText != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = telemetryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (!isCurrentlyStreaming && (message.content.isNotBlank() || agentActions.isNotEmpty())) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (message.content.isNotBlank()) {
                        IconButton(
                            onClick = { onCopyContent(message.content) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = NucleoIcons.ContentCopy,
                                contentDescription = "Copiar mensagem",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    if (telemetryText != null) {
                        Text(
                            text = telemetryText,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentActivityChecklistCard(
    actions: List<AgentActionLog>,
    isCurrentlyStreaming: Boolean
) {
    val hasRunning = actions.any { it.status == AgentActionStatus.RUNNING }
    val errorCount = actions.count { it.status == AgentActionStatus.ERROR }
    val doneCount = actions.count { it.status != AgentActionStatus.RUNNING }
    var expanded by remember(actions.firstOrNull()?.id) { mutableStateOf(true) }

    LaunchedEffect(hasRunning, isCurrentlyStreaming) {
        if (hasRunning && isCurrentlyStreaming) {
            expanded = true
        }
    }

    val headerLabel = when {
        hasRunning && isCurrentlyStreaming -> {
            val current = actions.lastOrNull { it.status == AgentActionStatus.RUNNING }
            current?.title ?: "Executando no Termux ($doneCount/${actions.size})..."
        }
        errorCount > 0 -> {
            "${actions.size} ${if (actions.size == 1) "ação" else "ações"} no Termux • $errorCount erro"
        }
        else -> {
            "${actions.size} ${if (actions.size == 1) "ação realizada" else "ações realizadas"} no Termux"
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (hasRunning && isCurrentlyStreaming) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .testTag("agent_activity_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasRunning && isCurrentlyStreaming) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (errorCount > 0) NucleoIcons.Bolt else NucleoIcons.CheckCircle,
                        contentDescription = null,
                        tint = if (errorCount > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            TagGreenFg
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) NucleoIcons.ExpandLess else NucleoIcons.ExpandMore,
                    contentDescription = "Alternar lista de ações",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    actions.forEachIndexed { idx, action ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (idx == 0) 2.dp else 0.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                when (action.status) {
                                    AgentActionStatus.RUNNING -> {
                                        CircularProgressIndicator(
                                            strokeWidth = 1.8.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                    AgentActionStatus.SUCCESS -> {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = "Concluído",
                                            tint = TagGreenFg,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    AgentActionStatus.ERROR -> {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Erro",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = action.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (action.status == AgentActionStatus.ERROR) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (action.detail.isNotBlank()) {
                                    Text(
                                        text = action.detail,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (action.durationMs > 0L && action.status != AgentActionStatus.RUNNING) {
                                val durText = if (action.durationMs < 1000L) {
                                    "${action.durationMs}ms"
                                } else {
                                    String.format(Locale.US, "%.1fs", action.durationMs / 1000.0)
                                }
                                Text(
                                    text = durText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.material3.ColorScheme.surfaceHighOrContainer(): Color =
    surfaceContainerHigh

internal data class AssistantSectionSplit(
    val headerTitle: String,
    val collapsibleBody: String,
    val mainBody: String,
    val isThinking: Boolean = false,
    val isThinkingInProgress: Boolean = false
)

private data class ThinkingTagPair(
    val openTag: String,
    val closeTag: String,
    val allowUnopenedClose: Boolean = false
)

private val THINKING_TAG_PAIRS = listOf(
    ThinkingTagPair("<|channel>thought", "<channel|>", allowUnopenedClose = true),
    ThinkingTagPair("<|channel>thought", "<|channel|>", allowUnopenedClose = false),
    ThinkingTagPair("<|channel|>thought", "<|channel|>", allowUnopenedClose = false),
    ThinkingTagPair("<|channel|>thought", "<channel|>", allowUnopenedClose = true),
    ThinkingTagPair("<|channel>thinking", "<channel|>", allowUnopenedClose = true),
    ThinkingTagPair("<|channel>reasoning", "<channel|>", allowUnopenedClose = true),
    ThinkingTagPair("<|channel|>analysis<|message|>", "<|end|>", allowUnopenedClose = false),
    ThinkingTagPair("<|channel|>analysis", "<|channel|>final<|message|>", allowUnopenedClose = false),
    ThinkingTagPair("<think>", "</think>", allowUnopenedClose = true),
    ThinkingTagPair("<|think|>", "<|/think|>", allowUnopenedClose = true),
    ThinkingTagPair("<thought>", "</thought>", allowUnopenedClose = true)
)

private val INCOMPLETE_CHANNEL_STREAM_PREFIX = Regex(
    "^\\s*<\\|channel\\|?>(?:[a-zA-Z]{0,12})$"
)

private fun cleanChannelControlTail(text: String): String {
    var cleaned = text.trimStart()
    val channelPrefixes = listOf(
        "<|start|>assistant<|channel|>final<|message|>",
        "<|channel|>final<|message|>",
        "<|channel>final",
        "<|message|>"
    )
    for (prefix in channelPrefixes) {
        if (cleaned.startsWith(prefix)) {
            cleaned = cleaned.removePrefix(prefix).trimStart()
        }
    }
    return cleaned
        .replace("<turn|>", "")
        .replace("<end_of_turn>", "")
        .trim()
}

internal fun splitAssistantContent(
    content: String,
    isCurrentlyStreaming: Boolean
): AssistantSectionSplit {
    val structuralMarker = "[Modo Estrutural • Engine desacoplada]"
    if (content.startsWith(structuralMarker)) {
        val body = content.removePrefix(structuralMarker).trimStart()
        val splitToken = "Quando conectarmos a engine real"
        val idx = body.indexOf(splitToken)
        val header = if (isCurrentlyStreaming) "Modo Estrutural..." else "Modo Estrutural"
        return if (idx >= 0) {
            AssistantSectionSplit(header, body.substring(0, idx).trim(), body.substring(idx).trim())
        } else {
            AssistantSectionSplit(header, body, "")
        }
    }

    if (isCurrentlyStreaming && INCOMPLETE_CHANNEL_STREAM_PREFIX.matches(content)) {
        return AssistantSectionSplit(
            headerTitle = "Pensando...",
            collapsibleBody = "",
            mainBody = "",
            isThinking = true,
            isThinkingInProgress = true
        )
    }

    data class TagMatch(
        val pair: ThinkingTagPair,
        val openIdx: Int,
        val closeIdx: Int
    )

    val thoughtParts = mutableListOf<String>()
    val mainParts = mutableListOf<String>()
    var remaining = content
    var anyTagMatched = false
    var isInProgress = false

    while (remaining.isNotEmpty()) {
        val matches = THINKING_TAG_PAIRS.mapNotNull { pair ->
            val openIdx = remaining.indexOf(pair.openTag)
            val closeIdx = if (openIdx >= 0) {
                remaining.indexOf(pair.closeTag, startIndex = openIdx + pair.openTag.length)
            } else if (pair.allowUnopenedClose) {
                remaining.indexOf(pair.closeTag)
            } else {
                -1
            }
            if (openIdx >= 0 || closeIdx >= 0) TagMatch(pair, openIdx, closeIdx) else null
        }
        if (matches.isEmpty()) break

        val bestClosed = matches
            .filter { it.closeIdx >= 0 }
            .minWithOrNull(
                compareBy<TagMatch>(
                    { if (it.openIdx in 0 until it.closeIdx) it.openIdx else it.closeIdx },
                    { it.closeIdx }
                )
            )

        if (bestClosed != null) {
            anyTagMatched = true
            val hasOpen = bestClosed.openIdx in 0 until bestClosed.closeIdx
            if (hasOpen && bestClosed.openIdx > 0) {
                val before = cleanChannelControlTail(remaining.substring(0, bestClosed.openIdx))
                if (before.isNotEmpty()) mainParts += before
            }
            val thinkStart = if (hasOpen) bestClosed.openIdx + bestClosed.pair.openTag.length else 0
            val body = remaining.substring(thinkStart, bestClosed.closeIdx).trim()
            if (body.isNotEmpty()) {
                thoughtParts += body
            }
            remaining = remaining.substring(bestClosed.closeIdx + bestClosed.pair.closeTag.length)
            continue
        }

        val bestOpen = matches
            .filter { it.openIdx >= 0 }
            .minByOrNull { it.openIdx } ?: break

        anyTagMatched = true
        if (bestOpen.openIdx > 0) {
            val before = cleanChannelControlTail(remaining.substring(0, bestOpen.openIdx))
            if (before.isNotEmpty()) mainParts += before
        }
        val body = remaining.substring(bestOpen.openIdx + bestOpen.pair.openTag.length).trimStart()
        if (body.isNotEmpty()) {
            thoughtParts += body
        }
        remaining = ""
        isInProgress = isCurrentlyStreaming
        break
    }

    if (!anyTagMatched) {
        val plain = if ("<turn|>" in content || "<end_of_turn>" in content) {
            cleanChannelControlTail(content)
        } else {
            content
        }
        return AssistantSectionSplit("", "", plain)
    }

    val tailMain = cleanChannelControlTail(remaining)
    if (tailMain.isNotEmpty()) {
        mainParts += tailMain
    }

    val mergedThoughts = thoughtParts.joinToString("\n\n").trim()
    val mergedMain = mainParts.joinToString("\n\n").trim()

    if (mergedThoughts.isEmpty() && !isInProgress && mergedMain.isNotEmpty()) {
        return AssistantSectionSplit(
            headerTitle = "",
            collapsibleBody = "",
            mainBody = mergedMain,
            isThinking = false,
            isThinkingInProgress = false
        )
    }

    val header = if (isInProgress) "Pensando..." else "Pensamento"
    return AssistantSectionSplit(
        headerTitle = header,
        collapsibleBody = mergedThoughts,
        mainBody = mergedMain,
        isThinking = true,
        isThinkingInProgress = isInProgress
    )
}

@Composable
fun AtomicChatInputBar(
    value: String,
    attachments: List<ChatAttachment>,
    isGenerating: Boolean,
    onValueChange: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onOpenPlusMenu: () -> Unit,
    thinkingCapability: ThinkingCapability = ThinkingCapability(),
    selectedThinkingMode: String = "off",
    onSelectThinkingMode: (String) -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 10.dp)
        ) {
            if (attachments.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp, end = 6.dp)
                ) {
                    items(attachments, key = { it.id }) { attachment ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (attachment.isImage) NucleoIcons.Image else NucleoIcons.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = attachment.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 150.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable { onRemoveAttachment(attachment.id) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remover anexo",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 26.dp, max = 120.dp)
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "Pergunte qualquer coisa",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_input_field")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onOpenPlusMenu,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("assistant_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Anexar arquivo ou imagem",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    ThinkingModeBulbButton(
                        capability = thinkingCapability,
                        selectedMode = selectedThinkingMode,
                        onSelectMode = onSelectThinkingMode
                    )
                }

                if (isGenerating) {
                    Surface(
                        onClick = onStop,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("stop_generation_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = NucleoIcons.Stop,
                                contentDescription = "Parar geração",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    val canSend = value.isNotBlank() || attachments.isNotEmpty()
                    Surface(
                        onClick = onSend,
                        enabled = canSend,
                        shape = CircleShape,
                        color = if (canSend) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("send_message_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = NucleoIcons.ArrowUpward,
                                contentDescription = "Enviar mensagem",
                                tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingModeBulbButton(
    capability: ThinkingCapability,
    selectedMode: String,
    onSelectMode: (String) -> Unit
) {
    var showModesMenu by remember { mutableStateOf(false) }

    if (!capability.isSupported) {
        IconButton(
            onClick = {},
            enabled = false,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("thinking_mode_button")
        ) {
            Icon(
                imageVector = NucleoIcons.LightbulbOutlined,
                contentDescription = "Pensamento não suportado pelo modelo",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            )
        }
        return
    }

    val isEnabled = selectedMode != "off"
    val hasEffortLevels = capability.supportedModes.size > 2
    val activeTint = if (isEnabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box {
        Surface(
            onClick = {
                if (hasEffortLevels) {
                    showModesMenu = true
                } else {
                    val next = if (isEnabled) "off" else {
                        capability.supportedModes.firstOrNull { it != "off" } ?: "on"
                    }
                    onSelectMode(next)
                }
            },
            shape = RoundedCornerShape(18.dp),
            color = if (isEnabled) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                Color.Transparent
            },
            border = if (isEnabled) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            } else {
                null
            },
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("thinking_mode_button")
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = if (hasEffortLevels && isEnabled) 10.dp else 10.dp,
                    vertical = 8.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (isEnabled) NucleoIcons.Lightbulb else NucleoIcons.LightbulbOutlined,
                    contentDescription = if (isEnabled) "Pensamento ativo" else "Pensamento desativado",
                    tint = activeTint,
                    modifier = Modifier.size(20.dp)
                )
                if (hasEffortLevels && isEnabled) {
                    Text(
                        text = shortThinkingBadge(selectedMode),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = activeTint
                    )
                }
            }
        }

        DropdownMenu(
            expanded = showModesMenu,
            onDismissRequest = { showModesMenu = false }
        ) {
            capability.supportedModes.forEach { mode ->
                val isSelected = mode == selectedMode
                DropdownMenuItem(
                    text = {
                        Text(
                            text = formatThinkingModeLabel(mode),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    trailingIcon = {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    },
                    onClick = {
                        showModesMenu = false
                        onSelectMode(mode)
                    }
                )
            }
        }
    }
}

private fun formatThinkingModeLabel(mode: String): String = when (mode.lowercase(Locale.US)) {
    "off" -> "Desativado"
    "on" -> "Ativado"
    "minimal" -> "Minimal"
    "low" -> "Low"
    "medium" -> "Medium"
    "high" -> "High"
    "xhigh" -> "XHigh"
    else -> mode.replaceFirstChar { it.uppercase(Locale.US) }
}

private fun shortThinkingBadge(mode: String): String = when (mode.lowercase(Locale.US)) {
    "minimal" -> "Min"
    "low" -> "Low"
    "medium" -> "Med"
    "high" -> "High"
    "xhigh" -> "XHigh"
    else -> mode.replaceFirstChar { it.uppercase(Locale.US) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AtomicDrawerContent(
    conversations: List<ConversationEntity>,
    activeConversationId: String?,
    onCloseDrawer: () -> Unit,
    onOpenAssistants: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuConvId by remember { mutableStateOf<String?>(null) }
    var renamingTarget by remember { mutableStateOf<ConversationEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AtomicAsteriskEmblem(
                    color = MaterialTheme.colorScheme.onSurface,
                    size = 22.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Núcleo Chat",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(
                onClick = onCloseDrawer,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Fechar menu",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        DrawerActionRow(
            icon = NucleoIcons.Psychology,
            label = "Assistentes & Prompts",
            testTag = "drawer_assistants_button",
            onClick = onOpenAssistants
        )
        DrawerActionRow(
            icon = NucleoIcons.Memory,
            label = "Modelos",
            testTag = "drawer_models_button",
            onClick = onOpenModels
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Histórico",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp)
        )

        if (conversations.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = "Sem conversas salvas ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(conversations, key = { it.id }) { conv ->
                    val isSelected = conv.id == activeConversationId
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.surfaceContainer
                                    else Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = { onSelectConversation(conv.id) },
                                    onLongClick = { menuConvId = conv.id }
                                )
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = conv.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                IconButton(
                                    onClick = { menuConvId = conv.id },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = NucleoIcons.MoreHoriz,
                                        contentDescription = "Opções da conversa",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = menuConvId == conv.id,
                            onDismissRequest = { menuConvId = null }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Renomear") },
                                onClick = {
                                    menuConvId = null
                                    renamingTarget = conv
                                    renameText = conv.title
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Excluir", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuConvId = null
                                    onDeleteConversation(conv.id)
                                }
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(6.dp))

        DrawerActionRow(
            icon = Icons.Filled.Settings,
            label = "Ajustes",
            testTag = "drawer_settings_button",
            onClick = onOpenSettings
        )
    }

    renamingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text("Renomear conversa") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Título") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameConversation(target.id, renameText)
                        renamingTarget = null
                    }
                ) {
                    Text("Salvar")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
fun EngineReloadNoticeBanner(
    onReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("engine_reload_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = NucleoIcons.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Motor alterado. Recarregue para aplicar.",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            TextButton(
                onClick = onReload,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reload_engine_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Recarregar",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("dismiss_reload_engine_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dispensar aviso",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun ContextAdaptationBanner(
    notice: ContextAdaptationNotice,
    modifier: Modifier = Modifier
) {
    val isSuccess = notice.phase == ContextAdaptationPhase.ADAPTED ||
        notice.phase == ContextAdaptationPhase.COMPRESSED
    val bgColor = if (isSuccess) TagGreenBg else TagAmberBg
    val fgColor = if (isSuccess) TagGreenFg else TagAmberFg

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = bgColor,
            border = BorderStroke(1.dp, fgColor.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("context_adaptation_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isSuccess) {
                    Icon(
                        imageVector = NucleoIcons.CheckCircle,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    CircularProgressIndicator(
                        color = fgColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = notice.message,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = fgColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DrawerActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
