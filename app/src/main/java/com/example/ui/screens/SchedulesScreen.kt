package com.example.ui.screens

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.schedules.RepeatType
import com.example.schedules.ScheduleMode
import com.example.schedules.ScheduleTimeUtils
import com.example.schedules.ScheduleWithItems
import com.example.ui.SchedulesViewModel
import com.example.ui.components.CompactScreenHeader
import com.example.ui.components.StudioSectionCard
import com.example.ui.components.TelemetryPill
import com.example.ui.theme.semanticColors

@Composable
fun SchedulesScreen(
    viewModel: SchedulesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val canScheduleExact by viewModel.canScheduleExact.collectAsStateWithLifecycle()
    val isEditorOpen by viewModel.isEditorOpen.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    var isDeviceSecure by remember {
        mutableStateOf(isKeyguardSecure(context))
    }

    LaunchedEffect(Unit) {
        viewModel.refreshExactAlarmState()
        isDeviceSecure = isKeyguardSecure(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isDeviceSecure = isKeyguardSecure(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (isEditorOpen) {
        CreateScheduleScreen(
            state = editorState,
            installedApps = installedApps,
            onBack = viewModel::dismissEditor,
            onTitleChange = viewModel::updateTitle,
            onDateChange = viewModel::updateDate,
            onTimeChange = viewModel::updateTime,
            onRepeatTypeChange = viewModel::updateRepeatType,
            onToggleRepeatDay = viewModel::toggleRepeatDay,
            onModeChange = viewModel::updateMode,
            onPromptChange = viewModel::updatePromptText,
            onSelectTargetApp = viewModel::selectTargetApp,
            onDestinationChange = viewModel::updateDestinationInstruction,
            onAddImageUri = viewModel::addImageFromUri,
            onAddMessage = viewModel::addMessageItem,
            onQueueMessageChange = viewModel::updateQueueMessageContent,
            onQueueRepeatDelta = viewModel::updateQueueRepeatCount,
            onToggleQueueItemSchedule = viewModel::toggleQueueItemSchedule,
            onQueueItemDateChange = viewModel::updateQueueItemDate,
            onQueueItemTimeChange = viewModel::updateQueueItemTime,
            onMoveQueueItem = viewModel::moveQueueItem,
            onRemoveQueueItem = viewModel::removeQueueItem,
            onSave = viewModel::saveEditor,
            modifier = modifier
        )
        return
    }

    if (pendingDeleteId != null) {
        val idToDelete = pendingDeleteId!!
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.schedules_delete_title)) },
            text = { Text(stringResource(R.string.schedules_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteId = null
                        viewModel.deleteSchedule(idToDelete)
                    },
                    modifier = Modifier.testTag("confirm_delete_schedule")
                ) {
                    Text(
                        text = stringResource(R.string.schedules_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.schedules_cancel))
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            CompactScreenHeader(
                title = stringResource(R.string.schedules_title),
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
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!canScheduleExact) {
                        item(key = "exact_alarm_banner") {
                            StudioSectionCard(
                                containerColor = MaterialTheme.semanticColors.warningContainer
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AlarmOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.semanticColors.onWarningContainer,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.schedules_exact_alarm_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.semanticColors.onWarningContainer
                                        )
                                        Text(
                                            text = stringResource(R.string.schedules_exact_alarm_body),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.semanticColors.onWarningContainer
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = viewModel::openExactAlarmSettings,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("allow_exact_alarm_button")
                                    ) {
                                        Text(stringResource(R.string.schedules_exact_alarm_action))
                                    }
                                }
                            }
                        }
                    }

                    if (statusBanner != null) {
                        item(key = "status_banner") {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.clearStatusBanner() }
                            ) {
                                Text(
                                    text = statusBanner!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    if (schedules.isEmpty()) {
                        item(key = "empty_hint") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                    modifier = Modifier.size(56.dp)
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = stringResource(R.string.schedules_empty_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.schedules_empty_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    items(
                        items = schedules,
                        key = { it.schedule.id }
                    ) { entry ->
                        ScheduleCard(
                            entry = entry,
                            onClick = { viewModel.openEditEditor(entry) },
                            onToggle = { enabled -> viewModel.toggleSchedule(entry.schedule, enabled) },
                            onDelete = { pendingDeleteId = entry.schedule.id }
                        )
                    }

                    item(key = "lock_screen_guide_card") {
                        LockScreenGuideCard(
                            initiallyExpanded = isDeviceSecure,
                            onOpenSecuritySettings = { openSecuritySettings(context) }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = viewModel::openNewEditor,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp)
                .testTag("add_schedule_fab")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.schedules_add_fab)
            )
        }
    }
}

@Composable
private fun ScheduleCard(
    entry: ScheduleWithItems,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val schedule = entry.schedule
    val isPrompt = schedule.mode == ScheduleMode.PROMPT
    val modeLabel = if (isPrompt) {
        stringResource(R.string.schedules_mode_badge_prompt)
    } else {
        stringResource(R.string.schedules_mode_badge_queue, entry.items.size)
    }
    val pendingItems = if (schedule.repeatType == RepeatType.ONCE) {
        entry.items.filterNot { it.isCompleted }.ifEmpty { entry.items }
    } else {
        entry.items
    }
    val timedItemTimes = entry.items.mapNotNull { it.scheduledTimeMillis }
    val pendingTimedItemTimes = pendingItems.mapNotNull { it.scheduledTimeMillis }
    val timedCount = timedItemTimes.size
    val displayTimeMillis = if (!isPrompt && pendingTimedItemTimes.isNotEmpty()) {
        val hasUnscheduled = pendingItems.any { it.scheduledTimeMillis == null }
        val candidates = buildList {
            if (hasUnscheduled) add(schedule.triggerTimeMillis)
            addAll(pendingTimedItemTimes)
        }
        val now = System.currentTimeMillis()
        candidates.filter { it >= now - 60_000L }.minOrNull() ?: candidates.minOrNull() ?: schedule.triggerTimeMillis
    } else {
        schedule.triggerTimeMillis
    }
    val repeatSummary = ScheduleTimeUtils.formatRepeatSummary(schedule.repeatType, schedule.repeatDaysMask)
    val toggleDesc = stringResource(R.string.schedules_toggle_desc)

    StudioSectionCard(
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag("schedule_card_${schedule.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = schedule.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = ScheduleTimeUtils.formatDateTime(displayTimeMillis),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = schedule.isEnabled,
                onCheckedChange = onToggle,
                modifier = Modifier
                    .semantics { contentDescription = toggleDesc }
                    .testTag("schedule_toggle_${schedule.id}")
            )
        }

        val subtitle = when (schedule.mode) {
            ScheduleMode.PROMPT -> buildString {
                if (schedule.targetAppLabel.isNotBlank()) {
                    append(schedule.targetAppLabel)
                    if (schedule.promptText.isNotBlank()) append(" · ")
                }
                append(schedule.promptText)
            }
            ScheduleMode.MEDIA_QUEUE -> buildString {
                if (schedule.targetAppLabel.isNotBlank()) append(schedule.targetAppLabel)
                if (schedule.destinationInstruction.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(schedule.destinationInstruction)
                }
            }
        }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TelemetryPill(
                text = modeLabel,
                accent = if (isPrompt) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSecondaryContainer,
                backgroundColor = if (isPrompt) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.secondaryContainer
            )
            TelemetryPill(
                text = repeatSummary,
                accent = MaterialTheme.colorScheme.onSurfaceVariant,
                backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )
            if (!isPrompt && timedCount > 0) {
                TelemetryPill(
                    text = stringResource(R.string.schedules_timed_badge, timedCount),
                    accent = MaterialTheme.colorScheme.onTertiaryContainer,
                    backgroundColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("schedule_delete_${schedule.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = stringResource(R.string.schedules_delete),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun LockScreenGuideCard(
    initiallyExpanded: Boolean,
    onOpenSecuritySettings: () -> Unit
) {
    val semantic = MaterialTheme.semanticColors
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val steps = listOf(
        stringResource(R.string.schedules_lock_guide_step_1),
        stringResource(R.string.schedules_lock_guide_step_2),
        stringResource(R.string.schedules_lock_guide_step_3),
        stringResource(R.string.schedules_lock_guide_step_4)
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lock_screen_guide_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = semantic.warningContainer)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LockOpen,
                    contentDescription = null,
                    tint = semantic.warning,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.schedules_lock_guide_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = semantic.onWarningContainer,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = semantic.onWarningContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    steps.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEachIndexed { colIdx, stepText ->
                                val num = rowIdx * 2 + colIdx + 1
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                                    ) {
                                        Text(
                                            text = "$num",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = semantic.warning,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = stepText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = semantic.onWarningContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    FilledTonalButton(
                        onClick = onOpenSecuritySettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("schedules_security_settings_button")
                    ) {
                        Text(text = stringResource(R.string.schedules_lock_guide_action))
                    }
                }
            }
        }
    }
}

private fun isKeyguardSecure(context: Context): Boolean {
    return runCatching {
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardSecure == true
    }.getOrDefault(false)
}

private fun openSecuritySettings(context: Context) {
    val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching {
        context.startActivity(securityIntent)
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
