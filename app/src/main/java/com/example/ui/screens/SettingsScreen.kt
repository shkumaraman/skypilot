package com.example.ui.screens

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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.AgentMode
import com.example.model.EndpointPreset
import com.example.model.PerceptionMode
import com.example.model.ProviderFormat
import com.example.ui.ConnectionTestUiState
import com.example.ui.components.SegmentedChoiceRow
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.AmberMuted
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.CrimsonMuted
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.DeepInk
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMuted
import com.example.ui.theme.MintEmerald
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
    onAgentModeChange: (AgentMode) -> Unit,
    onPerceptionModeChange: (PerceptionMode) -> Unit,
    onMaxStepsChange: (Int) -> Unit,
    onTestAndSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    var formatMenuExpanded by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = stringResource(R.string.tab_settings),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                TelemetryPill(
                    text = if (config.isReadyToRun()) {
                        stringResource(R.string.settings_verified_badge)
                    } else {
                        stringResource(R.string.settings_unverified_badge)
                    },
                    accent = if (config.isReadyToRun()) MintEmerald else SignalAmber,
                    backgroundColor = if (config.isReadyToRun()) EmeraldMuted else AmberMuted,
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
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = CyanMuted.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_privacy_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }

                item {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.settings_connection_group),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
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
                                    selectedContainerColor = CyanMuted,
                                    selectedLabelColor = ElectricCyan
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
                        color = MaterialTheme.colorScheme.onBackground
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
                        textStyle = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onBackground
                        ),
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
                                tint = ElectricCyan,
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
                        textStyle = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onBackground
                        ),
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
                            containerColor = ElectricCyan,
                            contentColor = DeepInk
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("test_and_save_button")
                    ) {
                        if (testState.isTesting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = DeepInk,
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
                            color = (if (testState.isError) CrimsonMuted else EmeraldMuted).copy(alpha = 0.6f),
                            border = BorderStroke(
                                1.dp,
                                (if (testState.isError) CoralCrimson else MintEmerald).copy(alpha = 0.55f)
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
                                    color = MaterialTheme.colorScheme.onBackground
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
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.settings_mode_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SegmentedChoiceRow(
                        options = listOf(
                            AgentMode.ACT to stringResource(R.string.settings_mode_act),
                            AgentMode.GUIDE to stringResource(R.string.settings_mode_guide)
                        ),
                        selected = config.agentMode,
                        onSelect = onAgentModeChange,
                        testTagPrefix = "mode"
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
                            accent = ElectricCyan,
                            backgroundColor = CyanMuted
                        )
                    }
                    Slider(
                        value = config.maxSteps.toFloat(),
                        onValueChange = { onMaxStepsChange(it.roundToInt()) },
                        valueRange = AgentConfig.MIN_MAX_STEPS.toFloat()..AgentConfig.MAX_MAX_STEPS.toFloat(),
                        steps = 8,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.testTag("max_steps_slider")
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
            }
        }
    }
}

@Composable
private fun studioFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ElectricCyan,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background,
    cursorColor = ElectricCyan,
    focusedLabelColor = ElectricCyan
)
