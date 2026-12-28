package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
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
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Pure offline AI4Bharat IndicConformer (INT8 NeMo-CTC) speech controller using AudioRecord + adaptive RMS VAD.
 *
 * - Zero Google SpeechRecognizer dependency and zero system beep sounds.
 * - Uses hardware AcousticEchoCanceler + NoiseSuppressor when available, ignores app TTS playback,
 *   and auto-pauses continuous listening during calls or speaker media playback (resuming ~3.5s after it ends).
 * - Stays active when headphones/headsets are connected so listening works without speaker echo.
 * - When Continuous Mic is OFF, runs single-utterance capture on demand.
 */
class SpeechInputController(
    private val context: Context,
    private val modelManager: IndicModelManager,
    private val handsFreeProvider: () -> Boolean = { true },
    private val isEchoBlockedProvider: () -> Boolean = { false },
    private val voiceLanguageProvider: () -> VoiceLanguageMode = { VoiceLanguageMode.AUTO },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)
    private val engine = IndicConformerEngine()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var captureJob: Job? = null
    private var decodeJob: Job? = null
    private var mediaMonitorJob: Job? = null
    private var decodeChannel = Channel<DecodeRequest>(capacity = 4)

    private val captureSessionId = AtomicLong(0L)
    @Volatile
    private var isRecordingActive = false
    @Volatile
    private var manualOverrideDuringCall = false
    @Volatile
    private var resumeContinuousAfterManual = false
    @Volatile
    private var lastMediaActiveAtMs = 0L
    @Volatile
    private var lastEchoBlockedAtMs = 0L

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
        val langMode: VoiceLanguageMode,
        val wasManualOverride: Boolean,
        val restoreContinuous: Boolean
    )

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

    fun enableContinuousListening(
        startImmediately: Boolean = true,
        reportErrors: Boolean = true
    ) {
        mainHandler.post {
            val lang = voiceLanguageProvider()
            if (!hasMicPermission()) {
                if (reportErrors) failWithoutLoop("Microphone permission required.")
                return@post
            }
            if (!modelManager.isModelReady(lang)) {
                if (reportErrors) {
                    failWithoutLoop(modelManager.getMissingModelMessage(lang))
                } else {
                    stopListeningInternal(unloadModel = false)
                }
                return@post
            }
            if (!handsFreeProvider()) {
                if (startImmediately) {
                    startListeningInternal(continuous = false)
                } else {
                    stopListeningInternal(unloadModel = false)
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

    fun onLanguageChanged() {
        mainHandler.post {
            val lang = voiceLanguageProvider()
            if (!isRecordingActive && !_continuousMode.value && !_isListening.value) {
                if (modelManager.isModelReady(lang)) {
                    _error.value = null
                }
                return@post
            }
            val wasContinuous = _continuousMode.value && handsFreeProvider()
            if (!modelManager.isModelReady(lang)) {
                failWithoutLoop(modelManager.getMissingModelMessage(lang))
                return@post
            }
            startListeningInternal(continuous = wasContinuous)
        }
    }

    fun clearError() {
        _error.value = null
    }

    /**
     * While TTS speaks, the AudioRecord loop automatically discards frames
     * without closing the continuous session.
     */
    fun clearUiForTtsIfActive() {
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
        val lang = voiceLanguageProvider()
        if (!hasMicPermission()) {
            failWithoutLoop("Microphone permission required.")
            return
        }
        val paths = modelManager.getReadyPaths(lang)
        if (paths == null) {
            failWithoutLoop(modelManager.getMissingModelMessage(lang))
            return
        }

        val effectiveContinuous = continuous && handsFreeProvider()
        stopCaptureOnly()
        manualOverrideDuringCall = false
        resumeContinuousAfterManual = false
        _continuousMode.value = effectiveContinuous
        _error.value = null

        if (effectiveContinuous) {
            startMediaMonitor()
            if (isExternalMediaActive()) {
                lastMediaActiveAtMs = System.currentTimeMillis()
                enterPausedForMediaState()
                return
            }
        } else {
            stopMediaMonitor()
        }

        _isPausedForMedia.value = false
        _isListening.value = true
        _isReady.value = false
        _partialText.value = "Loading ${IndicModelManager.languageDisplayName(paths.langCode)}..."
        ensureDecodeWorker()
        startAudioCapture(paths = paths, singleUtterance = !effectiveContinuous)
    }

    private fun startManualOverrideUtterance() {
        val lang = voiceLanguageProvider()
        if (!hasMicPermission()) {
            failWithoutLoop("Microphone permission required.")
            return
        }
        val paths = modelManager.getReadyPaths(lang)
        if (paths == null) {
            failWithoutLoop(modelManager.getMissingModelMessage(lang))
            return
        }
        stopCaptureOnly()
        resumeContinuousAfterManual = _continuousMode.value && handsFreeProvider()
        manualOverrideDuringCall = true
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
        manualOverrideDuringCall = false
        resumeContinuousAfterManual = false
        lastMediaActiveAtMs = 0L
        lastEchoBlockedAtMs = 0L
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
        captureSessionId.incrementAndGet()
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
                val paths = modelManager.getReadyPaths(req.langMode)
                if (paths == null) {
                    val msg = modelManager.getMissingModelMessage(req.langMode)
                    mainScope.launch { failWithoutLoop(msg) }
                    return@launch
                }
                val loaded = engine.ensureLoaded(paths)
                if (!loaded) {
                    mainScope.launch { failWithoutLoop("Failed to load ${IndicModelManager.languageDisplayName(paths.langCode)} model.") }
                    return@launch
                }
                mainScope.launch {
                    if (_isListening.value || req.wasManualOverride) {
                        _partialText.value = "Transcribing..."
                    }
                }
                val text = engine.transcribe(req.samples, SAMPLE_RATE)
                if (!isActive) return@launch
                mainScope.launch {
                    _partialText.value = ""
                    if (text.isNotBlank()) {
                        onFinalResult(text)
                    }
                    if (req.wasManualOverride) {
                        manualOverrideDuringCall = false
                        val restore = req.restoreContinuous && handsFreeProvider()
                        resumeContinuousAfterManual = false
                        if (restore) {
                            _continuousMode.value = true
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
                    } else if (!_continuousMode.value || !handsFreeProvider()) {
                        _continuousMode.value = false
                        _isListening.value = false
                        _isReady.value = false
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture(paths: IndicModelPaths, singleUtterance: Boolean) {
        val sessionId = captureSessionId.incrementAndGet()
        isRecordingActive = true
        captureJob = ioScope.launch {
            val loaded = engine.ensureLoaded(paths)
            if (!loaded) {
                mainScope.launch {
                    if (captureSessionId.get() == sessionId) {
                        failWithoutLoop("Failed to load ${IndicModelManager.languageDisplayName(paths.langCode)} model.")
                    }
                }
                return@launch
            }
            if (!isActive || !isRecordingActive || captureSessionId.get() != sessionId) return@launch

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_SIZE * 2)
            val bufferBytes = maxOf(minBuf, SAMPLE_RATE * 2)

            val record = createAudioRecordWithFallback(bufferBytes)
            if (record == null) {
                mainScope.launch { failWithoutLoop("Microphone initialization failed.") }
                return@launch
            }

            var echoCanceler: AcousticEchoCanceler? = null
            var noiseSuppressor: NoiseSuppressor? = null
            try {
                echoCanceler = try {
                    if (AcousticEchoCanceler.isAvailable()) {
                        AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
                    } else {
                        null
                    }
                } catch (_: Throwable) {
                    null
                }
                noiseSuppressor = try {
                    if (NoiseSuppressor.isAvailable()) {
                        NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
                    } else {
                        null
                    }
                } catch (_: Throwable) {
                    null
                }
                record.startRecording()
                mainScope.launch {
                    if (isRecordingActive) {
                        _isReady.value = true
                        _partialText.value = ""
                    }
                }

                val pcmFrame = ShortArray(FRAME_SIZE)
                val preRollFrames = ArrayDeque<FloatArray>(PRE_ROLL_FRAMES)
                val speechSamples = ArrayList<Float>(SAMPLE_RATE * 5)
                val bandFilter = SpeechBandFilter()
                var noiseFloor = INITIAL_NOISE_FLOOR
                var inSpeech = false
                var speechTriggerCount = 0
                var speechMissCount = 0
                var silenceFrames = 0
                var speechFrames = 0
                var preRollAdded = 0
                var activeSpeechFrames = 0
                var peakSpeechRms = 0f
                var idleFrames = 0
                var lastExternalCheckMs = 0L
                var sustainedMediaHits = 0

                while (isActive && isRecordingActive) {
                    val nowCheckMs = System.currentTimeMillis()
                    if (!manualOverrideDuringCall && _continuousMode.value &&
                        (nowCheckMs - lastExternalCheckMs >= MEDIA_CHECK_POLL_MS)
                    ) {
                        lastExternalCheckMs = nowCheckMs
                        if (isInCallAudioMode()) {
                            lastMediaActiveAtMs = nowCheckMs
                            mainScope.launch {
                                if (captureSessionId.get() == sessionId &&
                                    _continuousMode.value && !manualOverrideDuringCall
                                ) {
                                    enterPausedForMediaState()
                                }
                            }
                            break
                        }
                        if (isSpeakerMediaActiveNow(nowCheckMs)) {
                            sustainedMediaHits += 1
                            if (sustainedMediaHits >= MEDIA_CONFIRM_POLLS) {
                                lastMediaActiveAtMs = nowCheckMs
                                mainScope.launch {
                                    if (captureSessionId.get() == sessionId &&
                                        _continuousMode.value && !manualOverrideDuringCall
                                    ) {
                                        enterPausedForMediaState()
                                    }
                                }
                                break
                            }
                        } else {
                            sustainedMediaHits = 0
                        }
                    }

                    val read = record.read(pcmFrame, 0, pcmFrame.size)
                    if (read <= 0) {
                        delay(15L)
                        continue
                    }

                    // Discard frames while app's own TTS speaks to prevent self-echo
                    if (isEchoBlockedProvider()) {
                        lastEchoBlockedAtMs = System.currentTimeMillis()
                        bandFilter.reset()
                        inSpeech = false
                        speechTriggerCount = 0
                        speechMissCount = 0
                        silenceFrames = 0
                        speechFrames = 0
                        preRollAdded = 0
                        activeSpeechFrames = 0
                        peakSpeechRms = 0f
                        speechSamples.clear()
                        preRollFrames.clear()
                        _micLevel.value = 0f
                        continue
                    }

                    val floatFrame = FloatArray(read)
                    for (i in 0 until read) {
                        floatFrame[i] = pcmFrame[i] / 32768.0f
                    }
                    val metrics = bandFilter.analyze(floatFrame)
                    val threshold = computeVadThreshold(noiseFloor)
                    val voiceLike = isVoiceLikeFrame(metrics, threshold)

                    if (!inSpeech) {
                        if (!voiceLike) {
                            noiseFloor = updateNoiseFloor(noiseFloor, metrics.speechRms)
                        }
                        preRollFrames.addLast(floatFrame)
                        while (preRollFrames.size > PRE_ROLL_FRAMES) {
                            preRollFrames.removeFirst()
                        }
                        _micLevel.value = (metrics.speechRms * 14f).coerceIn(0.02f, 0.35f)

                        if (voiceLike) {
                            speechMissCount = 0
                            speechTriggerCount += 1
                            peakSpeechRms = maxOf(peakSpeechRms, metrics.speechRms)
                            if (speechTriggerCount >= SPEECH_START_FRAMES) {
                                inSpeech = true
                                idleFrames = 0
                                activeSpeechFrames = speechTriggerCount
                                speechTriggerCount = 0
                                silenceFrames = 0
                                speechFrames = 0
                                speechSamples.clear()
                                preRollAdded = preRollFrames.size
                                preRollFrames.forEach { chunk ->
                                    for (s in chunk) speechSamples.add(s)
                                    speechFrames += 1
                                }
                                preRollFrames.clear()
                                mainScope.launch {
                                    if (isRecordingActive) _partialText.value = "Listening..."
                                }
                            }
                        } else if (speechTriggerCount > 0 && speechMissCount < ONSET_MAX_DIP_FRAMES) {
                            // Allow 1 brief dip so soft consonants at word onset do not abort triggering
                            speechMissCount += 1
                        } else {
                            speechTriggerCount = 0
                            speechMissCount = 0
                            peakSpeechRms = 0f
                            if (singleUtterance) {
                                idleFrames += 1
                                if (idleFrames >= SINGLE_UTTERANCE_IDLE_FRAMES) {
                                    isRecordingActive = false
                                    mainScope.launch {
                                        _isListening.value = false
                                        _isReady.value = false
                                        _partialText.value = ""
                                    }
                                    break
                                }
                            }
                        }
                    } else {
                        for (s in floatFrame) speechSamples.add(s)
                        speechFrames += 1
                        _micLevel.value = (metrics.speechRms * 18f).coerceIn(0.15f, 1f)

                        // Slightly relaxed end-gate preserves soft trailing consonants (s/sh/t)
                        val continuesVoice = metrics.speechRms >= threshold * SPEECH_END_RATIO &&
                            metrics.bandRatio >= MIN_SPEECH_TAIL_BAND_RATIO
                        if (!continuesVoice) {
                            silenceFrames += 1
                        } else {
                            silenceFrames = 0
                            activeSpeechFrames += 1
                            peakSpeechRms = maxOf(peakSpeechRms, metrics.speechRms)
                        }

                        val hitSilenceEnd = silenceFrames >= SILENCE_END_FRAMES
                        val hitMaxDuration = speechFrames >= MAX_SEGMENT_FRAMES
                        if (hitSilenceEnd || hitMaxDuration) {
                            val bodyFrames = (speechFrames - silenceFrames - preRollAdded)
                                .coerceAtLeast(activeSpeechFrames)
                            val captured = if (
                                isUtteranceValid(
                                    activeSpeechFrames = activeSpeechFrames,
                                    bodySpeechFrames = bodyFrames,
                                    peakSpeechRms = peakSpeechRms
                                )
                            ) {
                                speechSamples.toFloatArray()
                            } else {
                                null
                            }
                            inSpeech = false
                            speechTriggerCount = 0
                            speechMissCount = 0
                            silenceFrames = 0
                            speechFrames = 0
                            preRollAdded = 0
                            activeSpeechFrames = 0
                            peakSpeechRms = 0f
                            speechSamples.clear()
                            preRollFrames.clear()
                            _micLevel.value = 0f

                            if (captured != null) {
                                val reqLang = voiceLanguageProvider()
                                val wasManual = manualOverrideDuringCall
                                val restoreCont = resumeContinuousAfterManual
                                decodeChannel.trySend(
                                    DecodeRequest(
                                        samples = captured,
                                        langMode = reqLang,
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
                                if (singleUtterance) {
                                    idleFrames += SILENCE_END_FRAMES
                                    if (idleFrames >= SINGLE_UTTERANCE_IDLE_FRAMES) {
                                        isRecordingActive = false
                                        mainScope.launch {
                                            _isListening.value = false
                                            _isReady.value = false
                                            _partialText.value = ""
                                        }
                                        break
                                    }
                                }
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
                    noiseSuppressor?.release()
                } catch (_: Throwable) {
                }
                try {
                    echoCanceler?.release()
                } catch (_: Throwable) {
                }
                try {
                    record.stop()
                } catch (_: Exception) {
                }
                try {
                    record.release()
                } catch (_: Exception) {
                }
                if (captureSessionId.get() == sessionId) {
                    isRecordingActive = false
                    _micLevel.value = 0f
                }
            }
        }
    }

    private fun startMediaMonitor() {
        if (mediaMonitorJob?.isActive == true) return
        mediaMonitorJob = mainScope.launch {
            var sustainedMediaHits = 0
            while (isActive && _continuousMode.value && handsFreeProvider()) {
                delay(MEDIA_CHECK_POLL_MS)
                if (!_continuousMode.value || !handsFreeProvider() || manualOverrideDuringCall) {
                    sustainedMediaHits = 0
                    continue
                }
                val nowMs = System.currentTimeMillis()
                if (isInCallAudioMode()) {
                    sustainedMediaHits = 0
                    lastMediaActiveAtMs = nowMs
                    if (isRecordingActive || !_isPausedForMedia.value) {
                        enterPausedForMediaState()
                    }
                    continue
                }
                if (isSpeakerMediaActiveNow(nowMs)) {
                    sustainedMediaHits += 1
                    if (_isPausedForMedia.value || sustainedMediaHits >= MEDIA_CONFIRM_POLLS) {
                        lastMediaActiveAtMs = nowMs
                        if (isRecordingActive || !_isPausedForMedia.value) {
                            enterPausedForMediaState()
                        }
                    }
                } else {
                    sustainedMediaHits = 0
                    if (_isPausedForMedia.value) {
                        val waitMs = computeMediaResumeWaitMs(
                            nowMs = nowMs,
                            lastMediaActiveAtMs = lastMediaActiveAtMs
                        )
                        if (waitMs == 0L && modelManager.isModelReady(voiceLanguageProvider()) && hasMicPermission()) {
                            startListeningInternal(continuous = true)
                        }
                    }
                }
            }
        }
    }

    private fun stopMediaMonitor() {
        mediaMonitorJob?.cancel()
        mediaMonitorJob = null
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

    private fun isMusicPlaybackActive(): Boolean {
        return try {
            val am = audioManager ?: return false
            if (!am.isMusicActive) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val configs = am.activePlaybackConfigurations
                if (configs.isNotEmpty()) {
                    return configs.any { isMediaPlaybackUsage(it.audioAttributes?.usage ?: AudioAttributes.USAGE_UNKNOWN) }
                }
                return false
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isHeadsetOutputConnected(): Boolean {
        return try {
            val outputs = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: return false
            outputs.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                    else -> (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && device.type == AudioDeviceInfo.TYPE_USB_HEADSET) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && device.type == AudioDeviceInfo.TYPE_HEARING_AID) ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isSpeakerMediaActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean {
        val ownTtsActive = isEchoBlockedProvider()
        if (ownTtsActive) {
            lastEchoBlockedAtMs = nowMs
        }
        return shouldPauseForExternalAudio(
            isInCallMode = false,
            isMusicActive = isMusicPlaybackActive(),
            isHeadsetConnected = isHeadsetOutputConnected(),
            isOwnTtsActive = ownTtsActive,
            nowMs = nowMs,
            lastOwnTtsActiveAtMs = lastEchoBlockedAtMs
        )
    }

    private fun isExternalMediaActive(): Boolean {
        return isInCallAudioMode() || isSpeakerMediaActiveNow()
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecordWithFallback(bufferBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            } catch (_: Exception) {
                null
            }
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            try {
                candidate?.release()
            } catch (_: Exception) {
            }
        }
        return null
    }

    internal data class SpeechFrameMetrics(
        val rawRms: Float,
        val speechRms: Float,
        val bandRatio: Float,
        val zcr: Float
    )

    internal class SpeechBandFilter {
        private var prevX = 0f
        private var prevHp = 0f
        private var prevBp = 0f

        fun reset() {
            prevX = 0f
            prevHp = 0f
            prevBp = 0f
        }

        fun analyze(frame: FloatArray): SpeechFrameMetrics {
            if (frame.isEmpty()) return SpeechFrameMetrics(0f, 0f, 0f, 0f)
            var rawSq = 0.0
            var speechSq = 0.0
            var zeroCrossings = 0
            var prevSample = frame[0]
            for (i in frame.indices) {
                val x = frame[i]
                rawSq += (x * x).toDouble()
                if (i > 0 && ((prevSample >= 0f && x < 0f) || (prevSample < 0f && x >= 0f))) {
                    zeroCrossings += 1
                }
                prevSample = x
                val hp = VAD_HP_ALPHA * (prevHp + x - prevX)
                prevX = x
                prevHp = hp
                val bp = prevBp + VAD_LP_ALPHA * (hp - prevBp)
                prevBp = bp
                speechSq += (bp * bp).toDouble()
            }
            val rawRms = sqrt(rawSq / frame.size).toFloat()
            val speechRms = sqrt(speechSq / frame.size).toFloat()
            val bandRatio = if (rawRms > 1e-6f) (speechRms / rawRms).coerceIn(0f, 1.5f) else 0f
            val zcr = if (frame.size > 1) zeroCrossings.toFloat() / (frame.size - 1) else 0f
            return SpeechFrameMetrics(
                rawRms = rawRms,
                speechRms = speechRms,
                bandRatio = bandRatio,
                zcr = zcr
            )
        }
    }

    companion object {
        const val SAMPLE_RATE = IndicConformerEngine.SAMPLE_RATE
        private const val FRAME_MS = 32
        private const val FRAME_SIZE = (SAMPLE_RATE * FRAME_MS) / 1000 // 512 samples
        private const val PRE_ROLL_FRAMES = 8 // ~256ms before speech onset without dragging in extra room noise
        private const val SPEECH_START_FRAMES = 4 // ~128ms voice-like frames required to open gate
        private const val ONSET_MAX_DIP_FRAMES = 1 // allow 1 brief consonant dip during onset
        private const val SILENCE_END_FRAMES = 32 // ~1.02s natural pause before finalizing command
        private const val MAX_SEGMENT_FRAMES = 560 // ~17.9s max chunk for detailed multi-step commands
        private const val MIN_SPEECH_MS = 320
        private const val SPEECH_END_RATIO = 0.75f

        private const val VAD_HP_ALPHA = 0.90f // ~260Hz HPF attenuates fan/AC/traffic rumble
        private const val VAD_LP_ALPHA = 0.57f // ~3.4kHz LPF rejects hiss and high-frequency clinks
        private const val MIN_SPEECH_BAND_RATIO = 0.42f
        private const val MIN_SPEECH_TAIL_BAND_RATIO = 0.30f
        private const val MIN_SPEECH_ZCR = 0.012f
        private const val MAX_SPEECH_ZCR = 0.36f
        private const val MIN_UTTERANCE_PEAK_RMS = 0.042f
        private const val MIN_VOICED_RATIO = 0.22f

        private const val INITIAL_NOISE_FLOOR = 0.012f
        private const val MIN_NOISE_FLOOR = 0.008f
        private const val MAX_NOISE_FLOOR = 0.08f

        private const val MEDIA_CHECK_POLL_MS = 1200L
        private const val MEDIA_CONFIRM_POLLS = 2
        private const val MEDIA_RESUME_DEBOUNCE_MS = 3_500L
        private const val TTS_MUSIC_TAIL_GRACE_MS = 3_000L
        private const val SINGLE_UTTERANCE_IDLE_FRAMES = (10_000 / FRAME_MS) // ~10s silence timeout

        internal fun isMediaPlaybackUsage(usage: Int): Boolean {
            return usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
        }

        internal fun computeVadThreshold(noiseFloor: Float): Float {
            return (noiseFloor * 3.0f).coerceIn(0.032f, 0.18f)
        }

        internal fun isVoiceLikeFrame(metrics: SpeechFrameMetrics, threshold: Float): Boolean {
            if (metrics.speechRms < threshold) return false
            if (metrics.bandRatio < MIN_SPEECH_BAND_RATIO) return false
            if (metrics.zcr !in MIN_SPEECH_ZCR..MAX_SPEECH_ZCR) return false
            return true
        }

        internal fun isUtteranceValid(
            activeSpeechFrames: Int,
            bodySpeechFrames: Int,
            peakSpeechRms: Float,
            frameMs: Int = FRAME_MS
        ): Boolean {
            if (activeSpeechFrames * frameMs < MIN_SPEECH_MS) return false
            if (peakSpeechRms < MIN_UTTERANCE_PEAK_RMS) return false
            val voicedRatio = if (bodySpeechFrames > 0) {
                activeSpeechFrames.toFloat() / bodySpeechFrames.toFloat()
            } else {
                0f
            }
            return voicedRatio >= MIN_VOICED_RATIO
        }

        internal fun updateNoiseFloor(current: Float, rms: Float): Float {
            val cappedRms = rms.coerceAtMost(MAX_NOISE_FLOOR)
            val alpha = if (cappedRms < current) 0.08f else 0.04f
            val blended = current * (1f - alpha) + cappedRms * alpha
            return blended.coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
        }

        internal fun shouldYieldMicForCall(isInCallMode: Boolean): Boolean {
            return isInCallMode
        }

        internal fun shouldPauseForExternalAudio(
            isInCallMode: Boolean,
            isMusicActive: Boolean,
            isHeadsetConnected: Boolean,
            isOwnTtsActive: Boolean,
            nowMs: Long,
            lastOwnTtsActiveAtMs: Long,
            ttsTailGraceMs: Long = TTS_MUSIC_TAIL_GRACE_MS
        ): Boolean {
            if (shouldYieldMicForCall(isInCallMode)) return true
            if (!isMusicActive || isHeadsetConnected || isOwnTtsActive) return false
            if (lastOwnTtsActiveAtMs > 0L) {
                val elapsed = nowMs - lastOwnTtsActiveAtMs
                if (elapsed >= 0L && elapsed < ttsTailGraceMs) return false
            }
            return true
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
