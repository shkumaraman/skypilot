package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.device.InstalledAppEntry
import com.example.schedules.RepeatType
import com.example.schedules.ScheduleMode
import com.example.schedules.ScheduleTimeUtils
import com.example.schedules.ScheduleValidationError
import com.example.ui.ScheduleEditorState
import com.example.ui.components.CompactScreenHeader
import com.example.ui.components.SegmentedChoiceRow
import com.example.ui.components.StudioSectionCard

@Composable
fun CreateScheduleScreen(
    state: ScheduleEditorState,
    installedApps: List<InstalledAppEntry>,
    onBack: () -> Unit,
    onTitleChange: (String) -> Unit,
    onDateChange: (year: Int, monthZeroBased: Int, dayOfMonth: Int) -> Unit,
    onTimeChange: (hour: Int, minute: Int) -> Unit,
    onRepeatTypeChange: (RepeatType) -> Unit,
    onToggleRepeatDay: (Int) -> Unit,
    onModeChange: (ScheduleMode) -> Unit,
    onPromptChange: (String) -> Unit,
    onSelectTargetApp: (InstalledAppEntry?) -> Unit,
    onDestinationChange: (String) -> Unit,
    onAddImageUri: (android.net.Uri, String) -> Unit,
    onAddMessage: () -> Unit,
    onQueueMessageChange: (Long, String) -> Unit,
    onQueueRepeatDelta: (Long, Int) -> Unit,
    onToggleQueueItemSchedule: (Long, Boolean) -> Unit,
    onQueueItemDateChange: (Long, Int, Int, Int) -> Unit,
    onQueueItemTimeChange: (Long, Int, Int) -> Unit,
    onMoveQueueItem: (Long, Boolean) -> Unit,
    onRemoveQueueItem: (Long) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageCopyError = stringResource(R.string.schedules_image_copy_error)

    var showTimePicker by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAddImageUri(uri, imageCopyError)
        }
    }

    BackHandler(onBack = onBack)

    if (showTimePicker) {
        ScheduleTimePickerDialog(
            initialHour = state.hour,
            initialMinute = state.minute,
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m ->
                showTimePicker = false
                onTimeChange(h, m)
            }
        )
    }

    if (showAppPicker) {
        InstalledAppPickerDialog(
            apps = installedApps,
            selectedPackage = state.targetAppPackage,
            onDismiss = { showAppPicker = false },
            onSelect = { app ->
                showAppPicker = false
                onSelectTargetApp(app)
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        CompactScreenHeader(
            title = stringResource(
                if (state.editingId == 0L) R.string.schedules_new_title
                else R.string.schedules_edit_title
            ),
            onBackClick = onBack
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
                item(key = "title_card") {
                    StudioSectionCard {
                        OutlinedTextField(
                            value = state.title,
                            onValueChange = onTitleChange,
                            label = { Text(stringResource(R.string.schedules_field_title)) },
                            placeholder = { Text(stringResource(R.string.schedules_field_title_placeholder)) },
                            singleLine = true,
                            isError = state.validationError == ScheduleValidationError.BlankTitle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("schedule_title_input")
                        )
                    }
                }

                item(key = "trigger_card") {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.schedules_trigger_section),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    showScheduleDatePicker(
                                        context = context,
                                        year = state.year,
                                        monthZeroBased = state.monthZeroBased,
                                        dayOfMonth = state.dayOfMonth,
                                        onDateSelected = onDateChange
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("schedule_date_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarToday,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = ScheduleTimeUtils.formatDate(
                                        state.year,
                                        state.monthZeroBased,
                                        state.dayOfMonth
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { showTimePicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("schedule_time_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = ScheduleTimeUtils.formatTime(state.hour, state.minute),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.schedules_repeat_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SegmentedChoiceRow(
                            options = listOf(
                                RepeatType.ONCE to stringResource(R.string.schedules_repeat_once),
                                RepeatType.DAILY to stringResource(R.string.schedules_repeat_daily),
                                RepeatType.CUSTOM_DAYS to stringResource(R.string.schedules_repeat_custom)
                            ),
                            selected = state.repeatType,
                            onSelect = onRepeatTypeChange,
                            testTagPrefix = "schedule_repeat"
                        )

                        AnimatedVisibility(visible = state.repeatType == RepeatType.CUSTOM_DAYS) {
                            CustomDaysSelectorRow(
                                mask = state.repeatDaysMask,
                                onToggleDay = onToggleRepeatDay,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }

                item(key = "mode_card") {
                    StudioSectionCard {
                        Text(
                            text = stringResource(R.string.schedules_mode_section),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SegmentedChoiceRow(
                            options = listOf(
                                ScheduleMode.PROMPT to stringResource(R.string.schedules_mode_prompt),
                                ScheduleMode.MEDIA_QUEUE to stringResource(R.string.schedules_mode_queue)
                            ),
                            selected = state.mode,
                            onSelect = onModeChange,
                            testTagPrefix = "schedule_mode"
                        )
                    }
                }

                item(key = "target_app_section") {
                    StudioSectionCard {
                        Text(
                            text = "${stringResource(R.string.schedules_target_app_label)} (Optional)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showAppPicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("schedule_pick_target_app")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Apps,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = state.targetAppLabel.ifBlank {
                                        stringResource(R.string.schedules_target_app_none)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (state.targetAppPackage.isNotBlank()) {
                                TextButton(
                                    onClick = { onSelectTargetApp(null) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("schedule_clear_target_app")
                                ) {
                                    Text(stringResource(R.string.schedules_target_app_clear))
                                }
                            }
                        }
                        if (state.mode == ScheduleMode.MEDIA_QUEUE) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.schedules_prompt_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = state.destinationInstruction,
                                onValueChange = onDestinationChange,
                                placeholder = { Text(stringResource(R.string.schedules_prompt_placeholder)) },
                                minLines = 4,
                                maxLines = 8,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("schedule_destination_input")
                            )
                        }
                    }
                }

                if (state.mode == ScheduleMode.PROMPT) {
                    item(key = "prompt_section") {
                        StudioSectionCard {
                            Text(
                                text = stringResource(R.string.schedules_prompt_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = state.promptText,
                                onValueChange = onPromptChange,
                                placeholder = { Text(stringResource(R.string.schedules_prompt_placeholder)) },
                                minLines = 4,
                                maxLines = 8,
                                isError = state.validationError == ScheduleValidationError.BlankPrompt,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("schedule_prompt_input")
                            )
                        }
                    }
                } else {

                    item(key = "queue_header") {
                        StudioSectionCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.schedules_queue_section),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${state.queueItems.size} item(s)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("queue_add_image_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AddPhotoAlternate,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(text = "+ ${stringResource(R.string.schedules_add_image)}")
                                }
                                FilledTonalButton(
                                    onClick = onAddMessage,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("queue_add_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChatBubbleOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(text = "+ ${stringResource(R.string.schedules_add_message)}")
                                }
                            }
                            if (state.queueItems.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.schedules_queue_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = state.queueItems,
                        key = { _, item -> item.localKey }
                    ) { index, item ->
                        QueueItemCard(
                            index = index,
                            totalCount = state.queueItems.size,
                            item = item,
                            repeatType = state.repeatType,
                            onMessageChange = { onQueueMessageChange(item.localKey, it) },
                            onRepeatDelta = { onQueueRepeatDelta(item.localKey, it) },
                            onToggleSchedule = { enabled -> onToggleQueueItemSchedule(item.localKey, enabled) },
                            onItemDateChange = { y, m, d -> onQueueItemDateChange(item.localKey, y, m, d) },
                            onItemTimeChange = { h, min -> onQueueItemTimeChange(item.localKey, h, min) },
                            onMoveUp = { onMoveQueueItem(item.localKey, true) },
                            onMoveDown = { onMoveQueueItem(item.localKey, false) },
                            onRemove = { onRemoveQueueItem(item.localKey) }
                        )
                    }
                }

                val errorRes = when (state.validationError) {
                    ScheduleValidationError.BlankTitle -> R.string.schedules_validation_title
                    ScheduleValidationError.PastTriggerTime -> R.string.schedules_validation_past
                    ScheduleValidationError.PastItemTime -> R.string.schedules_validation_item_past
                    ScheduleValidationError.EmptyCustomDays -> R.string.schedules_validation_days
                    ScheduleValidationError.BlankPrompt -> R.string.schedules_validation_prompt
                    ScheduleValidationError.EmptyQueue -> R.string.schedules_validation_queue_empty
                    ScheduleValidationError.BlankMessageItem -> R.string.schedules_validation_message_blank
                    null -> null
                }
                if (errorRes != null || state.transientMessage != null) {
                    item(key = "validation_error") {
                        val errorMessage = errorRes?.let { stringResource(it) } ?: state.transientMessage.orEmpty()
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                item(key = "lock_screen_note_and_save") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lock_screen_info_note")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.schedules_lock_screen_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = onSave,
                            enabled = !state.isSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("save_schedule_button")
                        ) {
                            Text(text = stringResource(R.string.schedules_save))
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}
