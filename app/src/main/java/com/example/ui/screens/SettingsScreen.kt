package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.EndpointPreset
import com.example.model.PerceptionMode
import com.example.model.ProviderFormat
import com.example.model.VoiceLanguageMode
import com.example.ui.ConnectionTestUiState
import com.example.voice.IndicModelState
import com.example.ui.components.MemoryProfileSection
import com.example.ui.components.SegmentedChoiceRow
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SignalAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    config: AgentConfig,
    testState: ConnectionTestUiState,
    onApplyPreset: (EndpointPreset) -> Unit,
    onFormatChange: (ProviderFormat) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelNameChange: (String) -> Unit,
    onPerceptionModeChange: (PerceptionMode) -> Unit,
    onMaxStepsChange: (Int) -> Unit,
    onHandsFreeMicChange: (Boolean) -> Unit,
    onSpokenRepliesChange: (Boolean) -> Unit,
    onFastThinkingChange: (Boolean) -> Unit,
    onVoiceLanguageChange: (VoiceLanguageMode) -> Unit,
    voiceModelState: IndicModelState,
    onDownloadVoiceModel: () -> Unit,
    onCancelVoiceModelDownload: () -> Unit,
    onDeleteVoiceModel: () -> Unit,
    onCustomInstructionsChange: (String) -> Unit,
    onRemoveMemoryFactAt: (Int) -> Unit,
    onClearMemoryFacts: () -> Unit,
    onTestAndSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    var formatMenuExpanded by remember { mutableStateOf(false) }
    var voiceLangMenuExpanded by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.tab_settings),
                    style = MaterialTheme.typography.headlineSmall,
                    color = InkPrimary
                )
            },
            actions = {
                TelemetryPill(
                    text = if (config.isReadyToRun()) {
                        stringResource(R.string.settings_verified_badge)
                    } else {
                        stringResource(R.string.settings_unverified_badge)
                    },
                    accent = if (config.isReadyToRun()) MintEmerald else SignalAmber,
                    backgroundColor = if (config.isReadyToRun()) EmeraldSoft else AmberSoft,
                    modifier = Modifier.padding(end = 12.dp)
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

                item {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.settings_connection_group),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.settings_presets),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EndpointPreset.ALL.forEach { preset ->
                                val selected = config.providerFormat == preset.format &&
                                    config.baseUrl.trim().trimEnd('/') == preset.baseUrl.trimEnd('/')
                                FilterChip(
                                    selected = selected,
                                    onClick = { onApplyPreset(preset) },
                                    label = { Text(text = preset.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BrandBlueSoft,
                                        selectedLabelColor = BrandBlue
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("preset_${preset.id}")
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.settings_provider_format),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ExposedDropdownMenuBox(
                            expanded = formatMenuExpanded,
                            onExpandedChange = { formatMenuExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = config.providerFormat.label,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = formatMenuExpanded)
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = studioFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .testTag("provider_format_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = formatMenuExpanded,
                                onDismissRequest = { formatMenuExpanded = false }
                            ) {
                                ProviderFormat.entries.forEach { format ->
                                    DropdownMenuItem(
                                        text = { Text(text = format.label) },
                                        onClick = {
                                            onFormatChange(format)
                                            formatMenuExpanded = false
                                        },
                                        modifier = Modifier.testTag("format_${format.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = config.baseUrl,
                            onValueChange = onBaseUrlChange,
                            label = { Text(text = stringResource(R.string.settings_base_url)) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.labelMedium.copy(color = InkPrimary),
                            shape = RoundedCornerShape(12.dp),
                            colors = studioFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("base_url_input")
                        )

                        OutlinedTextField(
                            value = config.apiKey,
                            onValueChange = onApiKeyChange,
                            label = { Text(text = stringResource(R.string.settings_api_key)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = null,
                                    tint = BrandBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showApiKey = !showApiKey },
                                    modifier = Modifier.testTag("toggle_api_key_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = studioFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_key_input")
                        )

                        OutlinedTextField(
                            value = config.modelName,
                            onValueChange = onModelNameChange,
                            label = { Text(text = stringResource(R.string.settings_model_name)) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.labelMedium.copy(color = InkPrimary),
                            shape = RoundedCornerShape(12.dp),
                            colors = studioFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("model_name_input")
                        )

                        Button(
                            onClick = onTestAndSave,
                            enabled = !testState.isTesting,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BrandBlue,
                                contentColor = PureWhite
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("test_and_save_button")
                        ) {
                            if (testState.isTesting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = PureWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.settings_testing))
                            } else {
                                Icon(
                                    imageVector = Icons.Default.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.settings_test_and_save))
                            }
                        }

                        testState.statusMessage?.let { message ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = if (testState.isError) CrimsonSoft else EmeraldSoft,
                                border = BorderStroke(
                                    1.dp,
                                    (if (testState.isError) CoralCrimson else MintEmerald).copy(alpha = 0.5f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (testState.isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = if (testState.isError) CoralCrimson else MintEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.settings_behavior_group),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.settings_perception_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SegmentedChoiceRow(
                            options = listOf(
                                PerceptionMode.UI_TREE to stringResource(R.string.settings_perception_tree),
                                PerceptionMode.LIVE_FRAME to stringResource(R.string.settings_perception_frame)
                            ),
                            selected = config.perceptionMode,
                            onSelect = onPerceptionModeChange,
                            testTagPrefix = "perception"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_max_steps),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TelemetryPill(
                                text = "${config.maxSteps} steps",
                                accent = BrandBlue,
                                backgroundColor = BrandBlueSoft
                            )
                        }
                        Slider(
                            value = config.maxSteps.toFloat(),
                            onValueChange = { onMaxStepsChange(it.roundToInt()) },
                            valueRange = AgentConfig.MIN_MAX_STEPS.toFloat()..AgentConfig.MAX_MAX_STEPS.toFloat(),
                            steps = 10,
                            colors = SliderDefaults.colors(
                                thumbColor = BrandBlue,
                                activeTrackColor = BrandBlue,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            modifier = Modifier.testTag("max_steps_slider")
                        )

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
                                    text = stringResource(R.string.settings_hands_free_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary
                                )
                                Text(
                                    text = stringResource(R.string.settings_hands_free_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.handsFreeMic,
                                onCheckedChange = onHandsFreeMicChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PureWhite,
                                    checkedTrackColor = BrandBlue
                                ),
                                modifier = Modifier.testTag("hands_free_mic_switch")
                            )
                        }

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
                                    text = stringResource(R.string.settings_spoken_replies_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary
                                )
                                Text(
                                    text = stringResource(R.string.settings_spoken_replies_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.spokenRepliesEnabled,
                                onCheckedChange = onSpokenRepliesChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PureWhite,
                                    checkedTrackColor = BrandBlue
                                ),
                                modifier = Modifier.testTag("spoken_replies_switch")
                            )
                        }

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
                                    text = stringResource(R.string.settings_fast_thinking_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary
                                )
                                Text(
                                    text = stringResource(R.string.settings_fast_thinking_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.fastThinkingEnabled,
                                onCheckedChange = onFastThinkingChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PureWhite,
                                    checkedTrackColor = BrandBlue
                                ),
                                modifier = Modifier.testTag("fast_thinking_switch")
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_voice_language_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary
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
                                        tint = BrandBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceLangMenuExpanded)
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = studioFieldColors(),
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
                                                color = if (isSelected) BrandBlue else InkPrimary
                                            )
                                        },
                                        trailingIcon = {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = BrandBlue,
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
                    HelpAndFeedbackCard()
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun HelpAndFeedbackCard() {
    val context = LocalContext.current
    val email = stringResource(R.string.settings_feedback_email)
    val subject = stringResource(R.string.settings_email_subject)
    val copiedMsg = stringResource(R.string.settings_email_copied)
    val noAppMsg = stringResource(R.string.settings_no_email_app)

    StudioSectionCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Email,
                contentDescription = null,
                tint = BrandBlue,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.settings_help_group),
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        }
        Text(
            text = stringResource(R.string.settings_help_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = email,
            style = MaterialTheme.typography.labelMedium,
            color = BrandBlue
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    copyEmailToClipboard(context, email)
                    Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("copy_feedback_email_button")
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = InkPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.settings_copy_email),
                    color = InkPrimary
                )
            }
            FilledTonalButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:$email")
                        putExtra(Intent.EXTRA_SUBJECT, subject)
                    }
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        copyEmailToClipboard(context, email)
                        Toast.makeText(context, noAppMsg, Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("send_feedback_email_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.settings_send_email),
                    color = BrandBlue
                )
            }
        }
    }
}

private fun copyEmailToClipboard(context: Context, email: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("feedback_email", email))
}

@Composable
private fun VoiceModelSection(
    state: IndicModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val badgeText: String
    val badgeAccent: androidx.compose.ui.graphics.Color
    val badgeBg: androidx.compose.ui.graphics.Color
    when (state) {
        is IndicModelState.Ready -> {
            badgeText = stringResource(R.string.voice_model_ready, state.sizeMb)
            badgeAccent = MintEmerald
            badgeBg = EmeraldSoft
        }
        is IndicModelState.Downloading -> {
            badgeText = "${(state.progress * 100).roundToInt()}%"
            badgeAccent = BrandBlue
            badgeBg = BrandBlueSoft
        }
        is IndicModelState.Error -> {
            badgeText = "Error"
            badgeAccent = CoralCrimson
            badgeBg = CrimsonSoft
        }
        is IndicModelState.NotDownloaded -> {
            badgeText = stringResource(R.string.voice_model_not_downloaded)
            badgeAccent = SignalAmber
            badgeBg = AmberSoft
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = BrandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.voice_model_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                TelemetryPill(
                    text = badgeText,
                    accent = badgeAccent,
                    backgroundColor = badgeBg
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
                            color = BrandBlue,
                            trackColor = BrandBlueSoft,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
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
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_cancel_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = InkPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.voice_model_cancel_button),
                            color = InkPrimary
                        )
                    }
                }

                is IndicModelState.Ready -> {
                    OutlinedButton(
                        onClick = onDelete,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voice_model_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = CoralCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.voice_model_delete_button),
                            color = CoralCrimson
                        )
                    }
                }

                is IndicModelState.Error -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = CrimsonSoft,
                        border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = CoralCrimson,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary
                            )
                        }
                    }
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandBlue,
                            contentColor = PureWhite
                        ),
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
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BrandBlue,
                            contentColor = PureWhite
                        ),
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

@Composable
private fun studioFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandBlue,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background,
    cursorColor = BrandBlue,
    focusedLabelColor = BrandBlue
)
