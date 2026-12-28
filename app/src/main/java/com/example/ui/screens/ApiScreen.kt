package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.EndpointPreset
import com.example.model.ProviderFormat
import com.example.ui.ConnectionTestUiState
import com.example.ui.components.CompactScreenHeader
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.semanticColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiScreen(
    config: AgentConfig,
    testState: ConnectionTestUiState,
    onApplyPreset: (EndpointPreset) -> Unit,
    onFormatChange: (ProviderFormat) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelNameChange: (String) -> Unit,
    onTestAndSave: () -> Unit,
    onMenuClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var presetMenuExpanded by remember { mutableStateOf(false) }
    var formatMenuExpanded by remember { mutableStateOf(false) }
    var showApiKey by remember { mutableStateOf(false) }
    val semantic = MaterialTheme.semanticColors

    Column(modifier = modifier.fillMaxSize()) {
        CompactScreenHeader(
            title = stringResource(R.string.tab_api),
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
                            text = stringResource(R.string.settings_connection_group),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        val selectedPreset = EndpointPreset.ALL.firstOrNull { preset ->
                            config.providerFormat == preset.format &&
                                config.baseUrl.trim().trimEnd('/') == preset.baseUrl.trimEnd('/')
                        }
                        ExposedDropdownMenuBox(
                            expanded = presetMenuExpanded,
                            onExpandedChange = { presetMenuExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = selectedPreset?.label ?: "Custom",
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                label = { Text(text = stringResource(R.string.settings_presets)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetMenuExpanded)
                                },
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .testTag("preset_dropdown")
                            )
                            ExposedDropdownMenu(
                                expanded = presetMenuExpanded,
                                onDismissRequest = { presetMenuExpanded = false },
                                modifier = Modifier.heightIn(max = 320.dp)
                            ) {
                                EndpointPreset.ALL.forEach { preset ->
                                    val isSelected = preset.id == selectedPreset?.id
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = preset.label,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                                Text(
                                                    text = preset.modelName.ifBlank {
                                                        stringResource(R.string.settings_custom_ws_subtitle)
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        trailingIcon = {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        },
                                        onClick = {
                                            onApplyPreset(preset)
                                            presetMenuExpanded = false
                                        },
                                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("preset_${preset.id}")
                                    )
                                }
                            }
                        }

                        ExposedDropdownMenuBox(
                            expanded = formatMenuExpanded,
                            onExpandedChange = { formatMenuExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = config.providerFormat.label,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(text = stringResource(R.string.settings_provider_format)) },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = formatMenuExpanded)
                                },
                                shape = MaterialTheme.shapes.medium,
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
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("format_${format.name.lowercase()}")
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = config.baseUrl,
                            onValueChange = onBaseUrlChange,
                            label = { Text(text = stringResource(R.string.settings_base_url)) },
                            supportingText = if (config.providerFormat.isWebSocket) {
                                { Text(text = stringResource(R.string.settings_ws_url_hint)) }
                            } else {
                                null
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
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
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showApiKey = !showApiKey },
                                    modifier = Modifier.testTag("toggle_api_key_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showApiKey) "Hide API key" else "Show API key"
                                    )
                                }
                            },
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_key_input")
                        )

                        OutlinedTextField(
                            value = config.modelName,
                            onValueChange = onModelNameChange,
                            label = {
                                Text(
                                    text = stringResource(
                                        if (config.providerFormat == ProviderFormat.CUSTOM_WS) {
                                            R.string.settings_model_name_optional
                                        } else {
                                            R.string.settings_model_name
                                        }
                                    )
                                )
                            },
                            placeholder = if (config.providerFormat == ProviderFormat.CUSTOM_WS) {
                                { Text(text = stringResource(R.string.settings_model_name_placeholder)) }
                            } else {
                                null
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("model_name_input")
                        )

                        Button(
                            onClick = onTestAndSave,
                            enabled = !testState.isTesting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("test_and_save_button")
                        ) {
                            if (testState.isTesting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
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
                            val container = if (testState.isError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                semantic.successContainer
                            }
                            val content = if (testState.isError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                semantic.onSuccessContainer
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = container
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (testState.isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = if (testState.isError) MaterialTheme.colorScheme.error else semantic.success,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = content
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
