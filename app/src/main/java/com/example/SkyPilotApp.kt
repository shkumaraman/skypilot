package com.example

import android.app.Application
import com.example.accessibility.SkyPilotAccessibilityService
import com.example.agent.AgentLoopController
import com.example.capture.ScreenCaptureService
import com.example.config.EncryptedConfigStore
import com.example.device.DeviceControlHelper
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.UserMemoryProfile
import com.example.network.ByokAiClient
import com.example.overlay.OverlayManager
import com.example.voice.SpeechInputController
import com.example.voice.VoiceSpeaker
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

    lateinit var voiceSpeaker: VoiceSpeaker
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
    private var lastSpokenPhaseKey: String = ""
    private var micWasActiveBeforePause: Boolean = false

    override fun onCreate() {
        super.onCreate()
        configStore = EncryptedConfigStore(this)
        _configState.value = configStore.load()
        DeviceControlHelper.ensureTorchCallbackRegistered(this)

        aiClient = ByokAiClient()
        voiceSpeaker = VoiceSpeaker(
            context = this,
            enabledProvider = { _configState.value.spokenRepliesEnabled }
        )
        speechController = SpeechInputController(
            context = this,
            handsFreeProvider = { _configState.value.handsFreeMic },
            isEchoBlockedProvider = { voiceSpeaker.isSpeaking.value },
            voiceLanguageProvider = { _configState.value.voiceLanguage },
            onFinalResult = { spoken -> handleVoiceCommand(spoken) }
        )
        overlayManager = OverlayManager(
            context = this,
            onOrbTap = { toggleMicByUser() },
            onTogglePause = { togglePause() },
            onCloseOrb = {
                stopAll()
            },
            onConfirmApprove = {
                if (agentController.phase.value is AgentPhase.AwaitingAnswer) {
                    toggleMicByUser()
                } else {
                    agentController.resolveConfirm(true)
                }
            },
            onConfirmCancel = {
                if (agentController.phase.value is AgentPhase.AwaitingAnswer) {
                    agentController.resolveAnswer("")
                } else {
                    agentController.resolveConfirm(false)
                }
            }
        )
        agentController = AgentLoopController(
            aiClient = aiClient,
            overlayManager = overlayManager,
            configProvider = { _configState.value },
            onRememberFact = { fact -> addRememberedFact(fact) },
            onForgetFact = { query -> forgetRememberedFacts(query) }
        )

        appScope.launch {
            val voiceBase = combine(
                speechController.continuousMode,
                speechController.isListening,
                speechController.isReady,
                speechController.partialText,
                speechController.error
            ) { continuous, listening, ready, partial, error ->
                BaseVoiceOverlayState(continuous, listening, ready, partial, error)
            }
            combine(
                voiceBase,
                voiceSpeaker.isSpeaking,
                speechController.isPausedForMedia
            ) { base, speakingTts, pausedForMedia ->
                VoiceOverlayState(
                    continuous = base.continuous,
                    listening = base.listening,
                    ready = base.ready,
                    pausedForMedia = pausedForMedia,
                    speakingTts = speakingTts,
                    partial = base.partial,
                    error = base.error
                )
            }.collect { state ->
                if (state.speakingTts && state.listening) {
                    speechController.pauseForTtsIfActive()
                }
                overlayManager.updateListening(
                    continuousMode = state.continuous,
                    isListening = state.listening,
                    isReady = state.ready,
                    isPausedForMedia = state.pausedForMedia,
                    isSpeakingTts = state.speakingTts,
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

        appScope.launch {
            agentController.phase.collect { phase ->
                handlePhaseSpeech(phase)
            }
        }
    }

    private fun handlePhaseSpeech(phase: AgentPhase) {
        if (!_configState.value.spokenRepliesEnabled) return
        when (phase) {
            is AgentPhase.Idle -> {
                lastSpokenPhaseKey = ""
            }
            is AgentPhase.AwaitingAnswer -> {
                val key = "ask:${phase.step}:${phase.question}"
                if (key != lastSpokenPhaseKey) {
                    lastSpokenPhaseKey = key
                    voiceSpeaker.speak(phase.question)
                }
            }
            is AgentPhase.AwaitingConfirm -> {
                val key = "confirm:${phase.step}:${phase.reason}"
                if (key != lastSpokenPhaseKey) {
                    lastSpokenPhaseKey = key
                    voiceSpeaker.speak("Confirm: ${phase.reason}")
                }
            }
            is AgentPhase.Completed -> {
                val key = "done:${phase.summary}"
                if (key != lastSpokenPhaseKey) {
                    lastSpokenPhaseKey = key
                    voiceSpeaker.speak(phase.summary)
                }
            }
            is AgentPhase.Error -> {
                val key = "error:${phase.message}"
                if (key != lastSpokenPhaseKey) {
                    lastSpokenPhaseKey = key
                    voiceSpeaker.speak(phase.message)
                }
            }
            else -> Unit
        }
    }

    fun updateStoredConfig(config: AgentConfig) {
        val previous = _configState.value
        configStore.save(config)
        _configState.value = config
        if (!config.spokenRepliesEnabled && previous.spokenRepliesEnabled) {
            voiceSpeaker.stop()
        }
    }

    fun updateMemoryInStateOnly(profile: UserMemoryProfile) {
        _configState.value = _configState.value.copy(memoryProfile = profile)
    }

    fun persistCurrentConfig() {
        configStore.save(_configState.value)
    }

    fun addRememberedFact(rawFact: String): Boolean {
        val cleaned = rawFact.trim().take(240)
        if (cleaned.isEmpty()) return false
        val current = _configState.value
        val existing = current.memoryProfile.rememberedFacts
        if (existing.any { it.equals(cleaned, ignoreCase = true) }) {
            return false
        }
        val updatedFacts = (existing + cleaned).takeLast(UserMemoryProfile.MAX_FACTS)
        updateStoredConfig(
            current.copy(
                memoryProfile = current.memoryProfile.copy(rememberedFacts = updatedFacts)
            )
        )
        return true
    }

    fun forgetRememberedFacts(rawQuery: String): Int {
        val query = rawQuery.trim()
        if (query.isEmpty()) return 0
        val current = _configState.value
        val existing = current.memoryProfile.rememberedFacts
        val remaining = existing.filterNot { it.contains(query, ignoreCase = true) }
        val removed = existing.size - remaining.size
        if (removed > 0) {
            updateStoredConfig(
                current.copy(
                    memoryProfile = current.memoryProfile.copy(rememberedFacts = remaining)
                )
            )
        }
        return removed
    }

    fun removeRememberedFactAt(index: Int) {
        val current = _configState.value
        val existing = current.memoryProfile.rememberedFacts
        if (index !in existing.indices) return
        val remaining = existing.filterIndexed { i, _ -> i != index }
        updateStoredConfig(
            current.copy(
                memoryProfile = current.memoryProfile.copy(rememberedFacts = remaining)
            )
        )
    }

    fun clearRememberedFacts() {
        val current = _configState.value
        if (current.memoryProfile.rememberedFacts.isEmpty()) return
        updateStoredConfig(
            current.copy(
                memoryProfile = current.memoryProfile.copy(rememberedFacts = emptyList())
            )
        )
    }

    fun ensureContinuousMicActive(startImmediately: Boolean = false) {
        if (_configState.value.handsFreeMic &&
            !_userMutedMic.value &&
            agentController.phase.value !is AgentPhase.Paused
        ) {
            speechController.enableContinuousListening(startImmediately = startImmediately)
        }
    }

    fun onBackgroundStopped() {
        if (!overlayManager.isOrbVisible.value && !agentController.phase.value.isActive) {
            voiceSpeaker.stop()
            speechController.disableContinuousListening()
        }
    }

    fun toggleMicByUser() {
        if (voiceSpeaker.isSpeaking.value) {
            voiceSpeaker.stop()
            _userMutedMic.value = false
            speechController.enableContinuousListening(startImmediately = true)
            return
        }
        val currentlyActive = !speechController.isPausedForMedia.value &&
            (speechController.isListening.value || speechController.continuousMode.value)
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
            if (hasMicPermission && agentController.phase.value !is AgentPhase.Paused) {
                speechController.enableContinuousListening(startImmediately = false)
            }
        } else {
            micWasActiveBeforePause = false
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

    fun togglePause() {
        when (agentController.phase.value) {
            is AgentPhase.Paused -> resumeAgentAndMic()
            is AgentPhase.Thinking, is AgentPhase.Acting -> pauseAgentAndMic()
            else -> Unit
        }
    }

    private fun pauseAgentAndMic() {
        micWasActiveBeforePause = speechController.continuousMode.value ||
            speechController.isListening.value ||
            speechController.isPausedForMedia.value
        _userMutedMic.value = true
        voiceSpeaker.stop()
        speechController.disableContinuousListening()
        agentController.pause()
    }

    private fun resumeAgentAndMic() {
        val shouldRestoreMic = micWasActiveBeforePause && _configState.value.handsFreeMic
        micWasActiveBeforePause = false
        agentController.resume()
        if (shouldRestoreMic) {
            _userMutedMic.value = false
            speechController.enableContinuousListening(startImmediately = false)
        }
    }

    fun stopAll() {
        val hadMic = speechController.isListening.value ||
            speechController.continuousMode.value ||
            speechController.isPausedForMedia.value
        val hadTts = voiceSpeaker.isSpeaking.value
        val hadAgent = agentController.phase.value.isActive
        val hadOrb = overlayManager.isOrbVisible.value
        val hadCast = ScreenCaptureService.isCapturing.value

        micWasActiveBeforePause = false
        _userMutedMic.value = true
        if (hadTts) voiceSpeaker.stop()
        if (hadMic) speechController.disableContinuousListening()
        if (hadAgent || hadOrb) agentController.stop(hideOrb = hadOrb)
        if (hadCast) ScreenCaptureService.stop(this)
    }

    fun hideFloatingPilot() {
        micWasActiveBeforePause = false
        _userMutedMic.value = true
        voiceSpeaker.stop()
        speechController.disableContinuousListening()
        agentController.stop(hideOrb = true)
    }

    private fun handleVoiceCommand(spoken: String) {
        submitCommand(spoken, emitSpokenEvent = true)
    }

    fun submitCommand(rawInput: String, emitSpokenEvent: Boolean = false) {
        voiceSpeaker.stop()
        val cleaned = rawInput.trim()
        if (cleaned.isEmpty()) return
        val normalized = cleaned.lowercase().trimEnd('.', '!', '?', ',', '।')
        val currentPhase = agentController.phase.value
        if (currentPhase is AgentPhase.AwaitingConfirm) {
            matchesConfirmDecision(normalized)?.let { approved ->
                agentController.resolveConfirm(approved)
                return
            }
        }
        if (currentPhase.isActive) {
            when (normalized) {
                in STOP_PHRASES -> {
                    stopAll()
                    return
                }
                in PAUSE_PHRASES -> {
                    pauseAgentAndMic()
                    return
                }
                in RESUME_PHRASES -> {
                    resumeAgentAndMic()
                    return
                }
            }
        }
        if (currentPhase is AgentPhase.AwaitingAnswer) {
            if (emitSpokenEvent) _spokenCommandEvents.tryEmit(cleaned to true)
            agentController.resolveAnswer(cleaned)
            return
        }
        val now = System.currentTimeMillis()
        if (emitSpokenEvent &&
            agentController.phase.value.isActive &&
            normalized == lastVoiceText &&
            now - lastVoiceAtMs < 1800L
        ) {
            return
        }
        lastVoiceText = normalized
        lastVoiceAtMs = now
        val canRunNow = _configState.value.isReadyToRun() && SkyPilotAccessibilityService.instance != null
        if (emitSpokenEvent) _spokenCommandEvents.tryEmit(cleaned to canRunNow)
        if (agentController.phase.value.isActive) {
            agentController.submitBargeIn(cleaned)
        } else {
            agentController.start(cleaned)
        }
    }

    private data class BaseVoiceOverlayState(
        val continuous: Boolean,
        val listening: Boolean,
        val ready: Boolean,
        val partial: String,
        val error: String?
    )

    private data class VoiceOverlayState(
        val continuous: Boolean,
        val listening: Boolean,
        val ready: Boolean,
        val pausedForMedia: Boolean,
        val speakingTts: Boolean,
        val partial: String,
        val error: String?
    )

    companion object {
        private val STOP_PHRASES = setOf("stop", "ruko", "ruk", "band karo", "cancel", "bas", "ruk ja", "stop it", "chup")
        private val PAUSE_PHRASES = setOf("pause", "wait", "thodi der ruko", "hold on")
        private val RESUME_PHRASES = setOf("resume", "continue", "chalu karo", "aage badho")
        private val CONFIRM_APPROVE_PHRASES = setOf(
            "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm", "go ahead",
            "haan", "ha", "han", "ji", "theek hai", "thik hai", "kar do", "kardo",
            "call karo", "laga do", "bhej do", "reply karo",
            "हां", "हाँ", "जी", "ठीक है", "कर दो"
        )
        private val CONFIRM_CANCEL_PHRASES = setOf(
            "no", "nope", "nah", "nahi", "nahin", "mat karo", "rehne do", "dont", "don't",
            "नहीं", "मत करो", "रहने दो"
        )
        private val CONFIRM_APPROVE_TOKENS = setOf(
            "yes", "yeah", "yep", "ok", "okay", "sure", "approve", "confirm",
            "haan", "ha", "han", "ji", "theek", "thik", "kardo",
            "हां", "हाँ", "जी", "ठीक"
        )
        private val CONFIRM_CANCEL_TOKENS = setOf(
            "no", "nope", "nah", "nahi", "nahin", "cancel", "stop", "ruko", "ruk", "mat", "dont", "don't",
            "नहीं", "मत", "रुक", "रुको"
        )

        fun matchesConfirmDecision(rawNormalized: String): Boolean? {
            val cleaned = rawNormalized.trim().lowercase().trimEnd('.', '!', '?', ',', '।')
            if (cleaned.isEmpty()) return null
            if (cleaned in CONFIRM_CANCEL_PHRASES || cleaned in STOP_PHRASES) return false
            if (cleaned in CONFIRM_APPROVE_PHRASES) return true
            val words = cleaned.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
            if (words.isEmpty() || words.size > 4) return null
            if (words.any { it in CONFIRM_CANCEL_TOKENS }) return false
            if (words.any { it in CONFIRM_APPROVE_TOKENS }) return true
            return null
        }
    }
}
