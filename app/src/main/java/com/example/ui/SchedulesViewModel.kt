package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SkyPilotApp
import com.example.device.DeviceControlHelper
import com.example.device.InstalledAppEntry
import com.example.schedules.QueueDraftItem
import com.example.schedules.QueueItemEntity
import com.example.schedules.QueueItemType
import com.example.schedules.RepeatType
import com.example.schedules.ScheduleEntity
import com.example.schedules.ScheduleMediaStore
import com.example.schedules.ScheduleMode
import com.example.schedules.ScheduleTimeUtils
import com.example.schedules.ScheduleValidationError
import com.example.schedules.ScheduleValidator
import com.example.schedules.ScheduleWithItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.atomic.AtomicLong

data class ScheduleEditorState(
    val editingId: Long = 0L,
    val title: String = "",
    val year: Int = 2026,
    val monthZeroBased: Int = 0,
    val dayOfMonth: Int = 1,
    val hour: Int = 9,
    val minute: Int = 0,
    val repeatType: RepeatType = RepeatType.ONCE,
    val repeatDaysMask: Int = 0b0011111, // Mon-Fri default when switching to Custom
    val mode: ScheduleMode = ScheduleMode.PROMPT,
    val promptText: String = "",
    val targetAppPackage: String = "",
    val targetAppLabel: String = "",
    val destinationInstruction: String = "",
    val queueItems: List<QueueDraftItem> = emptyList(),
    val isEnabled: Boolean = true,
    val isSaving: Boolean = false,
    val validationError: ScheduleValidationError? = null,
    val transientMessage: String? = null
) {
    fun triggerMillis(): Long =
        ScheduleTimeUtils.buildTriggerMillis(year, monthZeroBased, dayOfMonth, hour, minute)
}

class SchedulesViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SkyPilotApp
    private val repository = app.scheduleRepository
    private val keySeq = AtomicLong(1L)

    val schedules: StateFlow<List<ScheduleWithItems>> = repository.schedules
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _canScheduleExact = MutableStateFlow(repository.alarmScheduler.canScheduleExactAlarms())
    val canScheduleExact: StateFlow<Boolean> = _canScheduleExact.asStateFlow()

    private val _isEditorOpen = MutableStateFlow(false)
    val isEditorOpen: StateFlow<Boolean> = _isEditorOpen.asStateFlow()

    private val _editorState = MutableStateFlow(defaultEditorState())
    val editorState: StateFlow<ScheduleEditorState> = _editorState.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppEntry>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppEntry>> = _installedApps.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    // Tracks newly copied internal image files during an active edit session so cancel cleans them up
    private val sessionCopiedFiles = mutableSetOf<String>()

    fun refreshExactAlarmState() {
        _canScheduleExact.value = repository.alarmScheduler.canScheduleExactAlarms()
    }

    fun openExactAlarmSettings() {
        repository.alarmScheduler.openExactAlarmSettings()
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun openNewEditor() {
        sessionCopiedFiles.clear()
        _editorState.value = defaultEditorState()
        _isEditorOpen.value = true
        loadInstalledAppsIfNeeded()
    }

    fun openEditEditor(scheduleWithItems: ScheduleWithItems) {
        sessionCopiedFiles.clear()
        val s = scheduleWithItems.schedule
        val cal = Calendar.getInstance().apply { timeInMillis = s.triggerTimeMillis }
        val draftItems = scheduleWithItems.items.map { item ->
            QueueDraftItem(
                localKey = keySeq.getAndIncrement(),
                type = item.type,
                content = item.content,
                repeatCount = item.repeatCount.coerceIn(1, 99),
                isNewlyCopiedFile = false,
                scheduledTimeMillis = item.scheduledTimeMillis,
                isCompleted = item.isCompleted
            )
        }
        _editorState.value = ScheduleEditorState(
            editingId = s.id,
            title = s.title,
            year = cal.get(Calendar.YEAR),
            monthZeroBased = cal.get(Calendar.MONTH),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            repeatType = s.repeatType,
            repeatDaysMask = if (s.repeatDaysMask != 0) s.repeatDaysMask else 0b0011111,
            mode = s.mode,
            promptText = s.promptText,
            targetAppPackage = s.targetAppPackage,
            targetAppLabel = s.targetAppLabel,
            destinationInstruction = s.destinationInstruction,
            queueItems = draftItems,
            isEnabled = s.isEnabled
        )
        _isEditorOpen.value = true
        loadInstalledAppsIfNeeded()
    }

    fun dismissEditor() {
        val toCleanup = sessionCopiedFiles.toList()
        sessionCopiedFiles.clear()
        if (toCleanup.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                ScheduleMediaStore.deleteFilesQuietly(app, toCleanup)
            }
        }
        _isEditorOpen.value = false
    }

    fun updateTitle(title: String) {
        _editorState.update { it.copy(title = title, validationError = null) }
    }

    fun updateDate(year: Int, monthZeroBased: Int, dayOfMonth: Int) {
        _editorState.update {
            it.copy(
                year = year,
                monthZeroBased = monthZeroBased,
                dayOfMonth = dayOfMonth,
                validationError = null
            )
        }
    }

    fun updateTime(hour: Int, minute: Int) {
        _editorState.update {
            it.copy(hour = hour, minute = minute, validationError = null)
        }
    }

    fun updateRepeatType(repeatType: RepeatType) {
        _editorState.update { it.copy(repeatType = repeatType, validationError = null) }
    }

    fun toggleRepeatDay(dayBitIndex: Int) {
        _editorState.update {
            it.copy(
                repeatDaysMask = ScheduleTimeUtils.toggleDay(it.repeatDaysMask, dayBitIndex),
                validationError = null
            )
        }
    }

    fun updateMode(mode: ScheduleMode) {
        _editorState.update { it.copy(mode = mode, validationError = null) }
    }

    fun updatePromptText(text: String) {
        _editorState.update { it.copy(promptText = text, validationError = null) }
    }

    fun selectTargetApp(entry: InstalledAppEntry?) {
        _editorState.update {
            it.copy(
                targetAppPackage = entry?.packageName.orEmpty(),
                targetAppLabel = entry?.label.orEmpty()
            )
        }
    }

    fun updateDestinationInstruction(text: String) {
        _editorState.update { it.copy(destinationInstruction = text) }
    }

    fun addMessageItem() {
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems + QueueDraftItem(
                    localKey = keySeq.getAndIncrement(),
                    type = QueueItemType.MESSAGE,
                    content = "",
                    repeatCount = 1
                ),
                validationError = null
            )
        }
    }

    fun addImageFromUri(uri: Uri, onErrorMessage: String) {
        viewModelScope.launch {
            val result = ScheduleMediaStore.copyImageToInternalStorage(app, uri)
            result.onSuccess { fileName ->
                sessionCopiedFiles.add(fileName)
                _editorState.update { current ->
                    current.copy(
                        queueItems = current.queueItems + QueueDraftItem(
                            localKey = keySeq.getAndIncrement(),
                            type = QueueItemType.IMAGE,
                            content = fileName,
                            repeatCount = 1,
                            isNewlyCopiedFile = true
                        ),
                        validationError = null,
                        transientMessage = null
                    )
                }
            }.onFailure {
                _editorState.update { it.copy(transientMessage = onErrorMessage) }
            }
        }
    }

    fun clearEditorMessage() {
        _editorState.update { it.copy(transientMessage = null) }
    }

    fun updateQueueMessageContent(localKey: Long, text: String) {
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems.map { item ->
                    if (item.localKey == localKey) item.copy(content = text) else item
                },
                validationError = null
            )
        }
    }

    fun updateQueueRepeatCount(localKey: Long, delta: Int) {
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems.map { item ->
                    if (item.localKey == localKey) {
                        item.copy(repeatCount = (item.repeatCount + delta).coerceIn(1, 99))
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun toggleQueueItemSchedule(localKey: Long, enabled: Boolean) {
        _editorState.update { current ->
            val defaultBaseMillis = current.queueItems
                .mapNotNull { it.scheduledTimeMillis }
                .maxOrNull()
                ?: current.triggerMillis()
            val suggestedMillis = ScheduleTimeUtils.suggestSameDateItemTimeMillis(defaultBaseMillis)
            current.copy(
                queueItems = current.queueItems.map { item ->
                    if (item.localKey == localKey) {
                        item.copy(
                            scheduledTimeMillis = if (enabled) suggestedMillis else null,
                            isCompleted = false
                        )
                    } else {
                        item
                    }
                },
                validationError = null
            )
        }
    }

    fun updateQueueItemDate(localKey: Long, year: Int, monthZeroBased: Int, dayOfMonth: Int) {
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems.map { item ->
                    if (item.localKey == localKey) {
                        val existing = item.scheduledTimeMillis ?: current.triggerMillis()
                        val cal = Calendar.getInstance().apply {
                            timeInMillis = existing
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, monthZeroBased)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        item.copy(scheduledTimeMillis = cal.timeInMillis, isCompleted = false)
                    } else {
                        item
                    }
                },
                validationError = null
            )
        }
    }

    fun updateQueueItemTime(localKey: Long, hour: Int, minute: Int) {
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems.map { item ->
                    if (item.localKey == localKey) {
                        val existing = item.scheduledTimeMillis ?: current.triggerMillis()
                        val cal = Calendar.getInstance().apply {
                            timeInMillis = existing
                            set(Calendar.HOUR_OF_DAY, hour)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        item.copy(scheduledTimeMillis = cal.timeInMillis, isCompleted = false)
                    } else {
                        item
                    }
                },
                validationError = null
            )
        }
    }

    fun moveQueueItem(localKey: Long, moveUp: Boolean) {
        _editorState.update { current ->
            val list = current.queueItems.toMutableList()
            val idx = list.indexOfFirst { it.localKey == localKey }
            if (idx == -1) return@update current
            val targetIdx = if (moveUp) idx - 1 else idx + 1
            if (targetIdx !in list.indices) return@update current
            val item = list.removeAt(idx)
            list.add(targetIdx, item)
            current.copy(queueItems = list)
        }
    }

    fun removeQueueItem(localKey: Long) {
        val removed = _editorState.value.queueItems.firstOrNull { it.localKey == localKey }
        _editorState.update { current ->
            current.copy(
                queueItems = current.queueItems.filterNot { it.localKey == localKey },
                validationError = null
            )
        }
        if (removed != null && removed.type == QueueItemType.IMAGE && removed.isNewlyCopiedFile) {
            sessionCopiedFiles.remove(removed.content)
            viewModelScope.launch(Dispatchers.IO) {
                ScheduleMediaStore.deleteFileQuietly(app, removed.content)
            }
        }
    }

    fun saveEditor() {
        val state = _editorState.value
        if (state.isSaving) return
        val error = ScheduleValidator.validate(
            title = state.title,
            triggerTimeMillis = state.triggerMillis(),
            repeatType = state.repeatType,
            repeatDaysMask = state.repeatDaysMask,
            mode = state.mode,
            promptText = state.promptText,
            queueItems = state.queueItems
        )
        if (error != null) {
            _editorState.update { it.copy(validationError = error) }
            return
        }

        _editorState.update { it.copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            val entity = ScheduleEntity(
                id = state.editingId,
                title = state.title.trim(),
                triggerTimeMillis = state.triggerMillis(),
                mode = state.mode,
                promptText = if (state.mode == ScheduleMode.PROMPT) state.promptText.trim() else "",
                isEnabled = true,
                isRepeating = state.repeatType != RepeatType.ONCE,
                repeatType = state.repeatType,
                repeatDaysMask = if (state.repeatType == RepeatType.CUSTOM_DAYS) state.repeatDaysMask else 0,
                targetAppPackage = state.targetAppPackage.trim(),
                targetAppLabel = state.targetAppLabel.trim(),
                destinationInstruction = if (state.mode == ScheduleMode.MEDIA_QUEUE) state.destinationInstruction.trim() else ""
            )
            val queueEntities = if (state.mode == ScheduleMode.MEDIA_QUEUE) {
                state.queueItems.mapIndexed { idx, draft ->
                    QueueItemEntity(
                        scheduleId = state.editingId,
                        type = draft.type,
                        content = if (draft.type == QueueItemType.MESSAGE) draft.content.trim() else draft.content,
                        repeatCount = draft.repeatCount.coerceIn(1, 99),
                        orderIndex = idx,
                        scheduledTimeMillis = draft.scheduledTimeMillis,
                        isCompleted = if (state.repeatType == RepeatType.ONCE) draft.isCompleted else false
                    )
                }
            } else {
                emptyList()
            }
            val savedImageNames = queueEntities
                .filter { it.type == QueueItemType.IMAGE }
                .map { it.content }
                .toSet()
            val orphanedSessionFiles = sessionCopiedFiles - savedImageNames
            sessionCopiedFiles.clear()

            repository.saveSchedule(entity, queueEntities)
            if (orphanedSessionFiles.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    ScheduleMediaStore.deleteFilesQuietly(app, orphanedSessionFiles)
                }
            }
            _editorState.update { it.copy(isSaving = false) }
            _isEditorOpen.value = false
        }
    }

    fun toggleSchedule(schedule: ScheduleEntity, enabled: Boolean) {
        viewModelScope.launch {
            val ok = repository.setEnabled(schedule, enabled)
            if (!ok && enabled) {
                _statusBanner.value = "Choose a future time before enabling this task."
            }
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch {
            repository.deleteSchedule(scheduleId)
        }
    }

    private fun loadInstalledAppsIfNeeded() {
        if (_installedApps.value.isNotEmpty()) return
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                DeviceControlHelper.getInstalledApps(app)
                    .filterNot { it.packageName == app.packageName }
                    .sortedBy { it.label.lowercase() }
            }
            _installedApps.value = apps
        }
    }

    private fun defaultEditorState(): ScheduleEditorState {
        val cal = ScheduleTimeUtils.defaultFutureDateTime()
        return ScheduleEditorState(
            title = "Untitled",
            year = cal.get(Calendar.YEAR),
            monthZeroBased = cal.get(Calendar.MONTH),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE)
        )
    }
}
