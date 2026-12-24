package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class SpeechInputController(
    private val context: Context,
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var consecutiveErrors = 0

    private val _continuousMode = MutableStateFlow(false)
    val continuousMode: StateFlow<Boolean> = _continuousMode.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val restartRunnable = Runnable {
        if (_continuousMode.value && !_isListening.value) {
            startListeningInternal()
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
            _continuousMode.value = true
            _error.value = null
            consecutiveErrors = 0
            startListeningInternal()
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            _continuousMode.value = false
            mainHandler.removeCallbacks(restartRunnable)
            _partialText.value = ""
            consecutiveErrors = 0
            try {
                recognizer?.cancel()
            } catch (_: Exception) {
            }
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
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizer()
            _isListening.value = false
        }
    }

    private fun startListeningInternal() {
        mainHandler.removeCallbacks(restartRunnable)
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _continuousMode.value = false
            _error.value = "Speech recognition unavailable on this device."
            return
        }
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        try {
            recognizer?.startListening(intent)
            _isListening.value = true
        } catch (e: Exception) {
            _isListening.value = false
            if (_continuousMode.value) {
                destroyRecognizer()
                scheduleRestart(1200L)
            } else {
                _error.value = e.message ?: "Unable to start microphone."
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!_continuousMode.value) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun destroyRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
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
                    _isListening.value = false
                }

                override fun onError(errorCode: Int) {
                    _isListening.value = false
                    if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        _continuousMode.value = false
                        _error.value = "Microphone permission required."
                        return
                    }
                    if (!_continuousMode.value) {
                        _error.value = mapErrorCode(errorCode)
                        return
                    }
                    when (errorCode) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            _error.value = null
                            consecutiveErrors = 0
                            scheduleRestart(750L)
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                        SpeechRecognizer.ERROR_CLIENT,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            consecutiveErrors += 1
                            destroyRecognizer()
                            val backoff = (900L + consecutiveErrors * 450L).coerceAtMost(2600L)
                            scheduleRestart(backoff)
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            _error.value = "Speech network error."
                            scheduleRestart(2500L)
                        }
                        else -> {
                            consecutiveErrors += 1
                            scheduleRestart((1000L + consecutiveErrors * 500L).coerceAtMost(3000L))
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    consecutiveErrors = 0
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    _partialText.value = ""
                    if (spoken.isNotEmpty()) {
                        onFinalResult(spoken)
                    }
                    if (_continuousMode.value) {
                        scheduleRestart(450L)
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
