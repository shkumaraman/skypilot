package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.PerceptionMode
import com.example.model.PermissionSnapshot
import com.example.model.StepLogEntry
import com.example.model.StepStatus
import com.example.model.TaskPlanItem
import com.example.model.TaskPlanStatus
import com.example.ui.components.StatusPulseDot
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.semanticColors

@Composable
fun ConsoleScreen(
    config: AgentConfig,
    permissions: PermissionSnapshot,
    phase: AgentPhase,
    activeGoal: String,
    currentStep: Int,
    commandInput: String,
    logs: List<StepLogEntry>,
    taskPlan: List<TaskPlanItem> = emptyList(),
    isOrbVisible: Boolean,
    isListening: Boolean,
    isMicReady: Boolean,
    isSpeakingTts: Boolean,
    micLevel: Float,
    partialSpeech: String,
    speechError: String?,
    onCommandChange: (String) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onStartOrSubmit: () -> Unit,
    onToggleScreenCast: () -> Unit,
    onMicClick: () -> Unit,
    onClearSpeechError: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onConfirmApprove: () -> Unit,
    onConfirmCancel: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenApi: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    onMenuClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val semantic = MaterialTheme.semanticColors
    val isCasting = permissions.mediaProjectionReady
    val isAnythingRunning = phase.isActive ||
        isOrbVisible ||
        isCasting ||
        isListening ||
        isSpeakingTts

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ConsoleHeaderRow(
                    config = config,
                    phase = phase,
                    currentStep = currentStep,
                    isOrbVisible = isOrbVisible,
                    isCasting = isCasting,
                    onMenuClick = onMenuClick
                )
            }

            item {
                HomeQuickControlsRow(
                    isCasting = isCasting,
                    memoryCount = config.memoryProfile.summaryCount(),
                    onToggleScreenCast = onToggleScreenCast,
                    onOpenMemorySettings = onOpenSettings
                )
            }

            if (!config.isReadyToRun()) {
                item {
                    ReadinessBanner(
                        title = stringResource(R.string.console_verify_banner_title),
                        body = stringResource(R.string.console_verify_banner_body),
                        iconTint = semantic.warning,
                        titleColor = semantic.onWarningContainer,
                        bodyColor = semantic.onWarningContainer,
                        container = semantic.warningContainer,
                        tag = "banner_open_api",
                        onClick = onOpenApi
                    )
                }
            }

            if (!permissions.accessibilityEnabled || !permissions.overlayEnabled) {
                item {
                    ReadinessBanner(
                        title = stringResource(R.string.console_perm_banner_title),
                        body = stringResource(R.string.console_perm_banner_body),
                        iconTint = MaterialTheme.colorScheme.error,
                        titleColor = MaterialTheme.colorScheme.onErrorContainer,
                        bodyColor = MaterialTheme.colorScheme.onErrorContainer,
                        container = MaterialTheme.colorScheme.errorContainer,
                        tag = "banner_open_setup",
                        onClick = onOpenSetup
                    )
                }
            }

            if (phase is AgentPhase.AwaitingAnswer) {
                item {
                    AskUserQuestionCard(question = phase.question)
                }
            } else if (phase is AgentPhase.AwaitingConfirm) {
                item {
                    ConfirmActionCard(
                        reason = phase.reason,
                        onApprove = onConfirmApprove,
                        onCancel = onConfirmCancel
                    )
                }
            }

            if (taskPlan.isNotEmpty() && phase !is AgentPhase.AwaitingAnswer && phase !is AgentPhase.AwaitingConfirm) {
                item {
                    TaskPlanCard(
                        items = taskPlan,
                        isRunning = phase is AgentPhase.Thinking || phase is AgentPhase.Acting
                    )
                }
            }

            if (phase is AgentPhase.Completed) {
                item {
                    StatusResultBanner(
                        text = phase.summary,
                        iconTint = semantic.success,
                        textColor = semantic.onSuccessContainer,
                        container = semantic.successContainer,
                        isError = false
                    )
                }
            } else if (phase is AgentPhase.Error) {
                item {
                    StatusResultBanner(
                        text = phase.message,
                        iconTint = MaterialTheme.colorScheme.error,
                        textColor = MaterialTheme.colorScheme.onErrorContainer,
                        container = MaterialTheme.colorScheme.errorContainer,
                        isError = true
                    )
                }
            }

            item {
                CommandInputCard(
                    config = config,
                    phase = phase,
                    activeGoal = activeGoal,
                    commandInput = commandInput,
                    isListening = isListening,
                    isMicReady = isMicReady,
                    isSpeakingTts = isSpeakingTts,
                    micLevel = micLevel,
                    partialSpeech = partialSpeech,
                    speechError = speechError,
                    isAnythingRunning = isAnythingRunning,
                    onCommandChange = onCommandChange,
                    onQuickPrompt = onQuickPrompt,
                    onSubmit = onStartOrSubmit,
                    onMicClick = onMicClick,
                    onClearSpeechError = onClearSpeechError,
                    onTogglePause = onTogglePause,
                    onStop = onStop
                )
            }

            item {
                TerminalLogBox(
                    logs = logs,
                    onClearLogs = onClearLogs
                )
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ConsoleHeaderRow(
    config: AgentConfig,
    phase: AgentPhase,
    currentStep: Int,
    isOrbVisible: Boolean,
    isCasting: Boolean,
    onMenuClick: (() -> Unit)? = null
) {
    val semantic = MaterialTheme.semanticColors
    val colors = MaterialTheme.colorScheme

    val (statusLabel, accentColor, bgColor, pulsing) = when {
        phase is AgentPhase.Thinking -> Quad("Working", colors.primary, colors.primaryContainer, true)
        phase is AgentPhase.Acting -> Quad(phase.label, colors.primary, colors.primaryContainer, true)
        phase is AgentPhase.Paused -> Quad("Paused", semantic.onWarningContainer, semantic.warningContainer, false)
        phase is AgentPhase.AwaitingAnswer -> Quad("Question", colors.primary, colors.primaryContainer, true)
        phase is AgentPhase.AwaitingConfirm -> Quad("Confirm", semantic.onWarningContainer, semantic.warningContainer, true)
        phase is AgentPhase.Completed -> Quad("Done", semantic.onSuccessContainer, semantic.successContainer, false)
        phase is AgentPhase.Error -> Quad("Error", colors.onErrorContainer, colors.errorContainer, false)
        isCasting -> Quad("Casting", semantic.onSuccessContainer, semantic.successContainer, true)
        isOrbVisible -> Quad("Active", semantic.onSuccessContainer, semantic.successContainer, true)
        else -> Quad("Ready", colors.onSurfaceVariant, colors.surfaceContainerHigh, false)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (onMenuClick != null) {
                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.testTag("top_bar_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = stringResource(R.string.drawer_menu_desc),
                            tint = colors.onBackground
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh
                ) {
                    Image(
                        painter = painterResource(R.drawable.skypilot_logo),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .padding(6.dp)
                            .size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            val modeLabel = when (config.perceptionMode) {
                                PerceptionMode.LIVE_FRAME -> if (isCasting) "Live Frame" else "Live Frame (Cast off)"
                                PerceptionMode.UI_TREE -> "UI Tree · On-Demand"
                            }
                            append(modeLabel)
                            if (config.isUnlimitedSteps) {
                                append(" · Step $currentStep")
                            } else {
                                append(" · Step $currentStep/${config.maxSteps}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = bgColor
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPulseDot(color = accentColor, isPulsing = pulsing)
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (phase.isActive) {
            if (config.isUnlimitedSteps) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { (currentStep.toFloat() / config.maxSteps.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun HomeQuickControlsRow(
    isCasting: Boolean,
    memoryCount: Int,
    onToggleScreenCast: () -> Unit,
    onOpenMemorySettings: () -> Unit
) {
    val semantic = MaterialTheme.semanticColors

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCasting) {
            FilledTonalButton(
                onClick = onToggleScreenCast,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = semantic.successContainer,
                    contentColor = semantic.onSuccessContainer
                ),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("home_screen_cast_button")
            ) {
                StatusPulseDot(color = semantic.success, isPulsing = true)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.StopScreenShare,
                    contentDescription = stringResource(R.string.console_cast_stop_desc),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.console_cast_active),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            OutlinedButton(
                onClick = onToggleScreenCast,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("home_screen_cast_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ScreenShare,
                    contentDescription = stringResource(R.string.console_cast_start),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.console_cast_start),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        FilledTonalButton(
            onClick = onOpenMemorySettings,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("open_memory_settings_chip")
        ) {
            Icon(
                imageVector = Icons.Default.Psychology,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (memoryCount > 0) {
                    stringResource(R.string.console_memory_chip_active, memoryCount)
                } else {
                    stringResource(R.string.console_memory_chip_empty)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommandInputCard(
    config: AgentConfig,
    phase: AgentPhase,
    activeGoal: String,
    commandInput: String,
    isListening: Boolean,
    isMicReady: Boolean,
    isSpeakingTts: Boolean,
    micLevel: Float,
    partialSpeech: String,
    speechError: String?,
    isAnythingRunning: Boolean,
    onCommandChange: (String) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onSubmit: () -> Unit,
    onMicClick: () -> Unit,
    onClearSpeechError: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    val semantic = MaterialTheme.semanticColors
    val colors = MaterialTheme.colorScheme
    val isActive = phase.isActive
    val isAwaitingAnswer = phase is AgentPhase.AwaitingAnswer
    val showVoiceStrip = isListening || isSpeakingTts

    StudioSectionCard {
        if (isActive && activeGoal.isNotBlank()) {
            TelemetryPill(
                text = activeGoal,
                accent = colors.onPrimaryContainer,
                backgroundColor = colors.primaryContainer
            )
        }

        if (showVoiceStrip) {
            val stripBg = if (isSpeakingTts) semantic.successContainer else semantic.warningContainer
            val stripFg = if (isSpeakingTts) semantic.onSuccessContainer else semantic.onWarningContainer
            val dotColor = when {
                isSpeakingTts -> semantic.success
                isMicReady -> semantic.warning
                else -> colors.primary
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = stripBg
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPulseDot(
                            color = dotColor,
                            isPulsing = true
                        )
                        Text(
                            text = when {
                                partialSpeech.isNotBlank() -> partialSpeech
                                isSpeakingTts -> stringResource(R.string.voice_status_speaking)
                                isMicReady -> stringResource(R.string.console_mic_listening)
                                else -> stringResource(R.string.console_mic_starting)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = stripFg,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            when {
                                isSpeakingTts -> 0.5f
                                isMicReady -> micLevel.coerceIn(0.06f, 1f)
                                else -> 0f
                            }
                        },
                        color = dotColor,
                        trackColor = colors.surface.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        OutlinedTextField(
            value = commandInput,
            onValueChange = onCommandChange,
            placeholder = {
                Text(
                    text = stringResource(
                        when {
                            isAwaitingAnswer -> R.string.console_answer_placeholder
                            isActive -> R.string.console_barge_in_placeholder
                            else -> R.string.console_command_placeholder
                        }
                    )
                )
            },
            minLines = 1,
            maxLines = 3,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("command_input")
        )

        if (!speechError.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = speechError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onClearSpeechError,
                    modifier = Modifier.testTag("dismiss_speech_error")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = colors.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (!isActive) {
            val quickPrompts = listOf(
                stringResource(R.string.console_prompt_wifi),
                stringResource(R.string.console_prompt_youtube),
                stringResource(R.string.console_prompt_scroll)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                quickPrompts.forEachIndexed { idx, prompt ->
                    SuggestionChip(
                        onClick = { onQuickPrompt(prompt) },
                        label = {
                            Text(
                                text = prompt,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_prompt_$idx")
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onMicClick,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isListening) semantic.warningContainer else colors.primaryContainer,
                    contentColor = if (isListening) semantic.onWarningContainer else colors.onPrimaryContainer
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("mic_button")
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                    contentDescription = stringResource(
                        if (isListening) R.string.console_mic_stop_desc else R.string.console_mic_desc
                    ),
                    modifier = Modifier.size(22.dp)
                )
            }

            Button(
                onClick = onSubmit,
                enabled = (isActive && commandInput.isNotBlank()) || (!isActive && (config.isReadyToRun() || commandInput.isBlank())),
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier
                    .weight(if (isAnythingRunning) 1.25f else 1f)
                    .heightIn(min = 48.dp)
                    .testTag(
                        when {
                            isAwaitingAnswer -> "answer_send_button"
                            isActive -> "barge_in_send_button"
                            else -> "start_button"
                        }
                    )
            ) {
                Icon(
                    imageVector = if (isActive) Icons.AutoMirrored.Filled.Send else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        when {
                            isAwaitingAnswer -> R.string.console_reply
                            isActive -> R.string.console_redirect
                            else -> R.string.console_start
                        }
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isAnythingRunning) {
                Button(
                    onClick = onStop,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError
                    ),
                    modifier = Modifier
                        .weight(0.95f)
                        .heightIn(min = 48.dp)
                        .testTag("stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = stringResource(R.string.console_stop_all_desc),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.console_stop),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (isActive && !isAwaitingAnswer) {
            OutlinedButton(
                onClick = onTogglePause,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pause_resume_button")
            ) {
                Icon(
                    imageVector = if (phase is AgentPhase.Paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (phase is AgentPhase.Paused) R.string.console_resume
                        else R.string.console_pause
                    )
                )
            }
        }
    }
}

@Composable
private fun AskUserQuestionCard(
    question: String
) {
    StudioSectionCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.overlay_question_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Text(
            text = question,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun TaskPlanCard(
    items: List<TaskPlanItem>,
    isRunning: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val semantic = MaterialTheme.semanticColors
    StudioSectionCard(
        containerColor = colors.surfaceContainerHigh
    ) {
        Text(
            text = stringResource(R.string.task_plan_title),
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurfaceVariant
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("task_plan_card"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items.forEach { item ->
                val showSpinner = isRunning && item.status == TaskPlanStatus.ACTIVE
                val showDone = item.status == TaskPlanStatus.DONE
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier.size(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            showSpinner -> CircularProgressIndicator(
                                modifier = Modifier
                                    .size(16.dp)
                                    .testTag("task_plan_spinner"),
                                strokeWidth = 2.dp,
                                color = colors.primary
                            )
                            showDone -> Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = semantic.success,
                                modifier = Modifier
                                    .size(18.dp)
                                    .testTag("task_plan_done_icon")
                            )
                            else -> Surface(
                                modifier = Modifier.size(14.dp),
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = androidx.compose.foundation.BorderStroke(
                                    width = 1.5.dp,
                                    color = colors.outlineVariant
                                )
                            ) {}
                        }
                    }
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (showSpinner) FontWeight.Medium else FontWeight.Normal,
                        color = when {
                            showSpinner -> colors.onSurface
                            showDone -> colors.onSurfaceVariant
                            else -> colors.onSurfaceVariant.copy(alpha = 0.72f)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmActionCard(
    reason: String,
    onApprove: () -> Unit,
    onCancel: () -> Unit
) {
    val semantic = MaterialTheme.semanticColors

    StudioSectionCard(
        containerColor = semantic.warningContainer
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = semantic.warning,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.overlay_confirm_title),
                style = MaterialTheme.typography.titleSmall,
                color = semantic.onWarningContainer
            )
        }
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = semantic.onWarningContainer
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("console_confirm_cancel")
            ) {
                Text(text = stringResource(R.string.overlay_cancel))
            }
            Button(
                onClick = onApprove,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("console_confirm_approve")
            ) {
                Text(text = stringResource(R.string.overlay_approve))
            }
        }
    }
}

@Composable
private fun ReadinessBanner(
    title: String,
    body: String,
    iconTint: Color,
    titleColor: Color,
    bodyColor: Color,
    container: Color,
    tag: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor
                )
            }
        }
    }
}

@Composable
private fun StatusResultBanner(
    text: String,
    iconTint: Color,
    textColor: Color,
    container: Color,
    isError: Boolean
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = textColor
            )
        }
    }
}

@Composable
private fun TerminalLogBox(
    logs: List<StepLogEntry>,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    val terminalListState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            terminalListState.animateScrollToItem(logs.lastIndex)
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("terminal_log_box"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.console_step_log_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TelemetryPill(
                        text = "${logs.size}",
                        accent = MaterialTheme.colorScheme.onPrimaryContainer,
                        backgroundColor = MaterialTheme.colorScheme.primaryContainer
                    )
                }

                if (logs.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val text = logs.joinToString("\n") { entry ->
                                    val latency = if (entry.latencyMs > 0L) " (${entry.latencyMs}ms)" else ""
                                    "#${entry.stepNumber.toString().padStart(2, '0')} [${entry.badge}] ${entry.detail}$latency"
                                }
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(ClipData.newPlainText("SkyPilot logs", text))
                                Toast.makeText(context, "Logs copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy logs",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onClearLogs,
                            modifier = Modifier.testTag("clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.console_clear_log),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 260.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                if (logs.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$ skypilot --ready",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.console_empty_body),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    SelectionContainer {
                        LazyColumn(
                            state = terminalListState,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            items(items = logs, key = { it.id }) { entry ->
                                TerminalLogLine(entry = entry)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalLogLine(entry: StepLogEntry) {
    val semantic = MaterialTheme.semanticColors
    val badgeColor = when (entry.status) {
        StepStatus.OK -> if (entry.isBargeIn) semantic.warning else semantic.success
        StepStatus.ERROR -> MaterialTheme.colorScheme.error
        StepStatus.AWAITING_CONFIRM -> semantic.warning
        StepStatus.EXECUTING, StepStatus.THINKING -> MaterialTheme.colorScheme.primary
        StepStatus.SKIPPED -> semantic.warning
    }
    val line = buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
            append("#${entry.stepNumber.toString().padStart(2, '0')} ")
        }
        withStyle(SpanStyle(color = badgeColor, fontWeight = FontWeight.Bold)) {
            append("[${entry.badge}] ")
        }
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
            append(entry.detail)
        }
        if (entry.latencyMs > 0L) {
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                append("  ${entry.latencyMs}ms")
            }
        }
    }
    Text(
        text = line,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        modifier = Modifier.fillMaxWidth()
    )
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
