package com.example.voice

import android.Manifest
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
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

class SpeechInputController(
    private val context: Context,
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var vadThread: Thread? = null
    private val vadRunning = AtomicBoolean(false)
    private var recognizerActive = false
    private var consecutiveErrors = 0

    private val _continuousMode = MutableStateFlow(false)
    val continuousMode: StateFlow<Boolean> = _continuousMode.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val resumeMonitoringRunnable = Runnable {
        if (_continuousMode.value && !recognizerActive) {
            startVadOrFallback()
        }
    }

    fun toggleContinuousListening() {
        if (_continuousMode.value) {
            disableContinuousListening()
        } else {
            enableContinuousListening()
        }
    }

    fun enableContinuousListening() {
        mainHandler.post {
            if (!hasMicPermission()) {
                _continuousMode.value = false
                _error.value = "Microphone permission required."
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _continuousMode.value = false
                _error.value = "Speech recognition unavailable on this device."
                return@post
            }
            _continuousMode.value = true
            _error.value = null
            _isListening.value = true
            consecutiveErrors = 0
            startVadOrFallback()
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            _continuousMode.value = false
            mainHandler.removeCallbacks(resumeMonitoringRunnable)
            stopVadMonitor()
            recognizerActive = false
            _partialText.value = ""
            consecutiveErrors = 0
            destroyRecognizer()
            _isListening.value = false
        }
    }

    fun startListening() {
        enableContinuousListening()
    }

    fun stopListening() {
        disableContinuousListening()
    }

    fun clearError() {
        _error.value = null
    }

    fun release() {
        mainHandler.post {
            _continuousMode.value = false
            mainHandler.removeCallbacks(resumeMonitoringRunnable)
            stopVadMonitor()
            recognizerActive = false
            destroyRecognizer()
            _isListening.value = false
        }
    }

    private fun startVadOrFallback() {
        if (!_continuousMode.value || recognizerActive) return
        if (!hasMicPermission()) {
            _continuousMode.value = false
            _isListening.value = false
            _error.value = "Microphone permission required."
            return
        }
        stopVadMonitor()
        val started = startVadMonitor()
        if (!started) {
            startSpeechSession()
        }
    }

    private fun startVadMonitor(): Boolean {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return false
        val bufferSize = max(minBuf, sampleRate / 5)

        val record = try {
            if (!hasMicPermission()) return false
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (_: SecurityException) {
            return false
        } catch (_: Exception) {
            return false
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            try {
                record.release()
            } catch (_: Exception) {
            }
            return false
        }

        return try {
            record.startRecording()
            audioRecord = record
            vadRunning.set(true)
            val thread = Thread({
                runVadLoop(record)
            }, "SkyPilotVad").apply {
                isDaemon = true
                start()
            }
            vadThread = thread
            true
        } catch (_: Exception) {
            try {
                record.release()
            } catch (_: Exception) {
            }
            false
        }
    }

    private fun runVadLoop(record: AudioRecord) {
        val pcm = ShortArray(1024)
        var noiseFloor = 280.0
        var speechHits = 0
        var warmFrames = 0

        while (vadRunning.get() && _continuousMode.value) {
            val read = try {
                record.read(pcm, 0, pcm.size)
            } catch (_: Exception) {
                -1
            }
            if (read <= 0) {
                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                    break
                }
                continue
            }

            var sumSq = 0.0
            for (i in 0 until read) {
                val sample = pcm[i].toDouble()
                sumSq += sample * sample
            }
            val rms = sqrt(sumSq / read)
            warmFrames += 1

            val threshold = max(noiseFloor * 3.1, 950.0)
            if (warmFrames > 4 && rms >= threshold) {
                speechHits += 1
                if (speechHits >= 2) {
                    vadRunning.set(false)
                    mainHandler.post {
                        stopVadMonitor()
                        if (_continuousMode.value && !recognizerActive) {
                            startSpeechSession()
                        }
                    }
                    return
                }
            } else {
                speechHits = 0
                if (rms < threshold * 0.8) {
                    noiseFloor = noiseFloor * 0.94 + rms * 0.06
                }
            }
        }

        if (vadRunning.getAndSet(false) && _continuousMode.value && !recognizerActive) {
            mainHandler.post {
                stopVadMonitor()
                scheduleMonitoringResume(1400L)
            }
        }
    }

    private fun stopVadMonitor() {
        vadRunning.set(false)
        val record = audioRecord
        audioRecord = null
        if (record != null) {
            try {
                record.stop()
            } catch (_: Exception) {
            }
            try {
                record.release()
            } catch (_: Exception) {
            }
        }
        val thread = vadThread
        vadThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(120L)
            } catch (_: Exception) {
            }
        }
    }

    private fun startSpeechSession() {
        if (!_continuousMode.value || recognizerActive) return
        mainHandler.removeCallbacks(resumeMonitoringRunnable)
        stopVadMonitor()
        _partialText.value = ""
        ensureRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        try {
            recognizerActive = true
            _isListening.value = true
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            recognizerActive = false
            destroyRecognizer()
            if (_continuousMode.value) {
                scheduleMonitoringResume(1000L)
            } else {
                _isListening.value = false
                _error.value = e.message ?: "Unable to start microphone."
            }
        }
    }

    private fun scheduleMonitoringResume(delayMs: Long) {
        if (!_continuousMode.value) return
        mainHandler.removeCallbacks(resumeMonitoringRunnable)
        mainHandler.postDelayed(resumeMonitoringRunnable, delayMs)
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

    private fun ensureRecognizer() {
        if (recognizer != null) return
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    consecutiveErrors = 0
                    _error.value = null
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                }

                override fun onRmsChanged(rmsdB: Float) {
                }

                override fun onBufferReceived(buffer: ByteArray?) {
                }

                override fun onEndOfSpeech() {
                }

                override fun onError(errorCode: Int) {
                    recognizerActive = false
                    _partialText.value = ""
                    if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        _continuousMode.value = false
                        _isListening.value = false
                        _error.value = "Microphone permission required."
                        destroyRecognizer()
                        return
                    }
                    if (!_continuousMode.value) {
                        _isListening.value = false
                        _error.value = mapErrorCode(errorCode)
                        return
                    }
                    destroyRecognizer()
                    when (errorCode) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            _error.value = null
                            consecutiveErrors = 0
                            scheduleMonitoringResume(220L)
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            _error.value = "Speech network error."
                            scheduleMonitoringResume(2000L)
                        }
                        else -> {
                            consecutiveErrors += 1
                            val backoff = (500L + consecutiveErrors * 350L).coerceAtMost(2200L)
                            scheduleMonitoringResume(backoff)
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    recognizerActive = false
                    consecutiveErrors = 0
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    _partialText.value = ""
                    destroyRecognizer()
                    if (spoken.isNotEmpty()) {
                        onFinalResult(spoken)
                    }
                    if (_continuousMode.value) {
                        scheduleMonitoringResume(250L)
                    } else {
                        _isListening.value = false
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val snippet = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    _partialText.value = snippet
                }

                override fun onEvent(eventType: Int, params: Bundle?) {
                }
            })
        }
    }

    private fun mapErrorCode(code: Int): String? {
        return when (code) {
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy, try again."
            else -> "Voice input failed (code $code)."
        }
    }
}
