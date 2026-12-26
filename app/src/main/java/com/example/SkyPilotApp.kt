package com.example

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import com.example.accessibility.SkyPilotAccessibilityService
import com.example.agent.AgentLoopController
import com.example.agent.LocalCommandRouter
import com.example.capture.ScreenCaptureService
import com.example.config.EncryptedConfigStore
import com.example.device.ContactsAndCallHelper
import com.example.device.DeviceControlHelper
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.UserMemoryProfile
import com.example.network.ByokAiClient
import com.example.overlay.OverlayManager
import com.example.voice.IndicModelManager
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

    lateinit var indicModelManager: IndicModelManager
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
        indicModelManager = IndicModelManager(
            context = this,
            initialLanguage = _configState.value.voiceLanguage
        )
        speechController = SpeechInputController(
            context = this,
            modelManager = indicModelManager,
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
            onForgetFact = { query -> forgetRememberedFacts(query) },
            skillCache = com.example.agent.AppSkillCache(this)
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
        if (config.voiceLanguage != previous.voiceLanguage) {
            indicModelManager.setActiveLanguage(config.voiceLanguage)
            speechController.onLanguageChanged()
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

    fun downloadVoiceModel() {
        val lang = _configState.value.voiceLanguage
        indicModelManager.startDownload(lang) {
            appScope.launch {
                speechController.clearError()
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    this@SkyPilotApp,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasMic && _configState.value.handsFreeMic && !_userMutedMic.value &&
                    agentController.phase.value !is AgentPhase.Paused
                ) {
                    speechController.enableContinuousListening(startImmediately = true)
                }
            }
        }
    }

    fun cancelVoiceModelDownload() {
        indicModelManager.cancelDownload()
    }

    fun deleteVoiceModel() {
        indicModelManager.deleteModel(_configState.value.voiceLanguage) {
            speechController.onModelDeleted()
        }
    }

    fun onHandsFreeSettingChanged(enabled: Boolean, hasMicPermission: Boolean) {
        if (enabled) {
            _userMutedMic.value = false
            if (hasMicPermission && agentController.phase.value !is AgentPhase.Paused) {
                speechController.enableContinuousListening(startImmediately = true)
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
        val normalized = LocalCommandRouter.normalize(cleaned)
        val currentPhase = agentController.phase.value
        if (currentPhase is AgentPhase.AwaitingConfirm) {
            matchesConfirmDecision(normalized)?.let { approved ->
                agentController.resolveConfirm(approved)
                return
            }
        }
        if (currentPhase.isActive) {
            when (normalized) {
                in LocalCommandRouter.STOP_PHRASES -> {
                    stopAll()
                    return
                }
                in LocalCommandRouter.PAUSE_PHRASES -> {
                    pauseAgentAndMic()
                    return
                }
                in LocalCommandRouter.RESUME_PHRASES -> {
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

        // Try zero-token local execution first when idle
        if (!currentPhase.isActive) {
            val localCmd = LocalCommandRouter.match(cleaned)
            if (localCmd != null && executeLocalCommand(localCmd, cleaned)) {
                if (emitSpokenEvent) _spokenCommandEvents.tryEmit(cleaned to true)
                return
            }
        }

        val canRunNow = _configState.value.isReadyToRun() && SkyPilotAccessibilityService.instance != null
        if (emitSpokenEvent) _spokenCommandEvents.tryEmit(cleaned to canRunNow)
        if (agentController.phase.value.isActive) {
            agentController.submitBargeIn(cleaned)
        } else {
            agentController.start(cleaned)
        }
    }

    private fun executeLocalCommand(
        cmd: LocalCommandRouter.LocalCommand,
        rawGoal: String
    ): Boolean {
        val service = SkyPilotAccessibilityService.instance
        val result = when (cmd) {
            is LocalCommandRouter.LocalCommand.Torch -> {
                val msg = service?.toggleTorch(cmd.mode) ?: DeviceControlHelper.toggleTorch(this, cmd.mode)
                if (msg.startsWith("Failed")) null else "TORCH" to msg
            }
            is LocalCommandRouter.LocalCommand.Volume -> {
                val ok = service?.adjustVolume(cmd.direction) ?: adjustVolumeDirect(cmd.direction)
                if (ok) "VOLUME" to "Volume ${cmd.direction}" else null
            }
            is LocalCommandRouter.LocalCommand.Brightness -> {
                val msg = service?.setBrightness(cmd.level, cmd.delta, cmd.auto)
                    ?: DeviceControlHelper.setBrightness(this, cmd.level, cmd.delta, cmd.auto)
                if (msg.startsWith("Failed")) null else "BRIGHTNESS" to msg
            }
            is LocalCommandRouter.LocalCommand.Dnd -> {
                val msg = service?.setDnd(cmd.mode) ?: DeviceControlHelper.setDnd(this, cmd.mode)
                if (msg.startsWith("Failed")) null else "DND" to msg
            }
            is LocalCommandRouter.LocalCommand.Speaker -> {
                val msg = service?.toggleSpeakerphone(cmd.mode)
                    ?: ContactsAndCallHelper.toggleSpeakerphone(this, cmd.mode)
                if (msg.startsWith("Failed")) null else "SPEAKER" to msg
            }
            is LocalCommandRouter.LocalCommand.Media -> {
                val msg = service?.mediaControl(cmd.command) ?: dispatchMediaKeyDirect(cmd.command)
                if (msg.startsWith("Failed")) null else "MEDIA" to msg
            }
            is LocalCommandRouter.LocalCommand.Camera -> {
                val msg = service?.openCamera(cmd.mode) ?: openCameraDirect(cmd.mode)
                if (msg.startsWith("Failed")) null else "CAMERA" to msg
            }
            is LocalCommandRouter.LocalCommand.SettingsSection -> {
                val ok = service?.openSettings(cmd.section) ?: openSettingsDirect(cmd.section)
                if (ok) "SETTINGS" to "Opened ${cmd.section} settings" else null
            }
            is LocalCommandRouter.LocalCommand.OpenApp -> {
                val match = DeviceControlHelper.findBestApp(this, cmd.target)
                if (match != null) {
                    val ok = service?.openApp(match.packageName) ?: launchPackageDirect(match.packageName)
                    if (ok) "OPEN_APP" to "Opened ${match.label}" else null
                } else {
                    val fallbackLabel = DeviceControlHelper.launchKnownAppFallback(this, cmd.target)
                    if (fallbackLabel != null) "OPEN_APP" to "Opened $fallbackLabel" else null
                }
            }
            is LocalCommandRouter.LocalCommand.Screenshot -> {
                if (service?.takeScreenshotAction() == true) "SCREENSHOT" to "Screenshot taken" else null
            }
            is LocalCommandRouter.LocalCommand.LockScreen -> {
                val msg = service?.lockScreen() ?: return false
                if (msg.startsWith("Failed")) null else "LOCK" to msg
            }
            is LocalCommandRouter.LocalCommand.Back -> {
                if (service?.pressBack() == true) "BACK" to "Went back" else null
            }
            is LocalCommandRouter.LocalCommand.Home -> {
                if (service?.pressHome() == true) "HOME" to "Home screen" else null
            }
            is LocalCommandRouter.LocalCommand.Recents -> {
                if (service?.pressRecents() == true) "RECENTS" to "Opened recents" else null
            }
            is LocalCommandRouter.LocalCommand.Notifications -> {
                if (service?.openNotifications() == true) "NOTIF" to "Opened notifications" else null
            }
            is LocalCommandRouter.LocalCommand.QuickSettings -> {
                if (service?.openQuickSettings() == true) "QUICK" to "Opened quick settings" else null
            }
            is LocalCommandRouter.LocalCommand.CurrentTime -> {
                "TIME" to "Time is ${LocalCommandRouter.formatCurrentTime()}"
            }
            is LocalCommandRouter.LocalCommand.CurrentDate -> {
                "DATE" to "Today is ${LocalCommandRouter.formatCurrentDate()}"
            }
        }
        val (badge, detail) = result ?: return false

        agentController.recordLocalCompletion(
            goal = rawGoal,
            badge = badge,
            detail = detail,
            summary = detail
        )
        return true
    }

    private fun adjustVolumeDirect(direction: String): Boolean {
        return try {
            val audio = getSystemService(AudioManager::class.java) ?: return false
            val flag = when (direction) {
                "up" -> AudioManager.ADJUST_RAISE
                "down" -> AudioManager.ADJUST_LOWER
                "mute" -> AudioManager.ADJUST_MUTE
                else -> return false
            }
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, flag, AudioManager.FLAG_SHOW_UI)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun dispatchMediaKeyDirect(command: String): String {
        val keyCode = when (command) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return "Failed: unknown media command"
        }
        return try {
            val audio = getSystemService(AudioManager::class.java) ?: return "Failed: AudioManager unavailable"
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            "Media $command"
        } catch (_: Exception) {
            "Failed media control"
        }
    }

    private fun openCameraDirect(mode: String): String {
        return try {
            val action = if (mode == "video") {
                MediaStore.INTENT_ACTION_VIDEO_CAMERA
            } else {
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
            }
            val intent = Intent(action).apply {
                if (mode == "selfie") {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            "Opened $mode camera"
        } catch (_: Exception) {
            "Failed opening camera"
        }
    }

    private fun openSettingsDirect(section: String): Boolean {
        val action = when (section) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun launchPackageDirect(packageName: String): Boolean {
        return try {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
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
        fun matchesConfirmDecision(rawNormalized: String): Boolean? {
            return LocalCommandRouter.matchesConfirmDecision(rawNormalized)
        }
    }
}
