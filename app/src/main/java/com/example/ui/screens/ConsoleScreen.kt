package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StopScreenShare
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.OnDeviceVoiceHomeBanner
import com.example.ui.components.StatusPulseDot
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.voice.VoiceModelDownloadState
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.BrandAmber
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SignalAmber

@Composable
fun ConsoleScreen(
    config: AgentConfig,
    permissions: PermissionSnapshot,
    phase: AgentPhase,
    activeGoal: String,
    currentStep: Int,
    commandInput: String,
    logs: List<StepLogEntry>,
    isOrbVisible: Boolean,
    isListening: Boolean,
    isMicReady: Boolean,
    isSpeakingTts: Boolean,
    micLevel: Float,
    partialSpeech: String,
    speechError: String?,
    voiceModelState: VoiceModelDownloadState,
    onDownloadVoiceModel: () -> Unit,
    onCancelVoiceModelDownload: () -> Unit,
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
    onQuestionCancel: () -> Unit,
    onClearLogs: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ConsoleHeaderRow(
                    config = config,
                    phase = phase,
                    currentStep = currentStep,
                    isOrbVisible = isOrbVisible,
                    isCasting = isCasting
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
                        accent = SignalAmber,
                        container = AmberSoft,
                        tag = "banner_open_settings",
                        onClick = onOpenSettings
                    )
                }
            }

            if (!permissions.accessibilityEnabled || !permissions.overlayEnabled) {
                item {
                    ReadinessBanner(
                        title = stringResource(R.string.console_perm_banner_title),
                        body = stringResource(R.string.console_perm_banner_body),
                        accent = CoralCrimson,
                        container = CrimsonSoft,
                        tag = "banner_open_setup",
                        onClick = onOpenSetup
                    )
                }
            }

            if (voiceModelState !is VoiceModelDownloadState.Ready) {
                item {
                    OnDeviceVoiceHomeBanner(
                        selectedTier = config.voiceModelTier,
                        downloadState = voiceModelState,
                        onDownloadClick = onDownloadVoiceModel,
                        onCancelDownload = onCancelVoiceModelDownload,
                        onOpenSettings = onOpenSettings
                    )
                }
            }

            if (phase is AgentPhase.AwaitingAnswer) {
                item {
                    AskUserQuestionCard(
                        question = phase.question,
                        onCancel = onQuestionCancel
                    )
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

            if (phase is AgentPhase.Completed) {
                item {
                    StatusResultBanner(
                        text = phase.summary,
                        accent = MintEmerald,
                        container = EmeraldSoft,
                        isError = false
                    )
                }
            } else if (phase is AgentPhase.Error) {
                item {
                    StatusResultBanner(
                        text = phase.message,
                        accent = CoralCrimson,
                        container = CrimsonSoft,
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
    isCasting: Boolean
) {
    val (statusLabel, accentColor, bgColor, pulsing) = when {
        phase is AgentPhase.Thinking -> Quad("THINKING", BrandBlue, BrandBlueSoft, true)
        phase is AgentPhase.Acting -> Quad(phase.label.uppercase(), BrandBlue, BrandBlueSoft, true)
        phase is AgentPhase.Paused -> Quad("PAUSED", SignalAmber, AmberSoft, false)
        phase is AgentPhase.AwaitingAnswer -> Quad("QUESTION", BrandBlue, BrandBlueSoft, true)
        phase is AgentPhase.AwaitingConfirm -> Quad("CONFIRM", SignalAmber, AmberSoft, true)
        phase is AgentPhase.Completed -> Quad("DONE", MintEmerald, EmeraldSoft, false)
        phase is AgentPhase.Error -> Quad("ERROR", CoralCrimson, CrimsonSoft, false)
        isCasting -> Quad("CASTING", MintEmerald, EmeraldSoft, true)
        isOrbVisible -> Quad("ON SCREEN", MintEmerald, EmeraldSoft, true)
        else -> Quad("READY", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant, false)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = CircleShape,
                    color = PureWhite,
                    border = BorderStroke(1.2.dp, BrandAmber)
                ) {
                    Image(
                        painter = painterResource(R.drawable.skypilot_logo),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .padding(5.dp)
                            .size(28.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(if (isCasting || config.perceptionMode == PerceptionMode.LIVE_FRAME) "Live Frame" else "UI Tree")
                            append(" · S$currentStep/${config.maxSteps}")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = bgColor,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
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

        if (phase.isActive && config.maxSteps > 0) {
            LinearProgressIndicator(
                progress = { (currentStep.toFloat() / config.maxSteps.toFloat()).coerceIn(0f, 1f) },
                color = BrandBlue,
                trackColor = BrandBlueSoft,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
            )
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onToggleScreenCast,
            shape = RoundedCornerShape(12.dp),
            color = if (isCasting) EmeraldSoft else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (isCasting) MintEmerald.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("home_screen_cast_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                if (isCasting) {
                    StatusPulseDot(color = MintEmerald, isPulsing = true)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.StopScreenShare,
                        contentDescription = stringResource(R.string.console_cast_stop_desc),
                        tint = MintEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ScreenShare,
                        contentDescription = stringResource(R.string.console_cast_start),
                        tint = BrandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(
                        if (isCasting) R.string.console_cast_active
                        else R.string.console_cast_start
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isCasting) MintEmerald else InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            onClick = onOpenMemorySettings,
            shape = RoundedCornerShape(12.dp),
            color = BrandBlueSoft,
            border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f)),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("open_memory_settings_chip")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (memoryCount > 0) {
                        stringResource(R.string.console_memory_chip_active, memoryCount)
                    } else {
                        stringResource(R.string.console_memory_chip_empty)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = BrandBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    val isActive = phase.isActive
    val isAwaitingAnswer = phase is AgentPhase.AwaitingAnswer
    val showVoiceStrip = isListening || isSpeakingTts

    StudioSectionCard(
        borderColor = when {
            isSpeakingTts -> MintEmerald
            isListening -> BrandAmber
            else -> MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        if (isActive && activeGoal.isNotBlank()) {
            TelemetryPill(
                text = activeGoal,
                accent = BrandBlue,
                backgroundColor = BrandBlueSoft
            )
        }

        if (showVoiceStrip) {
            val stripBg = if (isSpeakingTts) EmeraldSoft else AmberSoft
            val stripBorder = if (isSpeakingTts) MintEmerald else BrandAmber
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = stripBg,
                border = BorderStroke(1.dp, stripBorder.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPulseDot(
                            color = when {
                                isSpeakingTts -> MintEmerald
                                isMicReady -> BrandAmber
                                else -> BrandBlue
                            },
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
                            color = InkPrimary,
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
                        color = if (isSpeakingTts) MintEmerald else if (isMicReady) BrandAmber else BrandBlue,
                        trackColor = PureWhite.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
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
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            minLines = 1,
            maxLines = 3,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = BrandBlue,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.background,
                unfocusedContainerColor = MaterialTheme.colorScheme.background,
                cursorColor = BrandBlue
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
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            labelColor = InkPrimary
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledIconButton(
                onClick = onMicClick,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isListening) BrandAmber else BrandBlueSoft,
                    contentColor = if (isListening) PureWhite else BrandBlue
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
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) BrandBlue else InkPrimary,
                    contentColor = PureWhite
                ),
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
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CoralCrimson,
                        contentColor = PureWhite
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
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SignalAmber),
                modifier = Modifier
                    .fillMaxWidth()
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
        }
    }
}

@Composable
private fun AskUserQuestionCard(
    question: String,
    onCancel: () -> Unit
) {
    StudioSectionCard(
        borderColor = BrandBlue,
        containerColor = BrandBlueSoft.copy(alpha = 0.65f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.HelpOutline,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.overlay_question_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = BrandBlue
                )
            }
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CoralCrimson),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("console_question_cancel")
            ) {
                Text(text = stringResource(R.string.overlay_cancel), color = CoralCrimson)
            }
        }
        Text(
            text = question,
            style = MaterialTheme.typography.bodyMedium,
            color = InkPrimary
        )
        Text(
            text = stringResource(R.string.console_question_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
        containerColor = AmberSoft.copy(alpha = 0.6f)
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
            color = InkPrimary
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
                    containerColor = BrandBlue,
                    contentColor = PureWhite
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
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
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
                    color = InkPrimary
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
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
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
                color = InkPrimary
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

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("terminal_log_box"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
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
                        tint = BrandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.console_step_log_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                    TelemetryPill(
                        text = "${logs.size}",
                        accent = BrandBlue,
                        backgroundColor = BrandBlueSoft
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
                color = MaterialTheme.colorScheme.background
            ) {
                if (logs.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$ skypilot --ready",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandBlue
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
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
    val badgeColor = when (entry.status) {
        StepStatus.OK -> if (entry.isBargeIn) SignalAmber else MintEmerald
        StepStatus.ERROR -> CoralCrimson
        StepStatus.AWAITING_CONFIRM -> SignalAmber
        StepStatus.EXECUTING, StepStatus.THINKING -> BrandBlue
        StepStatus.SKIPPED -> BrandAmber
    }
    val line = buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
            append("#${entry.stepNumber.toString().padStart(2, '0')} ")
        }
        withStyle(SpanStyle(color = badgeColor, fontWeight = FontWeight.Bold)) {
            append("[${entry.badge}] ")
        }
        withStyle(SpanStyle(color = InkPrimary)) {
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
