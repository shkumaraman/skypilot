package com.example

import android.app.Application
import com.example.accessibility.SkyPilotAccessibilityService
import com.example.agent.AgentLoopController
import com.example.config.EncryptedConfigStore
import com.example.model.AgentConfig
import com.example.network.ByokAiClient
import com.example.overlay.OverlayManager
import com.example.voice.SpeechInputController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class SkyPilotApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var configStore: EncryptedConfigStore
        private set

    lateinit var aiClient: ByokAiClient
        private set

    lateinit var overlayManager: OverlayManager
        private set

    lateinit var agentController: AgentLoopController
        private set

    lateinit var speechController: SpeechInputController
        private set

    private val _configState = MutableStateFlow(AgentConfig())
    val configState: StateFlow<AgentConfig> = _configState.asStateFlow()

    private val _spokenCommandEvents = MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 4)
    val spokenCommandEvents: SharedFlow<Pair<String, Boolean>> = _spokenCommandEvents.asSharedFlow()

    private val _userMutedMic = MutableStateFlow(false)
    val userMutedMic: StateFlow<Boolean> = _userMutedMic.asStateFlow()

    private var lastVoiceText: String = ""
    private var lastVoiceAtMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        configStore = EncryptedConfigStore(this)
        _configState.value = configStore.load()
        aiClient = ByokAiClient()
        speechController = SpeechInputController(
            context = this,
            handsFreeProvider = { _configState.value.handsFreeMic },
            onFinalResult = { spoken -> handleVoiceCommand(spoken) }
        )
        overlayManager = OverlayManager(
            context = this,
            onOrbTap = { toggleMicByUser() },
            onTogglePause = { agentController.togglePause() },
            onStop = { agentController.stop(hideOrb = false) },
            onCloseOrb = {
                _userMutedMic.value = true
                speechController.disableContinuousListening()
                agentController.stop(hideOrb = true)
            },
            onConfirmApprove = { agentController.resolveConfirm(true) },
            onConfirmCancel = { agentController.resolveConfirm(false) }
        )
        agentController = AgentLoopController(
            aiClient = aiClient,
            overlayManager = overlayManager,
            configProvider = { _configState.value }
        )

        appScope.launch {
            combine(
                speechController.continuousMode,
                speechController.isListening,
                speechController.isReady,
                speechController.partialText,
                speechController.error
            ) { continuous, listening, ready, partial, error ->
                VoiceOverlayState(continuous, listening, ready, partial, error)
            }.collect { state ->
                overlayManager.updateListening(
                    continuousMode = state.continuous,
                    isListening = state.listening,
                    isReady = state.ready,
                    partialText = state.partial,
                    errorText = state.error
                )
            }
        }

        appScope.launch {
            speechController.micLevel.collect { level ->
                overlayManager.updateMicLevel(level)
            }
        }
    }

    fun updateStoredConfig(config: AgentConfig) {
        configStore.save(config)
        _configState.value = config
    }

    fun ensureContinuousMicActive(startImmediately: Boolean = false) {
        if (_configState.value.handsFreeMic && !_userMutedMic.value) {
            speechController.enableContinuousListening(startImmediately = startImmediately)
        }
    }

    fun onBackgroundStopped() {
        if (!overlayManager.isOrbVisible.value && !agentController.phase.value.isActive) {
            speechController.disableContinuousListening()
        }
    }

    fun toggleMicByUser() {
        val currentlyActive = speechController.isListening.value || speechController.continuousMode.value
        _userMutedMic.value = currentlyActive
        speechController.toggleListening()
    }

    fun onMicPermissionGranted() {
        _userMutedMic.value = false
        if (_configState.value.handsFreeMic) {
            speechController.enableContinuousListening(startImmediately = true)
        } else {
            speechController.startSingleUtterance()
        }
    }

    fun onHandsFreeSettingChanged(enabled: Boolean, hasMicPermission: Boolean) {
        if (enabled) {
            _userMutedMic.value = false
            if (hasMicPermission) {
                speechController.enableContinuousListening(startImmediately = false)
            }
        } else {
            _userMutedMic.value = true
            speechController.disableContinuousListening()
        }
    }

    fun launchFloatingPilot(autoListen: Boolean) {
        overlayManager.show()
        if (autoListen) {
            _userMutedMic.value = false
            if (_configState.value.handsFreeMic) {
                speechController.enableContinuousListening(startImmediately = false)
            } else {
                speechController.startSingleUtterance()
            }
        }
    }

    fun hideFloatingPilot() {
        _userMutedMic.value = true
        speechController.disableContinuousListening()
        agentController.stop(hideOrb = true)
    }

    private fun handleVoiceCommand(spoken: String) {
        val cleaned = spoken.trim()
        if (cleaned.isEmpty()) return
        val normalized = cleaned.lowercase().trimEnd('.', '!', '?', ',', '।')
        if (agentController.phase.value.isActive && normalized in STOP_PHRASES) {
            agentController.stop(hideOrb = false)
            return
        }
        val now = System.currentTimeMillis()
        if (agentController.phase.value.isActive &&
            normalized == lastVoiceText &&
            now - lastVoiceAtMs < 1800L
        ) {
            return
        }
        lastVoiceText = normalized
        lastVoiceAtMs = now
        val canRunNow = _configState.value.isReadyToRun() && SkyPilotAccessibilityService.instance != null
        _spokenCommandEvents.tryEmit(cleaned to canRunNow)
        if (agentController.phase.value.isActive) {
            agentController.submitBargeIn(cleaned)
        } else {
            agentController.start(cleaned)
        }
    }

    private data class VoiceOverlayState(
        val continuous: Boolean,
        val listening: Boolean,
        val ready: Boolean,
        val partial: String,
        val error: String?
    )

    companion object {
        private val STOP_PHRASES = setOf("stop", "ruko", "band karo", "cancel", "bas", "ruk ja", "stop it")
    }
}
