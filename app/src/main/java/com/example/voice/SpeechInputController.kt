package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.model.VoiceLanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class SpeechInputController(
    private val context: Context,
    private val handsFreeProvider: () -> Boolean = { true },
    private val isEchoBlockedProvider: () -> Boolean = { false },
    private val voiceLanguageProvider: () -> VoiceLanguageMode = { VoiceLanguageMode.AUTO },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)

    private var recognizer: SpeechRecognizer? = null
    private var recognizerIsOnDevice = false
    private var currentSessionSegmented = false
    private var activeSessionId = 0L
    private var recognizerActive = false
    private var lastPartialText = ""
    private var consecutiveSilenceCount = 0
    private var consecutiveFatalErrors = 0
    private var restartScheduled = false
    private var manualOverrideDuringMedia = false
    private var resumeContinuousAfterManual = false
    private var lastMediaActiveAtMs = 0L
    private var playbackCallbackRegistered = false
    private val unavailableOnDeviceLangs = mutableSetOf<String>()

    private var mutedMusic = false
    private var mutedNotification = false
    private var mutedSystem = false

    private val _continuousMode = MutableStateFlow(false)
    val continuousMode: StateFlow<Boolean> = _continuousMode.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isPausedForMedia = MutableStateFlow(false)
    val isPausedForMedia: StateFlow<Boolean> = _isPausedForMedia.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val audioPlaybackCallback: AudioManager.AudioPlaybackCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>?) {
                    mainHandler.removeCallbacks(mediaStateCheckRunnable)
                    val hasMediaUsage = configs?.any { cfg ->
                        val usage = cfg.audioAttributes?.usage
                        usage == AudioAttributes.USAGE_MEDIA ||
                            usage == AudioAttributes.USAGE_GAME ||
                            usage == AudioAttributes.USAGE_VOICE_COMMUNICATION
                    } == true
                    if (isExternalMediaActive()) {
                        mainHandler.post(mediaStateCheckRunnable)
                    } else if (recognizerActive && hasMediaUsage && !isEchoBlockedProvider()) {
                        lastMediaActiveAtMs = System.currentTimeMillis()
                        mainHandler.post {
                            if (_continuousMode.value && !manualOverrideDuringMedia && !isEchoBlockedProvider()) {
                                enterPausedForMediaState()
                            }
                        }
                    } else {
                        mainHandler.postDelayed(mediaStateCheckRunnable, MEDIA_CALLBACK_DEBOUNCE_MS)
                    }
                }
            }
        } else {
            null
        }

    private val mediaStateCheckRunnable = Runnable {
        if (!_continuousMode.value || manualOverrideDuringMedia) return@Runnable
        if (isExternalMediaActive()) {
            lastMediaActiveAtMs = System.currentTimeMillis()
            if (recognizerActive || !_isPausedForMedia.value) {
                enterPausedForMediaState()
            }
        } else if (_isPausedForMedia.value) {
            val remaining = computeMediaResumeWaitMs(
                nowMs = System.currentTimeMillis(),
                lastMediaActiveAtMs = lastMediaActiveAtMs
            )
            scheduleRestart(remaining)
        }
    }

    private val unmuteRunnable = Runnable {
        restoreRecognizerStreams()
    }

    private val restartRunnable = Runnable {
        restartScheduled = false
        if (!_continuousMode.value || manualOverrideDuringMedia) return@Runnable
        if (!hasMicPermission()) {
            stopListeningInternal(restoreImmediately = true)
            _error.value = "Microphone permission required."
            return@Runnable
        }
        if (isEchoBlockedProvider()) {
            restoreRecognizerStreams()
            scheduleRestart(TTS_WAIT_POLL_MS)
            return@Runnable
        }
        if (isExternalMediaActive()) {
            lastMediaActiveAtMs = System.currentTimeMillis()
            enterPausedForMediaState()
            return@Runnable
        }
        val mediaWait = computeMediaResumeWaitMs(
            nowMs = System.currentTimeMillis(),
            lastMediaActiveAtMs = lastMediaActiveAtMs
        )
        if (mediaWait > 0L) {
            scheduleRestart(mediaWait)
            return@Runnable
        }
        _isPausedForMedia.value = false
        startRecognizerSession()
    }

    fun toggleListening() {
        mainHandler.post {
            if (_isPausedForMedia.value && !recognizerActive) {
                startManualOverrideUtterance()
            } else if (recognizerActive || _continuousMode.value || _isListening.value || restartScheduled) {
                stopListeningInternal(restoreImmediately = false)
            } else {
                startListeningInternal(continuous = handsFreeProvider())
            }
        }
    }

    fun toggleContinuousListening() {
        toggleListening()
    }

    fun enableContinuousListening(startImmediately: Boolean = true) {
        mainHandler.post {
            if (!hasMicPermission()) {
                _continuousMode.value = false
                _isListening.value = false
                _isReady.value = false
                _isPausedForMedia.value = false
                _micLevel.value = 0f
                _error.value = "Microphone permission required."
                return@post
            }
            if (!handsFreeProvider()) {
                if (startImmediately) {
                    startListeningInternal(continuous = false)
                }
                return@post
            }
            if (_continuousMode.value && (recognizerActive || restartScheduled || _isPausedForMedia.value)) {
                return@post
            }
            if (startImmediately) {
                startListeningInternal(continuous = true)
            } else {
                _continuousMode.value = true
                _error.value = null
                registerPlaybackCallbackIfNeeded()
                if (isExternalMediaActive()) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                    enterPausedForMediaState()
                } else {
                    _isPausedForMedia.value = false
                    _isListening.value = true
                    _isReady.value = false
                    scheduleRestart(250L)
                }
            }
        }
    }

    fun startSingleUtterance() {
        mainHandler.post {
            startListeningInternal(continuous = false)
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            stopListeningInternal(restoreImmediately = false)
        }
    }

    fun startListening() {
        enableContinuousListening(startImmediately = true)
    }

    fun stopListening() {
        disableContinuousListening()
    }

    fun clearError() {
        _error.value = null
    }

    /**
     * Temporarily yields an open continuous/segmented session while TTS speaks
     * so spoken replies do not echo back into the microphone.
     */
    fun pauseForTtsIfActive() {
        mainHandler.post {
            if (!_continuousMode.value || manualOverrideDuringMedia) return@post
            if (recognizerActive) {
                activeSessionId += 1L
                recognizerActive = false
                currentSessionSegmented = false
                try {
                    recognizer?.cancel()
                } catch (_: Exception) {
                }
            }
            mainHandler.removeCallbacks(unmuteRunnable)
            restoreRecognizerStreams()
            _isReady.value = false
            _micLevel.value = 0f
            _partialText.value = ""
            lastPartialText = ""
            scheduleRestart(TTS_WAIT_POLL_MS)
        }
    }

    fun release() {
        mainHandler.post {
            stopListeningInternal(restoreImmediately = true)
            destroyRecognizer()
        }
    }

    private fun startListeningInternal(continuous: Boolean) {
        if (!hasMicPermission()) {
            _continuousMode.value = false
            _isListening.value = false
            _isReady.value = false
            _isPausedForMedia.value = false
            _micLevel.value = 0f
            _error.value = "Microphone permission required."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _continuousMode.value = false
            _isListening.value = false
            _isReady.value = false
            _isPausedForMedia.value = false
            _error.value = "Google voice typing is unavailable on this device."
            return
        }
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(mediaStateCheckRunnable)
        restartScheduled = false
        manualOverrideDuringMedia = false
        resumeContinuousAfterManual = false
        consecutiveSilenceCount = 0
        consecutiveFatalErrors = 0
        _continuousMode.value = continuous
        _error.value = null

        if (continuous) {
            registerPlaybackCallbackIfNeeded()
        } else {
            unregisterPlaybackCallback()
        }

        if (isEchoBlockedProvider()) {
            restoreRecognizerStreams()
            if (continuous) {
                _isListening.value = true
                scheduleRestart(TTS_WAIT_POLL_MS)
            } else {
                _isListening.value = false
            }
            return
        }

        if (continuous && isExternalMediaActive()) {
            lastMediaActiveAtMs = System.currentTimeMillis()
            enterPausedForMediaState()
            return
        }

        _isPausedForMedia.value = false
        _isListening.value = true
        startRecognizerSession()
    }

    private fun startManualOverrideUtterance() {
        if (!hasMicPermission()) {
            stopListeningInternal(restoreImmediately = true)
            _error.value = "Microphone permission required."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            stopListeningInternal(restoreImmediately = true)
            _error.value = "Google voice typing is unavailable on this device."
            return
        }
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(mediaStateCheckRunnable)
        restartScheduled = false
        resumeContinuousAfterManual = _continuousMode.value && handsFreeProvider()
        manualOverrideDuringMedia = true
        consecutiveSilenceCount = 0
        consecutiveFatalErrors = 0
        _isPausedForMedia.value = false
        _error.value = null
        _isListening.value = true
        startRecognizerSession()
    }

    private fun enterPausedForMediaState() {
        mainHandler.removeCallbacks(restartRunnable)
        restartScheduled = false
        activeSessionId += 1L
        val wasActive = recognizerActive
        recognizerActive = false
        if (wasActive) {
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
        }
        // Destroy recognizer so Google Speech Service fully releases AudioFocus immediately.
        destroyRecognizer()
        mainHandler.removeCallbacks(unmuteRunnable)
        restoreRecognizerStreams()
        _isPausedForMedia.value = true
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        lastPartialText = ""
        consecutiveSilenceCount = 0
        consecutiveFatalErrors = 0
        _error.value = null
        if (_continuousMode.value) {
            scheduleRestart(MEDIA_CHECK_POLL_MS)
        }
    }

    private fun startRecognizerSession() {
        val langTag = resolveLanguageTag(
            mode = voiceLanguageProvider(),
            defaultLocaleTag = Locale.getDefault().toLanguageTag()
        )
        val wantSegmentedOnDevice = shouldUseOnDeviceSegmented(
            sdkInt = Build.VERSION.SDK_INT,
            isContinuous = _continuousMode.value && !manualOverrideDuringMedia,
            isOnDeviceAvailable = isOnDeviceRecognitionAvailableSafe(),
            languageTag = langTag,
            unavailableOnDeviceLangs = unavailableOnDeviceLangs
        )
        val rec = ensureRecognizer(useOnDevice = wantSegmentedOnDevice) ?: run {
            _continuousMode.value = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            _error.value = "Could not initialize Google voice typing."
            return
        }

        if (recognizerActive) {
            try {
                rec.cancel()
            } catch (_: Exception) {
            }
            recognizerActive = false
        }

        val sessionId = activeSessionId + 1L
        activeSessionId = sessionId
        lastPartialText = ""
        _partialText.value = ""
        currentSessionSegmented = wantSegmentedOnDevice && recognizerIsOnDevice

        val intent = buildRecognitionIntent(
            langTag = langTag,
            useSegmentedOnDevice = currentSessionSegmented
        )
        try {
            muteRecognizerBeepsTemporarily()
            recognizerActive = true
            _isListening.value = true
            rec.startListening(intent)
        } catch (e: Exception) {
            recognizerActive = false
            currentSessionSegmented = false
            restoreRecognizerStreams()
            destroyRecognizer()
            if (wantSegmentedOnDevice) {
                unavailableOnDeviceLangs.add(langTag.lowercase(Locale.ROOT))
                scheduleRestart(200L)
            } else if (_continuousMode.value && consecutiveFatalErrors < MAX_CONSECUTIVE_FATAL_ERRORS) {
                consecutiveFatalErrors += 1
                scheduleRestart(FATAL_ERROR_RETRY_MS)
            } else {
                _continuousMode.value = false
                _isListening.value = false
                _isReady.value = false
                _micLevel.value = 0f
                _error.value = e.message ?: "Unable to start microphone."
            }
        }
    }

    private fun buildRecognitionIntent(
        langTag: String,
        useSegmentedOnDevice: Boolean
    ): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, useSegmentedOnDevice)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            if (useSegmentedOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(
                    RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS
                )
            }
            if (langTag.isNotEmpty()) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        restartScheduled = true
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun stopListeningInternal(restoreImmediately: Boolean) {
        activeSessionId += 1L
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(mediaStateCheckRunnable)
        unregisterPlaybackCallback()
        restartScheduled = false
        manualOverrideDuringMedia = false
        resumeContinuousAfterManual = false
        lastMediaActiveAtMs = 0L
        consecutiveSilenceCount = 0
        consecutiveFatalErrors = 0
        _continuousMode.value = false
        _isPausedForMedia.value = false
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        lastPartialText = ""

        val wasActive = recognizerActive
        recognizerActive = false
        if (wasActive) {
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
        }
        if (restoreImmediately) {
            mainHandler.removeCallbacks(unmuteRunnable)
            restoreRecognizerStreams()
        } else {
            mainHandler.removeCallbacks(unmuteRunnable)
            mainHandler.postDelayed(unmuteRunnable, UNMUTE_AFTER_STOP_MS)
        }
    }

    private fun ensureRecognizer(useOnDevice: Boolean): SpeechRecognizer? {
        val existing = recognizer
        if (existing != null && recognizerIsOnDevice == useOnDevice) {
            return existing
        }
        if (existing != null) {
            destroyRecognizer()
        }
        return try {
            val created = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
                    recognizerIsOnDevice = true
                }
            } else {
                SpeechRecognizer.createSpeechRecognizer(context).also {
                    recognizerIsOnDevice = false
                }
            }
            created.setRecognitionListener(createListener())
            recognizer = created
            created
        } catch (_: Exception) {
            recognizer = null
            recognizerIsOnDevice = false
            null
        }
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        recognizerIsOnDevice = false
        currentSessionSegmented = false
    }

    private fun isOnDeviceRecognitionAvailableSafe(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
    }

    private fun createListener(): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!recognizerActive) return
                _error.value = null
                _isReady.value = true
                _isListening.value = true
                // Keep streams muted briefly past the start chime, then restore cleanly.
                mainHandler.removeCallbacks(unmuteRunnable)
                mainHandler.postDelayed(unmuteRunnable, UNMUTE_AFTER_READY_MS)
            }

            override fun onBeginningOfSpeech() {
                if (!recognizerActive) return
                consecutiveSilenceCount = 0
                consecutiveFatalErrors = 0
                _isReady.value = true
                mainHandler.removeCallbacks(unmuteRunnable)
                restoreRecognizerStreams()
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!recognizerActive) return
                _micLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _micLevel.value = 0.04f
                // Mute briefly only for non-segmented turn-based sessions where end chimes fire.
                if (_continuousMode.value && !currentSessionSegmented && !isEchoBlockedProvider()) {
                    muteRecognizerBeepsTemporarily()
                }
            }

            override fun onError(errorCode: Int) {
                if (!recognizerActive) return
                val wasOnDevice = recognizerIsOnDevice
                val wasSegmented = currentSessionSegmented
                recognizerActive = false
                currentSessionSegmented = false
                _micLevel.value = 0f

                val fallbackText = lastPartialText.trim()
                lastPartialText = ""
                _partialText.value = ""

                if (wasOnDevice && isLanguageUnavailableError(errorCode)) {
                    val langTag = resolveLanguageTag(
                        mode = voiceLanguageProvider(),
                        defaultLocaleTag = Locale.getDefault().toLanguageTag()
                    )
                    unavailableOnDeviceLangs.add(langTag.lowercase(Locale.ROOT))
                    destroyRecognizer()
                    if (_continuousMode.value) {
                        scheduleRestart(200L)
                    } else {
                        _isReady.value = false
                        _isListening.value = false
                    }
                    return
                }

                if (isTransientSilenceError(errorCode) && fallbackText.isNotEmpty()) {
                    consecutiveSilenceCount = 0
                    consecutiveFatalErrors = 0
                    _error.value = null
                    handleFinalSpokenText(fallbackText)
                    return
                }

                if (wasSegmented && isTransientSilenceError(errorCode) && _continuousMode.value && handsFreeProvider()) {
                    consecutiveSilenceCount += 1
                    scheduleRestart(computeRestartDelayMs(errorCode, consecutiveSilenceCount))
                    return
                }

                val wasManualOverride = manualOverrideDuringMedia
                val restoreContinuous = resumeContinuousAfterManual && handsFreeProvider()
                manualOverrideDuringMedia = false
                resumeContinuousAfterManual = false

                if (wasManualOverride) {
                    restoreRecognizerStreams()
                    if (restoreContinuous) {
                        _continuousMode.value = true
                        registerPlaybackCallbackIfNeeded()
                        if (isExternalMediaActive()) {
                            lastMediaActiveAtMs = System.currentTimeMillis()
                            enterPausedForMediaState()
                        } else {
                            _isPausedForMedia.value = false
                            _isReady.value = false
                            scheduleRestart(computeRestartDelayMs(errorCode, consecutiveSilenceCount))
                        }
                    } else {
                        _isReady.value = false
                        _isListening.value = false
                        if (!isTransientSilenceError(errorCode)) {
                            _error.value = mapError(errorCode)
                        }
                    }
                    return
                }

                val stayContinuous = _continuousMode.value && handsFreeProvider()
                if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    stopListeningInternal(restoreImmediately = true)
                    _error.value = "Microphone permission required."
                    return
                }

                if (stayContinuous && isExternalMediaActive()) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                    enterPausedForMediaState()
                    return
                }

                if (isTransientSilenceError(errorCode)) {
                    if (stayContinuous) {
                        // Stay visually steady without flashing errors or beep-looping fast.
                        consecutiveSilenceCount += 1
                        val waitMs = computeRestartDelayMs(errorCode, consecutiveSilenceCount)
                        scheduleRestart(waitMs)
                    } else {
                        restoreRecognizerStreams()
                        _isReady.value = false
                        _isListening.value = false
                        _error.value = mapError(errorCode)
                    }
                    return
                }

                if (shouldRecreateRecognizer(errorCode)) {
                    destroyRecognizer()
                }

                if (stayContinuous && consecutiveFatalErrors < MAX_CONSECUTIVE_FATAL_ERRORS) {
                    consecutiveFatalErrors += 1
                    scheduleRestart(computeRestartDelayMs(errorCode, consecutiveSilenceCount))
                } else {
                    restoreRecognizerStreams()
                    _continuousMode.value = false
                    _isReady.value = false
                    _isListening.value = false
                    _error.value = mapError(errorCode)
                }
            }

            override fun onResults(results: Bundle?) {
                if (!recognizerActive) return
                recognizerActive = false
                _micLevel.value = 0f

                val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = candidates
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { lastPartialText.trim() }

                lastPartialText = ""
                _partialText.value = ""

                if (spoken.isNotEmpty()) {
                    consecutiveSilenceCount = 0
                    consecutiveFatalErrors = 0
                    _error.value = null
                    handleFinalSpokenText(spoken)
                } else if (manualOverrideDuringMedia) {
                    val restoreContinuous = resumeContinuousAfterManual && handsFreeProvider()
                    manualOverrideDuringMedia = false
                    resumeContinuousAfterManual = false
                    restoreRecognizerStreams()
                    if (restoreContinuous) {
                        _continuousMode.value = true
                        registerPlaybackCallbackIfNeeded()
                        if (isExternalMediaActive()) {
                            lastMediaActiveAtMs = System.currentTimeMillis()
                            enterPausedForMediaState()
                        } else {
                            _isPausedForMedia.value = false
                            scheduleRestart(computeRestartDelayMs(SpeechRecognizer.ERROR_NO_MATCH, 1))
                        }
                    } else {
                        _isReady.value = false
                        _isListening.value = false
                    }
                } else if (_continuousMode.value && handsFreeProvider()) {
                    if (isExternalMediaActive()) {
                        lastMediaActiveAtMs = System.currentTimeMillis()
                        enterPausedForMediaState()
                    } else {
                        consecutiveSilenceCount += 1
                        scheduleRestart(computeRestartDelayMs(SpeechRecognizer.ERROR_NO_MATCH, consecutiveSilenceCount))
                    }
                } else {
                    restoreRecognizerStreams()
                    _isReady.value = false
                    _isListening.value = false
                    _error.value = "Didn't catch that. Tap mic to try again."
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!recognizerActive) return
                val snippet = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                    .orEmpty()
                if (snippet.isNotEmpty()) {
                    consecutiveSilenceCount = 0
                    lastPartialText = snippet
                    _partialText.value = snippet
                }
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                if (!recognizerActive) return
                val candidates = segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = candidates
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { lastPartialText.trim() }
                lastPartialText = ""
                _partialText.value = ""
                if (spoken.isEmpty()) return

                consecutiveSilenceCount = 0
                consecutiveFatalErrors = 0
                _error.value = null
                // Keep the single segmented mic session OPEN and auto-send the utterance!
                onFinalResult(spoken)
                if (isEchoBlockedProvider()) {
                    pauseForTtsIfActive()
                } else if (isExternalMediaActive()) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                    enterPausedForMediaState()
                }
            }

            override fun onEndOfSegmentedSession() {
                if (!recognizerActive) return
                recognizerActive = false
                currentSessionSegmented = false
                _micLevel.value = 0f
                lastPartialText = ""
                _partialText.value = ""
                if (_continuousMode.value && handsFreeProvider()) {
                    when {
                        isEchoBlockedProvider() -> {
                            restoreRecognizerStreams()
                            scheduleRestart(TTS_WAIT_POLL_MS)
                        }
                        isExternalMediaActive() -> {
                            lastMediaActiveAtMs = System.currentTimeMillis()
                            enterPausedForMediaState()
                        }
                        else -> scheduleRestart(POST_RESULT_RESTART_MS)
                    }
                } else {
                    restoreRecognizerStreams()
                    _isReady.value = false
                    _isListening.value = false
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun handleFinalSpokenText(spoken: String) {
        val wasManualOverride = manualOverrideDuringMedia
        val restoreContinuous = if (wasManualOverride) {
            resumeContinuousAfterManual && handsFreeProvider()
        } else {
            _continuousMode.value && handsFreeProvider()
        }
        manualOverrideDuringMedia = false
        resumeContinuousAfterManual = false

        if (!restoreContinuous || wasManualOverride) {
            restoreRecognizerStreams()
            _isReady.value = false
            _isListening.value = false
        }
        onFinalResult(spoken)
        if (restoreContinuous) {
            _continuousMode.value = true
            registerPlaybackCallbackIfNeeded()
            when {
                isEchoBlockedProvider() -> {
                    restoreRecognizerStreams()
                    scheduleRestart(TTS_WAIT_POLL_MS)
                }
                isExternalMediaActive() -> {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                    enterPausedForMediaState()
                }
                else -> {
                    _isPausedForMedia.value = false
                    scheduleRestart(POST_RESULT_RESTART_MS)
                }
            }
        }
    }

    private fun muteRecognizerBeepsTemporarily() {
        val am = audioManager ?: return
        mainHandler.removeCallbacks(unmuteRunnable)
        try {
            val allowMuteMusic = shouldMuteMusicStream(
                isMusicActive = isMusicActiveSafe(),
                isTtsSpeaking = isEchoBlockedProvider(),
                nowMs = System.currentTimeMillis(),
                lastMediaActiveAtMs = lastMediaActiveAtMs
            )
            if (allowMuteMusic && !mutedMusic) {
                if (!isStreamMutedSafe(am, AudioManager.STREAM_MUSIC)) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                    mutedMusic = true
                }
            }
            if (!mutedNotification && !isStreamMutedSafe(am, AudioManager.STREAM_NOTIFICATION)) {
                am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
                mutedNotification = true
            }
            if (!mutedSystem && !isStreamMutedSafe(am, AudioManager.STREAM_SYSTEM)) {
                am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
                mutedSystem = true
            }
        } catch (_: SecurityException) {
            // DND access restrictions on some devices block muting notification/system streams.
        } catch (_: Exception) {
        }
        mainHandler.postDelayed(unmuteRunnable, UNMUTE_FALLBACK_MS)
    }

    private fun restoreRecognizerStreams() {
        val am = audioManager ?: return
        if (mutedMusic) {
            try {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) {
            }
            mutedMusic = false
        }
        if (mutedNotification) {
            try {
                am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) {
            }
            mutedNotification = false
        }
        if (mutedSystem) {
            try {
                am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) {
            }
            mutedSystem = false
        }
    }

    private fun isStreamMutedSafe(am: AudioManager, streamType: Int): Boolean {
        return try {
            am.isStreamMute(streamType)
        } catch (_: Exception) {
            false
        }
    }

    private fun isMusicActiveSafe(): Boolean {
        return try {
            audioManager?.isMusicActive == true
        } catch (_: Exception) {
            false
        }
    }

    private fun isInCallAudioMode(): Boolean {
        return try {
            val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
        } catch (_: Exception) {
            false
        }
    }

    private fun isExternalMediaActive(): Boolean {
        return shouldYieldMicForMedia(
            isTtsSpeaking = isEchoBlockedProvider(),
            isMusicActive = isMusicActiveSafe(),
            isInCallMode = isInCallAudioMode()
        )
    }

    private fun registerPlaybackCallbackIfNeeded() {
        if (playbackCallbackRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioPlaybackCallback != null) {
            try {
                audioManager?.registerAudioPlaybackCallback(audioPlaybackCallback, mainHandler)
                playbackCallbackRegistered = true
            } catch (_: Exception) {
            }
        }
    }

    private fun unregisterPlaybackCallback() {
        if (!playbackCallbackRegistered) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioPlaybackCallback != null) {
            try {
                audioManager?.unregisterAudioPlaybackCallback(audioPlaybackCallback)
            } catch (_: Exception) {
            }
        }
        playbackCallbackRegistered = false
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun shouldRecreateRecognizer(errorCode: Int): Boolean {
        val isServerDisconnected = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            errorCode == ERROR_SERVER_DISCONNECTED
        return errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
            errorCode == SpeechRecognizer.ERROR_CLIENT ||
            errorCode == SpeechRecognizer.ERROR_AUDIO ||
            isServerDisconnected
    }

    private fun mapError(code: Int): String {
        return when (code) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic and speak clearly."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap mic to try again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
            SpeechRecognizer.ERROR_AUDIO -> "Audio input error. Close other mic apps and retry."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Internet required for Google voice typing."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy. Wait a second and tap again."
            SpeechRecognizer.ERROR_CLIENT -> "Voice session interrupted. Tap mic to retry."
            else -> "Voice input failed (code $code)."
        }
    }

    companion object {
        private const val ERROR_SERVER_DISCONNECTED = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
        private const val POST_RESULT_RESTART_MS = 650L
        private const val TTS_WAIT_POLL_MS = 450L
        private const val MEDIA_CALLBACK_DEBOUNCE_MS = 180L
        private const val MEDIA_CHECK_POLL_MS = 2000L
        private const val MEDIA_RESUME_DEBOUNCE_MS = 3_500L
        private const val MUSIC_MUTE_COOLDOWN_MS = 3_000L
        private const val FATAL_ERROR_RETRY_MS = 1400L
        private const val NETWORK_ERROR_RETRY_MS = 2500L
        private const val UNMUTE_AFTER_READY_MS = 500L
        private const val UNMUTE_AFTER_STOP_MS = 260L
        private const val UNMUTE_FALLBACK_MS = 1600L
        private const val MAX_CONSECUTIVE_FATAL_ERRORS = 3

        internal fun shouldMuteMusicStream(
            isMusicActive: Boolean,
            isTtsSpeaking: Boolean,
            nowMs: Long,
            lastMediaActiveAtMs: Long,
            cooldownMs: Long = MUSIC_MUTE_COOLDOWN_MS
        ): Boolean {
            if (isMusicActive || isTtsSpeaking) return false
            if (lastMediaActiveAtMs > 0L && (nowMs - lastMediaActiveAtMs) < cooldownMs) return false
            return true
        }

        internal fun shouldUseOnDeviceSegmented(
            sdkInt: Int,
            isContinuous: Boolean,
            isOnDeviceAvailable: Boolean,
            languageTag: String,
            unavailableOnDeviceLangs: Set<String>
        ): Boolean {
            if (!isContinuous) return false
            if (sdkInt < Build.VERSION_CODES.TIRAMISU) return false
            if (!isOnDeviceAvailable) return false
            return languageTag.lowercase(Locale.ROOT) !in unavailableOnDeviceLangs
        }

        internal fun isLanguageUnavailableError(errorCode: Int): Boolean {
            return errorCode == ERROR_LANGUAGE_NOT_SUPPORTED ||
                errorCode == ERROR_LANGUAGE_UNAVAILABLE
        }

        internal fun shouldYieldMicForMedia(
            isTtsSpeaking: Boolean,
            isMusicActive: Boolean,
            isInCallMode: Boolean
        ): Boolean {
            if (isInCallMode) return true
            if (isTtsSpeaking) return false
            return isMusicActive
        }

        internal fun computeMediaResumeWaitMs(
            nowMs: Long,
            lastMediaActiveAtMs: Long,
            settleMs: Long = MEDIA_RESUME_DEBOUNCE_MS
        ): Long {
            if (lastMediaActiveAtMs <= 0L) return 0L
            val elapsed = nowMs - lastMediaActiveAtMs
            return (settleMs - elapsed).coerceAtLeast(0L)
        }

        internal fun resolveLanguageTag(
            mode: VoiceLanguageMode,
            defaultLocaleTag: String
        ): String {
            if (mode == VoiceLanguageMode.AUTO) {
                val lower = defaultLocaleTag.trim().lowercase(Locale.ROOT)
                return when {
                    lower.startsWith("hi") -> "hi-IN"
                    lower.startsWith("en-in") -> "en-IN"
                    lower.startsWith("en") -> "en-IN"
                    else -> defaultLocaleTag.trim().ifEmpty { "en-IN" }
                }
            }
            return mode.languageTag.ifEmpty { "en-IN" }
        }

        internal fun isTransientSilenceError(errorCode: Int): Boolean {
            return errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
        }

        internal fun computeRestartDelayMs(errorCode: Int, consecutiveSilenceCount: Int): Long {
            return when {
                isTransientSilenceError(errorCode) -> {
                    val extra = (consecutiveSilenceCount.coerceAtLeast(1) - 1) * 350L
                    (750L + extra).coerceAtMost(2200L)
                }
                errorCode == SpeechRecognizer.ERROR_NETWORK ||
                    errorCode == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> NETWORK_ERROR_RETRY_MS
                else -> FATAL_ERROR_RETRY_MS
            }
        }
    }
}
