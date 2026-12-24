package com.example

import android.app.Application
import com.example.agent.AgentLoopController
import com.example.config.EncryptedConfigStore
import com.example.model.AgentConfig
import com.example.network.ByokAiClient
import com.example.overlay.OverlayManager
import com.example.voice.SpeechInputController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    private val _lastSpokenCommand = MutableStateFlow("")
    val lastSpokenCommand: StateFlow<String> = _lastSpokenCommand.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        configStore = EncryptedConfigStore(this)
        _configState.value = configStore.load()
        aiClient = ByokAiClient()
        speechController = SpeechInputController(
            context = this,
            onFinalResult = { spoken -> handleVoiceCommand(spoken) }
        )
        overlayManager = OverlayManager(
            context = this,
            onOrbTap = { speechController.toggleContinuousListening() },
            onTogglePause = { agentController.togglePause() },
            onStop = { agentController.stop(hideOrb = false) },
            onCloseOrb = {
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
                speechController.partialText
            ) { continuous, listening, partial ->
                Triple(continuous, listening, partial)
            }.collect { (continuous, listening, partial) ->
                overlayManager.updateListening(continuous, listening, partial)
            }
        }
    }

    fun updateStoredConfig(config: AgentConfig) {
        configStore.save(config)
        _configState.value = config
    }

    fun launchFloatingPilot(autoListen: Boolean) {
        overlayManager.show()
        if (autoListen) {
            speechController.enableContinuousListening()
        }
    }

    fun hideFloatingPilot() {
        speechController.disableContinuousListening()
        agentController.stop(hideOrb = true)
    }

    private fun handleVoiceCommand(spoken: String) {
        val cleaned = spoken.trim()
        if (cleaned.isEmpty()) return
        val normalized = cleaned.lowercase()
        if (agentController.phase.value.isActive && normalized in STOP_PHRASES) {
            agentController.stop(hideOrb = false)
            return
        }
        _lastSpokenCommand.value = cleaned
        if (agentController.phase.value.isActive) {
            agentController.submitBargeIn(cleaned)
        } else {
            agentController.start(cleaned)
        }
    }

    companion object {
        private val STOP_PHRASES = setOf("stop", "ruko", "band karo", "cancel")
    }
}
