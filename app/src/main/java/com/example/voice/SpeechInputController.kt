package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.VoiceLanguageMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Pure offline Whisper Small (INT8) continuous speech controller using AudioRecord + adaptive RMS VAD.
 *
 * - Zero Google SpeechRecognizer dependency and zero system beep sounds.
 * - Keeps a 350ms pre-roll ring buffer so the first syllable is never clipped.
 * - Automatically releases the mic when external video/music/calls play, and resumes ~3.5s after they end.
 */
class SpeechInputController(
    private val context: Context,
    private val modelManager: WhisperModelManager,
    private val handsFreeProvider: () -> Boolean = { true },
    private val isEchoBlockedProvider: () -> Boolean = { false },
    private val voiceLanguageProvider: () -> VoiceLanguageMode = { VoiceLanguageMode.AUTO },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)
    private val engine = WhisperOnDeviceEngine()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var captureJob: Job? = null
    private var decodeJob: Job? = null
    private var mediaMonitorJob: Job? = null
    private var decodeChannel = Channel<DecodeRequest>(capacity = 4)

    @Volatile
    private var isRecordingActive = false
    @Volatile
    private var manualOverrideDuringMedia = false
    @Volatile
    private var resumeContinuousAfterManual = false
    @Volatile
    private var lastMediaActiveAtMs = 0L
    @Volatile
    private var playbackCallbackRegistered = false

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

    private data class DecodeRequest(
        val samples: FloatArray,
        val languageCode: String,
        val wasManualOverride: Boolean,
        val restoreContinuous: Boolean
    )

    private val audioPlaybackCallback: AudioManager.AudioPlaybackCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>?) {
                    if (!_continuousMode.value || manualOverrideDuringMedia) return
                    val hasMediaUsage = configs?.any { cfg ->
                        val usage = cfg.audioAttributes?.usage
                        usage == AudioAttributes.USAGE_MEDIA ||
                            usage == AudioAttributes.USAGE_GAME ||
                            usage == AudioAttributes.USAGE_VOICE_COMMUNICATION
                    } == true
                    if (isExternalMediaActive() || (isRecordingActive && hasMediaUsage && !isEchoBlockedProvider())) {
                        lastMediaActiveAtMs = System.currentTimeMillis()
                        mainHandler.post {
                            if (_continuousMode.value && !manualOverrideDuringMedia && !isEchoBlockedProvider()) {
                                enterPausedForMediaState()
                            }
                        }
                    }
                }
            }
        } else {
            null
        }

    fun toggleListening() {
        mainHandler.post {
            if (_isPausedForMedia.value && !isRecordingActive) {
                startManualOverrideUtterance()
            } else if (isRecordingActive || _continuousMode.value || _isListening.value) {
                stopListeningInternal(unloadModel = false)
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
                failWithoutLoop("Microphone permission required.")
                return@post
            }
            if (!modelManager.isModelReady()) {
                failWithoutLoop(MISSING_MODEL_MESSAGE)
                return@post
            }
            if (!handsFreeProvider()) {
                if (startImmediately) {
                    startListeningInternal(continuous = false)
                }
                return@post
            }
            if (_continuousMode.value && (isRecordingActive || _isPausedForMedia.value)) {
                return@post
            }
            startListeningInternal(continuous = true)
        }
    }

    fun startSingleUtterance() {
        mainHandler.post {
            startListeningInternal(continuous = false)
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            stopListeningInternal(unloadModel = false)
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
     * Kept for SkyPilotApp API compatibility: while TTS speaks, the AudioRecord loop
     * automatically ignores microphone frames without closing the continuous session.
     */
    fun pauseForTtsIfActive() {
        _partialText.value = ""
        _micLevel.value = 0f
    }

    fun onModelDeleted() {
        mainHandler.post {
            stopListeningInternal(unloadModel = true)
        }
    }

    fun release() {
        mainHandler.post {
            stopListeningInternal(unloadModel = true)
        }
    }

    private fun startListeningInternal(continuous: Boolean) {
        if (!hasMicPermission()) {
            failWithoutLoop("Microphone permission required.")
            return
        }
        val paths = modelManager.getReadyPaths()
        if (paths == null) {
            failWithoutLoop(MISSING_MODEL_MESSAGE)
            return
        }

        stopCaptureOnly()
        manualOverrideDuringMedia = false
        resumeContinuousAfterManual = false
        _continuousMode.value = continuous
        _error.value = null

        if (continuous) {
            registerPlaybackCallbackIfNeeded()
            startMediaMonitor()
            if (isExternalMediaActive()) {
                lastMediaActiveAtMs = System.currentTimeMillis()
                enterPausedForMediaState()
                return
            }
        } else {
            unregisterPlaybackCallback()
            stopMediaMonitor()
        }

        _isPausedForMedia.value = false
        _isListening.value = true
        _isReady.value = false
        _partialText.value = "Loading Whisper Small..."
        ensureDecodeWorker()
        startAudioCapture(paths = paths, singleUtterance = !continuous)
    }

    private fun startManualOverrideUtterance() {
        if (!hasMicPermission()) {
            failWithoutLoop("Microphone permission required.")
            return
        }
        val paths = modelManager.getReadyPaths()
        if (paths == null) {
            failWithoutLoop(MISSING_MODEL_MESSAGE)
            return
        }
        stopCaptureOnly()
        resumeContinuousAfterManual = _continuousMode.value && handsFreeProvider()
        manualOverrideDuringMedia = true
        _isPausedForMedia.value = false
        _error.value = null
        _isListening.value = true
        _isReady.value = false
        _partialText.value = "Listening..."
        ensureDecodeWorker()
        startAudioCapture(paths = paths, singleUtterance = true)
    }

    private fun enterPausedForMediaState() {
        stopCaptureOnly()
        _isPausedForMedia.value = true
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        _error.value = null
        startMediaMonitor()
    }

    private fun stopListeningInternal(unloadModel: Boolean) {
        _continuousMode.value = false
        manualOverrideDuringMedia = false
        resumeContinuousAfterManual = false
        lastMediaActiveAtMs = 0L
        unregisterPlaybackCallback()
        stopMediaMonitor()
        stopCaptureOnly()
        decodeJob?.cancel()
        decodeJob = null
        decodeChannel.close()
        decodeChannel = Channel(capacity = 4)
        if (unloadModel) {
            ioScope.launch { engine.release() }
        }
        _isPausedForMedia.value = false
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
    }

    private fun stopCaptureOnly() {
        isRecordingActive = false
        captureJob?.cancel()
        captureJob = null
        _micLevel.value = 0f
    }

    private fun failWithoutLoop(message: String) {
        stopListeningInternal(unloadModel = false)
        _error.value = message
    }

    private fun ensureDecodeWorker() {
        if (decodeJob?.isActive == true) return
        val channel = decodeChannel
        decodeJob = ioScope.launch {
            for (req in channel) {
                val paths = modelManager.getReadyPaths()
                if (paths == null) {
                    mainScope.launch { failWithoutLoop(MISSING_MODEL_MESSAGE) }
                    return@launch
                }
                val loaded = engine.ensureLoaded(paths, req.languageCode)
                if (!loaded) {
                    mainScope.launch { failWithoutLoop("Failed to load Whisper Small on this device.") }
                    return@launch
                }
                mainScope.launch {
                    if (_isListening.value || req.wasManualOverride) {
                        _partialText.value = "Transcribing..."
                    }
                }
                val text = engine.transcribe(req.samples, SAMPLE_RATE)
                mainScope.launch {
                    _partialText.value = ""
                    if (text.isNotBlank()) {
                        onFinalResult(text)
                    }
                    if (req.wasManualOverride) {
                        manualOverrideDuringMedia = false
                        val restore = req.restoreContinuous && handsFreeProvider()
                        resumeContinuousAfterManual = false
                        if (restore) {
                            _continuousMode.value = true
                            registerPlaybackCallbackIfNeeded()
                            if (isExternalMediaActive()) {
                                lastMediaActiveAtMs = System.currentTimeMillis()
                                enterPausedForMediaState()
                            } else {
                                startListeningInternal(continuous = true)
                            }
                        } else {
                            _isListening.value = false
                            _isReady.value = false
                        }
                    } else if (!_continuousMode.value) {
                        _isListening.value = false
                        _isReady.value = false
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture(paths: WhisperModelPaths, singleUtterance: Boolean) {
        isRecordingActive = true
        captureJob = ioScope.launch {
            val langCode = WhisperModelManager.whisperLanguageCode(voiceLanguageProvider())
            val loaded = engine.ensureLoaded(paths, langCode)
            if (!loaded) {
                mainScope.launch { failWithoutLoop("Failed to load Whisper Small. Check free RAM/storage.") }
                return@launch
            }
            if (!isActive || !isRecordingActive) return@launch

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 2)
            val bufferBytes = maxOf(minBuf, SAMPLE_RATE * 2) // ~1s hardware buffer

            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            } catch (e: Exception) {
                mainScope.launch { failWithoutLoop(e.message ?: "Unable to open microphone.") }
                return@launch
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                try {
                    record.release()
                } catch (_: Exception) {
                }
                mainScope.launch { failWithoutLoop("Microphone initialization failed.") }
                return@launch
            }

            try {
                record.startRecording()
                mainScope.launch {
                    if (isRecordingActive) {
                        _isReady.value = true
                        _partialText.value = ""
                    }
                }

                val pcmFrame = ShortArray(FRAME_SIZE)
                val preRollFrames = ArrayDeque<FloatArray>(PRE_ROLL_FRAMES)
                val speechSamples = ArrayList<Float>(SAMPLE_RATE * 6)
                var noiseFloor = INITIAL_NOISE_FLOOR
                var inSpeech = false
                var speechTriggerCount = 0
                var silenceFrames = 0
                var speechFrames = 0

                while (isActive && isRecordingActive) {
                    // Check external media/call state continuously
                    if (!manualOverrideDuringMedia && _continuousMode.value && isExternalMediaActive()) {
                        lastMediaActiveAtMs = System.currentTimeMillis()
                        mainScope.launch {
                            if (_continuousMode.value && !manualOverrideDuringMedia) {
                                enterPausedForMediaState()
                            }
                        }
                        break
                    }

                    val read = record.read(pcmFrame, 0, pcmFrame.size)
                    if (read <= 0) {
                        delay(15L)
                        continue
                    }

                    // Discard frames while app's own TTS speaks to avoid self-echo
                    if (isEchoBlockedProvider()) {
                        inSpeech = false
                        speechTriggerCount = 0
                        silenceFrames = 0
                        speechFrames = 0
                        speechSamples.clear()
                        preRollFrames.clear()
                        _micLevel.value = 0f
                        continue
                    }

                    val floatFrame = FloatArray(read)
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val v = pcmFrame[i] / 32768.0f
                        floatFrame[i] = v
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    val threshold = computeVadThreshold(noiseFloor)

                    if (!inSpeech) {
                        // Slowly track ambient noise floor during quiet moments
                        noiseFloor = updateNoiseFloor(noiseFloor, rms)
                        preRollFrames.addLast(floatFrame)
                        while (preRollFrames.size > PRE_ROLL_FRAMES) {
                            preRollFrames.removeFirst()
                        }
                        _micLevel.value = (rms * 7f).coerceIn(0.02f, 0.35f)

                        if (rms >= threshold) {
                            speechTriggerCount += 1
                            if (speechTriggerCount >= SPEECH_START_FRAMES) {
                                inSpeech = true
                                speechTriggerCount = 0
                                silenceFrames = 0
                                speechFrames = 0
                                speechSamples.clear()
                                preRollFrames.forEach { chunk ->
                                    for (s in chunk) speechSamples.add(s)
                                    speechFrames += 1
                                }
                                preRollFrames.clear()
                                mainScope.launch {
                                    if (isRecordingActive) _partialText.value = "Listening..."
                                }
                            }
                        } else {
                            speechTriggerCount = 0
                        }
                    } else {
                        for (s in floatFrame) speechSamples.add(s)
                        speechFrames += 1
                        _micLevel.value = (rms * 10f).coerceIn(0.15f, 1f)

                        if (rms < threshold * 0.85f) {
                            silenceFrames += 1
                        } else {
                            silenceFrames = 0
                        }

                        val hitSilenceEnd = silenceFrames >= SILENCE_END_FRAMES
                        val hitMaxDuration = speechFrames >= MAX_SEGMENT_FRAMES
                        if (hitSilenceEnd || hitMaxDuration) {
                            val totalMs = speechFrames * FRAME_MS
                            val captured = if (totalMs >= MIN_SPEECH_MS) {
                                speechSamples.toFloatArray()
                            } else {
                                null
                            }
                            inSpeech = false
                            silenceFrames = 0
                            speechFrames = 0
                            speechSamples.clear()
                            preRollFrames.clear()
                            _micLevel.value = 0f

                            if (captured != null) {
                                val currentLang = WhisperModelManager.whisperLanguageCode(voiceLanguageProvider())
                                val wasManual = manualOverrideDuringMedia
                                val restoreCont = resumeContinuousAfterManual
                                decodeChannel.trySend(
                                    DecodeRequest(
                                        samples = captured,
                                        languageCode = currentLang,
                                        wasManualOverride = wasManual,
                                        restoreContinuous = restoreCont
                                    )
                                )
                                if (singleUtterance) {
                                    isRecordingActive = false
                                    mainScope.launch { _isReady.value = false }
                                    break
                                }
                            } else {
                                mainScope.launch {
                                    if (isRecordingActive) _partialText.value = ""
                                }
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
            } catch (e: Exception) {
                mainScope.launch {
                    if (_continuousMode.value && !isExternalMediaActive()) {
                        _error.value = e.message ?: "Audio capture interrupted."
                    }
                }
            } finally {
                try {
                    record.stop()
                } catch (_: Exception) {
                }
                try {
                    record.release()
                } catch (_: Exception) {
                }
                isRecordingActive = false
                _micLevel.value = 0f
            }
        }
    }

    private fun startMediaMonitor() {
        if (mediaMonitorJob?.isActive == true) return
        mediaMonitorJob = mainScope.launch {
            while (isActive && _continuousMode.value) {
                delay(MEDIA_CHECK_POLL_MS)
                if (!_continuousMode.value || manualOverrideDuringMedia) continue
                if (isExternalMediaActive()) {
                    lastMediaActiveAtMs = System.currentTimeMillis()
                    if (isRecordingActive || !_isPausedForMedia.value) {
                        enterPausedForMediaState()
                    }
                } else if (_isPausedForMedia.value) {
                    val waitMs = computeMediaResumeWaitMs(
                        nowMs = System.currentTimeMillis(),
                        lastMediaActiveAtMs = lastMediaActiveAtMs
                    )
                    if (waitMs == 0L && modelManager.isModelReady() && hasMicPermission()) {
                        startListeningInternal(continuous = true)
                    }
                }
            }
        }
    }

    private fun stopMediaMonitor() {
        mediaMonitorJob?.cancel()
        mediaMonitorJob = null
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

    companion object {
        const val SAMPLE_RATE = WhisperOnDeviceEngine.SAMPLE_RATE
        private const val FRAME_MS = 32
        private const val FRAME_SIZE = (SAMPLE_RATE * FRAME_MS) / 1000 // 512 samples
        private const val PRE_ROLL_FRAMES = 11 // ~352ms before speech onset
        private const val SPEECH_START_FRAMES = 2 // ~64ms consecutive speech to trigger
        private const val SILENCE_END_FRAMES = 34 // ~1.09s silence ends utterance
        private const val MAX_SEGMENT_FRAMES = 437 // ~14s max utterance chunk
        private const val MIN_SPEECH_MS = 320

        private const val INITIAL_NOISE_FLOOR = 0.012f
        private const val MIN_NOISE_FLOOR = 0.005f
        private const val MAX_NOISE_FLOOR = 0.06f

        private const val MEDIA_CHECK_POLL_MS = 1200L
        private const val MEDIA_RESUME_DEBOUNCE_MS = 3_500L

        const val MISSING_MODEL_MESSAGE = "Download Whisper Small (~376 MB) in Settings to use offline voice."

        internal fun computeVadThreshold(noiseFloor: Float): Float {
            return (noiseFloor * 2.8f).coerceIn(0.022f, 0.14f)
        }

        internal fun updateNoiseFloor(current: Float, rms: Float): Float {
            val blended = current * 0.94f + rms.coerceAtMost(MAX_NOISE_FLOOR) * 0.06f
            return blended.coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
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
    }
}
