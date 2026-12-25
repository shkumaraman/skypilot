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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Psychology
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.UserMemoryProfile
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.CoralCrimson
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.MintEmerald

@Composable
fun MemoryProfileSection(
    profile: UserMemoryProfile,
    onCustomInstructionsChange: (String) -> Unit,
    onRemoveMemoryFactAt: (Int) -> Unit,
    onClearMemoryFacts: () -> Unit,
    modifier: Modifier = Modifier
) {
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
            value = profile.customInstructions,
            onValueChange = onCustomInstructionsChange,
            label = { Text(text = stringResource(R.string.settings_custom_instructions_label)) },
            placeholder = { Text(text = stringResource(R.string.settings_custom_instructions_hint)) },
            minLines = 5,
            maxLines = 10,
            shape = RoundedCornerShape(12.dp),
            colors = memoryFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_instructions_input")
        )

        if (profile.rememberedFacts.isNotEmpty()) {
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
