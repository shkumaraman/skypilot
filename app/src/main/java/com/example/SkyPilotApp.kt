package com.example

import android.app.Application
import com.example.agent.AgentLoopController
import com.example.config.EncryptedConfigStore
import com.example.model.AgentConfig
import com.example.network.ByokAiClient
import com.example.overlay.OverlayManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SkyPilotApp : Application() {

    lateinit var configStore: EncryptedConfigStore
        private set

    lateinit var aiClient: ByokAiClient
        private set

    lateinit var overlayManager: OverlayManager
        private set

    lateinit var agentController: AgentLoopController
        private set

    private val _configState = MutableStateFlow(AgentConfig())
    val configState: StateFlow<AgentConfig> = _configState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        configStore = EncryptedConfigStore(this)
        _configState.value = configStore.load()
        aiClient = ByokAiClient()
        overlayManager = OverlayManager(
            context = this,
            onTogglePause = { agentController.togglePause() },
            onStop = { agentController.stop() },
            onConfirmApprove = { agentController.resolveConfirm(true) },
            onConfirmCancel = { agentController.resolveConfirm(false) }
        )
        agentController = AgentLoopController(
            aiClient = aiClient,
            overlayManager = overlayManager,
            configProvider = { _configState.value }
        )
    }

    fun updateStoredConfig(config: AgentConfig) {
        configStore.save(config)
        _configState.value = config
    }
}
