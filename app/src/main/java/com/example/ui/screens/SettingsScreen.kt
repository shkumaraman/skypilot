package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.PerceptionMode
import com.example.model.VoiceLanguageMode
import com.example.ui.components.CompactScreenHeader
import com.example.ui.components.MemoryProfileSection
import com.example.ui.components.SegmentedChoiceRow
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.voice.IndicModelState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    config: AgentConfig,
    onPerceptionModeChange: (PerceptionMode) -> Unit,
    onMaxStepsChange: (Int) -> Unit,
    onHandsFreeMicChange: (Boolean) -> Unit,
    onSpokenRepliesChange: (Boolean) -> Unit,
    onFastThinkingChange: (Boolean) -> Unit,
    onWebSearchChange: (Boolean) -> Unit,
    onVoiceLanguageChange: (VoiceLanguageMode) -> Unit,
    voiceModelState: IndicModelState,
    onDownloadVoiceModel: () -> Unit,
    onCancelVoiceModelDownload: () -> Unit,
    onDeleteVoiceModel: () -> Unit,
    onCustomInstructionsChange: (String) -> Unit,
    onRemoveMemoryFactAt: (Int) -> Unit,
    onClearMemoryFacts: () -> Unit,
    onMenuClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var voiceLangMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        CompactScreenHeader(
            title = stringResource(R.string.tab_settings),
            onMenuClick = onMenuClick
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.settings_behavior_group),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_perception_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_perception_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        SegmentedChoiceRow(
                            options = listOf(
                                PerceptionMode.UI_TREE to stringResource(R.string.settings_perception_tree),
                                PerceptionMode.LIVE_FRAME to stringResource(R.string.settings_perception_frame)
                            ),
                            selected = config.perceptionMode,
                            onSelect = onPerceptionModeChange,
                            testTagPrefix = "perception"
                        )

                        val unlimitedTick = (AgentConfig.MAX_MAX_STEPS + 5).toFloat()
                        val sliderValue = if (config.isUnlimitedSteps) {
                            unlimitedTick
                        } else {
                            config.maxSteps.coerceIn(
                                AgentConfig.MIN_MAX_STEPS,
                                AgentConfig.MAX_MAX_STEPS
                            ).toFloat()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_max_steps),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TelemetryPill(
                                text = if (config.isUnlimitedSteps) {
                                    stringResource(R.string.settings_steps_unlimited)
                                } else {
                                    "${config.maxSteps} steps"
                                },
                                accent = MaterialTheme.colorScheme.onPrimaryContainer,
                                backgroundColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        }
                        Slider(
                            value = sliderValue,
                            onValueChange = { raw ->
                                val rounded = raw.roundToInt()
                                if (rounded >= AgentConfig.MAX_MAX_STEPS + 5) {
                                    onMaxStepsChange(AgentConfig.UNLIMITED_MAX_STEPS)
                                } else {
                                    onMaxStepsChange(rounded.coerceIn(AgentConfig.MIN_MAX_STEPS, AgentConfig.MAX_MAX_STEPS))
                                }
                            },
                            valueRange = AgentConfig.MIN_MAX_STEPS.toFloat()..unlimitedTick,
                            steps = 11,
                            modifier = Modifier.testTag("max_steps_slider")
                        )
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                        ) {
                            val labelStyle = MaterialTheme.typography.labelSmall
                            val activeColor = MaterialTheme.colorScheme.primary
                            val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
                            val notch60EndPad = maxOf(22.dp, (maxWidth - 16.dp) / 12f)
                            val is5 = !config.isUnlimitedSteps && config.maxSteps == AgentConfig.MIN_MAX_STEPS
                            val is35 = !config.isUnlimitedSteps && config.maxSteps == 35
                            val is60 = !config.isUnlimitedSteps && config.maxSteps == AgentConfig.MAX_MAX_STEPS
                            val isInf = config.isUnlimitedSteps

                            Text(
                                text = "${AgentConfig.MIN_MAX_STEPS}",
                                style = labelStyle.copy(
                                    fontWeight = if (is5) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal
                                ),
                                color = if (is5) activeColor else mutedColor,
                                modifier = Modifier.align(Alignment.CenterStart)
                            )
                            Text(
                                text = "35",
                                style = labelStyle.copy(
                                    fontWeight = if (is35) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal
                                ),
                                color = if (is35) activeColor else mutedColor,
                                modifier = Modifier.align(Alignment.Center)
                            )
                            Text(
                                text = "${AgentConfig.MAX_MAX_STEPS}",
                                style = labelStyle.copy(
                                    fontWeight = if (is60) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal
                                ),
                                color = if (is60) activeColor else mutedColor,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = notch60EndPad)
                            )
                            Text(
                                text = "∞",
                                style = labelStyle.copy(
                                    fontWeight = if (isInf) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal
                                ),
                                color = if (isInf) activeColor else mutedColor,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                        if (config.isUnlimitedSteps) {
                            Text(
                                text = stringResource(R.string.settings_unlimited_steps_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        SettingsToggleRow(
                            title = stringResource(R.string.settings_hands_free_title),
                            description = stringResource(R.string.settings_hands_free_desc),
                            checked = config.handsFreeMic,
                            onCheckedChange = onHandsFreeMicChange,
                            testTag = "hands_free_mic_switch"
                        )

                        SettingsToggleRow(
                            title = stringResource(R.string.settings_spoken_replies_title),
                            description = stringResource(R.string.settings_spoken_replies_desc),
                            checked = config.spokenRepliesEnabled,
                            onCheckedChange = onSpokenRepliesChange,
                            testTag = "spoken_replies_switch"
                        )

                        SettingsToggleRow(
                            title = stringResource(R.string.settings_fast_thinking_title),
                            description = stringResource(R.string.settings_fast_thinking_desc),
                            checked = config.fastThinkingEnabled,
                            onCheckedChange = onFastThinkingChange,
                            testTag = "fast_thinking_switch"
                        )

                        SettingsToggleRow(
                            title = stringResource(R.string.settings_web_search_title),
                            description = stringResource(R.string.settings_web_search_desc),
                            checked = config.webSearchEnabled,
                            onCheckedChange = onWebSearchChange,
                            testTag = "web_search_switch"
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_voice_language_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_voice_language_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ExposedDropdownMenuBox(
                            expanded = voiceLangMenuExpanded,
                            onExpandedChange = { voiceLangMenuExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = config.voiceLanguage.label,
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceLangMenuExpanded)
                                },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .testTag("voice_language_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = voiceLangMenuExpanded,
                                onDismissRequest = { voiceLangMenuExpanded = false },
                                modifier = Modifier.heightIn(max = 320.dp)
                            ) {
                                VoiceLanguageMode.entries.forEach { mode ->
                                    val isSelected = mode == config.voiceLanguage
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = mode.label,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        },
                                        trailingIcon = {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else if (mode.languageTag.isNotEmpty()) {
                                                Text(
                                                    text = mode.languageTag,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            onVoiceLanguageChange(mode)
                                            voiceLangMenuExpanded = false
                                        },
                                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("voice_lang_${mode.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        VoiceModelSection(
                            state = voiceModelState,
                            onDownload = onDownloadVoiceModel,
                            onCancel = onCancelVoiceModelDownload,
                            onDelete = onDeleteVoiceModel
                        )
                    }
                }

                item {
                    MemoryProfileSection(
                        profile = config.memoryProfile,
                        onCustomInstructionsChange = onCustomInstructionsChange,
                        onRemoveMemoryFactAt = onRemoveMemoryFactAt,
                        onClearMemoryFacts = onClearMemoryFacts
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun VoiceModelSection(
    state: IndicModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.voice_model_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = stringResource(R.string.voice_model_desc, state.displayName, state.approxSizeMb),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (state) {
                is IndicModelState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(
                                R.string.voice_model_downloading,
                                state.downloadedMb,
                                state.totalMb
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.voice_model_cancel_button))
                    }
                }

                is IndicModelState.Ready -> {
                    OutlinedButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.voice_model_delete_button))
                    }
                }

                is IndicModelState.Error -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                    Button(
                        onClick = onDownload,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.voice_model_retry_button))
                    }
                }

                is IndicModelState.NotDownloaded -> {
                    Button(
                        onClick = onDownload,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_download_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                R.string.voice_model_download_button,
                                state.displayName,
                                state.approxSizeMb
                            )
                        )
                    }
                }
            }
        }
    }
}
