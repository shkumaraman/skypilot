package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

class SpeechInputController(
    private val context: Context,
    private val handsFreeProvider: () -> Boolean = { false },
    private val localeTagProvider: () -> String = { "" },
    private val onFinalResult: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var activeSessionId = 0L
    private var recognizerActive = false
    private var retriedWithoutLanguage = false
    private var lastPartialText = ""
    private var consecutiveErrors = 0
    private var silentTimeouts = 0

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

    private val restartRunnable = Runnable {
        if (_continuousMode.value && !recognizerActive) {
            startSpeechSession(forceDefaultLocale = false)
        }
    }

    private var retryLocaleSessionId = -1L
    private val retryDefaultLocaleRunnable = Runnable {
        if (retryLocaleSessionId == activeSessionId && !recognizerActive && _isListening.value) {
            startSpeechSession(forceDefaultLocale = true)
        }
    }

    fun toggleListening() {
        mainHandler.post {
            if (recognizerActive || _continuousMode.value) {
                stopListeningInternal()
            } else {
                startListeningInternal(enableHandsFree = handsFreeProvider())
            }
        }
    }

    fun toggleContinuousListening() {
        toggleListening()
    }

    fun enableContinuousListening() {
        mainHandler.post {
            startListeningInternal(enableHandsFree = handsFreeProvider())
        }
    }

    fun startSingleUtterance() {
        mainHandler.post {
            startListeningInternal(enableHandsFree = false)
        }
    }

    fun disableContinuousListening() {
        mainHandler.post {
            stopListeningInternal()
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
            activeSessionId += 1L
            _continuousMode.value = false
            mainHandler.removeCallbacks(restartRunnable)
            mainHandler.removeCallbacks(retryDefaultLocaleRunnable)
            retryLocaleSessionId = -1L
            recognizerActive = false
            _isListening.value = false
            _isReady.value = false
            _micLevel.value = 0f
            _partialText.value = ""
            lastPartialText = ""
            destroyRecognizer()
        }
    }

    private fun startListeningInternal(enableHandsFree: Boolean) {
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
        mainHandler.removeCallbacks(restartRunnable)
        _continuousMode.value = enableHandsFree
        _error.value = null
        consecutiveErrors = 0
        silentTimeouts = 0
        retriedWithoutLanguage = false
        startSpeechSession(forceDefaultLocale = false)
    }

    private fun stopListeningInternal() {
        activeSessionId += 1L
        _continuousMode.value = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(retryDefaultLocaleRunnable)
        retryLocaleSessionId = -1L
        recognizerActive = false
        _isListening.value = false
        _isReady.value = false
        _micLevel.value = 0f
        _partialText.value = ""
        lastPartialText = ""
        consecutiveErrors = 0
        silentTimeouts = 0
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun startSpeechSession(forceDefaultLocale: Boolean) {
        if (!hasMicPermission()) {
            stopListeningInternal()
            _error.value = "Microphone permission required."
            return
        }

        mainHandler.removeCallbacks(restartRunnable)
        val sessionId = activeSessionId + 1L
        activeSessionId = sessionId
        lastPartialText = ""
        _partialText.value = ""
        _micLevel.value = 0f
        _isReady.value = false

        val rec = ensureRecognizer() ?: run {
            recognizerActive = false
            _continuousMode.value = false
            _isListening.value = false
            _error.value = "Could not initialize speech recognizer."
            return
        }

        if (recognizerActive) {
            try {
                rec.cancel()
            } catch (_: Exception) {
            }
        }

        val intent = buildRecognizerIntent(forceDefaultLocale)
        try {
            recognizerActive = true
            _isListening.value = true
            rec.startListening(intent)
        } catch (e: Exception) {
            recognizerActive = false
            _isReady.value = false
            _micLevel.value = 0f
            destroyRecognizer()
            if (_continuousMode.value && consecutiveErrors < MAX_CONSECUTIVE_ERRORS) {
                consecutiveErrors += 1
                scheduleRestart(ERROR_BACKOFF_BASE_MS * consecutiveErrors)
            } else {
                _continuousMode.value = false
                _isListening.value = false
                _error.value = e.message ?: "Unable to start microphone."
            }
        }
    }

    private fun buildRecognizerIntent(forceDefaultLocale: Boolean): Intent {
        val requestedTag = localeTagProvider().trim()
        val languageTag = when {
            forceDefaultLocale -> null
            requestedTag.isNotEmpty() -> requestedTag
            else -> Locale.getDefault().toLanguageTag().takeIf { it.isNotBlank() && it != "und" }
        }
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            if (languageTag != null) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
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
                silentTimeouts = 0
                _isReady.value = true
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (!recognizerActive) return
                // SpeechRecognizer rmsdB typically ranges from -2f (silence) to ~10f (loud speech)
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _micLevel.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) {
            }

            override fun onEndOfSpeech() {
                _micLevel.value = 0f
            }

            override fun onError(errorCode: Int) {
                if (!recognizerActive && !_continuousMode.value) return
                recognizerActive = false
                _isReady.value = false
                _micLevel.value = 0f

                val fallbackText = lastPartialText.trim()
                lastPartialText = ""
                _partialText.value = ""

                // Some OEMs return ERROR_NO_MATCH even after capturing full partial text.
                if ((errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                        errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    fallbackText.isNotEmpty()
                ) {
                    consecutiveErrors = 0
                    silentTimeouts = 0
                    _error.value = null
                    deliverFinalText(fallbackText)
                    finishOrContinueAfterUtterance()
                    return
                }

                // Retry once without an explicit BCP-47 tag if the requested locale is unsupported.
                if ((errorCode == ERROR_LANGUAGE_NOT_SUPPORTED ||
                        errorCode == ERROR_LANGUAGE_UNAVAILABLE) &&
                    !retriedWithoutLanguage
                ) {
                    retriedWithoutLanguage = true
                    retryLocaleSessionId = activeSessionId
                    mainHandler.removeCallbacks(retryDefaultLocaleRunnable)
                    mainHandler.postDelayed(retryDefaultLocaleRunnable, 180L)
                    return
                }

                // Fatal permission / service failures always stop cleanly.
                if (errorCode == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    _continuousMode.value = false
                    _isListening.value = false
                    _error.value = "Microphone permission required."
                    destroyRecognizer()
                    return
                }

                // Recreate recognizer only on binding/busy/client/audio failures.
                if (errorCode == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    errorCode == SpeechRecognizer.ERROR_CLIENT ||
                    errorCode == SpeechRecognizer.ERROR_AUDIO ||
                    errorCode == ERROR_SERVER_DISCONNECTED
                ) {
                    destroyRecognizer()
                }

                if (!_continuousMode.value) {
                    _isListening.value = false
                    _error.value = mapErrorCode(errorCode)
                    return
                }

                when (errorCode) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        silentTimeouts += 1
                        if (silentTimeouts >= MAX_SILENT_TIMEOUTS) {
                            _continuousMode.value = false
                            _isListening.value = false
                            _error.value = "Hands-free paused (quiet). Tap mic to speak."
                        } else {
                            _error.value = null
                            scheduleRestart(SILENT_RETRY_DELAY_MS)
                        }
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        consecutiveErrors += 1
                        _error.value = "Speech network error."
                        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                            _continuousMode.value = false
                            _isListening.value = false
                        } else {
                            scheduleRestart(NETWORK_RETRY_DELAY_MS)
                        }
                    }
                    else -> {
                        consecutiveErrors += 1
                        _error.value = mapErrorCode(errorCode)
                        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                            _continuousMode.value = false
                            _isListening.value = false
                        } else {
                            scheduleRestart((ERROR_BACKOFF_BASE_MS * consecutiveErrors).coerceAtMost(3000L))
                        }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                recognizerActive = false
                _isReady.value = false
                _micLevel.value = 0f
                consecutiveErrors = 0
                silentTimeouts = 0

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
                finishOrContinueAfterUtterance()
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

    private fun finishOrContinueAfterUtterance() {
        if (_continuousMode.value && handsFreeProvider()) {
            scheduleRestart(RESULT_RESTART_DELAY_MS)
        } else {
            _continuousMode.value = false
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

    companion object {
        private const val ERROR_TOO_MANY_REQUESTS = 10
        private const val ERROR_SERVER_DISCONNECTED = 11
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
        private const val MAX_SILENT_TIMEOUTS = 3
        private const val MAX_CONSECUTIVE_ERRORS = 3
        private const val RESULT_RESTART_DELAY_MS = 950L
        private const val SILENT_RETRY_DELAY_MS = 1400L
        private const val NETWORK_RETRY_DELAY_MS = 2800L
        private const val ERROR_BACKOFF_BASE_MS = 1100L
    }
}
