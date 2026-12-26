package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SkyPilotApp
import com.example.accessibility.SkyPilotAccessibilityService
import com.example.capture.ScreenCaptureService
import com.example.device.ContactsAndCallHelper
import com.example.device.DeviceControlHelper
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.AppTab
import com.example.model.AppThemeMode
import com.example.model.DrawerDestination
import com.example.model.EndpointPreset
import com.example.model.PerceptionMode
import com.example.model.PermissionSnapshot
import com.example.model.ProviderFormat
import com.example.model.StepLogEntry
import com.example.model.UserMemoryProfile
import com.example.model.VoiceLanguageMode
import com.example.network.TestConnectionResult
import com.example.network.WebSearchResult
import com.example.notifications.SkyPilotNotificationListenerService
import com.example.voice.IndicModelState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectionTestUiState(
    val isTesting: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

data class WebSearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: List<WebSearchResult> = emptyList(),
    val error: String? = null,
    val hasSearched: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SkyPilotApp

    private val _selectedTab = MutableStateFlow(AppTab.CONSOLE)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _activeDrawerPage = MutableStateFlow<DrawerDestination?>(null)
    val activeDrawerPage: StateFlow<DrawerDestination?> = _activeDrawerPage.asStateFlow()

    private val _commandInput = MutableStateFlow("")
    val commandInput: StateFlow<String> = _commandInput.asStateFlow()

    private val _draftConfig = MutableStateFlow(app.configState.value)
    val draftConfig: StateFlow<AgentConfig> = _draftConfig.asStateFlow()

    val savedConfig: StateFlow<AgentConfig> = app.configState

    private val _testState = MutableStateFlow(ConnectionTestUiState())
    val testState: StateFlow<ConnectionTestUiState> = _testState.asStateFlow()

    private val _webSearchState = MutableStateFlow(WebSearchUiState())
    val webSearchState: StateFlow<WebSearchUiState> = _webSearchState.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    val phase: StateFlow<AgentPhase> = app.agentController.phase
    val activeGoal: StateFlow<String> = app.agentController.activeGoal
    val currentStep: StateFlow<Int> = app.agentController.currentStep
    val logs: StateFlow<List<StepLogEntry>> = app.agentController.logs
    val isOrbVisible: StateFlow<Boolean> = app.overlayManager.isOrbVisible

    val isListening: StateFlow<Boolean> = app.speechController.isListening
    val isMicReady: StateFlow<Boolean> = app.speechController.isReady
    val isSpeakingTts: StateFlow<Boolean> = app.voiceSpeaker.isSpeaking
    val micLevel: StateFlow<Float> = app.speechController.micLevel
    val partialSpeech: StateFlow<String> = app.speechController.partialText
    val speechError: StateFlow<String?> = app.speechController.error
    val voiceModelState: StateFlow<IndicModelState> = app.indicModelManager.state

    private var memorySaveJob: Job? = null

    init {
        refreshPermissions()
        viewModelScope.launch {
            app.configState.collect { stored ->
                _draftConfig.update { current ->
                    if (current.memoryProfile == stored.memoryProfile) current
                    else current.copy(memoryProfile = stored.memoryProfile)
                }
            }
        }
        viewModelScope.launch {
            app.spokenCommandEvents.collect { (spoken, started) ->
                if (started) {
                    _commandInput.value = ""
                } else if (spoken.isNotBlank()) {
                    // Keep recognized text so the user never loses what they said.
                    _commandInput.value = spoken
                }
            }
        }
        viewModelScope.launch {
            ScreenCaptureService.isCapturing.collect { capturing ->
                _permissions.update { it.copy(mediaProjectionReady = capturing) }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        flushPendingMemorySave()
        _activeDrawerPage.value = null
        _selectedTab.value = tab
        if (tab == AppTab.SETUP || tab == AppTab.CONSOLE) {
            refreshPermissions()
        }
    }

    fun openDrawerPage(page: DrawerDestination) {
        flushPendingMemorySave()
        _activeDrawerPage.value = page
        if (page == DrawerDestination.HELP_FEEDBACK) {
            refreshPermissions()
        }
    }

    fun closeDrawerPage() {
        flushPendingMemorySave()
        _activeDrawerPage.value = null
    }

    fun updateCommandInput(text: String) {
        _commandInput.value = text
    }

    fun applyPreset(preset: EndpointPreset) {
        _draftConfig.update { current ->
            val updated = current.copy(
                providerFormat = preset.format,
                baseUrl = preset.baseUrl,
                modelName = preset.modelName
            )
            updated.copy(
                isVerified = updated.lastVerifiedSignature == updated.credentialSignature()
            )
        }
        _testState.value = ConnectionTestUiState()
    }

    fun updateProviderFormat(format: ProviderFormat) {
        _draftConfig.update { current ->
            val updated = current.copy(providerFormat = format)
            updated.copy(
                isVerified = updated.lastVerifiedSignature == updated.credentialSignature()
            )
        }
        _testState.value = ConnectionTestUiState()
    }

    fun updateBaseUrl(url: String) {
        _draftConfig.update { current ->
            val updated = current.copy(baseUrl = url)
            updated.copy(
                isVerified = updated.lastVerifiedSignature == updated.credentialSignature()
            )
        }
    }

    fun updateApiKey(key: String) {
        _draftConfig.update { current ->
            val updated = current.copy(apiKey = key)
            updated.copy(
                isVerified = updated.lastVerifiedSignature == updated.credentialSignature()
            )
        }
    }

    fun updateModelName(model: String) {
        _draftConfig.update { current ->
            val updated = current.copy(modelName = model)
            updated.copy(
                isVerified = updated.lastVerifiedSignature == updated.credentialSignature()
            )
        }
    }

    fun updatePerceptionMode(mode: PerceptionMode) {
        _draftConfig.update { it.copy(perceptionMode = mode) }
        val updated = app.configState.value.copy(perceptionMode = mode)
        app.updateStoredConfig(updated)
    }

    fun updateMaxSteps(steps: Int) {
        val clamped = steps.coerceIn(AgentConfig.MIN_MAX_STEPS, AgentConfig.MAX_MAX_STEPS)
        _draftConfig.update { it.copy(maxSteps = clamped) }
        val updated = app.configState.value.copy(maxSteps = clamped)
        app.updateStoredConfig(updated)
    }

    fun updateHandsFreeMic(enabled: Boolean) {
        _draftConfig.update { it.copy(handsFreeMic = enabled) }
        val updated = app.configState.value.copy(handsFreeMic = enabled)
        app.updateStoredConfig(updated)
        app.onHandsFreeSettingChanged(enabled, permissions.value.micGranted)
    }

    fun updateSpokenRepliesEnabled(enabled: Boolean) {
        _draftConfig.update { it.copy(spokenRepliesEnabled = enabled) }
        val updated = app.configState.value.copy(spokenRepliesEnabled = enabled)
        app.updateStoredConfig(updated)
    }

    fun updateFastThinkingEnabled(enabled: Boolean) {
        _draftConfig.update { it.copy(fastThinkingEnabled = enabled) }
        val updated = app.configState.value.copy(fastThinkingEnabled = enabled)
        app.updateStoredConfig(updated)
    }

    fun updateVoiceLanguage(language: VoiceLanguageMode) {
        _draftConfig.update { it.copy(voiceLanguage = language) }
        val updated = app.configState.value.copy(voiceLanguage = language)
        app.updateStoredConfig(updated)
    }

    fun updateThemeMode(mode: AppThemeMode) {
        _draftConfig.update { it.copy(themeMode = mode) }
        val updated = app.configState.value.copy(themeMode = mode)
        app.updateStoredConfig(updated)
    }

    fun updateDynamicColorEnabled(enabled: Boolean) {
        _draftConfig.update { it.copy(dynamicColorEnabled = enabled) }
        val updated = app.configState.value.copy(dynamicColorEnabled = enabled)
        app.updateStoredConfig(updated)
    }

    fun updateWebSearchEnabled(enabled: Boolean) {
        _draftConfig.update { it.copy(webSearchEnabled = enabled) }
        val updated = app.configState.value.copy(webSearchEnabled = enabled)
        app.updateStoredConfig(updated)
    }

    fun updateWebSearchQuery(query: String) {
        _webSearchState.update { it.copy(query = query, error = null) }
    }

    fun runInAppWebSearch(queryOverride: String? = null) {
        val target = (queryOverride ?: _webSearchState.value.query).trim()
        if (target.isEmpty()) return
        if (!savedConfig.value.webSearchEnabled) {
            _webSearchState.update {
                it.copy(
                    query = target,
                    isSearching = false,
                    error = "Enable Web Search in Preferences first.",
                    hasSearched = true
                )
            }
            return
        }
        _webSearchState.update {
            it.copy(query = target, isSearching = true, error = null, hasSearched = true)
        }
        viewModelScope.launch {
            app.webSearchClient.search(target, maxResults = 6).fold(
                onSuccess = { results ->
                    _webSearchState.update {
                        it.copy(
                            isSearching = false,
                            results = results,
                            error = if (results.isEmpty()) "No results found." else null
                        )
                    }
                },
                onFailure = { err ->
                    _webSearchState.update {
                        it.copy(
                            isSearching = false,
                            results = emptyList(),
                            error = err.message ?: "Search failed. Check your internet connection."
                        )
                    }
                }
            )
        }
    }

    fun clearWebSearch() {
        _webSearchState.value = WebSearchUiState()
    }

    fun downloadVoiceModel() = app.downloadVoiceModel()

    fun cancelVoiceModelDownload() = app.cancelVoiceModelDownload()

    fun deleteVoiceModel() = app.deleteVoiceModel()

    fun updateCustomInstructions(instructions: String) =
        updateMemoryField { it.copy(customInstructions = instructions) }

    fun removeMemoryFactAt(index: Int) {
        memorySaveJob?.cancel()
        app.removeRememberedFactAt(index)
    }

    fun clearMemoryFacts() {
        memorySaveJob?.cancel()
        app.clearRememberedFacts()
    }

    private fun updateMemoryField(transform: (UserMemoryProfile) -> UserMemoryProfile) {
        val updatedProfile = transform(_draftConfig.value.memoryProfile)
        _draftConfig.update { it.copy(memoryProfile = updatedProfile) }
        app.updateMemoryInStateOnly(updatedProfile)
        memorySaveJob?.cancel()
        memorySaveJob = viewModelScope.launch {
            delay(350L)
            app.persistCurrentConfig()
        }
    }

    private fun flushPendingMemorySave() {
        if (memorySaveJob?.isActive == true) {
            memorySaveJob?.cancel()
            app.persistCurrentConfig()
        }
    }

    fun testAndSaveConfig() {
        flushPendingMemorySave()
        val candidate = _draftConfig.value
        _testState.value = ConnectionTestUiState(isTesting = true)
        viewModelScope.launch {
            when (val result = app.aiClient.testConnection(candidate)) {
                is TestConnectionResult.Success -> {
                    val verified = candidate.copy(
                        isVerified = true,
                        lastVerifiedSignature = candidate.credentialSignature()
                    )
                    app.updateStoredConfig(verified)
                    _draftConfig.value = verified
                    _testState.value = ConnectionTestUiState(
                        isTesting = false,
                        statusMessage = result.detail,
                        isError = false
                    )
                }
                is TestConnectionResult.Failure -> {
                    val unverified = candidate.copy(isVerified = false)
                    _draftConfig.value = unverified
                    _testState.value = ConnectionTestUiState(
                        isTesting = false,
                        statusMessage = result.message,
                        isError = true
                    )
                }
            }
        }
    }

    fun submitCommandOrLaunchOrb(onLaunchedToBackground: () -> Unit) {
        val text = _commandInput.value.trim()
        if (text.isNotEmpty()) {
            app.submitCommand(text, emitSpokenEvent = false)
            _commandInput.value = ""
            return
        }
        val autoListen = permissions.value.micGranted && savedConfig.value.handsFreeMic
        if (app.launchFloatingPilot(autoListen = autoListen)) {
            onLaunchedToBackground()
        }
    }

    fun launchFloatingOrbOnly(onLaunchedToBackground: () -> Unit) {
        val autoListen = permissions.value.micGranted && savedConfig.value.handsFreeMic
        if (app.launchFloatingPilot(autoListen = autoListen)) {
            onLaunchedToBackground()
        }
    }

    fun hideFloatingOrb() = app.hideFloatingPilot()

    fun togglePause() = app.togglePause()

    fun stopAgent() {
        app.stopAll()
        refreshPermissions()
    }

    fun resolveConfirm(approved: Boolean) = app.agentController.resolveConfirm(approved)

    fun resolveAnswer(answer: String) {
        val cleaned = answer.trim()
        if (cleaned.isEmpty()) return
        app.voiceSpeaker.stop()
        app.agentController.resolveAnswer(cleaned)
        _commandInput.value = ""
    }

    fun cancelQuestion() {
        app.voiceSpeaker.stop()
        app.agentController.resolveAnswer("")
    }

    fun clearLogs() = app.agentController.clearLogs()

    fun toggleMic() = app.toggleMicByUser()

    fun onMicPermissionGranted() = app.onMicPermissionGranted()

    fun onUiStopped(isChangingConfigurations: Boolean) {
        flushPendingMemorySave()
        if (!isChangingConfigurations) {
            app.onBackgroundStopped()
        }
    }

    override fun onCleared() {
        flushPendingMemorySave()
        super.onCleared()
    }

    fun clearSpeechError() = app.speechController.clearError()

    fun previewOverlay() {
        app.overlayManager.show()
        app.overlayManager.previewOverlay(app.getString(com.example.R.string.overlay_test_label))
    }

    fun applyQuickPrompt(prompt: String) {
        _commandInput.value = prompt
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent) {
        ScreenCaptureService.start(app, resultCode, data)
        refreshPermissions()
    }

    fun stopMediaProjection() {
        ScreenCaptureService.stop(app)
        refreshPermissions()
    }

    fun refreshPermissions() {
        val micGranted = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        _permissions.value = PermissionSnapshot(
            accessibilityEnabled = SkyPilotAccessibilityService.isConnected.value,
            overlayEnabled = Settings.canDrawOverlays(app),
            micGranted = micGranted,
            notificationsGranted = notificationsGranted,
            mediaProjectionReady = ScreenCaptureService.isCapturing.value,
            contactsGranted = ContactsAndCallHelper.hasContactsPermission(app),
            callPhoneGranted = ContactsAndCallHelper.hasCallPermission(app),
            notificationListenerEnabled = SkyPilotNotificationListenerService.isEnabled(app),
            writeSettingsGranted = DeviceControlHelper.canWriteSystemSettings(app),
            dndAccessGranted = DeviceControlHelper.hasDndAccess(app)
        )
        if (micGranted) {
            app.ensureContinuousMicActive(startImmediately = false, reportErrors = false)
        }
    }
}
