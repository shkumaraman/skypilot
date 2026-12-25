package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.UserMemoryProfile
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.BrandBlueSoft
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald

@Composable
fun MemoryProfileSection(
    profile: UserMemoryProfile,
    onFullNameChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onAddressChange: (String) -> Unit,
    onCustomInstructionsChange: (String) -> Unit,
    onAddMemoryFact: (String) -> Unit,
    onRemoveMemoryFactAt: (Int) -> Unit,
    onClearMemoryFacts: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftFact by remember { mutableStateOf("") }

    StudioSectionCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.settings_memory_group),
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
            }
            if (profile.hasAnyData()) {
                TelemetryPill(
                    text = stringResource(R.string.settings_memory_active_count, profile.summaryCount()),
                    accent = MintEmerald,
                    backgroundColor = EmeraldSoft
                )
            }
        }

        Text(
            text = stringResource(R.string.settings_memory_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = profile.fullName,
            onValueChange = onFullNameChange,
            label = { Text(text = stringResource(R.string.settings_profile_name)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_name_input")
        )

        OutlinedTextField(
            value = profile.email,
            onValueChange = onEmailChange,
            label = { Text(text = stringResource(R.string.settings_profile_email)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_email_input")
        )

        OutlinedTextField(
            value = profile.phone,
            onValueChange = onPhoneChange,
            label = { Text(text = stringResource(R.string.settings_profile_phone)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Phone,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_phone_input")
        )

        OutlinedTextField(
            value = profile.address,
            onValueChange = onAddressChange,
            label = { Text(text = stringResource(R.string.settings_profile_address)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
            },
            minLines = 1,
            maxLines = 2,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_address_input")
        )

        OutlinedTextField(
            value = profile.customInstructions,
            onValueChange = onCustomInstructionsChange,
            label = { Text(text = stringResource(R.string.settings_custom_instructions_label)) },
            placeholder = { Text(text = stringResource(R.string.settings_custom_instructions_hint)) },
            minLines = 3,
            maxLines = 6,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_instructions_input")
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.settings_saved_memory_title),
                style = MaterialTheme.typography.titleSmall,
                color = InkPrimary
            )
            if (profile.rememberedFacts.isNotEmpty()) {
                OutlinedButton(
                    onClick = onClearMemoryFacts,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, CoralCrimson.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("clear_memory_facts_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = CoralCrimson,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.console_clear_log),
                        color = CoralCrimson
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draftFact,
                onValueChange = { draftFact = it },
                placeholder = { Text(text = stringResource(R.string.settings_add_memory_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        val trimmed = draftFact.trim()
                        if (trimmed.isNotEmpty()) {
                            onAddMemoryFact(trimmed)
                            draftFact = ""
                        }
                    }
                ),
                shape = RoundedCornerShape(12.dp),
                colors = memoryFieldColors(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("add_memory_fact_input")
            )
            FilledTonalButton(
                onClick = {
                    val trimmed = draftFact.trim()
                    if (trimmed.isNotEmpty()) {
                        onAddMemoryFact(trimmed)
                        draftFact = ""
                    }
                },
                enabled = draftFact.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("add_memory_fact_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.settings_add_memory_button),
                    tint = BrandBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (profile.rememberedFacts.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = BrandBlueSoft.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = BrandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_saved_memory_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = InkPrimary
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                profile.rememberedFacts.forEachIndexed { idx, fact ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = fact,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onRemoveMemoryFactAt(idx) },
                                modifier = Modifier.testTag("delete_memory_$idx")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.settings_remove_memory_desc),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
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
private fun memoryFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BrandBlue,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedContainerColor = MaterialTheme.colorScheme.background,
    unfocusedContainerColor = MaterialTheme.colorScheme.background,
    cursorColor = BrandBlue,
    focusedLabelColor = BrandBlue
)
