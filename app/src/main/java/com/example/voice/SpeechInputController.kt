package com.example.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

class SpeechInputController(
    private val context: Context,
    private val handsFreeProvider: () -> Boolean = { true },
    private val isEchoBlockedProvider: () -> Boolean = { false },
    private val readyModelPathsProvider: () -> VoiceModelPaths? = { null },
    private val voiceLanguageProvider: () -> VoiceLanguageMode = { VoiceLanguageMode.AUTO },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val asrExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SkyPilot-OnDeviceASR").apply { isDaemon = true }
    }
    private val onDeviceEngine = SherpaOnDeviceEngine()

    private var googleRecognizer: SpeechRecognizer? = null

    @Volatile
    private var activeSessionId = 0L

    @Volatile
    private var googleRecognizerActive = false

    private val captureActive = AtomicBoolean(false)
    private val audioRecordInUse = AtomicBoolean(false)

    private var lastPartialText = ""

    private val _continuousMode = MutableStateFlow(false)
    val continuousMode: StateFlow<Boolean> = _continuousMode.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _usingOnDeviceStt = MutableStateFlow(false)
    val usingOnDeviceStt: StateFlow<Boolean> = _usingOnDeviceStt.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val restartCaptureRunnable = Runnable {
        if ((_continuousMode.value || _isListening.value) && !captureActive.get()) {
            startOnDeviceCaptureLoop()
        }
    }

    fun preloadOnDeviceEngine() {
        val paths = readyModelPathsProvider() ?: return
        val language = voiceLanguageProvider()
        asrExecutor.execute {
            val result = onDeviceEngine.ensureLoaded(paths, language)
            mainHandler.post {
                _usingOnDeviceStt.value = result.isSuccess
                if (result.isFailure) {
                    _error.value = result.exceptionOrNull()?.message
                        ?: "Could not load on-device voice model."
                }
            }
        }
    }

    fun unloadOnDeviceEngine() {
        asrExecutor.execute {
            onDeviceEngine.release()
            mainHandler.post {
                _usingOnDeviceStt.value = false
            }
        }
        if (captureActive.get()) {
            stopListeningInternal()
        }
    }

    fun hasReadyOnDeviceModel(): Boolean = readyModelPathsProvider() != null

    fun toggleListening() {
        mainHandler.post {
            if (googleRecognizerActive || captureActive.get() || _continuousMode.value || _isListening.value) {
                stopListeningInternal()
            } else {
                startListeningInternal(enableHandsFree = handsFreeProvider(), startImmediately = true)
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
                _micLevel.value = 0f
                _error.value = "Microphone permission required."
                return@post
            }

            // Never run continuous background ping-pong on Google SpeechRecognizer.
            if (!hasReadyOnDeviceModel()) {
                if (startImmediately) {
                    startSingleGoogleUtterance()
                }
                return@post
            }

            if (!handsFreeProvider()) {
                if (startImmediately) {
                    startListeningInternal(enableHandsFree = false, startImmediately = true)
                }
                return@post
            }

            if (_continuousMode.value && captureActive.get()) {
                return@post
            }
            startListeningInternal(enableHandsFree = true, startImmediately = true)
        }
    }

    fun startSingleUtterance() {
        mainHandler.post {
            if (!hasMicPermission()) {
                _error.value = "Microphone permission required."
                return@post
            }
            if (hasReadyOnDeviceModel()) {
                startListeningInternal(enableHandsFree = false, startImmediately = true)
            } else {
                startSingleGoogleUtterance()
            }
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            stopListeningInternal()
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

    fun release() {
        mainHandler.post {
            stopListeningInternal()
            destroyGoogleRecognizer()
        }
        asrExecutor.execute {
            onDeviceEngine.release()
        }
        asrExecutor.shutdown()
    }

    private fun startListeningInternal(enableHandsFree: Boolean, startImmediately: Boolean) {
        if (!hasMicPermission()) {
            _continuousMode.value = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            _error.value = "Microphone permission required."
            return
        }

        val modelPaths = readyModelPathsProvider()
        if (modelPaths == null) {
            if (startImmediately) {
                startSingleGoogleUtterance()
            }
            return
        }

        mainHandler.removeCallbacks(restartCaptureRunnable)
        destroyGoogleRecognizer()
        googleRecognizerActive = false

        _continuousMode.value = enableHandsFree
        _error.value = null
        _usingOnDeviceStt.value = true

        if (!onDeviceEngine.isLoaded) {
            _isListening.value = true
            _isReady.value = false
            _partialText.value = "Loading on-device voice…"
            val lang = voiceLanguageProvider()
            asrExecutor.execute {
                val res = onDeviceEngine.ensureLoaded(modelPaths, lang)
                mainHandler.post {
                    if (!_isListening.value && !_continuousMode.value) return@post
                    if (res.isSuccess) {
                        _partialText.value = ""
                        startOnDeviceCaptureLoop()
                    } else {
                        _partialText.value = ""
                        _continuousMode.value = false
                        _isListening.value = false
                        _isReady.value = false
                        _usingOnDeviceStt.value = false
                        _error.value = res.exceptionOrNull()?.message ?: "Failed to load voice model."
                    }
                }
            }
        } else {
            startOnDeviceCaptureLoop()
        }
    }

    private fun startOnDeviceCaptureLoop() {
        if (!hasMicPermission()) {
            stopListeningInternal()
            _error.value = "Microphone permission required."
            return
        }
        if (captureActive.get() || audioRecordInUse.get()) {
            mainHandler.removeCallbacks(restartCaptureRunnable)
            mainHandler.postDelayed(restartCaptureRunnable, 60L)
            return
        }

        val sessionId = activeSessionId + 1L
        activeSessionId = sessionId
        _error.value = null
        _partialText.value = ""
        _isListening.value = true
        _isReady.value = true
        _usingOnDeviceStt.value = true
        _micLevel.value = 0.04f

        captureActive.set(true)
        Thread(
            { runPersistentAudioLoop(sessionId) },
            "SkyPilot-OnDeviceMic-$sessionId"
        ).apply {
            isDaemon = true
            start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun runPersistentAudioLoop(sessionId: Long) {
        val record = createAudioRecord()
        if (record == null) {
            captureActive.set(false)
            mainHandler.post {
                if (activeSessionId == sessionId) {
                    _continuousMode.value = false
                    _isListening.value = false
                    _isReady.value = false
                    _micLevel.value = 0f
                    _error.value = "Microphone busy. Close other mic apps and retry."
                }
            }
            return
        }

        audioRecordInUse.set(true)
        val segmenter = SpeechSegmenter(sampleRateHz = SAMPLE_RATE_HZ, frameSamples = FRAME_SAMPLES)
        var readFailed = false
        var wasSpeechActive = false

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                readFailed = true
            } else {
                val frame = ShortArray(FRAME_SAMPLES)
                var lastLevelEmitAt = 0L

                while (captureActive.get() && activeSessionId == sessionId) {
                    val read = record.read(frame, 0, FRAME_SAMPLES)
                    if (read < 0) {
                        readFailed = true
                        break
                    }
                    if (read == 0) continue

                    if (isEchoBlockedProvider()) {
                        segmenter.onEchoBlockedFrame()
                        if (wasSpeechActive) {
                            wasSpeechActive = false
                            mainHandler.post {
                                if (activeSessionId == sessionId) _partialText.value = ""
                            }
                        }
                        _micLevel.value = 0.02f
                        continue
                    }

                    val stats = SpeechSegmenter.analyzePcmFrame(frame, read)
                    val completedUtterance = segmenter.acceptFrame(frame, read)
                    val speakingNow = segmenter.isSpeaking

                    if (speakingNow != wasSpeechActive) {
                        wasSpeechActive = speakingNow
                        mainHandler.post {
                            if (activeSessionId == sessionId && captureActive.get()) {
                                _partialText.value = if (speakingNow) "Hearing you…" else ""
                            }
                        }
                    }

                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastLevelEmitAt >= LEVEL_EMIT_INTERVAL_MS) {
                        lastLevelEmitAt = now
                        _micLevel.value = if (stats.maxAbs == 0) 0.02f else segmenter.currentNormalizedLevel(stats.rms)
                    }

                    if (completedUtterance != null) {
                        val stayContinuous = _continuousMode.value && handsFreeProvider()
                        dispatchTranscription(sessionId, completedUtterance, stopAfter = !stayContinuous)
                        if (!stayContinuous) {
                            captureActive.set(false)
                            break
                        }
                    }
                }

                if (!readFailed && !captureActive.get() && !_continuousMode.value) {
                    // If single-shot ended manually before pause completed, discard partial or nothing.
                    segmenter.reset()
                }
            }
        } catch (_: Exception) {
            readFailed = true
        } finally {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            } catch (_: Exception) {
            }
            try {
                record.release()
            } catch (_: Exception) {
            }
            captureActive.set(false)
            audioRecordInUse.set(false)
        }

        mainHandler.post {
            if (activeSessionId != sessionId) return@post
            if (readFailed) {
                _continuousMode.value = false
                _isListening.value = false
                _isReady.value = false
                _micLevel.value = 0f
                _partialText.value = ""
                _error.value = "Audio input interrupted. Tap mic to retry."
            } else if (!_continuousMode.value) {
                _isListening.value = false
                _isReady.value = false
                _micLevel.value = 0f
            }
        }
    }

    private fun dispatchTranscription(sessionId: Long, samples: FloatArray, stopAfter: Boolean) {
        val paths = readyModelPathsProvider() ?: return
        val language = voiceLanguageProvider()
        mainHandler.post {
            if (activeSessionId == sessionId) {
                _partialText.value = "Transcribing…"
            }
        }
        asrExecutor.execute {
            val loaded = if (onDeviceEngine.isLoaded) {
                Result.success(Unit)
            } else {
                onDeviceEngine.ensureLoaded(paths, language)
            }
            val text = if (loaded.isSuccess) {
                onDeviceEngine.transcribe(samples, SAMPLE_RATE_HZ)
            } else {
                ""
            }
            mainHandler.post {
                if (activeSessionId == sessionId) {
                    _partialText.value = ""
                    if (stopAfter) {
                        _continuousMode.value = false
                        _isListening.value = false
                        _isReady.value = false
                        _micLevel.value = 0f
                    }
                }
                if (loaded.isFailure) {
                    _error.value = loaded.exceptionOrNull()?.message ?: "Speech decode failed."
                } else if (text.isNotBlank()) {
                    _error.value = null
                    onFinalResult(text)
                } else if (stopAfter) {
                    _error.value = "Didn't catch that. Tap mic to try again."
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufferSize = maxOf(minBuf, FRAME_SAMPLES * 2 * 6)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun stopListeningInternal() {
        activeSessionId += 1L
        mainHandler.removeCallbacks(restartCaptureRunnable)
        captureActive.set(false)
        _continuousMode.value = false
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        lastPartialText = ""
        googleRecognizerActive = false
        try {
            googleRecognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    // --- One-shot Google SpeechRecognizer fallback (used ONLY on tap before on-device model download) ---

    private fun startSingleGoogleUtterance() {
        if (!hasMicPermission()) {
            _error.value = "Microphone permission required."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _error.value = "Download the On-Device Voice model in Settings to use voice."
            return
        }
        mainHandler.removeCallbacks(restartCaptureRunnable)
        captureActive.set(false)
        _continuousMode.value = false
        _usingOnDeviceStt.value = false
        _error.value = null
        lastPartialText = ""
        _partialText.value = ""

        val rec = ensureGoogleRecognizer() ?: run {
            _isListening.value = false
            _isReady.value = false
            _error.value = "Could not initialize speech recognizer."
            return
        }

        if (googleRecognizerActive) {
            try {
                rec.cancel()
            } catch (_: Exception) {
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            googleRecognizerActive = true
            _isListening.value = true
            _isReady.value = false
            rec.startListening(intent)
        } catch (e: Exception) {
            googleRecognizerActive = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            destroyGoogleRecognizer()
            _error.value = e.message ?: "Unable to start microphone."
        }
    }

    private fun ensureGoogleRecognizer(): SpeechRecognizer? {
        googleRecognizer?.let { return it }
        return try {
            SpeechRecognizer.createSpeechRecognizer(context).also { created ->
                created.setRecognitionListener(createGoogleListener())
                googleRecognizer = created
            }
        } catch (_: Exception) {
            googleRecognizer = null
            null
        }
    }

    private fun destroyGoogleRecognizer() {
        try {
            googleRecognizer?.destroy()
        } catch (_: Exception) {
        }
        googleRecognizer = null
    }

    private fun createGoogleListener(): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!googleRecognizerActive) return
                _error.value = null
                _isReady.value = true
                _isListening.value = true
            }

            override fun onBeginningOfSpeech() {
                if (!googleRecognizerActive) return
                _isReady.value = true
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!googleRecognizerActive) return
                _micLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _micLevel.value = 0.04f
            }

            override fun onError(errorCode: Int) {
                if (!googleRecognizerActive) return
                googleRecognizerActive = false
                _isReady.value = false
                _isListening.value = false
                _micLevel.value = 0f

                val fallbackText = lastPartialText.trim()
                lastPartialText = ""
                _partialText.value = ""

                if ((errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                        errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    fallbackText.isNotEmpty()
                ) {
                    _error.value = null
                    onFinalResult(fallbackText)
                    return
                }

                if (errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    errorCode == SpeechRecognizer.ERROR_CLIENT ||
                    errorCode == SpeechRecognizer.ERROR_AUDIO
                ) {
                    destroyGoogleRecognizer()
                }
                _error.value = mapGoogleError(errorCode)
            }

            override fun onResults(results: Bundle?) {
                googleRecognizerActive = false
                _isReady.value = false
                _isListening.value = false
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
                    _error.value = null
                    onFinalResult(spoken)
                } else {
                    _error.value = "Didn't catch that. Tap mic to try again."
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val snippet = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { !it.isNullOrBlank() }
                    ?.trim()
                    .orEmpty()
                if (snippet.isNotEmpty()) {
                    lastPartialText = snippet
                    _partialText.value = snippet
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun mapGoogleError(code: Int): String {
        return when (code) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic and speak clearly."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap mic to try again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
            SpeechRecognizer.ERROR_AUDIO -> "Audio input error. Close other mic apps and retry."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error. Download On-Device Voice for offline use."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy. Wait a second and tap again."
            SpeechRecognizer.ERROR_CLIENT -> "Voice session interrupted. Tap mic to retry."
            else -> "Voice input failed (code $code)."
        }
    }

    internal data class FrameStats(val rms: Double, val maxAbs: Int)

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_SAMPLES = 320 // 20ms per frame at 16kHz
        private const val LEVEL_EMIT_INTERVAL_MS = 70L

        internal fun analyzeFrame(samples: ShortArray, length: Int): FrameStats {
            val stats = SpeechSegmenter.analyzePcmFrame(samples, length)
            return FrameStats(rms = stats.rms, maxAbs = stats.maxAbs)
        }

        internal fun computeVadThreshold(noiseFloor: Double): Double {
            return SpeechSegmenter.computeSpeechThreshold(noiseFloor)
        }
    }
}
