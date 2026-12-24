package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.AgentMode
import com.example.model.AgentPhase
import com.example.model.PerceptionMode
import com.example.model.PermissionSnapshot
import com.example.model.StepLogEntry
import com.example.model.StepStatus
import com.example.ui.components.SegmentedChoiceRow
import com.example.ui.components.StatusPulseDot
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.AmberMuted
import com.example.ui.theme.CobaltMuted
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.CrimsonMuted
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.DeepInk
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMuted
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SkyCobalt

@Composable
fun ConsoleScreen(
    config: AgentConfig,
    permissions: PermissionSnapshot,
    phase: AgentPhase,
    activeGoal: String,
    currentStep: Int,
    commandInput: String,
    logs: List<StepLogEntry>,
    isListening: Boolean,
    partialSpeech: String,
    speechError: String?,
    onCommandChange: (String) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onModeChange: (AgentMode) -> Unit,
    onSubmit: () -> Unit,
    onMicClick: () -> Unit,
    onClearSpeechError: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onConfirmApprove: () -> Unit,
    onConfirmCancel: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ConsoleHeroHeader(
                    config = config,
                    phase = phase,
                    currentStep = currentStep
                )
            }

            if (!config.isReadyToRun()) {
                item {
                    ReadinessBanner(
                        title = stringResource(R.string.console_verify_banner_title),
                        body = stringResource(R.string.console_verify_banner_body),
                        accent = SignalAmber,
                        container = AmberMuted,
                        tag = "banner_open_settings",
                        onClick = onOpenSettings
                    )
                }
            }

            if (!permissions.accessibilityEnabled) {
                item {
                    ReadinessBanner(
                        title = stringResource(R.string.console_perm_banner_title),
                        body = stringResource(R.string.console_perm_banner_body),
                        accent = CoralCrimson,
                        container = CrimsonMuted,
                        tag = "banner_open_setup",
                        onClick = onOpenSetup
                    )
                }
            }

            if (phase is AgentPhase.AwaitingConfirm) {
                item {
                    ConfirmActionCard(
                        reason = phase.reason,
                        onApprove = onConfirmApprove,
                        onCancel = onConfirmCancel
                    )
                }
            }

            if (phase is AgentPhase.Completed) {
                item {
                    StatusResultBanner(
                        text = phase.summary,
                        accent = MintEmerald,
                        container = EmeraldMuted,
                        isError = false
                    )
                }
            } else if (phase is AgentPhase.Error) {
                item {
                    StatusResultBanner(
                        text = phase.message,
                        accent = CoralCrimson,
                        container = CrimsonMuted,
                        isError = true
                    )
                }
            }

            item {
                CommandControlCard(
                    config = config,
                    phase = phase,
                    activeGoal = activeGoal,
                    commandInput = commandInput,
                    isListening = isListening,
                    partialSpeech = partialSpeech,
                    speechError = speechError,
                    onCommandChange = onCommandChange,
                    onQuickPrompt = onQuickPrompt,
                    onModeChange = onModeChange,
                    onSubmit = onSubmit,
                    onMicClick = onMicClick,
                    onClearSpeechError = onClearSpeechError,
                    onTogglePause = onTogglePause,
                    onStop = onStop
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.console_step_log_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (logs.isNotEmpty()) {
                        TextButton(
                            onClick = onClearLogs,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.console_clear_log),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.console_clear_log))
                        }
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    EmptyLogCard()
                }
            } else {
                items(items = logs, key = { it.id }) { entry ->
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 3 }
                    ) {
                        StepLogRow(entry = entry)
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ConsoleHeroHeader(
    config: AgentConfig,
    phase: AgentPhase,
    currentStep: Int
) {
    val (statusLabel, accentColor, bgColor, pulsing) = when (phase) {
        is AgentPhase.Idle -> Quad("IDLE", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant, false)
        is AgentPhase.Thinking -> Quad("THINKING", ElectricCyan, CyanMuted, true)
        is AgentPhase.Acting -> Quad(phase.label.uppercase(), ElectricCyan, CyanMuted, true)
        is AgentPhase.Paused -> Quad("PAUSED", SignalAmber, AmberMuted, false)
        is AgentPhase.AwaitingConfirm -> Quad("CONFIRM", SignalAmber, AmberMuted, true)
        is AgentPhase.Completed -> Quad("DONE", MintEmerald, EmeraldMuted, false)
        is AgentPhase.Error -> Quad("ERROR", CoralCrimson, CrimsonMuted, false)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (pulsing) ElectricCyan.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width * 0.86f, size.height * 0.42f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            ObsidianBg,
                            ObsidianBg.copy(alpha = 0.92f),
                            CyanMuted.copy(alpha = 0.52f)
                        )
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ElectricCyan.copy(alpha = 0.22f),
                            SkyCobalt.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.height * 1.4f
                    ),
                    radius = size.height * 1.4f,
                    center = center
                )
                val radii = listOf(0.32f, 0.62f, 0.92f, 1.25f)
                radii.forEachIndexed { idx, factor ->
                    drawCircle(
                        color = ElectricCyan.copy(alpha = 0.26f - idx * 0.05f),
                        radius = size.height * factor,
                        center = center,
                        style = Stroke(width = if (idx == 0) 2f else 1.3f)
                    )
                }
                drawLine(
                    color = SkyCobalt.copy(alpha = 0.14f),
                    start = Offset(0f, size.height * 0.68f),
                    end = Offset(size.width, size.height * 0.68f),
                    strokeWidth = 1f
                )
                drawLine(
                    color = ElectricCyan.copy(alpha = 0.18f),
                    start = center,
                    end = Offset(center.x - size.height * 0.95f, center.y - size.height * 0.5f),
                    strokeWidth = 1.5f
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (config.modelName.isNotBlank()) config.modelName else "BYOK Agent",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = bgColor,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryPill(
                        text = if (config.agentMode == AgentMode.ACT) "ACT MODE" else "GUIDE MODE",
                        accent = if (config.agentMode == AgentMode.ACT) ElectricCyan else SkyCobalt,
                        backgroundColor = if (config.agentMode == AgentMode.ACT) CyanMuted else CobaltMuted
                    )
                    TelemetryPill(
                        text = if (config.perceptionMode == PerceptionMode.UI_TREE) "UI TREE" else "LIVE FRAME",
                        accent = SkyCobalt,
                        backgroundColor = CobaltMuted
                    )
                    TelemetryPill(
                        text = "S$currentStep/${config.maxSteps}",
                        accent = MaterialTheme.colorScheme.onBackground,
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
            if (phase.isActive && config.maxSteps > 0) {
                LinearProgressIndicator(
                    progress = { (currentStep.toFloat() / config.maxSteps.toFloat()).coerceIn(0f, 1f) },
                    color = ElectricCyan,
                    trackColor = CyanMuted.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommandControlCard(
    config: AgentConfig,
    phase: AgentPhase,
    activeGoal: String,
    commandInput: String,
    isListening: Boolean,
    partialSpeech: String,
    speechError: String?,
    onCommandChange: (String) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onModeChange: (AgentMode) -> Unit,
    onSubmit: () -> Unit,
    onMicClick: () -> Unit,
    onClearSpeechError: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit
) {
    val isActive = phase.isActive
    val canStart = config.isReadyToRun()

    StudioSectionCard(
        borderColor = if (isListening) ElectricCyan else MaterialTheme.colorScheme.outlineVariant
    ) {
        SegmentedChoiceRow(
            options = listOf(
                AgentMode.ACT to stringResource(R.string.settings_mode_act),
                AgentMode.GUIDE to stringResource(R.string.settings_mode_guide)
            ),
            selected = config.agentMode,
            onSelect = onModeChange,
            testTagPrefix = "console_mode"
        )
        if (isActive && activeGoal.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (config.agentMode == AgentMode.ACT) Icons.Default.TouchApp else Icons.Default.Visibility,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = activeGoal,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        OutlinedTextField(
            value = if (isListening && partialSpeech.isNotBlank()) partialSpeech else commandInput,
            onValueChange = onCommandChange,
            placeholder = {
                Text(
                    text = stringResource(
                        if (isActive) R.string.console_barge_in_placeholder
                        else R.string.console_command_placeholder
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ElectricCyan,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.background,
                unfocusedContainerColor = MaterialTheme.colorScheme.background,
                cursorColor = ElectricCyan
            ),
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
                    color = CoralCrimson,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onClearSpeechError,
                    modifier = Modifier.testTag("dismiss_speech_error")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = CoralCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (!isActive) {
            val quickPrompts = listOf(
                stringResource(R.string.console_prompt_wifi),
                stringResource(R.string.console_prompt_guide_dark),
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
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_prompt_$idx")
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onMicClick,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isListening) ElectricCyan else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (isListening) DeepInk else ElectricCyan
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("mic_button")
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = stringResource(R.string.console_mic_desc),
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isActive) {
                Button(
                    onClick = onSubmit,
                    enabled = commandInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("barge_in_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.console_redirect))
                }
            } else {
                Button(
                    onClick = onSubmit,
                    enabled = canStart && commandInput.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = DeepInk
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("start_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.console_start))
                }
            }
        }

        if (isActive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("pause_resume_button")
                ) {
                    Icon(
                        imageVector = if (phase is AgentPhase.Paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = null,
                        tint = SignalAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (phase is AgentPhase.Paused) R.string.console_resume
                            else R.string.console_pause
                        ),
                        color = SignalAmber
                    )
                }

                OutlinedButton(
                    onClick = onStop,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = null,
                        tint = CoralCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.console_stop),
                        color = CoralCrimson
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
    StudioSectionCard(
        borderColor = SignalAmber,
        containerColor = AmberMuted.copy(alpha = 0.35f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = SignalAmber,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.overlay_confirm_title),
                style = MaterialTheme.typography.titleSmall,
                color = SignalAmber
            )
        }
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CoralCrimson),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("console_confirm_cancel")
            ) {
                Text(text = stringResource(R.string.overlay_cancel), color = CoralCrimson)
            }
            Button(
                onClick = onApprove,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = DeepInk
                ),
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
    accent: Color,
    container: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = container.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = accent
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Composable
private fun StatusResultBanner(
    text: String,
    accent: Color,
    container: Color,
    isError: Boolean
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = container.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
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
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun EmptyLogCard() {
    StudioSectionCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Radar,
                contentDescription = null,
                tint = ElectricCyan.copy(alpha = 0.8f),
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = stringResource(R.string.console_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.console_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StepLogRow(entry: StepLogEntry) {
    val (accent, container) = when (entry.status) {
        StepStatus.OK -> if (entry.isBargeIn) SignalAmber to AmberMuted else MintEmerald to EmeraldMuted
        StepStatus.ERROR -> CoralCrimson to CrimsonMuted
        StepStatus.AWAITING_CONFIRM -> SignalAmber to AmberMuted
        StepStatus.EXECUTING, StepStatus.THINKING -> ElectricCyan to CyanMuted
        StepStatus.SKIPPED -> SkyCobalt to CobaltMuted
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (entry.isBargeIn) SignalAmber.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "#${entry.stepNumber}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelemetryPill(
                        text = entry.badge,
                        accent = accent,
                        backgroundColor = container
                    )
                    if (entry.latencyMs > 0L) {
                        Text(
                            text = "${entry.latencyMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = entry.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
