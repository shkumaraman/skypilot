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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

class SpeechInputController(
    private val context: Context,
    private val handsFreeProvider: () -> Boolean = { true },
    private val isEchoBlockedProvider: () -> Boolean = { false },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    @Volatile
    private var activeSessionId = 0L

    @Volatile
    private var recognizerActive = false

    private val standbyActive = AtomicBoolean(false)
    private val audioRecordInUse = AtomicBoolean(false)

    private var lastPartialText = ""
    private var consecutiveErrors = 0
    private var consecutiveAudioRecordFailures = 0
    private var triedZeroFallback = false
    private var pendingSpeechRetries = 0

    private val _continuousMode = MutableStateFlow(false)
    val continuousMode: StateFlow<Boolean> = _continuousMode.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val standbyStartRunnable = Runnable {
        if (_continuousMode.value && handsFreeProvider() && !recognizerActive) {
            startSilentStandby()
        }
    }

    private val speechStartRunnable = Runnable {
        if (!recognizerActive) {
            startSpeechSession()
        }
    }

    private val watchdogRunnable = Runnable {
        if (_continuousMode.value && recognizerActive) {
            recognizerActive = false
            _micLevel.value = 0f
            destroyRecognizer()
            returnToStandbyOrFallback(delayMs = STANDBY_COOLDOWN_MS)
        }
    }

    fun toggleListening() {
        mainHandler.post {
            if (recognizerActive || _continuousMode.value || _isListening.value || standbyActive.get()) {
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
            if (!handsFreeProvider()) {
                if (startImmediately) {
                    startListeningInternal(enableHandsFree = false, startImmediately = true)
                }
                return@post
            }
            if (_continuousMode.value && (_isListening.value || recognizerActive || standbyActive.get())) {
                if (startImmediately && !recognizerActive) {
                    standbyActive.set(false)
                    activeSessionId += 1L
                    startSpeechSession()
                }
                return@post
            }
            startListeningInternal(enableHandsFree = true, startImmediately = startImmediately)
        }
    }

    fun startSingleUtterance() {
        mainHandler.post {
            startListeningInternal(enableHandsFree = false, startImmediately = true)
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
            activeSessionId += 1L
            _continuousMode.value = false
            standbyActive.set(false)
            clearPendingRunnables()
            recognizerActive = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            _partialText.value = ""
            lastPartialText = ""
            destroyRecognizer()
        }
    }

    private fun clearPendingRunnables() {
        mainHandler.removeCallbacks(standbyStartRunnable)
        mainHandler.removeCallbacks(speechStartRunnable)
        mainHandler.removeCallbacks(watchdogRunnable)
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
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _continuousMode.value = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            _error.value = "Speech recognition service unavailable on this device."
            return
        }
        clearPendingRunnables()
        standbyActive.set(false)
        _continuousMode.value = enableHandsFree
        _error.value = null
        consecutiveErrors = 0
        consecutiveAudioRecordFailures = 0
        triedZeroFallback = false
        pendingSpeechRetries = 0

        if (enableHandsFree) {
            _isListening.value = true
            _isReady.value = true
        }

        if (startImmediately || !enableHandsFree) {
            startSpeechSession()
        } else {
            startSilentStandby()
        }
    }

    private fun stopListeningInternal() {
        activeSessionId += 1L
        _continuousMode.value = false
        standbyActive.set(false)
        clearPendingRunnables()
        recognizerActive = false
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        lastPartialText = ""
        consecutiveErrors = 0
        consecutiveAudioRecordFailures = 0
        triedZeroFallback = false
        pendingSpeechRetries = 0
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun startSilentStandby() {
        if (!_continuousMode.value || !handsFreeProvider() || recognizerActive) return
        if (!hasMicPermission()) {
            stopListeningInternal()
            _error.value = "Microphone permission required."
            return
        }
        if (standbyActive.get() || audioRecordInUse.get()) {
            mainHandler.removeCallbacks(standbyStartRunnable)
            mainHandler.postDelayed(standbyStartRunnable, 80L)
            return
        }

        clearPendingRunnables()
        val sessionId = activeSessionId + 1L
        activeSessionId = sessionId
        lastPartialText = ""
        _partialText.value = ""
        _error.value = null
        _isListening.value = true
        _isReady.value = true
        _micLevel.value = 0.04f

        standbyActive.set(true)
        Thread(
            { runSilentStandbyLoop(sessionId) },
            "SkyPilot-MicStandby-$sessionId"
        ).apply {
            isDaemon = true
            start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun runSilentStandbyLoop(sessionId: Long) {
        val record = createAudioRecord()
        if (record == null) {
            standbyActive.set(false)
            mainHandler.post {
                if (activeSessionId == sessionId && _continuousMode.value && !recognizerActive) {
                    consecutiveAudioRecordFailures += 1
                    scheduleSpeechFallback(fallbackDelayMs())
                }
            }
            return
        }

        audioRecordInUse.set(true)
        var speechDetected = false
        var zeroStreamBlocked = false
        var readFailed = false

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                readFailed = true
            } else {
                val frame = ShortArray(FRAME_SAMPLES)
                var noiseFloor = INITIAL_NOISE_FLOOR
                var calibratedFrames = 0
                var speechHits = 0
                var zeroFrames = 0
                var lastLevelEmitAt = 0L

                while (standbyActive.get() && activeSessionId == sessionId && _continuousMode.value) {
                    val read = record.read(frame, 0, FRAME_SAMPLES)
                    if (read < 0) {
                        readFailed = true
                        break
                    }
                    if (read == 0) continue

                    if (isEchoBlockedProvider()) {
                        speechHits = 0
                        _micLevel.value = 0.02f
                        continue
                    }

                    val stats = analyzeFrame(frame, read)
                    if (stats.maxAbs == 0) {
                        zeroFrames += 1
                        if (zeroFrames >= MAX_ZERO_FRAMES) {
                            zeroStreamBlocked = true
                            break
                        }
                        continue
                    } else {
                        zeroFrames = 0
                        consecutiveAudioRecordFailures = 0
                        triedZeroFallback = false
                    }

                    val rms = stats.rms
                    if (calibratedFrames < CALIBRATION_FRAMES) {
                        noiseFloor = if (calibratedFrames == 0) {
                            rms.coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
                        } else {
                            ((noiseFloor * 0.7) + (rms * 0.3)).coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
                        }
                        calibratedFrames += 1
                    }

                    val threshold = computeVadThreshold(noiseFloor)
                    if (calibratedFrames >= CALIBRATION_FRAMES) {
                        if (rms >= threshold * SPIKE_MULTIPLIER) {
                            speechHits += 2
                        } else if (rms >= threshold) {
                            speechHits += 1
                        } else {
                            speechHits = (speechHits - 1).coerceAtLeast(0)
                            noiseFloor = ((noiseFloor * 0.96) + (rms * 0.04))
                                .coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
                        }
                    }

                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastLevelEmitAt >= LEVEL_EMIT_INTERVAL_MS) {
                        lastLevelEmitAt = now
                        val level = (((rms - noiseFloor * 0.75) / 680.0).toFloat()).coerceIn(0.04f, 1f)
                        _micLevel.value = level
                    }

                    if (speechHits >= REQUIRED_SPEECH_HITS) {
                        speechDetected = true
                        break
                    }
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
            standbyActive.set(false)
            audioRecordInUse.set(false)
        }

        mainHandler.post {
            if (activeSessionId != sessionId || !_continuousMode.value || recognizerActive) {
                return@post
            }
            when {
                speechDetected -> {
                    pendingSpeechRetries = 0
                    mainHandler.removeCallbacks(speechStartRunnable)
                    mainHandler.postDelayed(speechStartRunnable, HAL_RELEASE_SETTLE_MS)
                }
                zeroStreamBlocked -> {
                    _micLevel.value = 0.03f
                    if (!triedZeroFallback) {
                        triedZeroFallback = true
                        mainHandler.removeCallbacks(speechStartRunnable)
                        mainHandler.postDelayed(speechStartRunnable, 120L)
                    } else {
                        mainHandler.removeCallbacks(standbyStartRunnable)
                        mainHandler.postDelayed(standbyStartRunnable, ZERO_STREAM_RETRY_MS)
                    }
                }
                readFailed -> {
                    consecutiveAudioRecordFailures += 1
                    scheduleSpeechFallback(fallbackDelayMs())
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
        val bufferSize = maxOf(minBuf, FRAME_SAMPLES * 2 * 4)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION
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

    private fun startSpeechSession() {
        if (!hasMicPermission()) {
            stopListeningInternal()
            _error.value = "Microphone permission required."
            return
        }
        if (audioRecordInUse.get()) {
            standbyActive.set(false)
            if (pendingSpeechRetries < 10) {
                pendingSpeechRetries += 1
                mainHandler.removeCallbacks(speechStartRunnable)
                mainHandler.postDelayed(speechStartRunnable, 35L)
                return
            }
        }
        if (_continuousMode.value && isEchoBlockedProvider()) {
            returnToStandbyOrFallback(delayMs = 260L)
            return
        }
        pendingSpeechRetries = 0

        clearPendingRunnables()
        val sessionId = activeSessionId + 1L
        activeSessionId = sessionId
        lastPartialText = ""
        _partialText.value = ""
        _micLevel.value = 0f
        if (!_continuousMode.value) {
            _isReady.value = false
        }

        val rec = ensureRecognizer() ?: run {
            recognizerActive = false
            if (_continuousMode.value) {
                _isListening.value = true
                consecutiveErrors += 1
                returnToStandbyOrFallback(delayMs = backoffMs(consecutiveErrors))
            } else {
                _isListening.value = false
                _error.value = "Could not initialize speech recognizer."
            }
            return
        }

        if (recognizerActive) {
            try {
                rec.cancel()
            } catch (_: Exception) {
            }
        }

        val intent = buildRecognizerIntent()
        try {
            recognizerActive = true
            _isListening.value = true
            rec.startListening(intent)
            if (_continuousMode.value) {
                mainHandler.postDelayed(watchdogRunnable, WATCHDOG_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            recognizerActive = false
            _micLevel.value = 0f
            destroyRecognizer()
            if (_continuousMode.value) {
                consecutiveErrors += 1
                _isListening.value = true
                returnToStandbyOrFallback(delayMs = backoffMs(consecutiveErrors))
            } else {
                _isReady.value = false
                _isListening.value = false
                _error.value = e.message ?: "Unable to start microphone."
            }
        }
    }

    private fun returnToStandbyOrFallback(delayMs: Long) {
        if (!_continuousMode.value || !handsFreeProvider()) {
            _continuousMode.value = false
            _isReady.value = false
            _isListening.value = false
            return
        }
        _isListening.value = true
        _isReady.value = true
        if (consecutiveAudioRecordFailures < 3) {
            mainHandler.removeCallbacks(standbyStartRunnable)
            mainHandler.postDelayed(standbyStartRunnable, delayMs)
        } else {
            scheduleSpeechFallback(backoffMs(consecutiveErrors).coerceAtLeast(1800L))
        }
    }

    private fun scheduleSpeechFallback(delayMs: Long) {
        if (!_continuousMode.value || !handsFreeProvider()) return
        mainHandler.removeCallbacks(speechStartRunnable)
        mainHandler.postDelayed(speechStartRunnable, delayMs)
    }

    private fun fallbackDelayMs(): Long {
        return when {
            consecutiveAudioRecordFailures <= 1 -> 500L
            consecutiveAudioRecordFailures == 2 -> 1200L
            else -> 2400L
        }
    }

    private fun buildRecognizerIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
        }
    }

    private fun backoffMs(errors: Int): Long {
        return when {
            errors <= 1 -> 600L
            errors == 2 -> 1200L
            errors == 3 -> 2200L
            else -> 3500L
        }
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        return try {
            SpeechRecognizer.createSpeechRecognizer(context).also { created ->
                created.setRecognitionListener(createListener())
                recognizer = created
            }
        } catch (_: Exception) {
            recognizer = null
            null
        }
    }

    private fun createListener(): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (!recognizerActive) return
                consecutiveErrors = 0
                _error.value = null
                _isReady.value = true
                _isListening.value = true
            }

            override fun onBeginningOfSpeech() {
                if (!recognizerActive) return
                mainHandler.removeCallbacks(watchdogRunnable)
                _isReady.value = true
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!recognizerActive) return
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                _micLevel.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) {
            }

            override fun onEndOfSpeech() {
                _micLevel.value = 0.04f
                if (_continuousMode.value) {
                    mainHandler.removeCallbacks(watchdogRunnable)
                    mainHandler.postDelayed(watchdogRunnable, 10000L)
                }
            }

            override fun onError(errorCode: Int) {
                if (!recognizerActive && !_continuousMode.value) return
                mainHandler.removeCallbacks(watchdogRunnable)
                recognizerActive = false
                _micLevel.value = 0.04f

                val fallbackText = lastPartialText.trim()
                lastPartialText = ""
                _partialText.value = ""

                if ((errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                        errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    fallbackText.isNotEmpty()
                ) {
                    consecutiveErrors = 0
                    _error.value = null
                    deliverFinalText(fallbackText)
                    finishOrContinueAfterUtterance(delayMs = STANDBY_COOLDOWN_MS)
                    return
                }

                if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    _continuousMode.value = false
                    _isReady.value = false
                    _isListening.value = false
                    _error.value = "Microphone permission required."
                    destroyRecognizer()
                    return
                }

                val needsRecreate = errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    errorCode == SpeechRecognizer.ERROR_CLIENT ||
                    errorCode == SpeechRecognizer.ERROR_AUDIO ||
                    errorCode == ERROR_SERVER_DISCONNECTED
                if (needsRecreate) {
                    destroyRecognizer()
                }

                if (!_continuousMode.value) {
                    _isReady.value = false
                    _isListening.value = false
                    _error.value = mapErrorCode(errorCode)
                    return
                }

                _isListening.value = true
                _isReady.value = true
                when (errorCode) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        _error.value = null
                        consecutiveErrors = 0
                        returnToStandbyOrFallback(delayMs = STANDBY_COOLDOWN_MS)
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        consecutiveErrors += 1
                        _error.value = "Speech network issue — listening…"
                        returnToStandbyOrFallback(delayMs = 800L)
                    }
                    else -> {
                        consecutiveErrors += 1
                        _error.value = null
                        returnToStandbyOrFallback(delayMs = backoffMs(consecutiveErrors))
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                mainHandler.removeCallbacks(watchdogRunnable)
                recognizerActive = false
                _micLevel.value = 0.04f
                consecutiveErrors = 0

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
                    deliverFinalText(spoken)
                } else if (!_continuousMode.value) {
                    _error.value = "Didn't catch that. Tap mic to try again."
                }
                finishOrContinueAfterUtterance(delayMs = STANDBY_COOLDOWN_MS)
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

            override fun onEvent(eventType: Int, params: Bundle?) {
            }
        }
    }

    private fun deliverFinalText(text: String) {
        mainHandler.post {
            onFinalResult(text)
        }
    }

    private fun finishOrContinueAfterUtterance(delayMs: Long) {
        if (_continuousMode.value && handsFreeProvider()) {
            returnToStandbyOrFallback(delayMs = delayMs)
        } else {
            _continuousMode.value = false
            _isReady.value = false
            _isListening.value = false
        }
    }

    private fun mapErrorCode(code: Int): String {
        return when (code) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic and speak clearly."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap mic to try again."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
            SpeechRecognizer.ERROR_AUDIO -> "Audio input error. Close other mic apps and retry."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error. Check internet."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy. Wait a second and tap again."
            SpeechRecognizer.ERROR_CLIENT -> "Voice session interrupted. Tap mic to retry."
            ERROR_TOO_MANY_REQUESTS -> "Too many speech requests. Wait a moment."
            ERROR_SERVER_DISCONNECTED -> "Speech service disconnected. Tap mic to retry."
            ERROR_LANGUAGE_NOT_SUPPORTED,
            ERROR_LANGUAGE_UNAVAILABLE -> "Selected voice language unavailable. Switched to default."
            else -> "Voice input failed (code $code)."
        }
    }

    internal data class FrameStats(val rms: Double, val maxAbs: Int)

    companion object {
        private const val ERROR_TOO_MANY_REQUESTS = 10
        private const val ERROR_SERVER_DISCONNECTED = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13

        private const val SAMPLE_RATE_HZ = 16_000
        private const val FRAME_SAMPLES = 320 // 20ms per frame at 16kHz
        private const val CALIBRATION_FRAMES = 4 // 80ms fast ambient baseline
        private const val REQUIRED_SPEECH_HITS = 2 // ~20-40ms trigger latency
        private const val SPIKE_MULTIPLIER = 1.6
        private const val INITIAL_NOISE_FLOOR = 85.0
        private const val MIN_NOISE_FLOOR = 35.0
        private const val MAX_NOISE_FLOOR = 320.0
        private const val LEVEL_EMIT_INTERVAL_MS = 80L
        private const val MAX_ZERO_FRAMES = 120 // ~2.4s pure digital zeros
        private const val ZERO_STREAM_RETRY_MS = 1800L
        private const val HAL_RELEASE_SETTLE_MS = 30L
        private const val STANDBY_COOLDOWN_MS = 220L
        private const val WATCHDOG_TIMEOUT_MS = 45000L

        internal fun analyzeFrame(samples: ShortArray, length: Int): FrameStats {
            if (length <= 0) return FrameStats(0.0, 0)
            var sumSq = 0.0
            var maxAbs = 0
            for (i in 0 until length) {
                val s = samples[i].toInt()
                val a = abs(s)
                if (a > maxAbs) maxAbs = a
                sumSq += s.toDouble() * s.toDouble()
            }
            return FrameStats(rms = sqrt(sumSq / length), maxAbs = maxAbs)
        }

        internal fun computeVadThreshold(noiseFloor: Double): Double {
            return (noiseFloor * 2.15).coerceIn(190.0, 750.0)
        }
    }
}
